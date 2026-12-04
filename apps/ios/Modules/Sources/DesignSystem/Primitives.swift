import SwiftUI
import UIKit

// MARK: - AdaptiveSurfacePolicy & Adaptive Surfaces

/// When a floating or bar surface must stop being translucent. Reduce Transparency and Increase Contrast both ask
/// for text that never sits on a blurred, varying backdrop, so the surface turns into an opaque fill with a hairline.
public enum AdaptiveSurfacePolicy: Sendable {
    public static func usesOpaqueFill(reduceTransparency: Bool, increasedContrast: Bool) -> Bool {
        reduceTransparency || increasedContrast
    }
}

private struct AdaptiveSurfaceModifier<S: InsettableShape>: ViewModifier {
    let shape: S
    let glassAllowed: Bool
    let shadowed: Bool

    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.colorSchemeContrast) private var contrast

    func body(content: Content) -> some View {
        if AdaptiveSurfacePolicy.usesOpaqueFill(reduceTransparency: reduceTransparency,
                                                increasedContrast: contrast == .increased) {
            content
                .background(Color(uiColor: .secondarySystemBackground), in: shape)
                .overlay(shape.strokeBorder(Color(uiColor: .separator), lineWidth: 0.5))
        } else if glassAllowed {
            content.glassEffect(.regular, in: shape)
        } else if shadowed {
            content
                .background(.thickMaterial, in: shape)
                .overlay(shape.strokeBorder(Color.primary.opacity(0.12), lineWidth: 0.5))
                .shadow(color: .black.opacity(0.12), radius: 8, y: 2)
        } else {
            content.background(.regularMaterial, in: shape)
        }
    }
}

public extension View {
    /// A material (Liquid Glass when `glass` is true) normally; an opaque `secondarySystemBackground`
    /// fill with a 0.5 pt separator stroke when Reduce Transparency or Increase Contrast is on.
    /// `shadowed` adds the floating-pill hairline and shadow to the material used when `glass` is false.
    func adaptiveSurface<S: InsettableShape>(in shape: S, glass: Bool = true, shadowed: Bool = false) -> some View {
        modifier(AdaptiveSurfaceModifier(shape: shape, glassAllowed: glass, shadowed: shadowed))
    }
}

/// The backing of a full-width bar (no shape of its own): transparent (its controls are glass),
/// opaque with a hairline on top when transparency is reduced.
private struct AdaptiveBarBackground: ViewModifier {
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.colorSchemeContrast) private var contrast

    func body(content: Content) -> some View {
        if AdaptiveSurfacePolicy.usesOpaqueFill(reduceTransparency: reduceTransparency,
                                                increasedContrast: contrast == .increased) {
            content
                .background(Color(uiColor: .secondarySystemBackground))
                .overlay(alignment: .top) {
                    Rectangle().fill(Color(uiColor: .separator)).frame(height: 0.5)
                }
        } else {
            content
        }
    }
}

public extension View {
    func adaptiveBarBackground() -> some View {
        modifier(AdaptiveBarBackground())
    }
}

// MARK: - AppCard

/// The one card surface of the app's chrome (statistics, memorization): a 16 pt continuous rounded rectangle on
/// the grouped secondary background. A `secondary.opacity(0.1)` fill has no fixed colour (it takes whatever sits
/// behind it), so it vanishes on some backgrounds; this one is a real system colour, plus a hairline border when
/// the user asks for increased contrast.
private struct AppCardModifier: ViewModifier {
    @Environment(\.colorSchemeContrast) private var contrast

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: 16, style: .continuous)
        content
            .background(Color(uiColor: .secondarySystemGroupedBackground), in: shape)
            .overlay {
                if contrast == .increased {
                    shape.strokeBorder(Color(uiColor: .separator), lineWidth: 0.5)
                }
            }
    }
}

public extension View {
    /// Draws this view on the app's card surface. Apply after the padding that should sit inside the card.
    func appCard() -> some View {
        modifier(AppCardModifier())
    }
}

// MARK: - FilterChip

/// The capsule used for one-of-many filters (surah progress, durations, search variants): filled when
/// selected, a quiet fill otherwise. The visible capsule stays compact; the tap area is 44 pt tall.
public struct FilterChip<Label: View>: View {
    public let isSelected: Bool
    public var unselectedFill: Color
    /// The fill while selected; the app's progress green unless a chip stands for a colour of its own.
    public var selectedFill: Color
    public let action: () -> Void
    private let label: Label

    public init(
        isSelected: Bool,
        unselectedFill: Color = Color(uiColor: .tertiarySystemFill),
        selectedFill: Color = .progressFill,
        action: @escaping () -> Void,
        @ViewBuilder label: () -> Label
    ) {
        self.isSelected = isSelected
        self.unselectedFill = unselectedFill
        self.selectedFill = selectedFill
        self.action = action
        self.label = label()
    }

