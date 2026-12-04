import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

public struct BookmarksView: View {
    public let metadata: any QuranMetadataPort
    public let tracker: ReadingTracker
    public let onSelectBookmark: (QuranBookmark) -> Void

    @Environment(\.dismiss) private var dismiss

    @State private var filter: BookmarkFilter = .all
    @State private var searchQuery: String = ""
    @State private var rows: [BookmarkRowModel] = []
    @State private var isLoading: Bool = true
    @State private var reloadRevision: Int = 0

    public init(
        metadata: any QuranMetadataPort,
        tracker: ReadingTracker,
        onSelectBookmark: @escaping (QuranBookmark) -> Void
    ) {
        self.metadata = metadata
        self.tracker = tracker
        self.onSelectBookmark = onSelectBookmark
    }

    public enum BookmarkFilter: CaseIterable, Hashable, Sendable {
        case all
        case ayahs
        case pages

        public var title: String {
            switch self {
            case .all: "الكل"
            case .ayahs: "الآيات"
            case .pages: "الصفحات"
            }
        }

        public var bookmarkType: BookmarkType? {
            switch self {
            case .all: nil
            case .ayahs: .ayah
            case .pages: .page
            }
        }
    }

    private struct LoadKey: Equatable {
        let filter: BookmarkFilter
        let query: String
        let version: Int
        let revision: Int
    }

    private var loadKey: LoadKey {
        LoadKey(
            filter: filter,
            query: searchQuery,
            version: tracker.bookmarksVersion,
            revision: reloadRevision
        )
    }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                // Filter picker & search bar
                VStack(spacing: 10) {
                    Picker("تصفية", selection: $filter) {
                        ForEach(BookmarkFilter.allCases, id: \.self) { item in
                            Text(item.title).tag(item)
                        }
                    }
                    .pickerStyle(.segmented)

                    HStack {
                        Image(systemName: "magnifyingglass")
                            .foregroundColor(.secondary)
                            .accessibilityHidden(true)
                        TextField("بحث في الفواصل...", text: $searchQuery)
                            .environment(\.layoutDirection, .rightToLeft)
                        if !searchQuery.isEmpty {
                            Button {
                                searchQuery = ""
                            } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundColor(.secondary)
                                    .minimumHitTarget(overhang: 11)
                            }
                            .accessibilityLabel(Text("مسح البحث"))
                        }
                    }
                    .padding(8)
                    .background(Color(uiColor: .secondarySystemBackground))
                    .cornerRadius(10)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)

                Divider()

                if isLoading && rows.isEmpty {
                    ProgressView()
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if rows.isEmpty {
                    ContentUnavailableView {
                        Label("لا توجد فواصل محفوظة", systemImage: "bookmark")
                    } description: {
                        Text("لحفظ فاصل، اضغط مطولاً على رقم الآية في المصحف")
                    }
                } else {
                    List {
                        ForEach(rows) { row in
                            Button {
                                onSelectBookmark(row.bookmark)
                                dismiss()
                            } label: {
                                BookmarkCard(row: row)
                            }
                            .buttonStyle(.plain)
                            .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                                Button(role: .destructive) {
                                    deleteBookmark(row.bookmark)
                                } label: {
                                    Label("حذف", systemImage: "trash")
                                }
                            }
                        }
                    }
                    .listStyle(.plain)
                }
            }
            .navigationTitle("الفواصل")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("إغلاق") { dismiss() }
                }
            }
            .task(id: loadKey) {
                await loadBookmarks()
            }
            .onReceive(NotificationCenter.default.publisher(for: .readingDatabaseDidUpdate)) { _ in
                reloadRevision &+= 1
            }
        }
    }

    @MainActor
    private func loadBookmarks() async {
        let type = filter.bookmarkType
        let query = searchQuery
        let repository = tracker.repository

        guard let bookmarks = try? await repository.bookmarks(type: type, query: query),
              !Task.isCancelled else {
            if !Task.isCancelled { isLoading = false }
            return
        }

        let surahNames = metadata.surahNames
        var pagesByNumber: [Int: MushafPage] = [:]
        for pageNumber in Set(bookmarks.map(\.page)) {
            if let page = metadata.page(pageNumber) {
                pagesByNumber[pageNumber] = page
            }
        }

        guard let precomputed = try? await repository.buildBookmarkRowModels(
            bookmarks: bookmarks,
            surahNames: surahNames,
            pagesByNumber: pagesByNumber,
            language: .arabic
        ), !Task.isCancelled else {
            if !Task.isCancelled { isLoading = false }
            return
        }

        rows = precomputed
        isLoading = false
    }

    private func deleteBookmark(_ bookmark: QuranBookmark) {
        Task { @MainActor in
            await tracker.removeBookmarkAsync(id: bookmark.id)
        }
    }
}

private struct BookmarkCard: View {
    let row: BookmarkRowModel

    private var bookmark: QuranBookmark { row.bookmark }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top) {
                // Surah & Ayah / Page badge
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(row.surahName)
                            .font(.headline.weight(.bold))
                            .foregroundColor(.primary)

                        Text("•")
                            .foregroundColor(.secondary)

                        if bookmark.type == .ayah {
                            Text("آية \(ArabicDigits.string(bookmark.ayah))")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(Color.accentColor)
                        }

                        Text("•")
                            .foregroundColor(.secondary)

                        Text("صفحة \(ArabicDigits.string(bookmark.page))")
                            .font(.subheadline)
                            .foregroundColor(.secondary)
                    }

                    Text(row.formattedDate)
                        .font(.caption)
                        .foregroundColor(.secondary)
                }

                Spacer()

                // Type badge
                Text(bookmark.type.title)
                    .font(.caption.bold())
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(bookmark.type == .ayah ? Color.accentColor.opacity(0.12) : Color.caution.opacity(0.12))
                    .foregroundColor(bookmark.type == .ayah ? Color.accentColor : Color.caution)
                    .clipShape(Capsule())
            }

            // Short ayah preview
            if let preview = row.ayahPreview, !preview.isEmpty {
                Text(preview)
                    .font(MushafFontProvider.swiftUIFont(size: 18, relativeTo: .body))
                    .foregroundColor(.primary)
                    .environment(\.layoutDirection, .rightToLeft)
                    .lineLimit(2)
                    .padding(.top, 2)
            }

            if let note = bookmark.note, !note.isEmpty {
                Text(note)
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .padding(.top, 2)
            }
        }
        .padding(.vertical, 6)
    }
}
