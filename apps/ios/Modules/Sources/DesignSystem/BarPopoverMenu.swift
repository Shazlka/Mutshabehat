import SwiftUI

/// What a row of a footer menu can do to the menu it sits in.
public struct BarMenuActions {
    /// Closes the menu, then runs `action` once it has gone, so a full-screen cover or a sheet it opens is never
    /// refused for a popover still on its way out.
    public let perform: (@escaping () -> Void) -> Void

    public init(perform: @escaping (@escaping () -> Void) -> Void) {
        self.perform = perform
    }
}

/// The size of a footer menu: wider and taller than the system menu, whose width and rows cannot be changed. Row
/// height and symbol size are the sizes at the default text size; they grow with the user's (the names are `.title3`).
public enum BarMenuMetrics {
    public static let width: CGFloat = 330
    public static let rowHeight: CGFloat = 58
    public static let iconSize: CGFloat = 23
    public static let iconWidth: CGFloat = 34
}

/// One row of a footer menu: the name, and at the other end its symbol, or a check while it is switched on.
public struct BarMenuRow: View {
    public let title: LocalizedStringKey
    public var systemImage: String?
    /// nil for a plain row; true/false for a switch, drawn as a check when on.
    public var isOn: Bool?
    public let action: () -> Void

    public init(_ title: LocalizedStringKey, systemImage: String? = nil, isOn: Bool? = nil, action: @escaping () -> Void) {
        self.title = title
        self.systemImage = systemImage
        self.isOn = isOn
        self.action = action
    }

    @Environment(FooterMenuModel.self) private var model: FooterMenuModel?
    @Environment(\.isEnabled) private var isEnabled
    @State private var id = UUID()
    @ScaledMetric(relativeTo: .title3) private var rowHeight = BarMenuMetrics.rowHeight
    @ScaledMetric(relativeTo: .title3) private var iconWidth = BarMenuMetrics.iconWidth

    public var body: some View {
        HStack(spacing: 14) {
            Text(title)
                .font(.title3.weight(.medium))
                .multilineTextAlignment(.leading)
                .lineLimit(2)
                .minimumScaleFactor(0.85)
            Spacer(minLength: 12)
            Group {
                if let isOn {
                    Image(systemName: "checkmark").opacity(isOn ? 1 : 0)
                } else if let systemImage {
                    Image(systemName: systemImage)
                }
            }
            .scaledFont(size: BarMenuMetrics.iconSize, relativeTo: .title3)
            .frame(width: iconWidth)
        }
        .padding(.horizontal, 22)
        .frame(minHeight: rowHeight)
        .foregroundStyle(isEnabled ? Color.primary : Color.secondary.opacity(0.6))
        .contentShape(Rectangle())
        // The footer's touch tracker finds the row by its frame and runs it when the finger lifts over it, whether the
        // finger came down here or slid up from the bar; the row itself has no gesture, so nothing runs twice.
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { register(frame: $0) }
        .onChange(of: isEnabled) { register(frame: model?.rows[id]?.frame ?? .zero) }
        .onDisappear { model?.unregister(id) }
        // Outside the footer (the side rail's popovers) there is no touch tracker: the row takes the tap itself.
        .onTapGesture { if model == nil, isEnabled { action() } }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityAddTraits(isOn == true ? .isSelected : [])
        .accessibilityAction { if isEnabled { action() } }
    }

    private func register(frame: CGRect) {
        model?.register(id, frame: frame, isEnabled: isEnabled, action: action)
    }
}

/// The rows of a footer menu with a hairline between each.
public struct BarMenuList<Content: View>: View {
    private let content: Content

    public init(@ViewBuilder content: () -> Content) {
        self.content = content()
    }

    public var body: some View {
        Group(subviews: content) { subviews in
            VStack(spacing: 0) {
                ForEach(Array(subviews.enumerated()), id: \.element.id) { index, row in
                    row
                    if index < subviews.count - 1 { Divider().padding(.horizontal, 22) }
                }
            }
        }
        .padding(.vertical, 6)
        .frame(width: BarMenuMetrics.width)
    }
}

/// A footer menu, drawn as Liquid Glass above the item that opened it. It is part of the reader's own view tree, not a
/// popover window, so the glass sees the page behind it, as the footer capsule does: a popover is a window of its own
/// and its glass would have nothing to show. With Reduce Transparency or Increase Contrast the surface is solid.
public struct BarGlassMenu<Content: View>: View {
    /// Where the item that opened the menu is, across the bar.
    public let anchorX: CGFloat
    /// The bar's width and height, and the clear space between the bar and the menu.
    public let barSize: CGSize
    public let gap: CGFloat
    public let close: () -> Void
    private let content: () -> Content

    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(FooterMenuModel.self) private var model: FooterMenuModel?

    public init(
        anchorX: CGFloat,
        barSize: CGSize,
        gap: CGFloat,
        close: @escaping () -> Void,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.anchorX = anchorX
        self.barSize = barSize
        self.gap = gap
        self.close = close
        self.content = content
    }

    private var opaque: Bool { ChromeContrast.prefersOpaque(reduceTransparency: reduceTransparency, contrast: contrast) }

