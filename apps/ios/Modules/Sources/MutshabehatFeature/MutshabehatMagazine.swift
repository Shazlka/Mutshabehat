import DesignSystem
import os
import SwiftUI
import UIKit

// MARK: - Magazine View Theme & Layout Helpers

public enum MagazineCardSize: Sendable, Equatable {
    case hero
    case tall
}

public enum MutshabehatMagazineTheme {
    public static let palette: [Color] = [
        Color(hex: "#0F5132"), // Emerald green
        Color(hex: "#1D4ED8"), // Royal blue
        Color(hex: "#6D28D9"), // Deep purple / amethyst
        Color(hex: "#C2410C"), // Desert terracotta
        Color(hex: "#BE123C"), // Imperial ruby
        Color(hex: "#B45309"), // Warm amber / ochre
        Color(hex: "#0F766E"), // Byzantine teal
        Color(hex: "#4D7C0F"), // Olive bronze
        Color(hex: "#3730A3"), // Persian indigo
        Color(hex: "#831843"), // Antique rosewood
        Color(hex: "#78350F"), // Walnut brown
        Color(hex: "#0284C7"), // Mediterranean azure
    ]

    private static let readablePalette: [Color] = palette.map {
        Color(uiColor: UIColor($0).readable())
    }

    private struct CustomColorCache: Sendable {
        var entries: [String: Color] = [:]
        var order: [String] = []
        let capacity = 256

        mutating func color(for trimmedLowercasedHex: String, compute: () -> Color) -> Color {
            if let cached = entries[trimmedLowercasedHex] {
                return cached
            }
            let resolved = compute()
            if entries.count >= capacity, !order.isEmpty {
                let oldest = order.removeFirst()
                entries.removeValue(forKey: oldest)
            }
            entries[trimmedLowercasedHex] = resolved
            order.append(trimmedLowercasedHex)
            return resolved
        }
    }

    private static let customCache = OSAllocatedUnfairLock(initialState: CustomColorCache())

    public static func color(for id: String, customColor: String) -> Color {
        let trimmed = customColor.trimmingCharacters(in: .whitespacesAndNewlines)
        let lowered = trimmed.lowercased()
        if !lowered.isEmpty && lowered != "#55b94f" && lowered != "55b94f" {
            return customCache.withLock { cache in
                cache.color(for: lowered) {
                    Color(uiColor: UIColor(Color(hex: trimmed)).readable())
                }
            }
        }
        // `String.hashValue` is seeded per launch, so it gave a group a different colour each time
        // the app opened; FNV-1a over the UTF-8 bytes is stable.
        let hash = id.utf8.reduce(UInt64(14_695_981_039_346_656_037)) { ($0 ^ UInt64($1)) &* 1_099_511_628_211 }
        return readablePalette[Int(hash % UInt64(readablePalette.count))]
    }
}

public enum MagazineBlock<T: Identifiable>: Identifiable {
    case hero(T)
    case pair(T, T)

    public var id: String {
        switch self {
        case .hero(let item): return "hero-\(item.id)"
        case .pair(let a, let b): return "pair-\(a.id)-\(b.id)"
        }
    }
}

extension MagazineBlock: Sendable where T: Sendable {}

public func buildMagazineBlocks<T: Identifiable>(from items: [T]) -> [MagazineBlock<T>] {
    var blocks: [MagazineBlock<T>] = []
    blocks.reserveCapacity((items.count * 2) / 3 + 1)
    var i = 0
    var step = 0
    while i < items.count {
        if step % 3 == 0 || i == items.count - 1 {
            blocks.append(.hero(items[i]))
            i += 1
        } else {
            blocks.append(.pair(items[i], items[i + 1]))
            i += 2
        }
        step += 1
    }
    return blocks
}

extension Array where Element: Hashable {
    func removingDuplicates() -> [Element] {
        var seen = Set<Element>()
        return filter { seen.insert($0).inserted }
    }
}

// MARK: - Magazine feed and card (shared by personal and automated groups)

