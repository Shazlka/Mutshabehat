import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

public struct AddReadingSessionView: View {
    public let metadata: any QuranMetadataPort
    public let tracker: ReadingTracker
    public let initialDate: Date?
    public let onStageAddition: ((PendingDayReadingAddition) -> Void)?
    public let onSave: () -> Void

    @Environment(\.dismiss) private var dismiss

    public init(
        metadata: any QuranMetadataPort,
        tracker: ReadingTracker,
        initialDate: Date? = nil,
        onStageAddition: ((PendingDayReadingAddition) -> Void)? = nil,
        onSave: @escaping () -> Void = {}
    ) {
        self.metadata = metadata
        self.tracker = tracker
        self.initialDate = initialDate
        self.onStageAddition = onStageAddition
        self.onSave = onSave
        _sessionDate = State(initialValue: initialDate ?? Date())
    }

    public enum RangeMode: String, CaseIterable, Identifiable, Sendable {
        case bySurah = "bySurah"
        case byAyah = "byAyah"
        case byPage = "byPage"

        public var title: String {
            switch self {
            case .bySurah: "سورة كاملة"
            case .byAyah: "حسب الآيات"
            case .byPage: "حسب الصفحات"
            }
        }

        public var id: String { rawValue }
    }

    @State private var mode: RangeMode = .bySurah

    // Surah mode state
    @State private var selectedSurahNumber: Int = 1

    // Ayah mode state
    @State private var fromSurahNumber: Int = 1
    @State private var fromAyahNumber: Int = 1
    @State private var toSurahNumber: Int = 1
    @State private var toAyahNumber: Int = 7

    // Page mode state
    @State private var fromPage: Int = 1
    @State private var toPage: Int = 1

    // Metadata
    @State private var sessionDate: Date
    @State private var durationMinutes: Int = 15
    @State private var isFromMemory: Bool = false

    /// Shown under the save button when a session recorded nothing (an empty range, or a failed write).
    @State private var saveError: String?

    private let quickDurations = [5, 10, 15, 20, 30, 45, 60]

    /// The ayah range ends before it starts, so it holds no ayah.
    private var isRangeInvalid: Bool {
        guard mode == .byAyah else { return false }
        return fromSurahNumber > toSurahNumber || (fromSurahNumber == toSurahNumber && toAyahNumber < fromAyahNumber)
    }

    private var selectedSurah: Surah? {
        metadata.surahs.first { $0.number == selectedSurahNumber }
    }

    private var selectedSurahMaxAyahs: Int {
        metadata.surahAyahCounts[selectedSurahNumber] ?? 7
    }

    private var fromSurahMaxAyahs: Int {
        metadata.surahAyahCounts[fromSurahNumber] ?? 7
    }

    private var toSurahMaxAyahs: Int {
        metadata.surahAyahCounts[toSurahNumber] ?? 7
    }

    private var estimatedAyahCount: Int {
        switch mode {
        case .bySurah:
            return selectedSurahMaxAyahs
        case .byAyah:
            if fromSurahNumber == toSurahNumber {
                return max(1, toAyahNumber - fromAyahNumber + 1)
            } else if fromSurahNumber < toSurahNumber {
                var total = (metadata.surahAyahCounts[fromSurahNumber] ?? 0) - fromAyahNumber + 1
                for s in (fromSurahNumber + 1)..<toSurahNumber {
                    total += metadata.surahAyahCounts[s] ?? 0
                }
                total += toAyahNumber
                return max(1, total)
            } else {
                return 1
            }
        case .byPage:
            let pages = max(1, toPage - fromPage + 1)
            return pages * 15 // Average approximation
        }
    }

