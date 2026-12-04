import AppFoundation
import DesignSystem
import Foundation
import MushafCore
import SwiftUI

/// History screen showing previous update and review batches grouped by day, with undo capabilities.
/// Reads pre-grouped batches with SQL-aggregated dominant transitions (zero JSON decoding on scroll).
public struct HistoryView: View {
    public let metadata: (any QuranMetadataPort)?
    public let store: MemorizationStore
    public let language: AppLanguage

    @State private var groups: [HistoryDayGroup] = []
    @State private var hasLoaded = false
    @State private var conflictState: ConflictState?
    @State private var errorMessage: String?

    private struct ConflictState: Identifiable {
        let id = UUID()
        let batchID: UUID
        let newer: [BatchRecord]
    }

    public init(metadata: (any QuranMetadataPort)? = nil, store: MemorizationStore, language: AppLanguage) {
        self.metadata = metadata
        self.store = store
        self.language = language
    }

    public var body: some View {
        Group {
            if !hasLoaded {
                ProgressView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if groups.isEmpty {
                emptyState
            } else {
                List {
                    ForEach(groups) { group in
                        Section {
                            ForEach(group.items) { item in
                                row(item: item)
                            }
                        } header: {
                            Text(verbatim: dayHeader(group.day))
                                .font(.subheadline.weight(.semibold))
                        }
                    }
                }
                .listStyle(.insetGrouped)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("memo-history")
        .navigationTitle(language == .arabic ? "آخر التحديثات" : "History")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: store.dataRevision) {
            await reloadHistory()
        }
        .alert(
            language == .arabic ? "توجد تغييرات أحدث" : "Newer changes exist",
            isPresented: Binding(get: { conflictState != nil }, set: { if !$0 { conflictState = nil } }),
            presenting: conflictState
        ) { state in
            Button(language == .arabic ? "تراجع على أي حال" : "Undo anyway", role: .destructive) {
                performUndo(batchID: state.batchID, force: true)
            }
            Button(language == .arabic ? "إلغاء" : "Cancel", role: .cancel) {
                conflictState = nil
            }
        } message: { state in
            let list = state.newer.map(\.label).joined(separator: "\n")
            Text(verbatim: list)
        }
        .alert(
            language == .arabic ? "خطأ" : "Error",
            isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })
        ) {
            Button(language == .arabic ? "حسناً" : "OK", role: .cancel) {
                errorMessage = nil
            }
        } message: {
            if let msg = errorMessage {
                Text(verbatim: msg)
            }
        }
    }

    private func reloadHistory() async {
        let capturedRevision = store.dataRevision
        let loaded = await store.loadHistory(limit: 200, offset: 0)
        guard !Task.isCancelled, capturedRevision == store.dataRevision else { return }
        groups = loaded
        hasLoaded = true
    }

    // MARK: - Row

    private func row(item: HistoryBatchItem) -> some View {
        let batch = item.batch
        let isUndone = batch.undoneAt != nil
        let isUndoable = !isUndone && (batch.kind == .update || batch.kind == .review)

        return HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text(verbatim: batch.label)
                        .font(.body.weight(.medium))
                        .strikethrough(isUndone, color: .secondary)
                        .foregroundStyle(isUndone ? .secondary : .primary)

                    if isUndone {
                        Text(verbatim: language == .arabic ? "تم التراجع" : "Undone")
                            .font(.caption2.weight(.medium))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Capsule().fill(Color.secondary.opacity(0.15)))
                            .foregroundStyle(.secondary)
                    }

                    if batch.kind == .review {
                        Text(verbatim: language == .arabic ? "مراجعة" : "Review")
                            .font(.caption2.weight(.medium))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Capsule().fill(Color.info.opacity(0.15)))
                            .foregroundStyle(Color.info)
                    } else if batch.kind == .undo {
                        Text(verbatim: language == .arabic ? "تراجع" : "Undo")
                            .font(.caption2.weight(.medium))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Capsule().fill(Color.caution.opacity(0.15)))
                            .foregroundStyle(Color.caution)
                    }
                }

                HStack(spacing: 6) {
                    let ayahText = language == .arabic
                        ? "\(MemorizationTheme.number(batch.ayahCount, language: language)) آية"
                        : "\(batch.ayahCount) ayat"
                    Text(verbatim: ayahText)
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    Text(verbatim: "·")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    Text(verbatim: batch.createdAt.formatted(Date.FormatStyle(date: .omitted, time: .shortened).locale(language.locale)))
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    if let trans = transitionText(item.dominantTransition) {
                        Text(verbatim: "·")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(verbatim: trans)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }

            Spacer()

            if isUndoable {
                Button {
                    performUndo(batchID: batch.id, force: false)
                } label: {
                    Text(verbatim: language == .arabic ? "تراجع" : "Undo")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(Color.danger)
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .accessibilityIdentifier("memo-history-undo-\(item.index)")
            }
        }
        .padding(.vertical, 2)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("memo-history-row-\(item.index)")
    }

    // MARK: - Actions

    private func performUndo(batchID: UUID, force: Bool) {
        do {
            try store.undo(batchID: batchID, force: force)
        } catch let error as MemorizationError {
            switch error {
            case let .hasNewerChanges(newer):
                conflictState = ConflictState(batchID: batchID, newer: newer)
            default:
                errorMessage = error.localizedDescription
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    // MARK: - Helpers

    private func transitionText(_ transition: StatusTransition?) -> String? {
        guard let transition else { return nil }
        let from = MemorizationTheme.label(transition.from, language: language)
        let to = MemorizationTheme.label(transition.to, language: language)
        return language == .arabic ? "\(from) ← \(to)" : "\(from) → \(to)"
    }

    private func dayHeader(_ date: Date) -> String {
        let calendar = Calendar.current
        if calendar.isDateInToday(date) {
            return language == .arabic ? "اليوم" : "Today"
        } else if calendar.isDateInYesterday(date) {
            return language == .arabic ? "أمس" : "Yesterday"
        } else {
            return SharedDateFormatters.shared.mediumDateString(from: date, language: language)
        }
    }

    private var emptyState: some View {
        ContentUnavailableView {
            Label(language == .arabic ? "لا توجد تحديثات" : "No history", systemImage: "clock")
        } description: {
            Text(verbatim: language == .arabic ? "لا توجد دفعات تحديث سابقة." : "No previous updates recorded.")
        }
    }
}
