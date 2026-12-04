import AppFoundation
import MushafCore
import SwiftUI
import UIKit

public struct ToastState: Equatable, Sendable {
    public let id = UUID()
    public let batchID: UUID
    public let changed: Int
    public let milestones: [Milestone]

    public init(batchID: UUID, changed: Int, milestones: [Milestone]) {
        self.batchID = batchID
        self.changed = changed
        self.milestones = milestones
    }
}

public extension View {
    /// The surface of a floating pill or toast: Liquid Glass on iOS 26, the thick material with a hairline and a
    /// soft shadow before it, an opaque fill with a hairline when transparency is reduced or contrast increased.
    func floatingSurface<S: InsettableShape>(_ shape: S) -> some View {
        adaptiveSurface(in: shape, glass: true, shadowed: true)
    }
}

/// «تم تحديث N آية — تراجع», shown for a few seconds after an update, with any milestone it reached.
public struct UndoToast: View {
    public let state: ToastState
    public let language: AppLanguage
    public var surahName: (Int) -> String?
    public let undo: () -> Void
    public let dismiss: () -> Void

    public init(
        state: ToastState,
        language: AppLanguage,
        surahName: @escaping (Int) -> String? = { _ in nil },
        undo: @escaping () -> Void,
        dismiss: @escaping () -> Void
    ) {
        self.state = state
        self.language = language
        self.surahName = surahName
        self.undo = undo
        self.dismiss = dismiss
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 12) {
                Text(verbatim: message)
                    .font(.subheadline.weight(.semibold))
                    .accessibilityIdentifier("memo-undo-toast")
                Spacer(minLength: 8)
                Button(language == .arabic ? "تراجع" : "Undo", action: undo)
                    .font(.subheadline.weight(.bold))
                    .minimumHitTarget(overhang: 12)
                    .accessibilityIdentifier("memo-undo-button")
            }
            ForEach(state.milestones, id: \.self) { milestone in
                Text(verbatim: MilestoneText.describe(milestone, language: language, surahName: surahName))
                    .font(.caption)
                    .foregroundStyle(MemorizationTheme.color(.mastered))
                    .accessibilityIdentifier("memo-milestone")
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .floatingSurface(RoundedRectangle(cornerRadius: 14))
        .padding(.horizontal, 16)
        .onTapGesture(perform: dismiss)
        .accessibilityElement(children: .contain)
        .onAppear {
            let milestones = state.milestones.map {
                MilestoneText.describe($0, language: language, surahName: surahName)
            }
            UIAccessibility.post(notification: .announcement, argument: ([message] + milestones).joined(separator: ". "))
        }
    }

    private var message: String {
        let count = MemorizationTheme.number(state.changed, language: language)
        return language == .arabic ? "تم تحديث \(count) آية" : "Updated \(count) ayat"
    }
}

public enum MilestoneText {
    public static func describe(_ milestone: Milestone, language: AppLanguage, surahName: (Int) -> String? = { _ in nil }) -> String {
        switch (milestone, language) {
        case let (.surahCompleted(n), .arabic): "أتممت حفظ سورة \(surahName(n) ?? MemorizationTheme.number(n, language: .arabic))"
        case let (.surahCompleted(n), .english): "You completed surah \(surahName(n) ?? String(n))"
        case let (.juzCompleted(n), .arabic): "أتممت حفظ الجزء \(MemorizationTheme.number(n, language: .arabic))"
        case let (.juzCompleted(n), .english): "You completed juz \(n)"
        case let (.percent(p), .arabic): "أتممت \(MemorizationTheme.number(p, language: .arabic))٪ من القرآن"
        case let (.percent(p), .english): "You reached \(p)% of the Quran"
        case (.quranCompleted, .arabic): "أتممت حفظ القرآن الكريم"
        case (.quranCompleted, .english): "You completed memorizing the Quran"
        }
    }
}
