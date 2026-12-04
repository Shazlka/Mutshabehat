import AppFoundation
import MushafCore
import SwiftUI
import UIKit
import XCTest
@testable import DesignSystem

final class DesignSystemTests: XCTestCase {
    func testWCAGReadableAndQiraatGlyphCaching() {
        let lightTraits = UITraitCollection(userInterfaceStyle: .light)
        let darkTraits = UITraitCollection(userInterfaceStyle: .dark)

        let rawGold = UIColor(qiraatHex: "#CA8A04")
        let adjustedLight1 = UIColor.qiraatGlyph(rawGold, appearance: .light, traits: lightTraits, tint: nil)
        let adjustedLight2 = UIColor.qiraatGlyph(rawGold, appearance: .light, traits: lightTraits, tint: nil)
        XCTAssertEqual(adjustedLight1.cgColor.components, adjustedLight2.cgColor.components)
        XCTAssertGreaterThanOrEqual(
            adjustedLight1.contrast(with: MushafAppearance.light.paper(for: lightTraits, tint: nil)),
            2.99
        )

        let adjustedDark = UIColor.qiraatGlyph(UIColor(qiraatHex: "#7C3AED"), appearance: .dark, traits: darkTraits, tint: nil)
        XCTAssertGreaterThanOrEqual(
            adjustedDark.contrast(with: MushafAppearance.dark.paper(for: darkTraits, tint: nil)),
            2.99
        )

        let readableSample = UIColor(rgb: 0xD0D000).readable(minimumContrast: 4.5).resolvedColor(with: lightTraits)
        let bg = UIColor.secondarySystemGroupedBackground.resolvedColor(with: lightTraits)
        XCTAssertGreaterThanOrEqual(readableSample.contrast(with: bg), 4.49)
    }

    func testColorHexParsingEdgeCases() {
        let invalid = UIColor(qiraatHex: "not-a-color")
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        invalid.getRed(&r, green: &g, blue: &b, alpha: &a)
        XCTAssertEqual(r, 0.09, accuracy: 0.01)
        XCTAssertEqual(a, 1.0, accuracy: 0.01)

        _ = Color(hex: "#00AABB")
        _ = Color(hex: "invalid")
    }

    func testMushafAppearanceRibbonContrast() {
        let lightTraits = UITraitCollection(userInterfaceStyle: .light)
        let ribbon = MushafAppearance.light.bookmarkRibbon(for: lightTraits, tint: nil)
        XCTAssertGreaterThanOrEqual(ribbon.contrast(with: MushafAppearance.light.paper(for: lightTraits, tint: nil)), 3.0)
        XCTAssertEqual(MushafAppearance.system.desk(for: lightTraits), MushafAppearance.system.paper(for: lightTraits))
    }

    func testMemorizationThemeFormattingAndMilestones() {
        XCTAssertEqual(MemorizationTheme.number(1234, language: .arabic), "١٬٢٣٤")
        XCTAssertEqual(MemorizationTheme.number(1234, language: .english), "1,234")
        XCTAssertEqual(MemorizationTheme.percent(38.7, language: .arabic), "٣٨٫٧٪")
        XCTAssertEqual(MemorizationTheme.percent(38.7, language: .english), "38.7%")
        XCTAssertEqual(MemorizationTheme.decimal(245.3, language: .arabic), "٢٤٥٫٣")

        let milestone = MilestoneText.describe(.surahCompleted(2), language: .arabic) { $0 == 2 ? "البقرة" : nil }
        XCTAssertEqual(milestone, "أتممت حفظ سورة البقرة")
    }

    @MainActor
    func testFooterMenuModelTracksHoveredLensFrame() {
        let model = FooterMenuModel()
        let id = UUID()
        var fired = false
        model.panelFrame = CGRect(x: 10, y: 100, width: 330, height: 180)
        model.translation = .zero
        model.register(id, frame: CGRect(x: 10, y: 120, width: 330, height: 58), isEnabled: true) {
            fired = true
        }
        model.hover(at: CGPoint(x: 50, y: 140))
        XCTAssertEqual(model.hoveredFrame, CGRect(x: 10, y: 120, width: 330, height: 58))
        XCTAssertEqual(model.lensState.hoveredFrame, model.hoveredFrame)

        XCTAssertTrue(model.commit(at: CGPoint(x: 50, y: 140)))
        XCTAssertTrue(fired)
        XCTAssertNil(model.hoveredFrame)
    }
}
