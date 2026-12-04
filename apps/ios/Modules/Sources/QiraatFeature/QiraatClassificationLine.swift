import DesignSystem
import MushafCore
import SwiftUI

/// A small view displaying «الفئة › الفرعي › التفصيل» as chips or a ›-separated line,
/// RTL-correct, wrapping with FlowLayout.
public struct QiraatClassificationLine: View {
    public struct Chip: Identifiable, Hashable, Sendable {
        public let id: String
        public let name: String
        public let colorHex: String?
        /// A string-catalog key when the chip is app chrome that follows the app's language; nil for data
        /// (ruling categories, sub-categories) that stays Arabic.
        public let localizationKey: String?

        public init(name: String, colorHex: String? = nil, localizationKey: String? = nil) {
            self.id = name
            self.name = name
            self.colorHex = colorHex
            self.localizationKey = localizationKey
        }

        public var text: Text {
            if let localizationKey { Text(LocalizedStringKey(localizationKey)) } else { Text(verbatim: name) }
        }
    }

    public let chips: [Chip]

    public init(variant: QiraatVariant) {
        let sub = QiraatClassification.subCategory(for: variant)
        // The card sits under the «الفرش» heading, so the root «فرش الحروف» is not repeated inside it.
        self.chips = [
            Chip(name: sub, localizationKey: QiraatClassification.subCategoryKey(for: variant.differenceType))
        ]
    }

    public init(ruling: QiraatRuling) {
        // The card sits under the «الأصول» heading, so the root «أصول القراءات» is not repeated inside it.
        var items = [
            Chip(name: ruling.categoryAr, colorHex: ruling.color)
        ]
        if let subDetail = QiraatClassification.usulSubCategory(for: ruling), !subDetail.isEmpty {
            items.append(Chip(name: subDetail))
        }
        self.chips = items
    }

    public var body: some View {
        FlowLayout(spacing: 5) {
            ForEach(Array(chips.enumerated()), id: \.offset) { index, chip in
                if index > 0 {
                    Text(verbatim: "›")
                        .font(.caption2.bold())
                        .foregroundStyle(.secondary)
                        .accessibilityHidden(true)
                }
                if let hex = chip.colorHex {
                    QiraatBadge(category: chip.name, hex: hex)
                } else {
                    QiraatBadge(chip.text)
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityIdentifier("qiraat-classification")
        .accessibilityLabel(accessibilityText)
    }

    /// The chips read in order, in the app's language where a chip follows it (VoiceOver and UI tests read this).
    private var accessibilityText: Text {
        chips.dropFirst().reduce(chips.first?.text ?? Text(verbatim: "")) { line, chip in
            Text("\(line)\(Text(verbatim: " › "))\(chip.text)")
        }
    }
}
