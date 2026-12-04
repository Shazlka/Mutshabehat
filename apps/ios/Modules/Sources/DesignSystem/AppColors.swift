import Foundation
import MushafCore
import os
import SwiftUI
import UIKit

// Semantic colours for the app's chrome (statistics, memorization, Mutshabehat, settings).
// The Mushaf page keeps its own palette in `MushafAppearance`, and Qiraat colours come from the web.
//
// Every text colour here measures at least 4.5:1 (WCAG AA) on the system backgrounds of its mode and
// on an 18% wash of itself; the system `.green` / `.orange` measure about 2.2:1 on white.

// MARK: - Bounded Lock-Protected Color & WCAG Cache

struct RGBAComponents: Hashable, Sendable {
    let red: CGFloat
    let green: CGFloat
    let blue: CGFloat
    let alpha: CGFloat

    init(red: CGFloat, green: CGFloat, blue: CGFloat, alpha: CGFloat) {
        self.red = red
        self.green = green
        self.blue = blue
        self.alpha = alpha
    }

    init?(_ color: UIColor) {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        guard color.getRed(&r, green: &g, blue: &b, alpha: &a) else { return nil }
        self.red = r
        self.green = g
        self.blue = b
        self.alpha = a
    }

    var uiColor: UIColor {
        UIColor(red: red, green: green, blue: blue, alpha: alpha)
    }
}

final class DesignColorCache: Sendable {
    static let shared = DesignColorCache(capacity: 512)

    enum CacheKey: Hashable, Sendable {
        case hexColor(String)
        case qiraatHex(String)
        case readable(color: RGBAComponents, background: RGBAComponents, isDark: Bool, minimumContrast: CGFloat)
        case qiraatGlyph(color: RGBAComponents, appearance: MushafAppearance, style: Int, tint: QiraatColor?)
        case qiraatMark(hex: String, appearance: MushafAppearance, style: Int, tint: QiraatColor?)
        case qiraatCardText(hex: String, style: Int)
        case bookmarkRibbon(appearance: MushafAppearance, isDark: Bool, tint: QiraatColor?)
    }

    private struct BoundedStore: Sendable {
        let capacity: Int
        var entries: [CacheKey: RGBAComponents] = [:]
        var order: [CacheKey] = []
        var head: Int = 0

        init(capacity: Int) {
            self.capacity = capacity
        }

        mutating func get(_ key: CacheKey) -> RGBAComponents? {
            entries[key]
        }

        mutating func set(_ value: RGBAComponents, for key: CacheKey) {
            if entries[key] != nil {
                entries[key] = value
                return
            }
            while entries.count >= capacity, head < order.count {
                let evicted = order[head]
                head += 1
                entries.removeValue(forKey: evicted)
            }
            if head > capacity, head >= order.count / 2 {
                order.removeFirst(head)
                head = 0
            }
            entries[key] = value
            order.append(key)
        }

        mutating func removeAll() {
            entries.removeAll(keepingCapacity: false)
            order.removeAll(keepingCapacity: false)
            head = 0
        }
    }

    private let lock: OSAllocatedUnfairLock<BoundedStore>
    private nonisolated(unsafe) let memoryWarningObserver: NSObjectProtocol

    private init(capacity: Int) {
        let lock = OSAllocatedUnfairLock(initialState: BoundedStore(capacity: capacity))
        self.lock = lock
        self.memoryWarningObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: nil
        ) { _ in
            lock.withLock { $0.removeAll() }
        }
    }

    deinit {
        NotificationCenter.default.removeObserver(memoryWarningObserver)
    }

    func getOrInsert(_ key: CacheKey, compute: () -> RGBAComponents) -> RGBAComponents {
        if let cached = lock.withLock({ $0.get(key) }) {
            return cached
        }
        let computed = compute()
        lock.withLock { $0.set(computed, for: key) }
        return computed
    }

    func removeAll() {
        lock.withLock { $0.removeAll() }
    }

    var count: Int {
        lock.withLock { $0.entries.count }
    }
}

// MARK: - UIColor Primitives & WCAG Helpers

