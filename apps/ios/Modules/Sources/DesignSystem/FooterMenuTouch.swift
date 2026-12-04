import AppFoundation
import SwiftUI
import UIKit

/// Separate observable lens holder so moving a finger between footer menu rows only re-renders
/// `BarMenuLens` / opaque `BarMenuSurface`, never the full `BarGlassMenu` tree.
@MainActor @Observable
public final class FooterMenuLensState {
    public private(set) var hoveredFrame: CGRect?

    public init() {}

    public func setHoveredFrame(_ frame: CGRect?) {
        guard hoveredFrame != frame else { return }
        hoveredFrame = frame
    }
}

/// What the footer's menus know about the finger: where their rows are, which one the finger is over, and the haptics
/// that go with moving across them. A finger can go down on a footer item, slide up onto a row and lift to choose it,
/// as in a system menu, or go down on a row of a menu that is already open.
@MainActor @Observable
public final class FooterMenuModel {
    public struct Row {
        public var frame: CGRect
        public var isEnabled: Bool
        public var action: () -> Void

        public init(frame: CGRect, isEnabled: Bool, action: @escaping () -> Void) {
            self.frame = frame
            self.isEnabled = isEnabled
            self.action = action
        }
    }

    /// Fine-grained lens holder observed only by the lens overlay / opaque surface.
    @ObservationIgnored public let lensState = FooterMenuLensState()

    /// The frame, in window space, of the row under the finger; forwarded from `lensState`.
    public var hoveredFrame: CGRect? { lensState.hoveredFrame }

    @ObservationIgnored public private(set) var rows: [UUID: Row] = [:]
    @ObservationIgnored private var hoveredID: UUID?
    /// The footer bar and the open menu, in window space; the menu's is `.zero` while none is open.
    @ObservationIgnored public var barFrame: CGRect = .zero
    @ObservationIgnored public var panelFrame: CGRect = .zero
    /// How far the menu is moved from where layout put it. The panel's frame is that of the view that carries the
    /// offset, which leaves the offset out; the rows' frames are inside it and have the offset in.
    @ObservationIgnored public var translation: CGSize = .zero

    public init() {}

    /// The menu as the finger sees it, offset included.
    public var visiblePanelFrame: CGRect { panelFrame.offsetBy(dx: translation.width, dy: translation.height) }

    public func register(_ id: UUID, frame: CGRect, isEnabled: Bool, action: @escaping () -> Void) {
        rows[id] = Row(frame: frame, isEnabled: isEnabled, action: action)
    }

    public func unregister(_ id: UUID) {
        rows[id] = nil
        if hoveredID == id { setHovered(nil) }
    }

    public func prepareHaptics() { Haptics.prepare() }

    /// A menu coming up under the finger.
    public func menuOpened() { Haptics.menuOpened() }

    /// How far a finger that went down on an open menu may move before it counts as scrolling the menu's list
    /// rather than pressing a row.
    public static let scrollSlop: CGFloat = 10

    /// Where the current touch went down, and whether it has become a scroll of the open menu. A scroll does not
    /// move the lens, tick, or choose the row it lifts over.
    @ObservationIgnored private var touchStart: CGPoint?
    @ObservationIgnored public private(set) var isScrollingMenu = false

    public func touchBegan(at point: CGPoint, onMenu: Bool) {
        touchStart = onMenu ? point : nil
        isScrollingMenu = false
    }

    public func touchEnded() {
        touchStart = nil
        isScrollingMenu = false
    }

    /// Moves the lens to the row under `point`, with a tick each time it changes row; nil takes it away.
    public func hover(at point: CGPoint?) {
        if let point, let start = touchStart, !isScrollingMenu,
           abs(point.y - start.y) > Self.scrollSlop || abs(point.x - start.x) > Self.scrollSlop {
            isScrollingMenu = true
        }
        setHovered(isScrollingMenu ? nil : point.flatMap(row(at:)))
    }

    /// Lifts the finger at `point`: runs the row under it, if there is one, and takes the lens away.
    @discardableResult
    public func commit(at point: CGPoint) -> Bool {
        defer { setHovered(nil) }
        guard !isScrollingMenu, let id = row(at: point), let row = rows[id] else { return false }
        Haptics.rowChosen()
        row.action()
        return true
    }

    private func row(at point: CGPoint) -> UUID? {
        let panel = visiblePanelFrame
        guard panel.minX...panel.maxX ~= point.x else { return nil }
        return rows.first { $0.value.isEnabled && $0.value.frame.minY...$0.value.frame.maxY ~= point.y }?.key
    }

    private func setHovered(_ id: UUID?) {
        guard id != hoveredID else { return }
        hoveredID = id
        lensState.setHoveredFrame(id.flatMap { rows[$0]?.frame })
        if id != nil {
            Haptics.selectionChanged()
        }
    }
}

/// Reports a finger that goes down on the footer bar or on its open menu, as it slides and when it lifts. A recogniser
/// on the window sees the touch beside the bar's buttons and the menu's rows without taking it from them.
public struct FooterTouchTracker: UIViewRepresentable {
    public enum Phase: Sendable { case began, moved, ended, cancelled }

    public let isActive: Bool
    public let model: FooterMenuModel
    public let onTouch: (Phase, CGPoint) -> Void

    public init(isActive: Bool, model: FooterMenuModel, onTouch: @escaping (Phase, CGPoint) -> Void) {
        self.isActive = isActive
        self.model = model
        self.onTouch = onTouch
    }

    public func makeUIView(context: Context) -> TrackerView { TrackerView() }

    public func updateUIView(_ view: TrackerView, context: Context) {
        view.isActive = isActive
        view.model = model
        view.onTouch = onTouch
    }

    public final class TrackerView: UIView, UIGestureRecognizerDelegate {
        public var isActive = true
        public var model: FooterMenuModel?
        public var onTouch: (Phase, CGPoint) -> Void = { _, _ in }
        private weak var attachedWindow: UIWindow?
        private lazy var recognizer: UILongPressGestureRecognizer = {
            let r = UILongPressGestureRecognizer(target: self, action: #selector(touched(_:)))
            r.minimumPressDuration = 0
            r.allowableMovement = .greatestFiniteMagnitude
            r.cancelsTouchesInView = false
            r.delaysTouchesBegan = false
            r.delaysTouchesEnded = false
            r.delegate = self
            return r
        }()

        override init(frame: CGRect) {
            super.init(frame: frame)
            isUserInteractionEnabled = false
            backgroundColor = .clear
        }

        required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

        public override func didMoveToWindow() {
            super.didMoveToWindow()
            attachedWindow?.removeGestureRecognizer(recognizer)
            attachedWindow = window
            window?.addGestureRecognizer(recognizer)
        }

        public override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard isActive, let window, let model else { return false }
            let point = gestureRecognizer.location(in: window)
            return model.barFrame.contains(point) || model.visiblePanelFrame.contains(point)
        }

        public func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                                      shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

        @objc private func touched(_ recognizer: UILongPressGestureRecognizer) {
            guard let window else { return }
            let point = recognizer.location(in: window)
            switch recognizer.state {
            case .began: onTouch(.began, point)
            case .changed: onTouch(.moved, point)
            case .ended: onTouch(.ended, point)
            default: onTouch(.cancelled, point)
            }
        }
    }
}
