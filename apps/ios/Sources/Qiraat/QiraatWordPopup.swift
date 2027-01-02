import CoreText
import MushafCore
import SwiftUI
import UIKit

/// The «مبسّط» word window: a small popup pointing at the tapped word that lists only what differs from Hafs, and
/// that «تفاصيل» grows, in place, into the full card (the same variant and ruling cards the sheet uses).
/// The page behind it never moves: it is drawn over the reader and a tap outside closes it.
struct QiraatWordPopup: View {
    let item: QiraatWordSelection
    let catalog: QiraatCatalog
    let filter: QiraatFilter
    let store: QiraatStore?
    let orderedRefs: [MarkedWordRef]
    let wordFont: CTFont?
    var pageWordsProvider: ((Int) -> [MushafWord])? = nil
    /// The word's frame in the reader's space; nil docks the popup at the bottom (a word reached with the arrows).
    let anchor: CGRect?
    let container: CGSize
    let topInset: CGFloat
    let bottomInset: CGFloat
    let onSelect: (MarkedWordRef) -> Void
    let onClose: () -> Void

    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var expanded = false
    @State private var comparing = false
    @State private var editingNote = false
    @State private var boxSize = CGSize(width: 1, height: 1)
    @State private var contentHeight: CGFloat = 0
    /// The sheet's own stepping (span-merged logical words), worked out once per word.
    @State private var nav: QiraatNavSnapshot?
    @ObservedObject private var liveSync = QiraatLiveSync.shared

    private var content: QiraatPopupContent {
        QiraatPopupContent.make(item.selection, catalog: catalog, filter: filter)
    }

    private var width: CGFloat { min(container.width - QiraatPopupPlacement.margin * 2, expanded ? 420 : 320) }

    var body: some View {
        let forced: QiraatPopupPlacement.Side? = expanded ? anchor.map {
            QiraatPopupPlacement.side(anchor: $0, needed: maxBoxHeight, container: container, topInset: topInset, bottomInset: bottomInset)
        } : nil
        let placement = QiraatPopupPlacement.make(anchor: anchor, popup: boxSize, container: container,
                                                  topInset: topInset, bottomInset: bottomInset, forcedSide: forced)
        box(placement)
            .environment(\.layoutDirection, .rightToLeft)
            .frame(width: width)
            .onGeometryChange(for: CGSize.self, of: \.size) { boxSize = $0 }
            .position(x: placement.origin.x + width / 2, y: placement.origin.y + boxSize.height / 2)
            .opacity(boxSize.height > 1 ? 1 : 0)
            .tint(Color(uiColor: .mushafBrown))
            .sheet(isPresented: $comparing) { compareSheet }
            .sheet(isPresented: $editingNote) {
                let store = QiraatNotesStore.shared
                QiraatNoteEditor(store: store, page: item.word.page, surah: item.word.ayahKey.surah,
                                 ayah: item.word.ayahKey.ayah, token: item.word.indexInAyah,
                                 wordText: item.word.textUthmani,
                                 initialText: store.note(surah: item.word.ayahKey.surah, ayah: item.word.ayahKey.ayah,
                                                         token: item.word.indexInAyah)?.note ?? "")
                .environment(\.layoutDirection, .rightToLeft)
            }
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(.isModal)
            .accessibilityAction(.escape, onClose)
            .accessibilityIdentifier("qiraat-word-popup")
            .onChange(of: item.word.id) { _, _ in contentHeight = 0; nav = nil }
            .task(id: item.word.id) {
                nav = QiraatNavResolver(store: store, filter: filter, pageWordsProvider: pageWordsProvider).snapshot(
                    key: QiraatNavKey(wordID: item.word.id, refIDs: orderedRefs.map(\.id), filter: filter, revision: 0),
                    word: item.word, refs: orderedRefs)
            }
    }

