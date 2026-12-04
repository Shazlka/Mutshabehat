import AppFoundation
import MushafCore
import SwiftUI
import UIKit

/// The look and wording of memorization: a restrained palette that never competes with the Qiraat reader
/// colours, one shape per status (so nothing depends on colour alone) and the Arabic/English labels.
public enum MemorizationTheme {
    private static let masteredColor = UIColor.dynamic(light: 0x1A6B4A, dark: 0x6BBD8F)
    private static let errorsColor = UIColor.dynamic(light: 0x804F05, dark: 0xE0B359)
    private static let needsMushafColor = UIColor.dynamic(light: 0x54697A, dark: 0x9EB0C2)
    private static let notMemorizedColor = UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.62, alpha: 1) : UIColor(white: 0.36, alpha: 1) }

    public static func uiColor(_ status: MemorizationStatus) -> UIColor {
        switch status {
        case .mastered:
            UIColor { $0.userInterfaceStyle == .dark ? UIColor(red: 0.42, green: 0.74, blue: 0.56, alpha: 1)
                                                      : UIColor(red: 0.10, green: 0.42, blue: 0.29, alpha: 1) }
        case .memorizedWithErrors:
            UIColor { $0.userInterfaceStyle == .dark ? UIColor(red: 0.88, green: 0.70, blue: 0.35, alpha: 1)
                                                      : UIColor(red: 0.50, green: 0.31, blue: 0.02, alpha: 1) }
        case .needsMushaf:
            UIColor { $0.userInterfaceStyle == .dark ? UIColor(red: 0.62, green: 0.69, blue: 0.76, alpha: 1)
                                                      : UIColor(red: 0.33, green: 0.41, blue: 0.48, alpha: 1) }
        case .notMemorized:
            notMemorizedColor
        }
    }

    public static func color(_ status: MemorizationStatus) -> Color { Color(uiColor: uiColor(status)) }

    /// ✓✓ mastered, ! with errors, ◐ needs the Mushaf, ○ not memorized.
    public static func shape(_ status: MemorizationStatus) -> String {
        switch status {
        case .mastered: "✓✓"
        case .memorizedWithErrors: "!"
        case .needsMushaf: "◐"
        case .notMemorized: "○"
        }
    }

    public static func label(_ status: MemorizationStatus, language: AppLanguage) -> String {
        switch (status, language) {
        case (.mastered, .arabic): "متقن"
        case (.memorizedWithErrors, .arabic): "محفوظ مع أخطاء"
        case (.needsMushaf, .arabic): "يحتاج المصحف"
        case (.notMemorized, .arabic): "غير محفوظ"
        case (.mastered, .english): "Mastered"
        case (.memorizedWithErrors, .english): "Memorized with errors"
        case (.needsMushaf, .english): "Needs Mushaf"
        case (.notMemorized, .english): "Not memorized"
        }
    }

    /// A shorter wording for the narrow banner mark.
    public static func shortLabel(_ status: MemorizationStatus, language: AppLanguage) -> String {
        switch (status, language) {
        case (.memorizedWithErrors, .arabic): "مع أخطاء"
        case (.memorizedWithErrors, .english): "With errors"
        default: label(status, language: language)
        }
    }

    /// Arabic-Indic digits with thousands separators for Arabic, plain digits for English (like the page numbers).
    public static func number(_ value: Int, language: AppLanguage) -> String {
        LocalizedNumberFormatter.number(value, language: language)
    }

    /// A percentage with one decimal: «٣٨٫٧٪» in Arabic, "38.7%" in English.
    public static func percent(_ value: Double, language: AppLanguage) -> String {
        LocalizedNumberFormatter.percent(value, language: language)
    }

    /// One decimal for page-equivalents («٢٤٥٫٣»).
    public static func decimal(_ value: Double, language: AppLanguage) -> String {
        LocalizedNumberFormatter.decimal(value, language: language)
    }

    /// The spoken description of a page's state, e.g. «صفحة ٤٢: متقن، ٧ من ١٠ آيات متقنة».
    public static func pageSummary(page: Int, progress: MemorizationPageProgress, language: AppLanguage) -> String {
        let state = label(progress.state, language: language)
        let mastered = number(progress.mix.masteredAyahs, language: language)
        let total = number(progress.mix.ayahCount, language: language)
        let pageText = number(page, language: language)
        switch language {
        case .arabic: return "صفحة \(pageText): \(state)، \(mastered) من \(total) آيات متقنة"
        case .english: return "Page \(pageText): \(state), \(mastered) of \(total) ayat mastered"
        }
    }
}
