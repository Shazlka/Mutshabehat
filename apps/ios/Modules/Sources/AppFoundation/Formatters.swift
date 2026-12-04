import Foundation

/// Arabic-Indic digits (٠١٢…) for numbers shown in Arabic text: page, juz, hizb, ayah counts.
/// `LocalizedNumberFormatter.number` is the variant that also adds thousands separators and follows the app language.
public enum ArabicDigits: Sendable {
    public static func string(_ value: Int) -> String {
        String(String(value).unicodeScalars.map { scalar -> Character in
            guard let digit = Int(String(scalar)) else { return Character(scalar) }
            return Character(UnicodeScalar(0x0660 + digit)!)
        })
    }
}

public enum LocalizedNumberFormatter: Sendable {
    /// Arabic-Indic digits with thousands separators for Arabic, plain digits for English (like the page numbers).
    public static func number(_ value: Int, language: AppLanguage) -> String {
        let text = value.formatted(.number.locale(Locale(identifier: "en_US")))
        guard language == .arabic else { return text }
        return String(text.unicodeScalars.map { scalar -> Character in
            if let digit = Int(String(scalar)) { return Character(UnicodeScalar(0x0660 + digit)!) }
            return scalar == "," ? "٬" : Character(scalar)
        })
    }

    public static func number(_ value: Int, isArabic: Bool) -> String {
        number(value, language: isArabic ? .arabic : .english)
    }

    /// A percentage with one decimal: «٣٨٫٧٪» in Arabic, "38.7%" in English.
    public static func percent(_ value: Double, language: AppLanguage) -> String {
        let clamped = min(100, max(0, value))
        let text = String(format: "%.1f", clamped)
        switch language {
        case .english: return text + "%"
        case .arabic:
            let mapped = text.unicodeScalars.map { scalar -> Character in
                if let digit = Int(String(scalar)) { return Character(UnicodeScalar(0x0660 + digit)!) }
                return scalar == "." ? "٫" : Character(scalar)
            }
            return String(mapped) + "٪"
        }
    }

    public static func percent(_ value: Double, isArabic: Bool) -> String {
        percent(value, language: isArabic ? .arabic : .english)
    }

    /// One decimal for page-equivalents («٢٤٥٫٣»).
    public static func decimal(_ value: Double, language: AppLanguage) -> String {
        let text = String(format: "%.1f", value)
        guard language == .arabic else { return text }
        return String(text.unicodeScalars.map { scalar -> Character in
            if let digit = Int(String(scalar)) { return Character(UnicodeScalar(0x0660 + digit)!) }
            return scalar == "." ? "٫" : Character(scalar)
        })
    }

    public static func decimal(_ value: Double, isArabic: Bool) -> String {
        decimal(value, language: isArabic ? .arabic : .english)
    }
}

/// Concise Arabic/English duration formatting shared across Reading cards, charts, and day-detail views.
public enum DurationFormatter: Sendable {
    public static func string(seconds: Int, language: AppLanguage, zeroPlaceholder: String? = "—") -> String {
        if seconds <= 0, let zeroPlaceholder {
            return zeroPlaceholder
        }
        let isArabic = language == .arabic
        let hours = seconds / 3600
        let minutes = (seconds % 3600) / 60
        func num(_ value: Int) -> String { isArabic ? ArabicDigits.string(value) : "\(value)" }
        if hours > 0 {
            let hourText = isArabic ? "\(num(hours)) س" : "\(num(hours))h"
            guard minutes > 0 else { return hourText }
            return isArabic ? "\(hourText) \(num(minutes)) د" : "\(hourText) \(num(minutes))m"
        }
        return isArabic ? "\(num(max(1, minutes))) د" : "\(num(max(1, minutes)))m"
    }

    public static func string(seconds: Int, isArabic: Bool, zeroPlaceholder: String? = "—") -> String {
        string(seconds: seconds, language: isArabic ? .arabic : .english, zeroPlaceholder: zeroPlaceholder)
    }
}

/// Lock-guarded cached formatters for ISO-8601 timestamps, `yyyy-MM-dd` day keys, and localized dates.
public final class SharedDateFormatters: @unchecked Sendable {
    public static let shared = SharedDateFormatters()

    private let lock = NSLock()
    private let isoFractional: ISO8601DateFormatter
    private let isoStandard: ISO8601DateFormatter
    private var dayFormatters: [String: DateFormatter] = [:]
    private var mediumFormatters: [String: DateFormatter] = [:]
    private var customFormatters: [String: DateFormatter] = [:]

    private init() {
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        self.isoFractional = fractional

        let standard = ISO8601DateFormatter()
        standard.formatOptions = [.withInternetDateTime]
        self.isoStandard = standard
    }

    public func iso8601String(from date: Date) -> String {
        lock.lock()
        defer { lock.unlock() }
        return isoFractional.string(from: date)
    }

    public func parseISO8601(_ value: String) -> Date? {
        lock.lock()
        let parsed = isoFractional.date(from: value) ?? isoStandard.date(from: value)
        lock.unlock()
        return parsed ?? (try? Date(value, strategy: .iso8601))
    }

    public func dayKey(from date: Date, timeZone: TimeZone = .autoupdatingCurrent) -> String {
        lock.lock()
        defer { lock.unlock() }
        return dayFormatter(for: timeZone).string(from: date)
    }

    public func parseDayKey(_ value: String, timeZone: TimeZone = .autoupdatingCurrent) -> Date? {
        lock.lock()
        defer { lock.unlock() }
        return dayFormatter(for: timeZone).date(from: value)
    }

    public func mediumDateString(from date: Date, language: AppLanguage, timeZone: TimeZone = .autoupdatingCurrent) -> String {
        lock.lock()
        defer { lock.unlock() }
        let cacheKey = "\(language.rawValue)|\(timeZone.identifier)"
        if let cached = mediumFormatters[cacheKey] {
            return cached.string(from: date)
        }
        let formatter = DateFormatter()
        formatter.locale = language.locale
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = timeZone
        formatter.dateStyle = .medium
        formatter.timeStyle = .none
        mediumFormatters[cacheKey] = formatter
        return formatter.string(from: date)
    }

    public func formattedDate(
        from date: Date,
        format: String,
        language: AppLanguage,
        timeZone: TimeZone = .autoupdatingCurrent
    ) -> String {
        lock.lock()
        defer { lock.unlock() }
        let localeID = language == .arabic ? "ar" : "en_US"
        let cacheKey = "\(localeID)|\(format)|\(timeZone.identifier)"
        if let cached = customFormatters[cacheKey] {
            return cached.string(from: date)
        }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: localeID)
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = timeZone
        formatter.dateFormat = format
        customFormatters[cacheKey] = formatter
        return formatter.string(from: date)
    }

    private func dayFormatter(for timeZone: TimeZone) -> DateFormatter {
        let key = timeZone.identifier
        if let cached = dayFormatters[key] {
            return cached
        }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.dateFormat = "yyyy-MM-dd"
        // Follows the requested time zone live (travel, daylight saving), while the digits and calendar stay fixed.
        formatter.timeZone = timeZone
        dayFormatters[key] = formatter
        return formatter
    }
}
