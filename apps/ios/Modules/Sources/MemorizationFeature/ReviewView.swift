import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI

/// Rate how a recitation from memory went. A review never changes the memorization status; it only schedules
/// the next review and updates the review strength.
public struct ReviewView: View {
    public let selection: MemorizationSelection
    public let title: String
    public let metadata: (any QuranMetadataPort)?
    public let store: MemorizationStore
    public let language: AppLanguage
    public let onFinished: (MemorizationStore.ApplyResult, BatchPlan) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var reviewableCount: Int?
    @State private var errorMessage: String?

    public init(
        selection: MemorizationSelection,
        title: String,
        metadata: (any QuranMetadataPort)? = nil,
        store: MemorizationStore,
        language: AppLanguage,
        onFinished: @escaping (MemorizationStore.ApplyResult, BatchPlan) -> Void
    ) {
        self.selection = selection
        self.title = title
        self.metadata = metadata
        self.store = store
        self.language = language
        self.onFinished = onFinished
    }

    public var body: some View {
        NavigationStack {
            List {
                Section {
                    Text(verbatim: title).font(.headline)
                    if let count = reviewableCount {
                        if count == 0 {
                            Text(verbatim: copy("لا توجد آيات محفوظة في هذا النطاق", "No memorized ayat in this range"))
                                .foregroundStyle(.secondary)
                                .accessibilityIdentifier("memo-review-empty")
                        } else {
                            Text(verbatim: copy("\(MemorizationTheme.number(count, language: language)) آية للمراجعة",
                                                "\(count) ayat to review"))
                                .foregroundStyle(.secondary)
                                .accessibilityIdentifier("memo-review-count")
                        }
                    } else {
                        ProgressView()
                    }
                }
                if let count = reviewableCount, count > 0 {
                    Section(copy("كيف كانت التلاوة؟", "How was the recitation?")) {
                        resultButton(.excellent, ar: "ممتاز", en: "Excellent", identifier: "memo-review-excellent")
                        resultButton(.good, ar: "جيد", en: "Good", identifier: "memo-review-good")
                        resultButton(.mistakes, ar: "أخطاء", en: "Mistakes", identifier: "memo-review-mistakes")
                        resultButton(.forgot, ar: "لم أتذكر", en: "Could not recall", identifier: "memo-review-forgot")
                    }
                    Section {
                        Text(verbatim: copy("المراجعة لا تغيّر حالة الحفظ، بل تحدد موعد المراجعة القادمة.",
                                            "A review never changes the memorization status; it only schedules the next review."))
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
            }
            .navigationTitle(copy("مراجعة", "Review"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(copy("إغلاق", "Close")) { dismiss() } } }
            .task(id: store.dataRevision) {
                let result = await store.countReviewable(selection: selection, label: title)
                guard !Task.isCancelled, result.revision == store.dataRevision else { return }
                reviewableCount = result.count
            }
            .alert(copy("تعذرت المراجعة", "Could not review"),
                   isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
                Button(copy("حسنًا", "OK"), role: .cancel) {}
            } message: {
                Text(verbatim: errorMessage ?? "")
            }
        }
        .environment(\.layoutDirection, language.layoutDirection)
        .presentationDetents([.large])
        .presentationSizing(.page)
    }

    private func resultButton(_ result: ReviewResult, ar: String, en: String, identifier: String) -> some View {
        Button {
            let plan = store.reviewPlan(selection, label: title, result: result)
            do {
                let applied = try store.apply(plan)
                onFinished(applied, plan)
                dismiss()
            } catch {
                errorMessage = error.localizedDescription
            }
        } label: {
            HStack {
                Text(verbatim: copy(ar, en))
                Spacer()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(identifier)
    }

    private func copy(_ ar: String, _ en: String) -> String { language == .arabic ? ar : en }
}

public struct ReviewRequest: Identifiable, Sendable {
    public let id = UUID()
    public let selection: MemorizationSelection
    public let title: String

    public init(selection: MemorizationSelection, title: String) {
        self.selection = selection
        self.title = title
    }
}