    public var body: some View {
        NavigationStack {
            Form {
                // MARK: - 1. Reading Range Section
                Section {
                    Picker("نمط التحديد", selection: $mode) {
                        ForEach(RangeMode.allCases) { m in
                            Text(m.title).tag(m)
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))

                    if mode == .bySurah {
                        // Full Surah Mode
                        VStack(alignment: .leading, spacing: 10) {
                            Text("اختر السورة لتسجيلها كاملة:")
                                .font(.caption.bold())
                                .foregroundColor(.secondary)

                            Picker("السورة", selection: $selectedSurahNumber) {
                                ForEach(metadata.surahs) { surah in
                                    Text("\(surah.number). \(surah.name)").tag(surah.number)
                                }
                            }
                            .pickerStyle(.menu)
                            .tint(.primary)

                            if let surah = selectedSurah {
                                let meta = AdvancedQuranSearchData.surahMetadata[surah.number]
                                HStack(spacing: 8) {
                                    Label("\(surah.ayahCount) آية", systemImage: "text.alignleft")
                                        .font(.caption.bold())
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(Color.progress.opacity(0.12), in: Capsule())
                                        .foregroundColor(.progress)

                                    Label("ص \(surah.firstPage)", systemImage: "book.pages")
                                        .font(.caption)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(Color(uiColor: .tertiarySystemFill), in: Capsule())

                                    if let type = meta?.type {
                                        Text(type == .makkiyah ? "مَكِّيَّة" : "مَدَنِيَّة")
                                            .font(.caption.bold())
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 6)
                                            .background(Color(uiColor: .tertiarySystemFill), in: Capsule())
                                    }
                                }
                                .padding(.top, 2)
                            }
                        }
                        .padding(.vertical, 4)

                    } else if mode == .byAyah {
                        // From Ayah
                        VStack(alignment: .leading, spacing: 6) {
                            Text("بدء من:")
                                .font(.caption.bold())
                                .foregroundColor(.secondary)
                            HStack {
                                Picker("السورة", selection: $fromSurahNumber) {
                                    ForEach(metadata.surahs) { surah in
                                        Text("\(surah.number). \(surah.name)").tag(surah.number)
                                    }
                                }
                                .pickerStyle(.menu)
                                .tint(.primary)
                                .onChange(of: fromSurahNumber) { _, _ in
                                    fromAyahNumber = 1
                                    if toSurahNumber < fromSurahNumber {
                                        toSurahNumber = fromSurahNumber
                                        toAyahNumber = fromSurahMaxAyahs
                                    }
                                }

                                Spacer()

                                Stepper("آية: \(fromAyahNumber)", value: $fromAyahNumber, in: 1...fromSurahMaxAyahs)
                                    .fixedSize()
                            }
                        }
                        .padding(.vertical, 4)

                        // To Ayah
                        VStack(alignment: .leading, spacing: 6) {
                            Text("انتهاء عند:")
                                .font(.caption.bold())
                                .foregroundColor(.secondary)
                            HStack {
                                Picker("السورة", selection: $toSurahNumber) {
                                    ForEach(metadata.surahs.filter { $0.number >= fromSurahNumber }) { surah in
                                        Text("\(surah.number). \(surah.name)").tag(surah.number)
                                    }
                                }
                                .pickerStyle(.menu)
                                .tint(.primary)
                                .onChange(of: toSurahNumber) { _, _ in
                                    toAyahNumber = min(toAyahNumber, toSurahMaxAyahs)
                                }

                                Spacer()

                                Stepper("آية: \(toAyahNumber)", value: $toAyahNumber, in: 1...toSurahMaxAyahs)
                                    .fixedSize()
                            }
                        }
                        .padding(.vertical, 4)

                        // Quick full surah selector button
                        Button {
                            fromAyahNumber = 1
                            toSurahNumber = fromSurahNumber
                            toAyahNumber = fromSurahMaxAyahs
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: "checkmark.circle.fill")
                                Text("تحديد كامل السورة (\(fromSurahMaxAyahs) آية)")
                            }
                            .font(.caption.bold())
                            .foregroundColor(.progress)
                        }
                        .buttonStyle(.plain)
                        .padding(.vertical, 2)

                    } else {
                        // Page Mode
                        HStack {
                            Text("من صفحة")
                            Spacer()
                            Stepper("\(fromPage)", value: $fromPage, in: 1...mushafPageCount)
                                .fixedSize()
                                .onChange(of: fromPage) { _, newP in
                                    if toPage < newP { toPage = newP }
                                }
                        }

                        HStack {
                            Text("إلى صفحة")
                            Spacer()
                            Stepper("\(toPage)", value: $toPage, in: fromPage...mushafPageCount)
                                .fixedSize()
                        }
                    }

                    // Range Summary Badge
                    HStack {
                        Image(systemName: "book.pages.fill")
                            .foregroundColor(.progress)
                        Text(mode == .byPage ? "المجموع: \(toPage - fromPage + 1) صفحة" : "المجموع: \(estimatedAyahCount) آية")
                            .font(.subheadline.bold())
                            .foregroundColor(.primary)
                        Spacer()
                    }
                    .padding(.vertical, 2)

                    if isRangeInvalid {
                        Text("آخر آية في النطاق تسبق أول آية. عدّل النطاق ليشمل آية واحدة على الأقل.")
                            .font(.caption)
                            .foregroundColor(.red)
                    }
                } header: {
                    Text("الموضع المقروء")
                }

