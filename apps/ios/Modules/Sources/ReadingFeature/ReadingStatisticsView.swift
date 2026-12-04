import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

public struct ReadingStatisticsView: View {
    public let metadata: any QuranMetadataPort
    public let tracker: ReadingTracker
    public let cloudSync: (any CloudSyncPort)?
    public let readingSync: any ReadingSyncPort
    public let onAppearAutoSync: (@MainActor () async -> Void)?
    public let onSelectSurah: (Surah, Int) -> Void

    @Environment(\.dismiss) private var dismiss

    @State private var surahsProgress: [SurahProgress] = []
    @State private var filterCounts: [SurahProgressFilter: Int] = [:]
    @State private var overview: ReadingStatsOverview? = nil
    @State private var weeklyDays: [WeeklyDayStatus] = []
    @State private var recentDays: [ReadingDayRecord] = []
    @State private var isLoading: Bool = true
    @State private var loadTask: Task<Void, Never>? = nil

    @State private var selectedFilter: SurahProgressFilter = .all
    @State private var searchText: String = ""
    @State private var selectedDayForDetail: SelectedReadingDay? = nil
    // UI tests open the add-session sheet with a launch argument; Release builds never read launch arguments.
    @State private var showingAddSessionSheet: Bool = LaunchHooks.has("-open-add-session")

    public init(
        metadata: any QuranMetadataPort,
        tracker: ReadingTracker,
        cloudSync: (any CloudSyncPort)? = nil,
        readingSync: (any ReadingSyncPort)? = nil,
        onAppearAutoSync: (@MainActor () async -> Void)? = nil,
        onSelectSurah: @escaping (Surah, Int) -> Void
    ) {
        self.metadata = metadata
        self.tracker = tracker
        self.cloudSync = cloudSync
        self.readingSync = readingSync ?? tracker.sync
        self.onAppearAutoSync = onAppearAutoSync
        self.onSelectSurah = onSelectSurah
    }

    private var currentPositionPage: Int {
        ReadingPosition().page
    }

    private var currentPositionSurah: Surah? {
        guard let p = metadata.page(currentPositionPage),
              let firstWord = p.lines.first?.words.first else {
            return metadata.surahs.first
        }
        return metadata.surahs.first { $0.number == firstWord.ayahKey.surah }
    }

    private var currentPositionAyah: Int {
        guard let p = metadata.page(currentPositionPage),
              let firstWord = p.lines.first?.words.first else {
            return 1
        }
        return firstWord.ayahKey.ayah
    }

    private var filteredSurahs: [SurahProgress] {
        let trimmed = searchText.trimmingCharacters(in: .whitespaces)
        return surahsProgress.filter { item in
            if !trimmed.isEmpty {
                let matchesSearch = item.surahName.localizedCaseInsensitiveContains(trimmed) || "\(item.surahNumber)" == trimmed
                guard matchesSearch else { return false }
            }

            switch selectedFilter {
            case .all:
                return true
            case .remaining:
                return !item.isCompleted
            case .completed:
                return item.isCompleted
            case .started:
                return item.isStarted
            }
        }
    }

    public var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                if let stats = overview {
                    // 1. The current khatma and the lifetime figures, in one section
                    KhatmaSummaryCard(stats: stats)

                    // 2. Continue Reading Banner
                    if let surah = currentPositionSurah {
                        ContinueReadingBanner(
                            surahName: surah.name,
                            ayahNumber: currentPositionAyah,
                            pageNumber: currentPositionPage
                        ) {
                            onSelectSurah(surah, currentPositionPage)
                            dismiss()
                        }
                    }

                    // 3. 7-Day Weekly Streak Card
                    WeeklyStreakTrackerCard(
                        currentStreak: stats.currentStreak,
                        longestStreak: stats.longestStreak,
                        days: weeklyDays,
                        onAddSession: { showingAddSessionSheet = true },
                        onSelectDay: { selectedDayForDetail = SelectedReadingDay(id: $0) }
                    )

                    // 4. Daily Reading Progress Bar Chart (Ayahs, Pages, Juz')
                    DailyReadingProgressChartCard(
                        days: recentDays,
                        onSelectDay: { selectedDayForDetail = SelectedReadingDay(id: $0) }
                    )

                    // 5. Daily Reading History (Hours and minutes per day)
                    DailyReadingHistoryCard(
                        days: recentDays,
                        onSelectDay: { selectedDayForDetail = SelectedReadingDay(id: $0) }
                    )
                }

