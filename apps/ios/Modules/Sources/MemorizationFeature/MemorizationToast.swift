import AppFoundation
import DesignSystem
import MushafCore
import SwiftUI
import UIKit

public extension ToastState {
    init(result: MemorizationStore.ApplyResult, plan: BatchPlan) {
        self.init(batchID: result.batch.id, changed: plan.changes.count, milestones: result.milestones)
    }
}

/// Shows the undo toast over any screen for a few seconds, undoes the batch on request and plays a soft
/// haptic only when the update reached a milestone.
public struct MemorizationToastModifier: ViewModifier {
    @Binding public var toast: ToastState?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public let store: MemorizationStore
    public let surahNames: [Int: String]
    public let language: AppLanguage
    public let bottomPadding: CGFloat
    public let undoFailed: () -> Void

    public init(
        toast: Binding<ToastState?>,
        store: MemorizationStore,
        surahNames: [Int: String],
        language: AppLanguage,
        bottomPadding: CGFloat = 74,
        undoFailed: @escaping () -> Void = {}
    ) {
        _toast = toast
        self.store = store
        self.surahNames = surahNames
        self.language = language
        self.bottomPadding = bottomPadding
        self.undoFailed = undoFailed
    }

    public func body(content: Content) -> some View {
        content
            .overlay(alignment: .bottom) {
                if let toast {
                    UndoToast(
                        state: toast,
                        language: language,
                        surahName: { surahNames[$0] },
                        undo: undo,
                        dismiss: { self.toast = nil }
                    )
                    .padding(.bottom, bottomPadding)
                    .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.easeInOut(duration: 0.2), value: toast?.id)
            .task(id: toast?.id) {
                guard let current = toast else { return }
                if !current.milestones.isEmpty { Haptics.success() }
                // Undo is on this toast only; someone navigating by VoiceOver or Switch Control needs longer than 8 s to reach it.
                let assistive = UIAccessibility.isVoiceOverRunning || UIAccessibility.isSwitchControlRunning
                try? await Task.sleep(for: .seconds(assistive ? 60 : 8))
                if toast?.id == current.id { toast = nil }
            }
    }

    private func undo() {
        guard let current = toast else { return }
        do {
            try store.undo(batchID: current.batchID)
            toast = nil
        } catch {
            toast = nil
            undoFailed()
        }
    }
}

public extension View {
    func memorizationToast(
        _ toast: Binding<ToastState?>,
        store: MemorizationStore,
        surahNames: [Int: String],
        language: AppLanguage,
        bottomPadding: CGFloat = 74,
        undoFailed: @escaping () -> Void = {}
    ) -> some View {
        modifier(
            MemorizationToastModifier(
                toast: toast,
                store: store,
                surahNames: surahNames,
                language: language,
                bottomPadding: bottomPadding,
                undoFailed: undoFailed
            )
        )
    }

    func memorizationToast(
        _ toast: Binding<ToastState?>,
        store: MemorizationStore,
        metadata: any QuranMetadataPort,
        language: AppLanguage,
        bottomPadding: CGFloat = 74,
        undoFailed: @escaping () -> Void = {}
    ) -> some View {
        memorizationToast(
            toast,
            store: store,
            surahNames: metadata.surahNames,
            language: language,
            bottomPadding: bottomPadding,
            undoFailed: undoFailed
        )
    }
}

/// The same toast for hosts (the reader) whose store may not exist: nothing is added without one.
public struct OptionalMemorizationToast: ViewModifier {
    @Binding public var toast: ToastState?
    public let store: MemorizationStore?
    public let surahNames: [Int: String]
    public let language: AppLanguage
    public var bottomPadding: CGFloat

    public init(
        toast: Binding<ToastState?>,
        store: MemorizationStore?,
        surahNames: [Int: String],
        language: AppLanguage,
        bottomPadding: CGFloat = 56
    ) {
        _toast = toast
        self.store = store
        self.surahNames = surahNames
        self.language = language
        self.bottomPadding = bottomPadding
    }

    @ViewBuilder
    public func body(content: Content) -> some View {
        if let store {
            content.memorizationToast(
                $toast,
                store: store,
                surahNames: surahNames,
                language: language,
                bottomPadding: bottomPadding
            )
        } else {
            content
        }
    }
}
