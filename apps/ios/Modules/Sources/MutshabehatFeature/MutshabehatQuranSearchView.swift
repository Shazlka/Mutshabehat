import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

public struct MutshabehatQuranSearchView: View {
    @Environment(\.dismiss) private var dismiss
    private let searchPort: (any QuranSearchPort)?
    private let metadata: (any QuranMetadataPort)?
    public let onAddVerses: ([PersonalVerse]) -> Void

    @State private var query: String = ""
    @State private var results: [AyahSearchResult] = []
    @State private var selectedKeys: Set<String> = [] // "surah:ayah"
    @State private var isSearching: Bool = false
    @State private var searchMode: QuranSearchMode = .smart
    @State private var debouncer = Debouncer()
    @State private var searchTask: Task<Void, Never>?

    public init(
        searchPort: (any QuranSearchPort)? = nil,
        metadata: (any QuranMetadataPort)? = nil,
        onAddVerses: @escaping ([PersonalVerse]) -> Void
    ) {
        self.searchPort = searchPort
        self.metadata = metadata
        self.onAddVerses = onAddVerses
    }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                // Search Input & Mode Bar
                VStack(spacing: 8) {
                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass")
                            .foregroundColor(.secondary)
                            .accessibilityHidden(true)
                        TextField("ابحث عن آية أو كلمة من القرآن...", text: $query)
                            .environment(\.layoutDirection, .rightToLeft)
                            .textFieldStyle(.plain)
                            .onSubmit { performImmediateSearch() }
                        if !query.isEmpty {
                            Button(action: {
                                debouncer.cancel()
                                searchTask?.cancel()
                                query = ""
                                results = []
                                selectedKeys.removeAll()
                                isSearching = false
                            }) {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundColor(.secondary)
                                    .minimumHitTarget(overhang: 11)
                            }
                            .accessibilityLabel(Text("مسح البحث"))
                        }
                    }
                    .padding(10)
                    .background(Color(uiColor: .secondarySystemBackground))
                    .cornerRadius(10)

