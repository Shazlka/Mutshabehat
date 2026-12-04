import DesignSystem
import MushafCore
import SwiftUI

/// A thin bar showing how a page's ayat split across the four statuses (by their share of the page),
/// ordered from mastered to not memorized.
public struct MemorizationMixBar: View {
    public let fractions: [MemorizationStatus: Double]
    public var height: CGFloat

    private static let order: [MemorizationStatus] = [.mastered, .memorizedWithErrors, .needsMushaf, .notMemorized]

    public init(fractions: [MemorizationStatus: Double], height: CGFloat = 2) {
        self.fractions = fractions
        self.height = height
    }

    public var body: some View {
        GeometryReader { proxy in
            HStack(spacing: 0) {
                ForEach(Self.order, id: \.self) { status in
                    let share = max(0, fractions[status] ?? 0)
                    Rectangle()
                        .fill(MemorizationTheme.color(status).opacity(status == .notMemorized ? 0.35 : 0.9))
                        .frame(width: proxy.size.width * share)
                }
            }
        }
        .frame(height: height)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }
}
