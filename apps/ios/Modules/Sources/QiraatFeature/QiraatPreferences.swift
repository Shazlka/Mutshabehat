import DesignSystem
import MushafCore
import SwiftUI

/// What the page views need to know to draw the Qiraat layer.
public struct QiraatDisplay: Equatable, Sendable {
    public var enabled: Bool
    public var filter: QiraatFilter
    /// «فرش فقط»: the أصول rulings are left out of everything the reader shows.
    public var hidesUsul: Bool
    /// The أصول categories (`QiraatRuling.category` codes) the reader switched off one by one.
    public var hiddenUsulCategories: Set<String>
    /// The soft wash the page takes from the chosen reader; nil for «الكل» or while the layer is off.
    public var pageTint: QiraatColor?

    public static let off = QiraatDisplay(enabled: false, filter: .all)

    public init(
        enabled: Bool,
        filter: QiraatFilter,
        hidesUsul: Bool = false,
        hiddenUsulCategories: Set<String> = [],
        pageTint: QiraatColor? = nil
    ) {
        self.enabled = enabled
        self.filter = filter
        self.hidesUsul = hidesUsul
        self.hiddenUsulCategories = hiddenUsulCategories
        self.pageTint = pageTint
    }
}

/// The reader's Qiraat choices, kept per device. The layer key is the web's
/// (`mushaf1441:reader-layer:v1`); on iOS only `qiraat` and `none` exist so far, and a new install
/// starts with Qiraat on until the متشابهات layer arrives.
@MainActor
@Observable
public final class QiraatPreferences {
    public static let layerKey = "mushaf1441:reader-layer:v1"
    public static let filterKey = "mushaf1441:qiraat-filter:v1"
    public static let hidesUsulKey = "mushaf1441:qiraat-hide-usul:v1"
    public static let hiddenUsulCategoriesKey = "mushaf1441:qiraat-hidden-usul-categories:v1"
    /// «التصنيف الفرعي» on a variant card (e.g. «خلاف في الرسم»). Off unless the reader turns it on in Settings;
    /// read with `@AppStorage` by the card and the settings toggle so both see the same value at once.
    public static let showSubcategoryKey = "mushaf1441:qiraat-show-subcategory:v1"

    @ObservationIgnored private let defaults: UserDefaults

    public var enabled: Bool {
        didSet { defaults.set(enabled ? "qiraat" : "none", forKey: Self.layerKey) }
    }

    public var filter: QiraatFilter {
        didSet { defaults.set(filter.storageValue, forKey: Self.filterKey) }
    }

    /// Keep only فرش: no أصول marks, cards, search results, key rows or index. Off by default.
    public var hidesUsul: Bool {
        didSet { defaults.set(hidesUsul, forKey: Self.hidesUsulKey) }
    }

    /// The باب codes switched off in the settings list. A new install shows every باب.
    public var hiddenUsulCategories: Set<String> {
        didSet { defaults.set(hiddenUsulCategories.sorted(), forKey: Self.hiddenUsulCategoriesKey) }
    }

    public func setUsul(_ code: String, shown: Bool) {
        if shown { hiddenUsulCategories.remove(code) } else { hiddenUsulCategories.insert(code) }
    }

    /// Switches every باب in `codes` on or off at once; codes outside the list keep their state.
    public func setAllUsul(_ codes: [String], shown: Bool) {
        if shown { hiddenUsulCategories.subtract(codes) } else { hiddenUsulCategories.formUnion(codes) }
    }

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        enabled = (defaults.string(forKey: Self.layerKey) ?? "qiraat") == "qiraat"
        filter = defaults.string(forKey: Self.filterKey).flatMap(QiraatFilter.init(storageValue:)) ?? .all
        hidesUsul = defaults.bool(forKey: Self.hidesUsulKey)
        hiddenUsulCategories = Set(defaults.stringArray(forKey: Self.hiddenUsulCategoriesKey) ?? [])
    }

    public var display: QiraatDisplay { display(catalog: nil) }

    /// With the catalog, the chosen reader also tints the page.
    public func display(catalog: QiraatCatalog?) -> QiraatDisplay {
        let tint = enabled ? catalog.flatMap { QiraatPageTint.readerColor(for: filter, catalog: $0) } : nil
        return QiraatDisplay(
            enabled: enabled,
            filter: filter,
            hidesUsul: hidesUsul,
            hiddenUsulCategories: hiddenUsulCategories,
            pageTint: tint
        )
    }
}