public extension UIColor {
    /// `0xRRGGBB` in light mode, another in dark mode.
    static func dynamic(light: UInt32, dark: UInt32) -> UIColor {
        UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: dark) : UIColor(rgb: light) }
    }

    convenience init(rgb: UInt32) {
        self.init(red: CGFloat((rgb >> 16) & 0xFF) / 255,
                  green: CGFloat((rgb >> 8) & 0xFF) / 255,
                  blue: CGFloat(rgb & 0xFF) / 255,
                  alpha: 1)
    }

    /// A web "#RRGGBB" colour; ink if it does not parse.
    convenience init(qiraatHex hex: String) {
        let rgba = DesignColorCache.shared.getOrInsert(.qiraatHex(hex)) {
            let c = QiraatColor(hex: hex) ?? QiraatColor(red: 0.09, green: 0.09, blue: 0.09)
            return RGBAComponents(red: c.red, green: c.green, blue: c.blue, alpha: 1)
        }
        self.init(red: rgba.red, green: rgba.green, blue: rgba.blue, alpha: rgba.alpha)
    }

    /// WCAG relative luminance.
    var relativeLuminance: CGFloat {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        getRed(&r, green: &g, blue: &b, alpha: &a)
        func channel(_ c: CGFloat) -> CGFloat { c <= 0.03928 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    func contrast(with other: UIColor) -> CGFloat {
        let l1 = relativeLuminance, l2 = other.relativeLuminance
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /// This colour, darkened (light mode) or lightened (dark mode) only as much as it takes to read as
    /// text on the system background: for colours the user picks, such as a Mutshabehat group's.
    func readable(minimumContrast: CGFloat = 4.5) -> UIColor {
        UIColor { traits in
            let dark = traits.userInterfaceStyle == .dark
            let background = UIColor.secondarySystemGroupedBackground.resolvedColor(with: traits)
            let resolvedSelf = self.resolvedColor(with: traits)
            guard let selfRGBA = RGBAComponents(resolvedSelf),
                  let bgRGBA = RGBAComponents(background) else {
                return Self.computeReadable(color: resolvedSelf, background: background, dark: dark, minimumContrast: minimumContrast)
            }
            let key = DesignColorCache.CacheKey.readable(
                color: selfRGBA,
                background: bgRGBA,
                isDark: dark,
                minimumContrast: minimumContrast
            )
            let cached = DesignColorCache.shared.getOrInsert(key) {
                let adjusted = Self.computeReadable(
                    color: resolvedSelf,
                    background: background,
                    dark: dark,
                    minimumContrast: minimumContrast
                )
                return RGBAComponents(adjusted) ?? selfRGBA
            }
            return cached.uiColor
        }
    }

    private static func computeReadable(color initialColor: UIColor, background: UIColor, dark: Bool, minimumContrast: CGFloat) -> UIColor {
        let target: UIColor = dark ? .white : .black
        var color = initialColor
        var step = 0
        while color.contrast(with: background) < minimumContrast, step < 20 {
            color = color.mixed(with: target, amount: 0.08)
            step += 1
        }
        return color
    }

    /// The label for text on a filled shape: white while it reads at 4.5:1 or more, black otherwise. Black, not a
    /// tinted ink: on fills of middle lightness (about 0.18 luminance) only pure black or white still reaches 4.5:1.
    static func chipLabel(on fill: UIColor) -> UIColor {
        UIColor.white.contrast(with: fill) >= 4.5 ? .white : .black
    }

    func mixed(with other: UIColor, amount: CGFloat) -> UIColor {
        var r1: CGFloat = 0, g1: CGFloat = 0, b1: CGFloat = 0, a1: CGFloat = 0
        var r2: CGFloat = 0, g2: CGFloat = 0, b2: CGFloat = 0, a2: CGFloat = 0
        getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        other.getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        return UIColor(red: r1 + (r2 - r1) * amount, green: g1 + (g2 - g1) * amount,
                       blue: b1 + (b2 - b1) * amount, alpha: a1)
    }
}

// MARK: - Mushaf Colors

public extension UIColor {
    static let mushafPaper = UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 0.11, green: 0.105, blue: 0.09, alpha: 1)
            : UIColor(red: 1, green: 0.992, blue: 0.965, alpha: 1)
    }

    static let mushafInk = UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 0.92, green: 0.91, blue: 0.86, alpha: 1)
            : UIColor(red: 0.09, green: 0.09, blue: 0.09, alpha: 1)
    }

    static let mushafGold = UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 0.78, green: 0.67, blue: 0.38, alpha: 1)
            : UIColor(red: 0.604, green: 0.482, blue: 0.208, alpha: 1)
    }

    static let mushafBrown = UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 0.82, green: 0.74, blue: 0.55, alpha: 1)
            : UIColor(red: 0.349, green: 0.275, blue: 0.114, alpha: 1)
    }
}

// MARK: - Color Hex Extensions

