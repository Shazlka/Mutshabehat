import AppFoundation
import DesignSystem
import SwiftUI
import UniformTypeIdentifiers

public struct MutshabehatView: View {
    @Environment(\.dismiss) private var dismiss
    private let repository: MutshabehatRepository
    private let searchPort: (any QuranSearchPort)?
    private let metadata: (any QuranMetadataPort)?

    @State private var selectedTab: Mode = .personal
    @State private var searchText: String = ""
    @State private var selectedSurah: String = ""
    @State private var showFavoritesOnly: Bool = false

    @State private var personalGroups: [PersonalGroup] = []
    @State private var automatedGroups: [AutomatedGroup] = []
    @State private var surahs: [String] = []

    @State private var navigationPath = NavigationPath()
    @State private var isCreatingNewGroup: Bool = false
    @State private var groupToEdit: PersonalGroup? = nil

    @State private var showFileImporter: Bool = false
    @State private var importMessage: String?
    @State private var showImportAlert: Bool = false
    /// The read in flight (or waiting out the typing pause); a newer one cancels it.
    @State private var loadTask: Task<Void, Never>?
    @State private var surahsTask: Task<Void, Never>?

    enum Mode: String, CaseIterable, Identifiable {
        case personal
        case automated

        var id: String { rawValue }

        /// The automated groups ship empty and are filled only by a developer import, so a Release build shows the
        /// personal groups alone (and no picker).
        static var shown: [Mode] {
#if DEBUG
            allCases
#else
            [.personal]
#endif
        }

        var title: LocalizedStringKey {
            switch self {
            case .personal: "الشخصية"
            case .automated: "الآلية"
            }
        }
    }

    public init(
        repository: MutshabehatRepository = .shared,
        searchPort: (any QuranSearchPort)? = nil,
        metadata: (any QuranMetadataPort)? = nil
    ) {
        self.repository = repository
        self.searchPort = searchPort
        self.metadata = metadata
    }

