import MushafCore
import SwiftUI

struct ReadingStatisticsView: View {
    let library: MushafLibrary
    let onSelectSurah: (Surah, Int) -> Void

    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var tracker: ReadingTracker

    init(library: MushafLibrary, onSelectSurah: @escaping (Surah, Int) -> Void) {
        self.library = library
        self.onSelectSurah = onSelectSurah
        _tracker = ObservedObject(wrappedValue: library.readingTracker)
    }
    @State private var surahsProgress: [SurahProgress] = []
    @State private var overview: ReadingStatsOverview? = nil
    @State private var weeklyDays: [WeeklyDayStatus] = []
    @State private var recentDays: [ReadingDayRecord] = []
    @State private var filteredSurahs: [SurahProgress] = []
    @State private var surahCounts = SurahProgressCounts()
    @State private var currentPosition: CurrentReadingPosition? = nil
    @State private var selectedFilter: SurahProgressFilter = .all
    @State private var searchText: String = ""
    @State private var selectedDayForDetail: SelectedReadingDay? = nil
    @State private var loadTask: Task<Void, Never>?
#if DEBUG
    // UI tests open the add-session sheet with a launch argument; Release builds never read launch arguments.
    @State private var showingAddSessionSheet: Bool = CommandLine.arguments.contains("-open-add-session")
#else
    @State private var showingAddSessionSheet: Bool = false
#endif

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 8) {
                if let stats = overview {
                    // 1. The current khatma and the lifetime figures, in one section
                    KhatmaSummaryCard(stats: stats)
                        .padding(.bottom, 12)

                    // 3. Continue Reading Banner
                    if let position = currentPosition, let surah = position.surah {
                        ContinueReadingBanner(
                            surahName: surah.name,
                            ayahNumber: position.ayah,
                            pageNumber: position.page
                        ) {
                            onSelectSurah(surah, position.page)
                            dismiss()
                        }
                        .padding(.bottom, 12)
                    }

                    // 4. 7-Day Weekly Streak Card
                    WeeklyStreakTrackerCard(
                        currentStreak: stats.currentStreak,
                        longestStreak: stats.longestStreak,
                        days: weeklyDays,
                        onAddSession: { showingAddSessionSheet = true },
                        onSelectDay: { PerfSignpost.event("tap.dayDetail"); selectedDayForDetail = SelectedReadingDay(id: $0) }
                    )
                    .padding(.bottom, 12)

                    // 5. Daily Reading Progress Bar Chart (Ayahs, Pages, Juz')
                    DailyReadingProgressChartCard(
                        days: recentDays,
                        onSelectDay: { PerfSignpost.event("tap.dayDetail"); selectedDayForDetail = SelectedReadingDay(id: $0) }
                    )
                    .padding(.bottom, 12)

                    // 6. Daily Reading History (Hours and minutes per day)
                    DailyReadingHistoryCard(
                        days: recentDays,
                        onSelectDay: { PerfSignpost.event("tap.dayDetail"); selectedDayForDetail = SelectedReadingDay(id: $0) }
                    )
                    .padding(.bottom, 12)
                }

                // 6. Khatma by Surah Section with Remaining/Completed Filters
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
                    Text("\(surahCounts.completed) / 114")
                        .font(.subheadline.bold())
                        .foregroundColor(.progress)
                }
                .padding(.horizontal, 16)
                .padding(.top, 4)
                .padding(.bottom, 6)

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
                .padding(.bottom, 6)

                // Filter Chips (All, Remaining, Completed, Started)
                HStack(spacing: 6) {
                    ForEach(SurahProgressFilter.allCases) { f in
                        FilterChip(isSelected: selectedFilter == f,
                                   unselectedFill: Color(uiColor: .secondarySystemGroupedBackground)) {
                            selectedFilter = f
                        } label: {
                            HStack(spacing: 3) {
                                Text(f.title)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.75)
                                Text("(\(ArabicDigits.string(surahCounts[f])))")
                                    .font(.caption2)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.75)
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 6)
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
                .padding(.bottom, 6)

                // Surah List
                if filteredSurahs.isEmpty {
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
                    .padding(.horizontal, 16)
                    .padding(.vertical, 32)
                    .id(selectedFilter)
                } else {
                    ForEach(filteredSurahs, id: \.surahNumber) { item in
                        SwipeableSurahProgressRow(
                            progress: item,
                            onSelect: {
                                if let surah = library.surahs.first(where: { $0.number == item.surahNumber }) {
                                    let targetPage = tracker.nextUnreadPage(for: surah, library: library)
                                    onSelectSurah(surah, targetPage)
                                    dismiss()
                                }
                            },
                            onToggleCompleted: {
                                toggleSurahCompletion(for: item.surahNumber)
                            }
                        )
                        .id("\(selectedFilter.rawValue)-\(item.surahNumber)")
                        .padding(.horizontal, 16)
                    }
                }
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
            AddReadingSessionView(library: library, onSave: {
                loadData()
                if let account = library.cloudAccount, account.accountID != nil {
                    Task { await account.sync(library: library, dataset: .khatma) }
                }
            })
        }
        .sheet(item: $selectedDayForDetail) { selected in
            ReadingDayDetailView(dateString: selected.id, library: library) {
                loadData()
            }
        }
        .onAppear {
            loadData()
            if library.accountDirectory == nil, ICloudDatabaseSyncService.shared.autoSyncEnabled {
                Task {
                    await ICloudDatabaseSyncService.shared.automaticSync(library: library)
                    await MainActor.run {
                        loadData()
                    }
                }
            }
            PerfSignpost.event("screen.statistics")
        }
        .onReceive(NotificationCenter.default.publisher(for: .readingDatabaseDidUpdate)) { _ in
            loadData()
        }
        .onChange(of: selectedFilter) {
            refreshDerivedSurahData()
        }
        .onChange(of: searchText) {
            refreshDerivedSurahData()
        }
        .task {
            await library.cloudAccount?.syncOnScreenAppear(library: library, dataset: .khatma)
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
        var updatedProgress = surahsProgress
        updatedProgress[idx] = updated
        withMotion {
            surahsProgress = updatedProgress
            refreshDerivedSurahData(from: updatedProgress)
        }

        Task { @MainActor in
            tracker.markSurahCompleted(surahNumber, completed: willComplete, library: library)
            loadData()
            if let account = library.cloudAccount, account.accountID != nil {
                await account.sync(library: library, dataset: .khatma)
            }
        }
    }

    /// Reads the database off the main thread and publishes the result. A newer call supersedes an older one.
    private func loadData() {
        loadTask?.cancel()
        loadTask = Task {
            let snapshot = await tracker.loadStatisticsSnapshot(library: library)
            guard !Task.isCancelled else { return }
            apply(snapshot)
        }
    }

    private func apply(_ snapshot: ReadingTracker.StatisticsSnapshot) {
        let newCurrentPosition = makeCurrentReadingPosition()
        if overview != snapshot.overview { overview = snapshot.overview }
        if surahsProgress != snapshot.surahsProgress {
            surahsProgress = snapshot.surahsProgress
            refreshDerivedSurahData(from: snapshot.surahsProgress)
        }
        if weeklyDays != snapshot.weeklyDays { weeklyDays = snapshot.weeklyDays }
        if recentDays != snapshot.recentDays { recentDays = snapshot.recentDays }
        if currentPosition != newCurrentPosition { currentPosition = newCurrentPosition }
    }

    private func refreshDerivedSurahData(from progress: [SurahProgress]? = nil) {
        let progress = progress ?? surahsProgress
        let newCounts = SurahProgressCounts(progress: progress)
        let query = searchText.trimmingCharacters(in: .whitespaces)
        let newFilteredSurahs = progress.filter { item in
            let matchesSearch: Bool
            if query.isEmpty {
                matchesSearch = true
            } else {
                matchesSearch = item.surahName.localizedCaseInsensitiveContains(query) || "\(item.surahNumber)" == query
            }
            guard matchesSearch else { return false }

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

        if surahCounts != newCounts { surahCounts = newCounts }
        if filteredSurahs != newFilteredSurahs { filteredSurahs = newFilteredSurahs }
    }

    private func makeCurrentReadingPosition() -> CurrentReadingPosition {
        let pageNumber = ReadingPosition().page
        guard let page = library.page(pageNumber),
              let firstWord = page.lines.first?.words.first else {
            return CurrentReadingPosition(surah: library.surahs.first, ayah: 1, page: pageNumber)
        }
        return CurrentReadingPosition(
            surah: library.surahs.first { $0.number == firstWord.ayahKey.surah },
            ayah: firstWord.ayahKey.ayah,
            page: pageNumber
        )
    }
}

private struct CurrentReadingPosition: Equatable {
    let surah: Surah?
    let ayah: Int
    let page: Int
}

private struct SurahProgressCounts: Equatable {
    var all = 0
    var remaining = 0
    var completed = 0
    var started = 0

    init(progress: [SurahProgress] = []) {
        all = progress.count
        for item in progress {
            if item.isCompleted {
                completed += 1
            } else {
                remaining += 1
            }
            if item.isStarted { started += 1 }
        }
    }

    subscript(filter: SurahProgressFilter) -> Int {
        switch filter {
        case .all: all
        case .remaining: remaining
        case .completed: completed
        case .started: started
        }
    }
}