public extension Color {
    init(hex: String) {
        let rgba = DesignColorCache.shared.getOrInsert(.hexColor(hex)) {
            let trimmed = hex.trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
            var int: UInt64 = 0
            Scanner(string: trimmed).scanHexInt64(&int)
            let a, r, g, b: UInt64
            switch trimmed.count {
            case 3: // RGB (12-bit)
                (a, r, g, b) = (255, (int >> 8) * 17, (int >> 4 & 0xF) * 17, (int & 0xF) * 17)
            case 6: // RGB (24-bit)
                (a, r, g, b) = (255, int >> 16, int >> 8 & 0xFF, int & 0xFF)
            case 8: // ARGB (32-bit)
                (a, r, g, b) = (int >> 24, int >> 16 & 0xFF, int >> 8 & 0xFF, int & 0xFF)
            default:
                (a, r, g, b) = (255, 85, 185, 79)
            }
            return RGBAComponents(
                red: CGFloat(r) / 255,
                green: CGFloat(g) / 255,
                blue: CGFloat(b) / 255,
                alpha: CGFloat(a) / 255
            )
        }
        self.init(
            .sRGB,
            red: Double(rgba.red),
            green: Double(rgba.green),
            blue: Double(rgba.blue),
            opacity: Double(rgba.alpha)
        )
    }

    init(qiraatHex hex: String) {
        self.init(uiColor: UIColor(qiraatHex: hex))
    }
}

// MARK: - App Semantic Palette

/// Declared on `ShapeStyle where Self == Color` (not on `Color`) so both `Color.progress` and the
/// shorthand `.foregroundStyle(.progress)` resolve without ambiguity.
public extension ShapeStyle where Self == Color {
    /// Reading progress and completion: text, icons, rings.
    static var progress: Color { AppPalette.progress }
    /// The "on" colour of every switch in the app, so no two switches differ.
    static var switchOn: Color { Color(uiColor: .systemGreen) }
    /// A filled progress shape that carries white content (a check, a selected chip's label).
    static var progressFill: Color { AppPalette.progressFill }
    /// Something to look at but not an error: a disconnected sync, a remaining count, undo.
    static var caution: Color { AppPalette.caution }
    /// A filled caution shape that carries white content.
    static var cautionFill: Color { AppPalette.cautionFill }
    /// Neutral information: page counts, time read.
    static var info: Color { AppPalette.info }
    /// A second, quieter category: khatmas, recitation from memory, automated groups.
    static var insight: Color { AppPalette.insight }
    /// The favourite star.
    static var favorite: Color { AppPalette.favorite }
    /// Errors and destructive actions.
    static var danger: Color { AppPalette.danger }
}

private enum AppPalette {
    static let progress = Color(uiColor: .dynamic(light: 0x1A7340, dark: 0x5FD38D))
    static let progressFill = Color(uiColor: .dynamic(light: 0x1A7340, dark: 0x23854D))
    static let caution = Color(uiColor: .dynamic(light: 0xA14D07, dark: 0xF7A65E))
    static let cautionFill = Color(uiColor: .dynamic(light: 0xA14D07, dark: 0xA8530C))
    static let info = Color(uiColor: .dynamic(light: 0x1B5FC1, dark: 0x80B4FF))
    static let insight = Color(uiColor: .dynamic(light: 0x6A3DB0, dark: 0xC3A5F7))
    static let favorite = Color(uiColor: .dynamic(light: 0x8F6A00, dark: 0xF2C94C))
    static let danger = Color(uiColor: .dynamic(light: 0xB4232A, dark: 0xFF8A8A))
}

// MARK: - Qiraat detail sheet

/// Colours of the Qiraat detail sheet. Reader and ruling colours come from the data and are not here.
/// Every text/background pair below measures at least 4.5:1 in light and dark (`QiraatContrastTests`).
/// The sheet sits on `UIColor.mushafPaper`; its cards sit on `qiraatCardFill`.
public enum QiraatPalette: Sendable {
    /// A variant or ruling card.
    public static let cardFill = UIColor.dynamic(light: 0xFFFEFA, dark: 0x27241E)
    /// The outline of a card and of a hint.
    public static let cardStroke = UIColor.dynamic(light: 0xD9C99B, dark: 0x5A5036)
    /// The differing reading, set large on a variant card.
    public static let variantInk = UIColor.dynamic(light: 0x7A1F1A, dark: 0xF2A9A1)
    /// A kind or wajh badge, the «ذو وجهين» note, the first-use hint.
    public static let badgeInk = UIColor.dynamic(light: 0x6B4A00, dark: 0xF0D58A)
    public static let badgeFill = UIColor.dynamic(light: 0xF1E2B6, dark: 0x4A3A12)
    /// The «تحتاج مراجعة يدوية» badge.
    public static let reviewInk = UIColor.dynamic(light: 0x8A2F10, dark: 0xFFC1A8)
    public static let reviewFill = UIColor.dynamic(light: 0xF7D2C4, dark: 0x5C2616)
    /// Text on a data colour (a ruling category, a reader dot): light or dark, whichever reads better.
    public static let onFillLight = UIColor(rgb: 0xFFFFFF)
    public static let onFillDark = UIColor(rgb: 0x16110A)
}