                    Picker("نمط البحث", selection: $searchMode) {
                        Text("ذكي").tag(QuranSearchMode.smart)
                        Text("مطابق").tag(QuranSearchMode.exact)
                        Text("موسع").tag(QuranSearchMode.broad)
                    }
                    .pickerStyle(.segmented)
                    .onChange(of: searchMode) { performImmediateSearch() }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)

                Divider()

                // Results List
                if isSearching {
                    Spacer()
                    ProgressView("جارٍ البحث في القرآن الكريم...")
                    Spacer()
                } else if results.isEmpty {
                    if query.trimmingCharacters(in: .whitespaces).isEmpty {
                        AdvancedSearchGuideView(bottomPadding: 30) { selectedQuery in
                            query = selectedQuery
                            performImmediateSearch()
                        }
                    } else {
                        VStack(spacing: 12) {
                            Spacer()
                            Image(systemName: "magnifyingglass")
                                .scaledFont(size: 40)
                                .foregroundColor(.secondary)
                                .accessibilityHidden(true)
                            Text("لا توجد نتائج مطابقة")
                                .font(.subheadline)
                                .foregroundColor(.secondary)
                            Spacer()
                        }
                        .padding()
                    }
                } else {
                    let surahNames = metadata?.surahNames ?? [:]
                    List {
                        Section {
                            ForEach(results) { result in
                                let key = "\(result.ayah.surah):\(result.ayah.ayah)"
                                let isSelected = selectedKeys.contains(key)
                                let surahName = surahNames[result.ayah.surah] ?? "سورة \(result.ayah.surah)"

                                Button {
                                    toggleSelection(key)
                                } label: {
                                    HStack(alignment: .top, spacing: 12) {
                                        Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                            .font(.title3)
                                            .foregroundColor(isSelected ? .accentColor : .secondary)
                                            .padding(.top, 4)
                                            // The selection is the row's `.isSelected` trait, not this icon.
                                            .accessibilityHidden(true)

                                        VStack(alignment: .leading, spacing: 6) {
                                            HStack(spacing: 6) {
                                                Text(surahName)
                                                    .font(.caption.bold())
                                                    .foregroundColor(.accentColor)
                                                Text("— آية \(result.ayah.ayah)")
                                                    .font(.caption.monospacedDigit())
                                                    .foregroundColor(.secondary)
                                                Spacer()
                                            }

                                            Text(result.text)
                                                .font(MushafFontProvider.swiftUIFont(size: 21, relativeTo: .body))
                                                .multilineTextAlignment(.leading)
                                                .environment(\.layoutDirection, .rightToLeft)
                                                .lineSpacing(8)
                                                .foregroundColor(.primary)
                                        }
                                    }
                                    .padding(.vertical, 4)
                                }
                                .buttonStyle(.plain)
                                .accessibilityAddTraits(isSelected ? .isSelected : [])
                            }
                        } header: {
                            Text("\(results.count) نتيجة بحث")
                                .font(.caption.bold())
                        }
                    }
                    .listStyle(.plain)
                }

                // Bottom Action Bar when items selected
                if !selectedKeys.isEmpty {
                    VStack(spacing: 0) {
                        Divider()
                        HStack {
                            Text("تم تحديد \(selectedKeys.count) آية")
                                .font(.subheadline.bold())
                            Spacer()
                            Button {
                                addSelectedVerses()
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: "plus.circle.fill")
                                        .accessibilityHidden(true)
                                    Text("إضافة للمجموعة")
                                }
                                .font(.headline.bold())
                                .foregroundColor(.white)
                                .padding(.horizontal, 20)
                                .padding(.vertical, 10)
                                .background(Color.accentColor)
                                .clipShape(Capsule())
                            }
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(Color(uiColor: .systemBackground))
                    }
                }
            }
            .navigationTitle("إضافة آيات من القرآن")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("إلغاء") { dismiss() }
                }
            }
            .onChange(of: query) { _, _ in
                scheduleDebouncedSearch()
            }
            .onDisappear {
                debouncer.cancel()
                searchTask?.cancel()
            }
        }
    }

    private func scheduleDebouncedSearch() {
        let trimmed = query.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else {
            debouncer.cancel()
            searchTask?.cancel()
            results = []
            isSearching = false
            return
        }

        let mode = searchMode
        debouncer.schedule {
            searchTask?.cancel()
            let task = Task { @MainActor in
                await executeSearch(query: trimmed, mode: mode)
            }
            searchTask = task
            await task.value
        }
    }

    private func performImmediateSearch() {
        debouncer.cancel()
        let trimmed = query.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else {
            searchTask?.cancel()
            results = []
            isSearching = false
            return
        }

        let mode = searchMode
        searchTask?.cancel()
        searchTask = Task { @MainActor in
            await executeSearch(query: trimmed, mode: mode)
        }
    }

    @MainActor
    private func executeSearch(query trimmed: String, mode: QuranSearchMode) async {
        guard !Task.isCancelled else { return }
        isSearching = true
        await Task.yield()
        guard !Task.isCancelled else {
            isSearching = false
            return
        }
        let found = searchPort?.searchAyaat(matching: trimmed, mode: mode) ?? []
        guard !Task.isCancelled else {
            isSearching = false
            return
        }
        results = found
        isSearching = false
    }

    private func toggleSelection(_ key: String) {
        if selectedKeys.contains(key) {
            selectedKeys.remove(key)
        } else {
            selectedKeys.insert(key)
        }
    }

    private func addSelectedVerses() {
        let surahNames = metadata?.surahNames ?? [:]
        var newVerses: [PersonalVerse] = []

        // Maintain selection in result order
        for result in results {
            let key = "\(result.ayah.surah):\(result.ayah.ayah)"
            if selectedKeys.contains(key) {
                let surahName = surahNames[result.ayah.surah] ?? "سورة \(result.ayah.surah)"
                let part = PersonalPart(
                    id: UUID().uuidString,
                    type: "normal",
                    text: result.text.trimmingCharacters(in: .whitespaces),
                    sortOrder: 0
                )
                let verse = PersonalVerse(
                    id: UUID().uuidString,
                    surah: surahName,
                    ayah: result.ayah.ayah,
                    label: nil,
                    sortOrder: newVerses.count,
                    parts: [part]
                )
                newVerses.append(verse)
            }
        }

        onAddVerses(newVerses)
        dismiss()
    }
}