/// Lays precomputed hero / pair blocks out; `card` draws one item at the size the block gives it.
private struct MagazineFeed<Item: Identifiable, Card: View>: View {
    let blocks: [MagazineBlock<Item>]
    @ViewBuilder let card: (Item, MagazineCardSize) -> Card

    var body: some View {
        LazyVStack(spacing: 12) {
            ForEach(blocks) { block in
                switch block {
                case .hero(let item):
                    card(item, .hero)
                case .pair(let first, let second):
                    HStack(alignment: .top, spacing: 12) {
                        card(first, .tall).frame(maxWidth: .infinity, alignment: .topLeading)
                        card(second, .tall).frame(maxWidth: .infinity, alignment: .topLeading)
                    }
                }
            }
        }
    }
}

/// The card both kinds of group share: surah tags and verse count, title, a diff preview of the first verse and the
/// "more locations" footer. `accessory` is the kind-specific badge or button at the end of the header row.
private struct MagazineCard<Accessory: View, Menu: View>: View {
    let surahsText: String
    let verseCount: Int
    let title: String
    let firstVerseParts: [PersonalPart]?
    let firstVerseAttributed: AttributedString?
    let size: MagazineCardSize
    let color: Color
    let onSelect: () -> Void
    @ViewBuilder let accessory: () -> Accessory
    @ViewBuilder let menu: () -> Menu

    var body: some View {
        Button(action: onSelect) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 6) {
                    if !surahsText.isEmpty {
                        Text(surahsText)
                            .font(.caption.weight(.bold))
                            .foregroundStyle(color)
                            .lineLimit(1)
                    }

                    Spacer(minLength: 4)

                    Text("\(verseCount) مواضع")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color(uiColor: .tertiarySystemFill), in: Capsule())

                    accessory()
                }

                Text(verbatim: title)
                    .font((size == .hero ? Font.headline : Font.subheadline).weight(.bold))
                    .foregroundStyle(.primary)
                    .lineLimit(3)
                    .multilineTextAlignment(.leading)

                // Preview excerpt with precomputed auto-color diff tags
                if let firstVerseParts, let firstVerseAttributed {
                    VStack(alignment: .leading, spacing: 4) {
                        ArabicDiffView(parts: firstVerseParts, attributedText: firstVerseAttributed)
                            .lineLimit(size == .hero ? 3 : 2)
                    }
                }

                HStack {
                    if verseCount > 1 {
                        Text("+ \(verseCount - 1) مواضع أخرى")
                            .font(.caption2.weight(.medium))
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Image(systemName: "chevron.forward")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(color.opacity(0.8))
                        .accessibilityHidden(true)
                }
                .padding(.top, 2)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .topLeading)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(color.opacity(0.08))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(color.opacity(0.30), lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button(action: onSelect) {
                Label("عرض كامل التفاصيل", systemImage: "arrow.up.left.and.arrow.down.right")
            }
            menu()
        }
    }
}

private struct PersonalMagazineEntry: Identifiable, Sendable {
    let id: String
    let group: PersonalGroup
    let surahsText: String
    let color: Color
    let firstVerseParts: [PersonalPart]?
    let firstVerseAttributed: AttributedString?

    init(group: PersonalGroup) {
        self.id = group.id
        self.group = group
        self.surahsText = group.verses.map(\.surah).removingDuplicates().joined(separator: " • ")
        self.color = MutshabehatMagazineTheme.color(for: group.id, customColor: group.color)
        if let parts = group.verses.first?.parts {
            self.firstVerseParts = parts
            self.firstVerseAttributed = ArabicDiffView.buildAttributedText(for: parts)
        } else {
            self.firstVerseParts = nil
            self.firstVerseAttributed = nil
        }
    }
}

private struct AutomatedMagazineEntry: Identifiable, Sendable {
    let id: Int
    let group: AutomatedGroup
    let surahsText: String
    let color: Color
    let firstVerseParts: [PersonalPart]?
    let firstVerseAttributed: AttributedString?

    init(group: AutomatedGroup) {
        self.id = group.id
        self.group = group
        self.surahsText = group.surahs.joined(separator: " • ")
        self.color = MutshabehatMagazineTheme.color(for: String(group.id), customColor: group.color)
        if let parts = group.verses.first?.parts {
            self.firstVerseParts = parts
            self.firstVerseAttributed = ArabicDiffView.buildAttributedText(for: parts)
        } else {
            self.firstVerseParts = nil
            self.firstVerseAttributed = nil
        }
    }
}