public extension UIColor {
    /// The colour a Qiraat-marked word is drawn in: the data's colour as the web gives it while it reads at 3:1 on the
    /// page (WCAG large text; the glyphs are well over 18 pt), otherwise moved toward the page's ink only that far
    /// (the web's gold #CA8A04 is 2.9:1 on the cream page, its violet #7C3AED 3.0:1 on the dark one).
    /// `tint` is the chosen reader's page wash: the 3:1 is measured on the washed paper the word is drawn on.
    static func qiraatGlyph(_ color: UIColor, appearance: MushafAppearance, traits: UITraitCollection,
                            tint: QiraatColor? = nil) -> UIColor {
        let resolved = color.resolvedColor(with: traits)
        guard let rgba = RGBAComponents(resolved) else {
            return computeQiraatGlyph(resolved, appearance: appearance, traits: traits, tint: tint)
        }
        let key = DesignColorCache.CacheKey.qiraatGlyph(
            color: rgba,
            appearance: appearance,
            style: traits.userInterfaceStyle.rawValue,
            tint: tint
        )
        let cached = DesignColorCache.shared.getOrInsert(key) {
            let result = computeQiraatGlyph(resolved, appearance: appearance, traits: traits, tint: tint)
            return RGBAComponents(result) ?? rgba
        }
        return cached.uiColor
    }

    private static func computeQiraatGlyph(_ color: UIColor, appearance: MushafAppearance, traits: UITraitCollection,
                                           tint: QiraatColor?) -> UIColor {
        let paper = appearance.paper(for: traits, tint: tint), ink = appearance.ink(for: traits)
        var glyph = color
        var step = 0
        while glyph.contrast(with: paper) < 3, step < 20 {
            glyph = glyph.mixed(with: ink, amount: 0.06)
            step += 1
        }
        return glyph
    }

    /// The colour of a Qiraat mark on the page (the underline, dotted line and dots): the data's colour held to the same
    /// 3:1 as the word's own glyph, so the cue that says which reader a word belongs to is as visible as the word.
    static func qiraatMark(hex: String, appearance: MushafAppearance, traits: UITraitCollection,
                           tint: QiraatColor? = nil) -> UIColor {
        let key = DesignColorCache.CacheKey.qiraatMark(
            hex: hex,
            appearance: appearance,
            style: traits.userInterfaceStyle.rawValue,
            tint: tint
        )
        let cached = DesignColorCache.shared.getOrInsert(key) {
            let result = qiraatGlyph(UIColor(qiraatHex: hex), appearance: appearance, traits: traits, tint: tint)
            return RGBAComponents(result) ?? RGBAComponents(red: 0.09, green: 0.09, blue: 0.09, alpha: 1)
        }
        return cached.uiColor
    }

    /// A data colour used as large text on a Qiraat card: moved toward the page ink only until it reads 3:1 on the card
    /// (WCAG large text), so the ruling word keeps its category hue as far as it can.
    static func qiraatCardText(hex: String, traits: UITraitCollection) -> UIColor {
        let key = DesignColorCache.CacheKey.qiraatCardText(
            hex: hex,
            style: traits.userInterfaceStyle.rawValue
        )
        let cached = DesignColorCache.shared.getOrInsert(key) {
            let card = QiraatPalette.cardFill.resolvedColor(with: traits)
            let ink = UIColor.mushafInk.resolvedColor(with: traits)
            var color = UIColor(qiraatHex: hex)
            var step = 0
            while color.contrast(with: card) < 3, step < 20 {
                color = color.mixed(with: ink, amount: 0.06)
                step += 1
            }
            return RGBAComponents(color) ?? RGBAComponents(red: 0.09, green: 0.09, blue: 0.09, alpha: 1)
        }
        return cached.uiColor
    }

    /// The ink for text drawn on `fill` (a colour that does not change with the mode).
    static func qiraatInk(onFill fill: UIColor) -> UIColor {
        let light = QiraatPalette.onFillLight, dark = QiraatPalette.onFillDark
        return light.contrast(with: fill) >= dark.contrast(with: fill) ? light : dark
    }
}

public extension ShapeStyle where Self == Color {
    static var qiraatCardFill: Color { Color(uiColor: QiraatPalette.cardFill) }
    static var qiraatCardStroke: Color { Color(uiColor: QiraatPalette.cardStroke) }
    static var qiraatVariantInk: Color { Color(uiColor: QiraatPalette.variantInk) }
    static var qiraatBadgeInk: Color { Color(uiColor: QiraatPalette.badgeInk) }
    static var qiraatBadgeFill: Color { Color(uiColor: QiraatPalette.badgeFill) }
    static var qiraatReviewInk: Color { Color(uiColor: QiraatPalette.reviewInk) }
    static var qiraatReviewFill: Color { Color(uiColor: QiraatPalette.reviewFill) }
}
