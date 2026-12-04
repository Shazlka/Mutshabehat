import AppFoundation
import DesignSystem
import Foundation
import MushafCore
import SwiftUI

/// A filterable list of ayat grouped by surah and Mushaf page, in Mushaf order.
/// Filtering and grouping are offloaded to `MemorizationRepository` guarded by `dataRevision`.
public struct AyahStatusListView: View {
    public let initialFilter: AyahFilter
    public let metadata: any QuranMetadataPort
    public let store: MemorizationStore
    public let language: AppLanguage
    public let openAyah: (Int, AyahKey) -> Void

    @State private var filter: AyahFilter
    @State private var groups: [AyahSurahGroup] = []
    @State private var hasLoaded = false

    private struct LoadKey: Hashable {
        let filter: AyahFilter
        let revision: Int
    }

    public init(
        initialFilter: AyahFilter,
        metadata: any QuranMetadataPort,
        store: MemorizationStore,
        language: AppLanguage,
        openAyah: @escaping (Int, AyahKey) -> Void
    ) {
        self.initialFilter = initialFilter
        self.metadata = metadata
        self.store = store
        self.language = language
        self.openAyah = openAyah
        _filter = State(initialValue: initialFilter)
    }

    public var body: some View {
        VStack(spacing: 0) {
            filterChipRow

            if !hasLoaded {
                ProgressView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if groups.isEmpty {
                emptyState
            } else {
                List {
                    ForEach(groups) { surahGroup in
                        Section {
                            ForEach(surahGroup.pages) { pageGroup in
                                Text(verbatim: language == .arabic
                                     ? "صفحة \(MemorizationTheme.number(pageGroup.page, language: language))"
                                     : "Page \(pageGroup.page)")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)

                                ForEach(pageGroup.keys, id: \.self) { key in
                                    ayahRow(key: key, page: pageGroup.page)
                                }
                            }
                        } header: {
                            Text(verbatim: surahName(surahGroup.surah))
                                .font(.headline)
                        }
                    }
                }
                .listStyle(.insetGrouped)
            }
        }
        .accessibilityIdentifier("memo-ayah-list")
        .navigationTitle(navigationTitle)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: LoadKey(filter: filter, revision: store.dataRevision)) {
            let activeFilter = filter
            let result = await store.loadAyahGroups(filter: activeFilter)
            guard !Task.isCancelled,
                  activeFilter == filter,
                  result.revision == store.dataRevision else { return }
            groups = result.groups
            hasLoaded = true
        }
    }

    // MARK: - Filters

    private var filterChipRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(MemorizationStatus.allCases, id: \.self) { status in
                    filterChip(
                        title: MemorizationTheme.label(status, language: language),
                        shape: MemorizationTheme.shape(status),
                        color: MemorizationTheme.color(status),
                        isSelected: filter == .status(status),
                        identifier: "memo-ayah-filter-\(status.rawValue)"
                    ) {
                        filter = .status(status)
                    }
                }

                filterChip(
                    title: language == .arabic ? "مستحقة للمراجعة" : "Due for review",
                    shape: nil,
                    color: .caution,
                    isSelected: filter == .dueForReview,
                    identifier: "memo-ayah-filter-due"
                ) {
                    filter = .dueForReview
                }

                filterChip(
                    title: language == .arabic ? "قيد الحفظ" : "Currently learning",
                    shape: nil,
                    color: .info,
                    isSelected: filter == .currentlyLearning,
                    identifier: "memo-ayah-filter-learning"
                ) {
                    filter = .currentlyLearning
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
        }
        .accessibilityIdentifier("memo-ayah-filter")
    }

    private func filterChip(
        title: String,
        shape: String?,
        color: Color,
        isSelected: Bool,
        identifier: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                if let shape {
                    Text(verbatim: shape)
                        .font(.caption2.weight(.bold))
                }
                Text(verbatim: title)
                    .font(.caption.weight(isSelected ? .semibold : .regular))
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(
                Capsule().fill(isSelected ? color.opacity(0.18) : Color.secondary.opacity(0.1))
            )
            .overlay(
                Capsule().strokeBorder(isSelected ? color : Color.clear, lineWidth: 1)
            )
            .foregroundStyle(isSelected ? color : .primary)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(identifier)
    }

    // MARK: - Row

    private func ayahRow(key: AyahKey, page: Int) -> some View {
        let status = store.status(of: key)
        let name = surahName(key.surah)
        let num = MemorizationTheme.number(key.ayah, language: language)
        let pageText = language == .arabic
            ? "صفحة \(MemorizationTheme.number(page, language: language))"
            : "Page \(page)"

        return Button {
            openAyah(page, key)
        } label: {
            HStack(spacing: 12) {
                Text(verbatim: MemorizationTheme.shape(status))
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(MemorizationTheme.color(status))
                    .frame(width: 24, alignment: .leading)

                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: "\(name) \(num)")
                        .font(.body.weight(.medium))
                        .foregroundStyle(.primary)
                    Text(verbatim: pageText)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Spacer()

                Image(systemName: "chevron.forward")
                    .font(.caption2)
                    .foregroundStyle(.tertiary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("memo-ayah-row-\(key.surah)-\(key.ayah)")
        .accessibilityLabel("\(name) \(num)، \(pageText)، \(MemorizationTheme.label(status, language: language))")
    }

    // MARK: - Empty State

    private var emptyState: some View {
        ContentUnavailableView {
            Label(language == .arabic ? "لا توجد آيات" : "No ayat", systemImage: "magnifyingglass")
        } description: {
            Text(verbatim: language == .arabic ? "لا توجد آيات تطابق هذا التصنيف." : "No ayat match this filter.")
        }
        .frame(maxHeight: .infinity)
    }

    // MARK: - Helpers

    private var navigationTitle: String {
        switch filter {
        case let .status(status):
            return MemorizationTheme.label(status, language: language)
        case .dueForReview:
            return language == .arabic ? "مستحقة للمراجعة" : "Due for review"
        case .currentlyLearning:
            return language == .arabic ? "قيد الحفظ" : "Currently learning"
        }
    }

    private func surahName(_ number: Int) -> String {
        metadata.surahNames[number] ?? "\(number)"
    }
}