    public var body: some View {
        NavigationStack(path: $navigationPath) {
            VStack(spacing: 0) {
                if Mode.shown.count > 1 {
                    Picker("النوع", selection: $selectedTab) {
                        ForEach(Mode.shown) { mode in
                            Text(mode.title).tag(mode)
                        }
                    }
                    .pickerStyle(.segmented)
                    .padding(.horizontal)
                    .padding(.vertical, 8)
                }

                // Search & Filter Bar
                HStack(spacing: 8) {
                    HStack {
                        Image(systemName: "magnifyingglass")
                            .foregroundColor(.secondary)
                            .accessibilityHidden(true)
                        TextField("بحث في المجموعات أو الآيات...", text: $searchText)
                            .environment(\.layoutDirection, .rightToLeft)
                            .textFieldStyle(.plain)
                        if !searchText.isEmpty {
                            Button(action: { searchText = "" }) {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundColor(.secondary)
                                    .minimumHitTarget(overhang: 11)
                            }
                            .accessibilityLabel(Text("مسح البحث"))
                        }
                    }
                    .padding(8)
                    .background(Color(UIColor.secondarySystemBackground))
                    .cornerRadius(10)

                    // Surah Filter Menu
                    Menu {
                        Button("كل السور") { selectedSurah = "" }
                        ForEach(surahs, id: \.self) { s in
                            Button(s) { selectedSurah = s }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            Group {
                                if selectedSurah.isEmpty {
                                    Text("السورة")
                                } else {
                                    Text(verbatim: selectedSurah)
                                }
                            }
                            .font(.footnote.weight(.medium))
                            Image(systemName: "chevron.down")
                                .font(.caption2)
                                .accessibilityHidden(true)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .background(Color(UIColor.secondarySystemBackground))
                        .cornerRadius(10)
                    }

                    if selectedTab == .personal {
                        Button(action: {
                            showFavoritesOnly.toggle()
                            loadData()
                        }) {
                            Image(systemName: showFavoritesOnly ? "star.fill" : "star")
                                .foregroundColor(showFavoritesOnly ? .favorite : .secondary)
                                .padding(8)
                                .background(Color(UIColor.secondarySystemBackground))
                                .cornerRadius(10)
                                .minimumHitTarget(overhang: 4)
                        }
                        .accessibilityLabel(Text("المفضلة فقط"))
                        .accessibilityAddTraits(showFavoritesOnly ? .isSelected : [])
                    }
                }
                .padding(.horizontal)
                .padding(.bottom, 8)

                Divider()

                // Color Legend matching web app (ColorLegend.tsx)
                MutshabehatColorLegendView()

                // Content
                if selectedTab == .personal {
                    personalList
                } else {
                    automatedList
                }
            }
            .navigationTitle("المتشابهات")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("إغلاق") { dismiss() }
                        .accessibilityIdentifier("close-mutshabehat-button")
                }
                if selectedTab == .personal {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            isCreatingNewGroup = true
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "plus")
                                    .accessibilityHidden(true)
                                Text("إضافة")
                            }
                            .font(.subheadline.weight(.bold))
                        }
                        .accessibilityIdentifier("add-mutshabehat-group-button")
                    }
                } else if selectedTab == .automated {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            showFileImporter = true
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "square.and.arrow.down")
                                    .accessibilityHidden(true)
                                Text("استيراد")
                            }
                            .font(.subheadline)
                        }
                    }
                }
            }
            .sheet(isPresented: $isCreatingNewGroup) {
                MutshabehatGroupEditorView(
                    repository: repository,
                    searchPort: searchPort,
                    metadata: metadata,
                    group: nil,
                    onSave: { _ in
                        refreshSurahs()
                        loadData()
                    }
                )
            }
            .sheet(item: $groupToEdit) { grp in
                MutshabehatGroupEditorView(
                    repository: repository,
                    searchPort: searchPort,
                    metadata: metadata,
                    group: grp,
                    onSave: { _ in
                        refreshSurahs()
                        loadData()
                    },
                    onDelete: { _ in
                        refreshSurahs()
                        loadData()
                    }
                )
            }
            .navigationDestination(for: PersonalGroup.self) { group in
                PersonalGroupDetailView(
                    group: group,
                    onEdit: { grp in
                        groupToEdit = grp
                    },
                    onToggleFavorite: { grp in
                        toggleFavorite(for: grp)
                    }
                )
            }
            .navigationDestination(for: AutomatedGroup.self) { group in
                AutomatedGroupDetailView(
                    group: group,
                    onCopyToPersonal: { grp in
                        copyToPersonal(grp)
                    }
                )
            }
            .fileImporter(
                isPresented: $showFileImporter,
                allowedContentTypes: [.json],
                allowsMultipleSelection: false
            ) { result in
                handleImport(result: result)
            }
            .alert(isPresented: $showImportAlert) {
                Alert(
                    title: Text("استيراد القاعدة الآلية"),
                    message: Text(importMessage ?? ""),
                    dismissButton: .default(Text("حسناً"))
                )
            }
            .onAppear {
                refreshSurahs()
                loadData()
            }
            .onDisappear {
                loadTask?.cancel()
                surahsTask?.cancel()
            }
            .onChange(of: selectedTab) { loadData() }
            .onChange(of: searchText) { loadData(debounce: true) }
            .onChange(of: selectedSurah) { loadData() }
            .onReceive(NotificationCenter.default.publisher(for: .mutshabehatDatabaseDidUpdate)) { _ in
                refreshSurahs()
                loadData()
            }
        }
    }

    // MARK: - Personal List

    private var personalList: some View {
        Group {
            if personalGroups.isEmpty {
                VStack(spacing: 12) {
                    Spacer()
                    Image(systemName: "doc.text.magnifyingglass")
                        .scaledFont(size: 40)
                        .foregroundColor(.secondary)
                        .accessibilityHidden(true)
                    Text("لا توجد مجموعات تطابق البحث")
                        .foregroundColor(.secondary)
                    Spacer()
                }
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            Text("\(personalGroups.count) مجموعة في عرض المجلة")
                                .font(.caption.bold())
                                .foregroundStyle(.secondary)
                            Spacer()
                            Label("عرض مجلّاتي", systemImage: "magazine.fill")
                                .font(.caption2.bold())
                                .foregroundStyle(Color.accentColor)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(Color.accentColor.opacity(0.12), in: Capsule())
                        }
                        .padding(.horizontal, 16)
                        .padding(.top, 8)

                        PersonalMagazineFeed(
                            groups: personalGroups,
                            onToggleFavorite: { group in
                                toggleFavorite(for: group)
                            },
                            onEdit: { group in
                                groupToEdit = group
                            },
                            onSelect: { group in
                                navigationPath.append(group)
                            }
                        )
                        .padding(.horizontal, 16)
                        .padding(.bottom, 32)
                    }
                }
            }
        }
    }

    // MARK: - Automated List

    private var automatedList: some View {
        Group {
            if automatedGroups.isEmpty {
                VStack(spacing: 16) {
                    Spacer()
                    Image(systemName: "sparkles")
                        .scaledFont(size: 40)
                        .foregroundColor(.secondary)
                        .accessibilityHidden(true)
                    Text("لا توجد مجموعات آلية مخزنة")
                        .font(.headline)
                    Text("يمكنك استيراد ملف بيانات الآلية (JSON) بالضغط على زر استيراد في الأعلى.")
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 32)
                    Button {
                        showFileImporter = true
                    } label: {
                        Label("استيراد ملف الآلية (JSON)", systemImage: "square.and.arrow.down")
                            .font(.subheadline.weight(.bold))
                    }
                    .buttonStyle(.borderedProminent)
                    Spacer()
                }
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            Text("\(automatedGroups.count) مجموعة في عرض المجلة")
                                .font(.caption.bold())
                                .foregroundStyle(.secondary)
                            Spacer()
                            Label("قاعدة آلية", systemImage: "sparkles")
                                .font(.caption2.bold())
                                .foregroundStyle(.insight)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(Color.insight.opacity(0.12), in: Capsule())
                        }
                        .padding(.horizontal, 16)
                        .padding(.top, 8)

                        AutomatedMagazineFeed(
                            groups: automatedGroups,
                            onCopyToPersonal: { group in
                                copyToPersonal(group)
                            },
                            onSelect: { group in
                                navigationPath.append(group)
                            }
                        )
                        .padding(.horizontal, 16)
                        .padding(.bottom, 32)
                    }
                }
            }
        }
    }

    // MARK: - Helpers

    private func refreshSurahs() {
        surahsTask?.cancel()
        let repo = repository
        surahsTask = Task { @MainActor in
            guard let names = try? await repo.allSurahNames(), !Task.isCancelled else { return }
            surahs = names
        }
    }

    /// Reads the groups for the current tab, surah and search text off the main thread. `debounce` waits for the typing
    /// to pause first; a newer call cancels an older one still waiting or running, so a slow query never overwrites the
    /// answer to what is typed now.
    private func loadData(debounce: Bool = false) {
        loadTask?.cancel()
        let tab = selectedTab
        let surah = selectedSurah.isEmpty ? nil : selectedSurah
        let query = searchText.isEmpty ? nil : searchText
        let favoritesOnly = showFavoritesOnly
        let repo = repository
        loadTask = Task { @MainActor in
            if debounce {
                try? await Task.sleep(for: SearchDebounce.interval)
                guard !Task.isCancelled else { return }
            }
            if tab == .personal {
                guard let groups = try? await repo.fetchPersonalGroups(
                    surah: surah,
                    query: query,
                    favoritesOnly: favoritesOnly
                ), !Task.isCancelled else { return }
                personalGroups = groups
                if LaunchHooks.has("-open-mutshabehat-group"), let first = groups.first, navigationPath.isEmpty {
                    navigationPath.append(first)
                }
            } else {
                guard let groups = try? await repo.fetchAutomatedGroups(surah: surah, query: query),
                      !Task.isCancelled else { return }
                automatedGroups = groups
            }
        }
    }

    private func toggleFavorite(for group: PersonalGroup) {
        let repo = repository
        let groupId = group.id
        Task { @MainActor in
            _ = try? await repo.toggleFavorite(groupId: groupId)
            loadData()
        }
    }

    private func copyToPersonal(_ group: AutomatedGroup) {
        let repo = repository
        let automatedId = group.id
        Task { @MainActor in
            _ = try? await repo.copyToPersonal(automatedId: automatedId)
            refreshSurahs()
            loadData()
        }
    }

    private func handleImport(result: Result<[URL], Error>) {
        switch result {
        case .success(let urls):
            guard let url = urls.first else { return }
            let repo = repository
            Task { @MainActor in
                do {
                    let count = try await repo.importAutomatedJSON(fromSecurityScopedURL: url)
                    importMessage = "تم استيراد \(count) مجموعة آلية بنجاح إلى قاعدة البيانات المحلية."
                    showImportAlert = true
                    loadData()
                } catch MutshabehatImportError.accessDenied {
                    importMessage = "تعذر الوصول للملف المحدد"
                    showImportAlert = true
                } catch {
                    importMessage = "حدث خطأ أثناء قراءة الملف: \(error.localizedDescription)"
                    showImportAlert = true
                }
            }
        case .failure(let error):
            importMessage = "فشل فتح الملف: \(error.localizedDescription)"
            showImportAlert = true
        }
    }
}

// MARK: - Color Legend View (matches web ColorLegend.tsx)

private struct MutshabehatColorLegendView: View {
    private let items: [MutshabehatPartStyle] = [
        .shared, .difference, .difference2, .difference3, .addition, .unique
    ]

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Text("الألوان:")
                    .font(.caption2.bold())
                    .foregroundStyle(.secondary)
                    .padding(.leading, 4)

                ForEach(items, id: \.self) { item in
                    Text(item.title)
                        // The same non-colour line the diff text draws under this kind (ArabicDiffView).
                        .underline(item.nonColorUnderline != nil, pattern: item.nonColorUnderline ?? .solid)
                        .font(.caption2.bold())
                        .foregroundStyle(item.foregroundColor)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(item.backgroundColor)
                        .clipShape(RoundedRectangle(cornerRadius: 5, style: .continuous))
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 6)
        }
        .background(Color(uiColor: .secondarySystemBackground).opacity(0.55))
    }
}