public struct PersonalMagazineFeed: View {
    private let blocks: [MagazineBlock<PersonalMagazineEntry>]
    private let onToggleFavorite: (PersonalGroup) -> Void
    private let onEdit: (PersonalGroup) -> Void
    private let onSelect: (PersonalGroup) -> Void

    public init(
        groups: [PersonalGroup],
        onToggleFavorite: @escaping (PersonalGroup) -> Void,
        onEdit: @escaping (PersonalGroup) -> Void,
        onSelect: @escaping (PersonalGroup) -> Void
    ) {
        self.blocks = buildMagazineBlocks(from: groups.map(PersonalMagazineEntry.init))
        self.onToggleFavorite = onToggleFavorite
        self.onEdit = onEdit
        self.onSelect = onSelect
    }

    public var body: some View {
        MagazineFeed(blocks: blocks) { entry, size in
            let group = entry.group
            MagazineCard(
                surahsText: entry.surahsText,
                verseCount: group.verses.count,
                title: group.title,
                firstVerseParts: entry.firstVerseParts,
                firstVerseAttributed: entry.firstVerseAttributed,
                size: size,
                color: entry.color,
                onSelect: { onSelect(group) },
                accessory: {
                    Button { onToggleFavorite(group) } label: {
                        Image(systemName: group.favorite ? "star.fill" : "star")
                            .font(.footnote)
                            .foregroundColor(group.favorite ? .favorite : .secondary)
                            .minimumHitTarget(overhang: 13)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(group.favorite ? Text("إزالة من المفضلة") : Text("إضافة إلى المفضلة"))
                    .accessibilityAddTraits(group.favorite ? .isSelected : [])
                },
                menu: {
                    Button { onEdit(group) } label: { Label("تعديل المجموعة", systemImage: "pencil") }
                    Button { onToggleFavorite(group) } label: {
                        Label(group.favorite ? "إزالة من المفضلة" : "إضافة إلى المفضلة", systemImage: group.favorite ? "star.slash" : "star")
                    }
                })
            // The star sits inside the card's own button, where VoiceOver may not reach it as a separate element:
            // offer the same toggle as an action on the card.
            .accessibilityAction(named: group.favorite ? Text("إزالة من المفضلة") : Text("إضافة إلى المفضلة")) {
                onToggleFavorite(group)
            }
        }
    }
}

public struct AutomatedMagazineFeed: View {
    private let blocks: [MagazineBlock<AutomatedMagazineEntry>]
    private let onCopyToPersonal: (AutomatedGroup) -> Void
    private let onSelect: (AutomatedGroup) -> Void

    public init(
        groups: [AutomatedGroup],
        onCopyToPersonal: @escaping (AutomatedGroup) -> Void,
        onSelect: @escaping (AutomatedGroup) -> Void
    ) {
        self.blocks = buildMagazineBlocks(from: groups.map(AutomatedMagazineEntry.init))
        self.onCopyToPersonal = onCopyToPersonal
        self.onSelect = onSelect
    }

    public var body: some View {
        MagazineFeed(blocks: blocks) { entry, size in
            let group = entry.group
            MagazineCard(
                surahsText: entry.surahsText,
                verseCount: group.verses.count,
                title: group.title,
                firstVerseParts: entry.firstVerseParts,
                firstVerseAttributed: entry.firstVerseAttributed,
                size: size,
                color: entry.color,
                onSelect: { onSelect(group) },
                accessory: {
                    if group.copied {
                        Image(systemName: "checkmark.circle.fill")
                            .foregroundColor(.progress)
                            .font(.footnote)
                            .accessibilityLabel(Text("منسوخة"))
                    }
                },
                menu: {
                    Button { onCopyToPersonal(group) } label: {
                        Label("نسخ إلى مجموعاتي الخاصة", systemImage: "plus.square.on.square")
                    }
                })
        }
    }
}