                // 6. Khatma by Surah Section with Remaining/Completed Filters
                VStack(alignment: .leading, spacing: 14) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("الختم على حسب السورة")
                                .font(.title3.weight(.bold))
                                .foregroundColor(.primary)
                            Text("متابعة إنجاز كل سورة والمتبقي منها")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        Spacer()
                        if isLoading {
                            ProgressView()
                                .controlSize(.small)
                        } else {
                            Text("\(filterCounts[.completed] ?? 0) / 114")
                                .font(.subheadline.bold())
                                .foregroundColor(.progress)
                        }
                    }
                    .padding(.horizontal, 16)

                    // Search Bar
                    HStack {
                        Image(systemName: "magnifyingglass")
                            .foregroundColor(.secondary)
                            .accessibilityHidden(true)
                        TextField("تصفية حسب الاسم أو الرقم...", text: $searchText)
                            .textFieldStyle(.plain)
                        if !searchText.isEmpty {
                            Button {
                                searchText = ""
                            } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundColor(.secondary)
                                    .minimumHitTarget(overhang: 11)
                            }
                            .accessibilityLabel(Text("مسح التصفية"))
                        }
                    }
                    .padding(10)
                    .background(Color(uiColor: .secondarySystemGroupedBackground))
                    .cornerRadius(12)
                    .padding(.horizontal, 16)

                    // Filter Chips (All, Remaining, Completed, Started)
                    HStack(spacing: 6) {
                        ForEach(SurahProgressFilter.allCases) { f in
                            let count = filterCounts[f] ?? 0

                            FilterChip(isSelected: selectedFilter == f,
                                       unselectedFill: Color(uiColor: .secondarySystemGroupedBackground)) {
                                selectedFilter = f
                            } label: {
                                HStack(spacing: 3) {
                                    Text(f.title)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.75)
                                    Text("(\(ArabicDigits.string(count)))")
                                        .font(.caption2)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.75)
                                }
                            }
                            .frame(maxWidth: .infinity)
                        }
                    }
                    .padding(.horizontal, 16)
                    .animation(.easeInOut(duration: 0.2), value: selectedFilter)

                    // Swipe Instruction Capsule
                    HStack(spacing: 6) {
                        Image(systemName: "hand.draw")
                            .font(.caption)
                            .accessibilityHidden(true)
                        Text("اسحب أي سورة لليمين لإكمالها أو إلغائها في الختمة")
                            .font(.caption2)
                    }
                    .foregroundColor(.secondary)
                    .padding(.horizontal, 16)

                    // Surah List
                    LazyVStack(spacing: 8) {
                        if isLoading {
                            ProgressView()
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 32)
                        } else if filteredSurahs.isEmpty {
                            VStack(spacing: 8) {
                                Image(systemName: "tray")
                                    .scaledFont(size: 32)
                                    .foregroundColor(.secondary)
                                    .accessibilityHidden(true)
                                Text("لا توجد سور مطابقة للتصفية")
                                    .font(.subheadline)
                                    .foregroundColor(.secondary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 32)
                        } else {
                            ForEach(filteredSurahs, id: \.surahNumber) { item in
                                SwipeableSurahProgressRow(
                                    progress: item,
                                    onSelect: {
                                        if let surah = metadata.surahs.first(where: { $0.number == item.surahNumber }) {
                                            let targetPage = tracker.nextUnreadPage(for: surah, metadata: metadata)
                                            onSelectSurah(surah, targetPage)
                                            dismiss()
                                        }
                                    },
                                    onToggleCompleted: {
                                        toggleSurahCompletion(for: item.surahNumber)
                                    }
                                )
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                }
                .padding(.top, 4)
            }
            .padding(.vertical, 16)
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .navigationTitle("إحصائيات القراءة والختمة")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showingAddSessionSheet = true
                } label: {
                    Label("أضف جلسة", systemImage: "plus")
                        .font(.body.bold())
                        .foregroundColor(.progress)
                }
            }
        }
        .sheet(isPresented: $showingAddSessionSheet) {
            AddReadingSessionView(metadata: metadata, tracker: tracker, onSave: {
                scheduleReload(syncIfNeeded: false)
                if let cloudSync, cloudSync.isSignedIn {
                    Task { await cloudSync.syncNow(dataset: .khatma) }
                }
            })
        }
        .sheet(item: $selectedDayForDetail) { selected in
            ReadingDayDetailView(
                dateString: selected.id,
                metadata: metadata,
                tracker: tracker,
                readingSync: readingSync,
                cloudSync: cloudSync
            ) {
                scheduleReload(syncIfNeeded: false)
            }
        }
        .task {
            await reloadData(syncIfNeeded: true)
        }
        .onDisappear {
            loadTask?.cancel()
            loadTask = nil
        }
        .onReceive(NotificationCenter.default.publisher(for: .readingDatabaseDidUpdate)) { _ in
            scheduleReload(syncIfNeeded: false)
        }
    }

    private func toggleSurahCompletion(for surahNumber: Int) {
        guard let idx = surahsProgress.firstIndex(where: { $0.surahNumber == surahNumber }) else { return }
        let current = surahsProgress[idx]
        let willComplete = !current.isCompleted
        let updated = SurahProgress(
            surahNumber: current.surahNumber,
            surahName: current.surahName,
            readAyahsCount: willComplete ? current.totalAyahsCount : 0,
            totalAyahsCount: current.totalAyahsCount,
            firstPage: current.firstPage
        )
        withMotion {
            surahsProgress[idx] = updated
            filterCounts = Self.computeFilterCounts(for: surahsProgress)
        }

        Task { @MainActor in
            tracker.markSurahCompleted(surahNumber, completed: willComplete, metadata: metadata)
            scheduleReload(syncIfNeeded: false)
            if let cloudSync, cloudSync.isSignedIn {
                await cloudSync.syncNow(dataset: .khatma)
            }
        }
    }

    private func scheduleReload(syncIfNeeded: Bool) {
        loadTask?.cancel()
        loadTask = Task { @MainActor in
            await reloadData(syncIfNeeded: syncIfNeeded)
        }
    }

    @MainActor
    private func reloadData(syncIfNeeded: Bool) async {
        let surahs = metadata.surahs
        let surahAyahCounts = metadata.surahAyahCounts
        let repo = tracker.repository

        do {
            async let overviewTask = repo.statsOverview(surahAyahCounts: surahAyahCounts)
            async let surahsTask = repo.allSurahProgress(surahs: surahs)
            async let weeklyTask = repo.currentWeekReadingDays()
            async let recentTask = repo.allReadingDays()

            let (loadedOverview, loadedSurahs, loadedWeekly, loadedRecent) = try await (
                overviewTask, surahsTask, weeklyTask, recentTask
            )
            try Task.checkCancellation()

            overview = loadedOverview
            surahsProgress = loadedSurahs
            filterCounts = Self.computeFilterCounts(for: loadedSurahs)
            weeklyDays = loadedWeekly
            recentDays = loadedRecent
            isLoading = false
        } catch {
            if !Task.isCancelled {
                isLoading = false
            }
            return
        }

        guard syncIfNeeded, !Task.isCancelled else { return }

        if let cloudSync, cloudSync.isSignedIn {
            await cloudSync.syncNow(dataset: .khatma)
        } else if let onAppearAutoSync {
            await onAppearAutoSync()
        }
    }

    private static func computeFilterCounts(for items: [SurahProgress]) -> [SurahProgressFilter: Int] {
        var completed = 0
        var started = 0
        for item in items {
            if item.isCompleted {
                completed += 1
            } else if item.isStarted {
                started += 1
            }
        }
        let total = items.count
        return [
            .all: total,
            .remaining: total - completed,
            .completed: completed,
            .started: started,
        ]
    }
}
