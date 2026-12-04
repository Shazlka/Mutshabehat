import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

public struct SelectedReadingDay: Identifiable, Hashable, Sendable {
    public let id: String // YYYY-MM-DD

    public init(id: String) {
        self.id = id
    }
}

public struct ReadingDayDetailView: View {
    public let dateString: String
    public let metadata: any QuranMetadataPort
    public let tracker: ReadingTracker
    public let readingSync: any ReadingSyncPort
    public let cloudSync: (any CloudSyncPort)?
    public let onSavedAndSynced: () -> Void

    @Environment(\.dismiss) private var dismiss
    @AppStorage(AppLanguage.storageKey) private var languageRaw: String = AppLanguage.defaultCode

    @State private var detail: ReadingDayDetail? = nil
    @State private var removedSurahNumbers: Set<Int> = []
    @State private var removedEventIDs: Set<String> = []
    @State private var removeLegacyActivity: Bool = false
    @State private var pendingAdditions: [PendingDayReadingAddition] = []

    @State private var showingAddSheet = false
    @State private var isSaving = false
    @State private var statusMessage: String?
    @State private var statusIsError = false
    @State private var hasCommittedLocalSave = false

    public init(
        dateString: String,
        metadata: any QuranMetadataPort,
        tracker: ReadingTracker,
        readingSync: (any ReadingSyncPort)? = nil,
        cloudSync: (any CloudSyncPort)? = nil,
        onSavedAndSynced: @escaping () -> Void = {}
    ) {
        self.dateString = dateString
        self.metadata = metadata
        self.tracker = tracker
        self.readingSync = readingSync ?? tracker.sync
        self.cloudSync = cloudSync
        self.onSavedAndSynced = onSavedAndSynced
    }

    private var isArabic: Bool {
        (AppLanguage(rawValue: languageRaw) ?? .arabic) == .arabic
    }

    private var language: AppLanguage {
        isArabic ? .arabic : .english
    }

    private var isInteractionDisabled: Bool {
        detail == nil || isSaving
    }

    private var dayDate: Date {
        let parsed = SharedDateFormatters.shared.parseDayKey(dateString) ?? Date()
        return Calendar.autoupdatingCurrent.date(bySettingHour: 12, minute: 0, second: 0, of: parsed) ?? parsed
    }

    private var formattedDayTitle: String {
        SharedDateFormatters.shared.formattedDate(from: dayDate, format: "EEEE d MMMM yyyy", language: language)
    }

    private var visibleSurahs: [CompletedSurahDayItem] {
        (detail?.completedSurahs ?? []).filter { !removedSurahNumbers.contains($0.surahNumber) }
    }

    private var visibleEvents: [ReadingActivityEventRecord] {
        (detail?.activityEvents ?? []).filter { !removedEventIDs.contains($0.id) }
    }

    private var visibleLegacy: ReadingDayRecord? {
        removeLegacyActivity ? nil : detail?.legacyActivity
    }

    private var hasUnsavedChanges: Bool {
        !removedSurahNumbers.isEmpty || !removedEventIDs.isEmpty || removeLegacyActivity || !pendingAdditions.isEmpty
    }

    private var previewTotals: (ayahs: Int, pages: Int, seconds: Int) {
        guard let detail else { return (0, 0, 0) }
        var ayahs = detail.summary?.ayahsRead ?? 0
        var pages = detail.summary?.pagesRead ?? 0
        var seconds = detail.summary?.secondsRead ?? 0

        if !removedEventIDs.isEmpty || removeLegacyActivity {
            ayahs = visibleEvents.reduce(0) { $0 + $1.ayahsRead } + (visibleLegacy?.ayahsRead ?? 0)
            pages = visibleEvents.reduce(0) { $0 + $1.pagesRead } + (visibleLegacy?.pagesRead ?? 0)
            seconds = visibleEvents.reduce(0) { $0 + $1.secondsRead } + (visibleLegacy?.secondsRead ?? 0)
        } else if !removedSurahNumbers.isEmpty {
            let cutAyahs = detail.completedSurahs
                .filter { removedSurahNumbers.contains($0.surahNumber) }
                .reduce(0) { $0 + $1.ayahs.count }
            let cutPages = detail.completedSurahs
                .filter { removedSurahNumbers.contains($0.surahNumber) }
                .reduce(0) { $0 + $1.pages.count }
            let prevAyahs = max(1, ayahs)
            let nextAyahs = max(0, ayahs - cutAyahs)
            seconds = ayahs > 0 ? Int((Double(seconds) * (Double(nextAyahs) / Double(prevAyahs))).rounded()) : 0
            ayahs = nextAyahs
            pages = max(0, pages - cutPages)
        }

        for add in pendingAdditions {
            ayahs += add.items.count
            pages += add.pageCount
            seconds += max(60, add.durationMinutes * 60)
        }

        return (ayahs: ayahs, pages: pages, seconds: seconds)
    }