    public var body: some View {
        Button(action: action) {
            label
                .font(.caption.bold())
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(isSelected ? selectedFill : unselectedFill, in: Capsule())
                .foregroundStyle(isSelected ? selectedLabel : Color.primary)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(FilterChipButtonStyle())
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    /// White on the app's own fills; black on a light reader colour, where white would not read.
    private var selectedLabel: Color {
        Self.resolvedSelectedLabel(for: selectedFill)
    }

    private nonisolated static func resolvedSelectedLabel(for fill: Color) -> Color {
        let uiFill = UIColor(fill)
        return Color(uiColor: UIColor { traitCollection in
            UIColor.chipLabel(on: uiFill.resolvedColor(with: traitCollection))
        })
    }
}

private struct FilterChipButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .opacity(configuration.isPressed ? 0.72 : 1.0)
            .scaleEffect(configuration.isPressed ? 0.96 : 1.0)
            .animation(.easeOut(duration: 0.1), value: configuration.isPressed)
    }
}

// MARK: - FlowLayout

/// Wraps its children onto as many rows as they need (reader pills).
public struct FlowLayout: Layout {
    public var spacing: CGFloat

    public init(spacing: CGFloat = 6) {
        self.spacing = spacing
    }

    public func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(subviews, width: proposal.width ?? .infinity)
        let height = rows.map(\.height).reduce(0, +) + spacing * CGFloat(max(rows.count - 1, 0))
        return CGSize(width: proposal.width ?? rows.map(\.width).max() ?? 0, height: height)
    }

    public func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(subviews, width: bounds.width) {
            // Laid out leading to trailing; SwiftUI mirrors a custom Layout in a right-to-left environment.
            var x = bounds.minX
            for index in row.indices {
                let size = subviews[index].sizeThatFits(.unspecified)
                subviews[index].place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + spacing
        }
    }

    private struct Row { var indices: [Int] = []; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> [Row] {
        var rows: [Row] = [Row()]
        for index in subviews.indices {
            let size = subviews[index].sizeThatFits(.unspecified)
            if !rows[rows.count - 1].indices.isEmpty, rows[rows.count - 1].width + spacing + size.width > width {
                rows.append(Row())
            }
            var row = rows[rows.count - 1]
            row.width += (row.indices.isEmpty ? 0 : spacing) + size.width
            row.height = max(row.height, size.height)
            row.indices.append(index)
            rows[rows.count - 1] = row
        }
        return rows
    }
}

// MARK: - MinimumHitTarget

public extension View {
    /// Gives a small icon button the 44×44 pt tap area the Human Interface Guidelines ask for, without changing how
    /// the icon looks (the same pattern as the Mutoon clear button: a 44 pt frame and a rectangular content shape).
    ///
    /// `overhang` keeps a compact row from growing: that many points of the extra height are taken back from the
    /// layout with negative padding, so the tap area spills above and below the row instead of making it taller.
    /// Use it where the button appears and disappears inside a field (a clear button), so the field does not jump.
    func minimumHitTarget(overhang: CGFloat = 0) -> some View {
        frame(minWidth: 44, minHeight: 44)
            .contentShape(Rectangle())
            .padding(.vertical, -overhang)
    }
}

// MARK: - Motion

public extension Animation {
    /// A change that moves or resizes something: 220 ms, ease-out (quart), no bounce.
    static let stateChange = Animation.timingCurve(0.25, 1, 0.5, 1, duration: 0.22)
}

/// `withAnimation`, except that with Reduce Motion on, changes that move things happen at once.
/// Colour and opacity changes can keep using `withAnimation`: Reduce Motion is about movement.
@discardableResult
public func withMotion<Result>(_ animation: Animation = .stateChange, _ body: () throws -> Result) rethrows -> Result {
    // Called from view code, which runs on the main thread; the accessibility flag is main-actor isolated.
    let reduceMotion = MainActor.assumeIsolated { UIAccessibility.isReduceMotionEnabled }
    return try withAnimation(reduceMotion ? nil : animation, body)
}

// MARK: - ScaledFont

/// A system font at a display size (an icon, a large number) that still follows the user's text
/// size. Text styles (`.body`, `.caption`…) already scale; use this only for sizes no style covers.
private struct ScaledSystemFont: ViewModifier {
    @ScaledMetric private var size: CGFloat
    private let weight: Font.Weight
    private let design: Font.Design

    init(size: CGFloat, weight: Font.Weight, design: Font.Design, relativeTo style: Font.TextStyle) {
        _size = ScaledMetric(wrappedValue: size, relativeTo: style)
        self.weight = weight
        self.design = design
    }

    func body(content: Content) -> some View {
        content.font(.system(size: size, weight: weight, design: design))
    }
}

public extension View {
    func scaledFont(size: CGFloat, weight: Font.Weight = .regular, design: Font.Design = .default,
                    relativeTo style: Font.TextStyle = .largeTitle) -> some View {
        modifier(ScaledSystemFont(size: size, weight: weight, design: design, relativeTo: style))
    }
}

// MARK: - ChromeContrast

/// When the reader's chrome (bars, chips, the footer menu) should be drawn as an opaque fill with a hairline edge
/// instead of glass or a translucent wash: the user asked for less transparency, or for more contrast. Never applied
/// to the Mushaf page itself.
public enum ChromeContrast: Sendable {
    public static func prefersOpaque(reduceTransparency: Bool, contrast: ColorSchemeContrast) -> Bool {
        reduceTransparency || contrast == .increased
    }

    /// The width of the edge an opaque surface gets.
    public static let separatorWidth: CGFloat = 0.5
}