    public var body: some View {
        ZStack(alignment: .bottomLeading) {
            // A tap anywhere above the bar closes the menu and does nothing more, as outside a popover. The bar itself
            // stays free, so a finger that slides along it can move the menu from one item to the next.
            Color.clear
                .frame(width: 4000, height: 4000)
                .contentShape(Rectangle())
                .onTapGesture(perform: close)
                .offset(y: -barSize.height)
                .accessibilityHidden(true)
            ScrollView {
                BarMenuList(content: content)
            }
            .scrollBounceBehavior(.basedOnSize)
            .frame(width: BarMenuMetrics.width)
            .frame(maxHeight: 520)
            .fixedSize(horizontal: false, vertical: true)
            .background { BarMenuSurface(model: model, lensState: model?.lensState, opaque: opaque) }
            .overlay(alignment: .top) {
                if !opaque, let model {
                    BarMenuLens(model: model, lensState: model.lensState)
                }
            }
            .offset(x: originShift, y: -(barSize.height + gap))
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { model?.panelFrame = $0; model?.translation = translation }
            .onDisappear { model?.panelFrame = .zero }
            .transition(reduceMotion ? .opacity
                        : .scale(scale: 0.88, anchor: UnitPoint(x: anchorUnit, y: 1)).combined(with: .opacity))
            .accessibilityAddTraits(.isModal)
            // The panel is modal to VoiceOver, which then cannot reach the bar item that would close it: the escape
            // gesture (a two-finger Z) closes it, as it closes a system menu.
            .accessibilityAction(.escape, close)
        }
        .frame(width: barSize.width, height: barSize.height, alignment: .bottomLeading)
    }

    /// The menu is centred on its item, kept 8 pt inside the screen's sides.
    private var leading: CGFloat {
        min(max(anchorX - BarMenuMetrics.width / 2, 8), barSize.width - BarMenuMetrics.width - 8)
    }

    /// How far the menu is moved on the screen, from the corner layout puts it in (a right-to-left layout mirrors the offset).
    private var translation: CGSize {
        CGSize(width: direction == .rightToLeft ? -originShift : originShift, height: -(barSize.height + gap))
    }

    /// `leading` is measured from the screen's left. The stack's leading edge is its right in a right-to-left layout,
    /// where an offset also runs the other way.
    private var originShift: CGFloat {
        direction == .rightToLeft ? (barSize.width - BarMenuMetrics.width) - leading : leading
    }

    private var anchorUnit: CGFloat { min(max((anchorX - leading) / BarMenuMetrics.width, 0), 1) }
}

@MainActor
private func resolvedLensFrame(model: FooterMenuModel?, hoveredFrame: CGRect?) -> CGRect? {
    guard let model, let hoveredFrame else { return nil }
    let origin = model.visiblePanelFrame
    return hoveredFrame.offsetBy(dx: -origin.minX, dy: -origin.minY)
}

/// The menu's surface, behind its rows: Liquid Glass (the lens is `BarMenuLens`, over the rows).
/// With Reduce Transparency or Increase Contrast it is a solid fill with the lens as a soft fill.
private struct BarMenuSurface: View {
    let model: FooterMenuModel?
    let lensState: FooterMenuLensState?
    /// Reduce Transparency or Increase Contrast: a solid fill with a hairline edge, and the lens as a soft fill.
    var opaque = false
    private let shape = RoundedRectangle(cornerRadius: 30, style: .continuous)
    private let lensShape = RoundedRectangle(cornerRadius: 22, style: .continuous)
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if !opaque {
            Color.clear.glassEffect(.regular, in: shape)
        } else {
            let lens = resolvedLensFrame(model: model, hoveredFrame: lensState?.hoveredFrame)
            ZStack(alignment: .top) {
                surface
                    .shadow(color: .black.opacity(0.18), radius: 14, y: 4)
                if let lens {
                    lensShape.fill(.primary.opacity(0.10))
                        .frame(width: BarMenuMetrics.width - 16, height: lens.height)
                        .offset(y: lens.minY)
                        .transition(.opacity)
                }
            }
            // The lens glides to the next row without overshooting it; with Reduce Motion it moves at once.
            .animation(reduceMotion ? nil : .stateChange, value: lens)
        }
    }
}

extension BarMenuSurface {
    @ViewBuilder fileprivate var surface: some View {
        if opaque {
            shape.fill(Color(uiColor: .secondarySystemBackground))
                .overlay(shape.strokeBorder(Color(uiColor: .separator), lineWidth: ChromeContrast.separatorWidth))
        } else {
            shape.fill(.regularMaterial)
                .overlay(shape.strokeBorder(.primary.opacity(0.12), lineWidth: 0.5))
        }
    }
}

/// The lens under the row the finger is over, as in the system tab bar: untinted Liquid Glass drawn over the rows, so it
/// refracts the row it sits on instead of painting it, and glides to the next row with the finger.
private struct BarMenuLens: View {
    let model: FooterMenuModel
    let lensState: FooterMenuLensState
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let frame = resolvedLensFrame(model: model, hoveredFrame: lensState.hoveredFrame)
        ZStack(alignment: .top) {
            if let frame {
                Color.clear
                    .frame(width: BarMenuMetrics.width - 12, height: frame.height)
                    .glassEffect(.clear, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
                    .offset(y: frame.minY)
                    .transition(reduceMotion ? .opacity : .scale(scale: 0.9).combined(with: .opacity))
            }
        }
        .animation(reduceMotion ? nil : .stateChange, value: frame)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