    public var body: some View {
        NavigationStack {
            List {
                if detail == nil {
                    loadingSkeletonSections
                } else {
                    summarySection
                    completedSurahsSection
                    sessionsSection
                    pendingAdditionsSection
                    saveAndSyncSection
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle(isArabic ? "تفاصيل اليوم" : "Day Details")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(isArabic ? "إغلاق" : "Close") {
                        dismiss()
                    }
                    .disabled(isSaving)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showingAddSheet = true
                    } label: {
                        Label(isArabic ? "إضافة" : "Add", systemImage: "plus")
                            .fontWeight(.semibold)
                            .foregroundColor(.progress)
                    }
                    .disabled(isInteractionDisabled)
                    .accessibilityIdentifier("day-detail-add-button")
                }
            }
            .task(id: dateString) {
                await loadDetail()
            }
            .onReceive(NotificationCenter.default.publisher(for: .readingDatabaseDidUpdate)) { _ in
                if !hasUnsavedChanges && !isSaving {
                    Task { await loadDetail() }
                }
            }
            .sheet(isPresented: $showingAddSheet) {
                AddReadingSessionView(
                    metadata: metadata,
                    tracker: tracker,
                    initialDate: dayDate,
                    onStageAddition: { addition in
                        pendingAdditions.append(addition)
                        statusMessage = nil
                        statusIsError = false
                    }
                )
            }
        }
    }

    // MARK: - Loading Skeleton

    @ViewBuilder
    private var loadingSkeletonSections: some View {
        Section {
            VStack(alignment: .leading, spacing: 12) {
                Text(formattedDayTitle)
                    .font(.headline.weight(.bold))
                    .foregroundColor(.primary)

                HStack(spacing: 8) {
                    metricTile(title: isArabic ? "الآيات" : "Ayahs", value: "—", tint: .progress)
                    metricTile(title: isArabic ? "الصفحات" : "Pages", value: "—", tint: .info)
                    metricTile(title: isArabic ? "الأجزاء" : "Juz’", value: "—", tint: .insight)
                    metricTile(title: isArabic ? "الوقت" : "Time", value: "—", tint: .secondary)
                }
                .redacted(reason: .placeholder)
            }
            .padding(.vertical, 4)
        }

        Section {
            HStack(spacing: 10) {
                ProgressView()
                Text(isArabic ? "جاري تحميل تفاصيل اليوم..." : "Loading day details...")
                    .font(.subheadline)
                    .foregroundColor(.secondary)
            }
            .padding(.vertical, 8)
        }
    }

    // MARK: - Sections

    private var summarySection: some View {
        let totals = previewTotals
        let juz = totals.pages > 0
            ? Double(totals.pages) / DailyReadingChartPoint.pagesPerJuz
            : Double(totals.ayahs) / DailyReadingChartPoint.ayahsPerJuz

        return Section {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text(formattedDayTitle)
                        .font(.headline.weight(.bold))
                        .foregroundColor(.primary)
                    Spacer()
                    if hasUnsavedChanges {
                        Text(isArabic ? "تعديلات غير محفوظة" : "Unsaved")
                            .font(.caption2.bold())
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Color.caution.opacity(0.16), in: Capsule())
                            .foregroundColor(.caution)
                    }
                }

                HStack(spacing: 8) {
                    metricTile(
                        title: isArabic ? "الآيات" : "Ayahs",
                        value: formatNumber(Double(totals.ayahs)),
                        tint: .progress
                    )
                    metricTile(
                        title: isArabic ? "الصفحات" : "Pages",
                        value: formatNumber(Double(totals.pages)),
                        tint: .info
                    )
                    metricTile(
                        title: isArabic ? "الأجزاء" : "Juz’",
                        value: formatNumber(juz),
                        tint: .insight
                    )
                    metricTile(
                        title: isArabic ? "الوقت" : "Time",
                        value: DurationFormatter.string(seconds: totals.seconds, language: language),
                        tint: .secondary
                    )
                }
            }
            .padding(.vertical, 4)
        }
    }

    private func metricTile(title: String, value: String, tint: Color) -> some View {
        VStack(spacing: 4) {
            Text(value)
                .font(.subheadline.weight(.bold).monospacedDigit())
                .foregroundColor(tint)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            Text(title)
                .font(.caption2)
                .foregroundColor(.secondary)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .background(Color(uiColor: .tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10))
    }

    private var completedSurahsSection: some View {
        Section {
            if visibleSurahs.isEmpty {
                HStack(spacing: 10) {
                    Image(systemName: "book.closed")
                        .foregroundColor(.secondary)
                    Text(isArabic ? "لا توجد سور مكتملة مسجلة في هذا اليوم" : "No completed surah portions recorded for this day")
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                }
                .padding(.vertical, 4)
            } else {
                ForEach(visibleSurahs) { item in
                    let surahName = metadata.surahs.first { $0.number == item.surahNumber }?.name ?? "\(item.surahNumber)"
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(isArabic ? "سورة \(surahName)" : "Surah \(surahName)")
                                .font(.body.weight(.semibold))
                                .foregroundColor(.primary)

                            let ayahRange = item.formattedAyahRanges(isArabic: isArabic)
                            let countStr = isArabic ? ArabicDigits.string(item.ayahs.count) : "\(item.ayahs.count)"
                            let pageStr = item.minPage == item.maxPage
                                ? (isArabic ? "ص \(ArabicDigits.string(item.minPage))" : "p. \(item.minPage)")
                                : (isArabic ? "ص \(ArabicDigits.string(item.minPage))–\(ArabicDigits.string(item.maxPage))" : "pp. \(item.minPage)–\(item.maxPage)")

                            Text(isArabic
                                 ? "الآيات \(ayahRange) (\(countStr) آية) • \(pageStr)"
                                 : "Ayahs \(ayahRange) (\(countStr)) • \(pageStr)")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        Spacer()
                        Button(role: .destructive) {
                            withMotion {
                                removedSurahNumbers.insert(item.surahNumber)
                                statusMessage = nil
                            }
                        } label: {
                            Image(systemName: "trash")
                                .foregroundColor(.danger)
                                .minimumHitTarget(overhang: 10)
                        }
                        .buttonStyle(.plain)
                        .disabled(isInteractionDisabled)
                        .accessibilityLabel(Text(isArabic ? "حذف سورة \(surahName) من هذا اليوم" : "Delete \(surahName) from day"))
                    }
                    .padding(.vertical, 2)
                }
            }

            Button {
                showingAddSheet = true
            } label: {
                Label(isArabic ? "إضافة قراءة لهذا اليوم" : "Add reading to this day", systemImage: "plus.circle.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.progress)
            }
            .disabled(isInteractionDisabled)
        } header: {
            HStack {
                Text(isArabic ? "المكتمل في هذا اليوم" : "Completed This Day")
                Spacer()
                if !removedSurahNumbers.isEmpty {
                    Button(isArabic ? "تراجع عن الحذف" : "Undo removals") {
                        withMotion { removedSurahNumbers.removeAll() }
                    }
                    .font(.caption.bold())
                    .textCase(nil)
                    .disabled(isInteractionDisabled)
                }
            }
        }
    }

    @ViewBuilder
    private var sessionsSection: some View {
        if !visibleEvents.isEmpty || visibleLegacy != nil {
            Section {
                ForEach(visibleEvents) { event in
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(event.recordedAt.formatted(date: .omitted, time: .shortened))
                                .font(.subheadline.weight(.semibold))
                            let durationText = DurationFormatter.string(seconds: event.secondsRead, language: language)
                            Text(isArabic
                                 ? "\(ArabicDigits.string(event.ayahsRead)) آية • \(ArabicDigits.string(event.pagesRead)) ص • \(durationText)"
                                 : "\(event.ayahsRead) ayahs • \(event.pagesRead) pp • \(durationText)")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        Spacer()
                        Button(role: .destructive) {
                            withMotion {
                                removedEventIDs.insert(event.id)
                                statusMessage = nil
                            }
                        } label: {
                            Image(systemName: "trash")
                                .foregroundColor(.danger)
                                .minimumHitTarget(overhang: 10)
                        }
                        .buttonStyle(.plain)
                        .disabled(isInteractionDisabled)
                        .accessibilityLabel(Text(isArabic ? "حذف الجلسة" : "Delete session"))
                    }
                }

                if let legacy = visibleLegacy {
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(isArabic ? "نشاط مسجل سابقًا" : "Previous recorded activity")
                                .font(.subheadline.weight(.semibold))
                            let durationText = DurationFormatter.string(seconds: legacy.secondsRead, language: language)
                            Text(isArabic
                                 ? "\(ArabicDigits.string(legacy.ayahsRead)) آية • \(ArabicDigits.string(legacy.pagesRead)) ص • \(durationText)"
                                 : "\(legacy.ayahsRead) ayahs • \(legacy.pagesRead) pp • \(durationText)")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        Spacer()
                        Button(role: .destructive) {
                            withMotion {
                                removeLegacyActivity = true
                                statusMessage = nil
                            }
                        } label: {
                            Image(systemName: "trash")
                                .foregroundColor(.danger)
                                .minimumHitTarget(overhang: 10)
                        }
                        .buttonStyle(.plain)
                        .disabled(isInteractionDisabled)
                        .accessibilityLabel(Text(isArabic ? "حذف النشاط" : "Delete activity"))
                    }
                }
            } header: {
                HStack {
                    Text(isArabic ? "الجلسات المسجلة" : "Logged Sessions")
                    Spacer()
                    if !removedEventIDs.isEmpty || removeLegacyActivity {
                        Button(isArabic ? "تراجع" : "Undo") {
                            withMotion {
                                removedEventIDs.removeAll()
                                removeLegacyActivity = false
                            }
                        }
                        .font(.caption.bold())
                        .textCase(nil)
                        .disabled(isInteractionDisabled)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var pendingAdditionsSection: some View {
        if !pendingAdditions.isEmpty {
            Section {
                ForEach(pendingAdditions) { item in
                    HStack(spacing: 10) {
                        Image(systemName: "plus.circle.fill")
                            .foregroundColor(.progress)
                        Text(item.label)
                            .font(.subheadline.weight(.medium))
                        Spacer()
                        Button {
                            withMotion {
                                pendingAdditions.removeAll { $0.id == item.id }
                            }
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundColor(.secondary)
                                .minimumHitTarget(overhang: 10)
                        }
                        .buttonStyle(.plain)
                        .disabled(isInteractionDisabled)
                    }
                }
            } header: {
                Text(isArabic ? "إضافات بانتظار الحفظ" : "Pending Additions")
            }
        }
    }

    private var saveAndSyncSection: some View {
        Section {
            Button {
                Task { await saveAndSync() }
            } label: {
                HStack(spacing: 8) {
                    Spacer()
                    if isSaving {
                        ProgressView()
                            .tint(.white)
                    } else {
                        Image(systemName: "icloud.and.arrow.up.fill")
                    }
                    Text(isSaving
                         ? (isArabic ? "جاري الحفظ والمزامنة..." : "Saving & syncing...")
                         : (isArabic ? "حفظ ومزامنة مع السحابة" : "Save & Sync with Cloud"))
                        .font(.headline)
                    Spacer()
                }
                .foregroundColor(.white)
                .padding(.vertical, 6)
            }
            .listRowBackground((isInteractionDisabled || (!hasUnsavedChanges && !hasCommittedLocalSave)) ? Color.progressFill.opacity(0.65) : Color.progressFill)
            .disabled(isInteractionDisabled)
            .accessibilityIdentifier("day-detail-save-sync")

            if let statusMessage {
                Text(statusMessage)
                    .font(.caption)
                    .foregroundColor(statusIsError ? .danger : .progress)
            }
        }
    }

    // MARK: - Data Loading & Save

    @MainActor
    private func loadDetail() async {
        let khatmaId = tracker.activeKhatma.id
        guard let loaded = try? await tracker.repository.dayDetail(for: dateString, khatmaId: khatmaId),
              !Task.isCancelled else {
            return
        }
        detail = loaded
    }

    @MainActor
    private func saveAndSync() async {
        guard let currentDetail = detail, !isSaving else { return }
        isSaving = true
        statusMessage = nil
        statusIsError = false
        defer { isSaving = false }

        if hasUnsavedChanges {
            let removedSurahItems: [(surah: Int, ayahs: [Int], pageCount: Int)] = currentDetail.completedSurahs
                .filter { removedSurahNumbers.contains($0.surahNumber) }
                .map { (surah: $0.surahNumber, ayahs: $0.ayahs, pageCount: $0.pages.count) }

            let saved = await tracker.applyDayEditsAsync(
                dateString: dateString,
                removedSurahAyahs: removedSurahItems,
                removedEventIds: Array(removedEventIDs),
                removeLegacy: removeLegacyActivity,
                additions: pendingAdditions,
                on: dayDate,
                pushToICloud: false
            )

            guard saved else {
                statusIsError = true
                statusMessage = isArabic ? "تعذر حفظ التعديلات محليًا. حاول مرة أخرى." : "Could not save changes locally."
                Haptics.error()
                return
            }

            hasCommittedLocalSave = true
            removedSurahNumbers.removeAll()
            removedEventIDs.removeAll()
            removeLegacyActivity = false
            pendingAdditions.removeAll()
            await loadDetail()
            NotificationCenter.default.post(name: .readingDatabaseDidUpdate, object: nil)
            onSavedAndSynced()
        }

        if let cloudSync, cloudSync.isSignedIn {
            await cloudSync.syncNow(dataset: .khatma)
        } else {
            readingSync.pushReadingToICloud()
        }

        Haptics.success()
        statusIsError = false
        statusMessage = isArabic ? "تم الحفظ والمزامنة بنجاح" : "Saved and synced with cloud"
        dismiss()
    }

    // MARK: - Helpers

    private func formatNumber(_ value: Double) -> String {
        ReadingChartMetric.number(value, isArabic: isArabic)
    }
}
