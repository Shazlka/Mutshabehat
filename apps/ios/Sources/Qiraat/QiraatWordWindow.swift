import CoreGraphics
import MushafCore
import SwiftUI

/// Which window a tap on a coloured word opens: the full sheet («مفصّل», the original and the default) or a small
/// popup next to the word («مبسّط»). Kept per device; the reader's view reads it before opening the window.
enum QiraatWordWindowStyle: String, CaseIterable {
    case detailed
    case simple

    static let storageKey = "mushaf1441:qiraat-word-window:v1"

    /// The sheet unless «مبسّط» was chosen; an unknown stored value also gives the sheet.
    init(stored: String) { self = QiraatWordWindowStyle(rawValue: stored) ?? .detailed }
}

/// What the simple popup shows for a word: only what differs from Hafs. A reading that is the Hafs text with nothing
/// to say about how it is read is left out, and so is an أصول action only Hafs performs (the page's own reading).
struct QiraatPopupContent: Equatable {
    struct Reading: Identifiable, Equatable {
        let id: String
        let text: String
        let note: String?
        let authorities: [AuthorityPill]
    }

    struct Rule: Identifiable, Equatable {
        let id: String
        let categoryAr: String
        let color: String
        let actions: [(action: String, authorities: [AuthorityPill])]

        static func == (lhs: Rule, rhs: Rule) -> Bool {
            lhs.id == rhs.id && lhs.categoryAr == rhs.categoryAr && lhs.actions.map(\.action) == rhs.actions.map(\.action)
        }
    }

    let readings: [Reading]
    let rules: [Rule]

    var isEmpty: Bool { readings.isEmpty && rules.isEmpty }

    /// Hafs's reader and narrator ids in the catalog (`Q05`, `Q05-R02`).
    private static func isHafs(_ id: String) -> Bool { id == "Q05-R02" || id == "Q05" }

    static func make(_ selection: QiraatSelection, catalog: QiraatCatalog, filter: QiraatFilter) -> QiraatPopupContent {
        let readings: [Reading] = selection.variants.compactMap { variant in
            let note = variant.performanceNote?.trimmingCharacters(in: .whitespacesAndNewlines)
            let hasNote = !(note ?? "").isEmpty
            if variant.isPerformanceOnly && !hasNote { return nil }
            let ids = variant.readingIds.filter { !isHafs($0) }
            guard !ids.isEmpty else { return nil }
            let text = variant.uthmaniText ?? (variant.isPerformanceOnly ? variant.hafsText : variant.variantText)
            return Reading(id: variant.id, text: text, note: hasNote ? note : nil,
                           authorities: rollupAuthorityPills(ids, catalog: catalog))
        }
        let rules: [Rule] = selection.rulings.compactMap { ruling in
            var actions = ruling.attributionByAction.compactMap { group -> (action: String, authorities: [AuthorityPill])? in
                let entries = group.entries.filter { !isHafs($0.authorityId) }
                guard !entries.isEmpty else { return nil }
                return (group.action, rollupAuthorityPills(entries.map(\.authorityId), catalog: catalog))
            }
            if ruling.attribution.isEmpty {
                // No per-reader rows from the web: the ruling's own readings, grouped by action.
                var order: [String] = []
                var ids: [String: [String]] = [:]
                for reading in ruling.readings where !isHafs(reading.readingId) {
                    if ids[reading.action] == nil { order.append(reading.action) }
                    ids[reading.action, default: []].append(reading.readingId)
                }
                actions = order.map { ($0, rollupAuthorityPills(ids[$0] ?? [], catalog: catalog)) }
            }
            guard !actions.isEmpty else { return nil }
            return Rule(id: ruling.id, categoryAr: ruling.categoryAr, color: ruling.color, actions: actions)
        }
        return QiraatPopupContent(readings: readings, rules: rules)
    }
}

/// Where the popup goes: below the word on the upper lines, above it on the lower ones, flipped when the chosen side
/// has no room; the pointer stays over the word's centre however far the box is pushed sideways.
struct QiraatPopupPlacement: Equatable {
    enum Side: Equatable { case below, above, docked }

    let origin: CGPoint
    let side: Side
    /// The pointer's x inside the box.
    let pointerX: CGFloat

    static let gap: CGFloat = 8
    static let margin: CGFloat = 12

    /// The side the box goes: below on the upper half of the reader, above on the lower half, and the other side when
    /// the chosen one has less than `needed` points and the other has more.
    static func side(anchor: CGRect, needed: CGFloat, container: CGSize, topInset: CGFloat = 0, bottomInset: CGFloat = 0) -> Side {
        let below = roomBelow(anchor, container: container, bottomInset: bottomInset)
        let above = roomAbove(anchor, topInset: topInset)
        var preferBelow = anchor.midY < container.height / 2
        if preferBelow, below < needed, above > below { preferBelow = false }
        if !preferBelow, above < needed, below > above { preferBelow = true }
        return preferBelow ? .below : .above
    }

    static func roomBelow(_ anchor: CGRect, container: CGSize, bottomInset: CGFloat) -> CGFloat {
        container.height - bottomInset - margin - (anchor.maxY + gap)
    }

    static func roomAbove(_ anchor: CGRect, topInset: CGFloat) -> CGFloat { (anchor.minY - gap) - (topInset + margin) }

    /// `anchor` is the word's frame and `container` the reader's size, both in the same space; `topInset` and
    /// `bottomInset` are the reader's safe areas. A nil anchor (a word reached with the arrows) docks the box at the bottom.
    /// `forcedSide` keeps the expanded box on the side its height was worked out for.
    static func make(anchor: CGRect?, popup: CGSize, container: CGSize, topInset: CGFloat = 0, bottomInset: CGFloat = 0,
                     forcedSide: Side? = nil) -> QiraatPopupPlacement {
        let minY = topInset + margin
        let maxY = container.height - bottomInset - margin
        guard let anchor else {
            return QiraatPopupPlacement(origin: CGPoint(x: (container.width - popup.width) / 2, y: max(minY, maxY - popup.height)),
                                        side: .docked, pointerX: popup.width / 2)
        }
        let x = min(max(anchor.midX - popup.width / 2, margin), max(margin, container.width - popup.width - margin))
        let side = forcedSide ?? side(anchor: anchor, needed: popup.height, container: container,
                                      topInset: topInset, bottomInset: bottomInset)
        let pointerX = min(max(anchor.midX - x, 20), max(20, popup.width - 20))
        if side == .below {
            // Never slid up over the word: a box too tall for the room is the caller's to shorten.
            return QiraatPopupPlacement(origin: CGPoint(x: x, y: anchor.maxY + gap), side: .below, pointerX: pointerX)
        }
        return QiraatPopupPlacement(origin: CGPoint(x: x, y: max(minY, anchor.minY - gap - popup.height)), side: .above, pointerX: pointerX)
    }

    /// The tallest the expanded popup may be: 60 % of the reader, and never more than the room on its side.
    static func maxExpandedHeight(anchor: CGRect?, container: CGSize, topInset: CGFloat = 0, bottomInset: CGFloat = 0) -> CGFloat {
        let cap = container.height * 0.6
        guard let anchor else { return cap }
        let side = side(anchor: anchor, needed: cap, container: container, topInset: topInset, bottomInset: bottomInset)
        let room = side == .below ? roomBelow(anchor, container: container, bottomInset: bottomInset) : roomAbove(anchor, topInset: topInset)
        return max(160, min(cap, room))
    }
}