                // MARK: - 2. Time & Duration Section
                Section {
                    if onStageAddition == nil {
                        DatePicker(
                            "تاريخ ووقت القراءة",
                            selection: $sessionDate,
                            displayedComponents: [.date, .hourAndMinute]
                        )
                    } else if let initialDate {
                        HStack {
                            Text("اليوم المحدد")
                            Spacer()
                            Text(SharedDateFormatters.shared.formattedDate(from: initialDate, format: "EEEE d MMMM yyyy", language: .arabic))
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(.secondary)
                        }
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("مدة الجلسة")
                            Spacer()
                            Text("\(durationMinutes) دقيقة")
                                .font(.subheadline.bold())
                                .foregroundColor(.progress)
                        }

                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(quickDurations, id: \.self) { mins in
                                    FilterChip(isSelected: durationMinutes == mins) {
                                        durationMinutes = mins
                                    } label: {
                                        Text("\(mins) د")
                                    }
                                }
                            }
                            .padding(.vertical, 2)
                        }
                    }
                } header: {
                    Text("التوقيت والمدة")
                }

                // MARK: - 3. Additional Options Section
                Section {
                    Toggle(isOn: $isFromMemory) {
                        HStack(spacing: 12) {
                            Image(systemName: "brain.head.profile")
                                .foregroundColor(.insight)
                                .font(.title3)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("تلوتُ عن ظهر قلب (من الذاكرة)")
                                    .font(.subheadline.weight(.medium))
                                Text("حفظ أو مراجعة بدون الاستعانة بالمصحف")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                            }
                        }
                    }
                    .tint(.switchOn)
                } header: {
                    Text("طريقة التلاوة")
                }

                // MARK: - 4. Action Button
                Section {
                    Button(action: saveSession) {
                        HStack {
                            Spacer()
                            Image(systemName: "checkmark.circle.fill")
                            Text("تأكيد وتسجيل الجلسة")
                                .font(.headline)
                            Spacer()
                        }
                        .foregroundColor(.white)
                        .padding(.vertical, 6)
                    }
                    .listRowBackground(Color.progressFill)
                    .disabled(isRangeInvalid)

                    if let saveError {
                        Text(saveError)
                            .font(.caption)
                            .foregroundColor(.red)
                    }
                }
            }
            .navigationTitle("أضف جلسة قراءة")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("إلغاء") {
                        dismiss()
                    }
                }

                ToolbarItem(placement: .confirmationAction) {
                    Button("حفظ") {
                        saveSession()
                    }
                    .bold()
                    .tint(.progressFill)
                    .disabled(isRangeInvalid)
                }
            }
        }
    }

    private func saveSession() {
        guard !isRangeInvalid else { return }
        Haptics.rowChosen()
        saveError = nil

        if let onStageAddition {
            let staged: PendingDayReadingAddition?
            switch mode {
            case .bySurah:
                let name = selectedSurah?.name ?? "\(selectedSurahNumber)"
                staged = tracker.buildManualSessionAddition(
                    fromSurah: selectedSurahNumber,
                    fromAyah: 1,
                    toSurah: selectedSurahNumber,
                    toAyah: selectedSurahMaxAyahs,
                    durationMinutes: durationMinutes,
                    label: "سورة \(name) (\(selectedSurahMaxAyahs) آية) • \(durationMinutes) د",
                    metadata: metadata
                )
            case .byAyah:
                let fromName = metadata.surahs.first { $0.number == fromSurahNumber }?.name ?? "\(fromSurahNumber)"
                let toName = metadata.surahs.first { $0.number == toSurahNumber }?.name ?? "\(toSurahNumber)"
                let desc = fromSurahNumber == toSurahNumber
                    ? "\(fromName) (\(fromAyahNumber)–\(toAyahNumber))"
                    : "\(fromName):\(fromAyahNumber) – \(toName):\(toAyahNumber)"
                staged = tracker.buildManualSessionAddition(
                    fromSurah: fromSurahNumber,
                    fromAyah: fromAyahNumber,
                    toSurah: toSurahNumber,
                    toAyah: toAyahNumber,
                    durationMinutes: durationMinutes,
                    label: "\(desc) • \(durationMinutes) د",
                    metadata: metadata
                )
            case .byPage:
                let rangeLabel = fromPage == toPage ? "صفحة \(fromPage)" : "الصفحات \(fromPage)–\(toPage)"
                staged = tracker.buildManualPageRangeAddition(
                    fromPage: fromPage,
                    toPage: toPage,
                    durationMinutes: durationMinutes,
                    label: "\(rangeLabel) • \(durationMinutes) د",
                    metadata: metadata
                )
            }

            guard let addition = staged else {
                Haptics.error()
                saveError = "لم تُسجَّل أي آية. تحقق من النطاق ثم حاول مرة أخرى."
                return
            }

            Haptics.success()
            onStageAddition(addition)
            dismiss()
            return
        }

        let recorded: Int
        switch mode {
        case .bySurah:
            recorded = tracker.recordManualSession(
                fromSurah: selectedSurahNumber,
                fromAyah: 1,
                toSurah: selectedSurahNumber,
                toAyah: selectedSurahMaxAyahs,
                sessionDate: sessionDate,
                durationMinutes: durationMinutes,
                fromMemory: isFromMemory,
                metadata: metadata
            )
        case .byAyah:
            recorded = tracker.recordManualSession(
                fromSurah: fromSurahNumber,
                fromAyah: fromAyahNumber,
                toSurah: toSurahNumber,
                toAyah: toAyahNumber,
                sessionDate: sessionDate,
                durationMinutes: durationMinutes,
                fromMemory: isFromMemory,
                metadata: metadata
            )
        case .byPage:
            recorded = tracker.recordManualPageRangeSession(
                fromPage: fromPage,
                toPage: toPage,
                sessionDate: sessionDate,
                durationMinutes: durationMinutes,
                fromMemory: isFromMemory,
                metadata: metadata
            )
        }

        // Nothing recorded (an empty range or a failed write) must not look like a saved session.
        guard recorded > 0 else {
            Haptics.error()
            saveError = "لم تُسجَّل أي آية. تحقق من النطاق ثم حاول مرة أخرى."
            return
        }

        Haptics.success()
        onSave()
        dismiss()
    }
}
