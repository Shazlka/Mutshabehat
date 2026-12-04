import AppFoundation
import SwiftUI

public extension AppLanguage {
    var title: LocalizedStringKey {
        switch self {
        case .arabic: "العربية"
        case .english: "English"
        }
    }

    var layoutDirection: LayoutDirection {
        self == .arabic ? .rightToLeft : .leftToRight
    }
}