    private func box(_ placement: QiraatPopupPlacement) -> some View {
        Group {
            if expanded { details } else { summary }
        }
        .padding(12)
        .background { surface }
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(.primary.opacity(0.10)))
        .overlay(alignment: placement.side == .above ? .bottom : .top) {
            if placement.side != .docked {
                Pointer(pointsUp: placement.side == .below)
                    .fill(surfaceStyle)
                    .frame(width: 18, height: 9)
                    .offset(x: placement.pointerX - width / 2, y: placement.side == .below ? -8.5 : 8.5)
                    .accessibilityHidden(true)
            }
        }
        .shadow(color: .black.opacity(0.22), radius: 12, y: 4)
    }

    private var surfaceStyle: AnyShapeStyle {
        reduceTransparency ? AnyShapeStyle(Color(uiColor: .mushafPaper)) : AnyShapeStyle(.regularMaterial)
    }

    private var surface: some View {
        RoundedRectangle(cornerRadius: 16, style: .continuous).fill(surfaceStyle)
    }

    // MARK: Simple

    private var summary: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                wordGlyph(size: 26)
                Spacer(minLength: 8)
                Text(verbatim: item.word.ayahKey.description)
                    .font(.caption.bold()).foregroundStyle(.secondary)
                    .environment(\.layoutDirection, .leftToRight)
                closeButton
            }
            if content.isEmpty {
                Text("لا خلاف يُذكر في هذه الكلمة")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
            ForEach(content.readings) { reading in
                VStack(alignment: .leading, spacing: 3) {
                    Text(verbatim: reading.text)
                        .font(Font(UIFont(name: "KFGQPCUthmanicScriptHAFS", size: 26) ?? .systemFont(ofSize: 26, weight: .bold)))
                        .foregroundStyle(.qiraatVariantInk)
                        .fixedSize(horizontal: false, vertical: true)
                    if let note = reading.note {
                        Text(verbatim: note).font(.caption).foregroundStyle(.secondary)
                    }
                    dots(reading.authorities)
                }
                .accessibilityElement(children: .combine)
            }
            ForEach(content.rules) { rule in
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Circle().fill(Color(qiraatHex: rule.color)).frame(width: 9, height: 9).accessibilityHidden(true)
                        Text(verbatim: rule.categoryAr).font(.caption.bold())
                    }
                    ForEach(Array(rule.actions.enumerated()), id: \.offset) { _, action in
                        Text(verbatim: action.action).font(.caption)
                        dots(action.authorities)
                    }
                }
                .accessibilityElement(children: .combine)
            }
            Divider()
            HStack(spacing: 4) {
                linkButton("تفاصيل", id: "qiraat-popup-details") { withMotion { expanded = true } }
                linkButton("قارن", id: "qiraat-popup-compare") { comparing = true }
                linkButton("ملاحظة", id: "qiraat-popup-note") { editingNote = true }
                Spacer(minLength: 0)
            }
        }
    }

    // MARK: Details

    /// «k من n» over the logical words (a multi-word span is one), like the sheet.
    private var position: (index: Int, count: Int)? {
        guard let nav else { return nil }
        let refs = nav.logicalRefs
        let current = MarkedWordRef(word: item.word)
        let index = refs.firstIndex { $0.id == current.id } ?? refs.nearest(to: current).flatMap { near in refs.firstIndex { $0.id == near.id } }
        return index.map { ($0, refs.count) }
    }

    private var details: some View {
        VStack(alignment: .leading, spacing: 8) {
            detailsHeader
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if !item.selection.variants.isEmpty {
                        heading("الفرش")
                        ForEach(item.selection.variants) { VariantCard(variant: $0, catalog: catalog, filter: filter) }
                    }
                    if !item.selection.rulings.isEmpty {
                        heading("الأصول")
                        ForEach(item.selection.rulings) { RulingCard(ruling: $0, catalog: catalog, filter: filter) }
                    }
                    if item.selection.variants.isEmpty && item.selection.rulings.isEmpty {
                        Text("لا خلاف في هذه الكلمة").font(.headline).frame(maxWidth: .infinity).padding(.vertical, 24)
                    }
                }
                .onGeometryChange(for: CGFloat.self, of: \.size.height) { contentHeight = $0 }
            }
            .id(item.word.id)
            .frame(height: contentHeight > 0 ? min(contentHeight, scrollLimit) : scrollLimit)
            Divider()
            HStack(spacing: 4) {
                linkButton("قارن", id: "qiraat-popup-compare") { comparing = true }
                linkButton("ملاحظة", id: "qiraat-popup-note") { editingNote = true }
                favoriteButton
                Spacer(minLength: 0)
            }
            HStack {
                QiraatReportErrorLink(report: QiraatErrorReport(item: item))
                Spacer()
                QiraatSyncStatusView(status: syncStatus)
            }
        }
    }

    /// The header, footer rows and padding around the scroll area (about 225 pt at the default text size).
    private static let detailsChrome: CGFloat = 240

    private var maxBoxHeight: CGFloat {
        QiraatPopupPlacement.maxExpandedHeight(anchor: anchor, container: container, topInset: topInset, bottomInset: bottomInset)
    }

    /// The scroll area's ceiling: the box's ceiling less the header and footer (measured once the box is up).
    private var scrollLimit: CGFloat {
        max(100, maxBoxHeight - Self.detailsChrome)
    }

    private var detailsHeader: some View {
        HStack(spacing: 4) {
            wordGlyph(size: 30)
            Text(verbatim: item.word.ayahKey.description)
                .font(.caption.bold()).foregroundStyle(.secondary)
                .environment(\.layoutDirection, .leftToRight)
            Spacer(minLength: 4)
            if let position {
                // A word's arrows follow the page's reading order, like the sheet's.
                iconButton("chevron.right", label: "الكلمة السابقة", disabled: nav?.previous == nil) {
                    if let previous = nav?.previous { onSelect(MarkedWordRef(word: previous)) }
                }
                Text("\(position.index + 1) من \(position.count)").font(.caption.bold()).monospacedDigit()
                iconButton("chevron.left", label: "الكلمة التالية", disabled: nav?.next == nil) {
                    if let next = nav?.next { onSelect(MarkedWordRef(word: next)) }
                }
            }
            closeButton
        }
    }

    private var savedNote: QiraatNote? {
        QiraatNotesStore.shared.note(surah: item.word.ayahKey.surah, ayah: item.word.ayahKey.ayah, token: item.word.indexInAyah)
    }

    private var favoriteButton: some View {
        let isFavorite = savedNote?.favorite ?? false
        return Button {
            try? QiraatNotesStore.shared.setFavorite(!isFavorite, page: item.word.page, surah: item.word.ayahKey.surah,
                                                     ayah: item.word.ayahKey.ayah, token: item.word.indexInAyah)
        } label: {
            Image(systemName: isFavorite ? "star.fill" : "star").foregroundStyle(Color.favorite)
                .frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(isFavorite ? "إزالة من المفضلة" : "إضافة إلى المفضلة"))
        .accessibilityAddTraits(isFavorite ? .isSelected : [])
        .accessibilityIdentifier("qiraat-popup-favorite")
    }

    private var syncStatus: QiraatSyncStatus {
        let state = liveSync.pageState(for: item.word.page)
        return QiraatSyncStatus.make(outcome: state.latestOutcome, lastSuccess: state.lastConfirmation, now: Date(), isOffline: false)
    }

    private var compareSheet: some View {
        NavigationStack {
            QiraatCompareView(item: item, store: store, catalog: catalog)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("إغلاق") { comparing = false } }
                }
        }
        .environment(\.layoutDirection, .rightToLeft)
    }

    // MARK: Pieces

    @ViewBuilder
    private func wordGlyph(size: CGFloat) -> some View {
        if let wordFont {
            Text(verbatim: item.word.glyph)
                .font(Font(CTFontCreateCopyWithAttributes(wordFont, size, nil, nil)))
                .foregroundStyle(Color(uiColor: .mushafInk))
                .lineLimit(1)
                .accessibilityLabel(Text(verbatim: item.word.textUthmani))
        } else {
            Text(verbatim: item.word.textUthmani).font(.title3.bold())
        }
    }

    private func heading(_ title: LocalizedStringKey) -> some View {
        Text(title).font(.subheadline.bold()).foregroundStyle(Color(uiColor: .mushafBrown))
            .frame(maxWidth: .infinity, alignment: .leading).accessibilityAddTraits(.isHeader)
    }

    private var closeButton: some View {
        iconButton("xmark.circle.fill", label: "إغلاق", disabled: false, action: onClose)
            .accessibilityIdentifier("qiraat-popup-close")
    }

    private func iconButton(_ symbol: String, label: LocalizedStringKey, disabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain).disabled(disabled).accessibilityLabel(Text(label))
    }

    private func linkButton(_ title: LocalizedStringKey, id: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.subheadline.bold()).foregroundStyle(Color(uiColor: .mushafBrown))
                .frame(minWidth: 44, minHeight: 44).padding(.horizontal, 4).contentShape(Rectangle())
        }
        .buttonStyle(.plain).accessibilityIdentifier(id)
    }

    /// «● قنبل  ● رويس», each dot in the reader's or narrator's colour; one Text so it wraps with the box.
    private func dots(_ pills: [AuthorityPill]) -> some View {
        pills.enumerated().reduce(Text(verbatim: "")) { line, entry in
            let dot = Text(verbatim: "●").foregroundStyle(Color(qiraatHex: entry.element.color))
            let separator = entry.offset == 0 ? "" : "   "
            return Text("\(line)\(Text(verbatim: separator))\(dot)\(Text(verbatim: "\u{00A0}" + entry.element.cleanName.replacingOccurrences(of: " ", with: "\u{00A0}")))")
        }
        .font(.caption)
    }

    private struct Pointer: Shape {
        let pointsUp: Bool
        func path(in rect: CGRect) -> Path {
            var p = Path()
            if pointsUp {
                p.move(to: CGPoint(x: rect.minX, y: rect.maxY)); p.addLine(to: CGPoint(x: rect.midX, y: rect.minY))
                p.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
            } else {
                p.move(to: CGPoint(x: rect.minX, y: rect.minY)); p.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
                p.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
            }
            p.closeSubpath()
            return p
        }
    }
}
