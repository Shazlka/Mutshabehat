import Foundation

public enum AppLanguage: String, CaseIterable, Identifiable, Sendable {
    /// The `UserDefaults` / `@AppStorage` key of the chosen language.
    public static let storageKey = "app:language:v1"

    case arabic = "ar"
    case english = "en"

    public var id: Self { self }

    /// The language the app uses until the reader picks one in Settings: Arabic when the device's first preferred
    /// language is Arabic, English otherwise. A choice already stored under `app:language:v1` always wins; this only
    /// fills the gap on a first launch (or after the stored value is cleared). Read once per launch.
    public static let deviceDefault = AppLanguage.defaultLanguage(preferredLanguages: Locale.preferredLanguages)

    /// `deviceDefault` as the raw value every `@AppStorage(AppLanguage.storageKey)` falls back to.
    public static var defaultCode: String { deviceDefault.rawValue }

    /// Arabic for an Arabic first preference ("ar", "ar-AE", "ar_EG"), English for anything else, including no
    /// preference at all. Matches the language subtag, so "arn" (Mapudungun) is not Arabic.
    public static func defaultLanguage(preferredLanguages: [String]) -> AppLanguage {
        guard let first = preferredLanguages.first?.lowercased() else { return .english }
        let subtag = first.split(whereSeparator: { $0 == "-" || $0 == "_" }).first.map(String.init) ?? first
        return subtag == "ar" ? .arabic : .english
    }

    public var locale: Locale {
        Locale(identifier: rawValue)
    }

    public var isArabic: Bool {
        self == .arabic
    }

    public var displayName: String {
        switch self {
        case .arabic: "العربية"
        case .english: "English"
        }
    }

    public func displayName(arabic: Bool) -> String {
        displayName
    }
}
