import AppFoundation
import CoreText
import DesignSystem
import MushafCore
import SwiftUI
import UIKit

/// A tapped word and what the Qiraat layer knows about it.
public struct QiraatWordSelection: Identifiable, Sendable {
    public let id = UUID()
    public let word: MushafWord
    public let selection: QiraatSelection

    public init(word: MushafWord, selection: QiraatSelection) {
        self.word = word
        self.selection = selection
    }
}

/// The detail card the web shows in its Qiraat sidebar (`renderQiraatSelection`), as a sheet:
/// the word, one card per variant with who reads it, and one card per أصول ruling grouped by action.
public struct QiraatSheet: View {
    public let item: QiraatWordSelection
    public let catalog: QiraatCatalog
    public let filter: QiraatFilter
    public let store: QiraatStore?
    public let orderedRefs: [MarkedWordRef]
    public let wordFont: CTFont?
    public var pageWordsProvider: (@MainActor (Int) -> [MushafWord])?
    public var fontStore: QCFFontStore?
    public var fontProvider: (@MainActor (Int) -> CTFont?)?
    public var referencesURL: URL?
    public let notesStore: QiraatNotesStore
    @ObservedObject private var liveSync: QiraatLiveSync
    public var onWordChanged: ((MushafWord) -> Void)?
    public var reviewSection: (@MainActor (MushafWord) -> AnyView)?
    public let onClose: () -> Void

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.qiraatReferences) private var envReferences
    @State private var detent: PresentationDetent = .large

    @State private var currentWord: MushafWord
    @State private var currentSelection: QiraatSelection
    @State private var currentWordFont: CTFont?
    @State private var activeRefs: [MarkedWordRef]
    /// Loaded once off `@MainActor` when `envReferences` is empty and `referencesURL` is provided.
    @State private var loadedReferences: QiraatReferenceStore?
    /// Logical (span-merged) refs and the previous/next targets, resolved asynchronously off `@MainActor`.
    @State private var nav: QiraatNavSnapshot
    /// Bumped when live data for a page near the current word arrives, so `nav` is rebuilt.
    @State private var dataRevision = 0
    @State private var selectionTask: Task<Void, Never>?

    public init(
        item: QiraatWordSelection,
        catalog: QiraatCatalog,
        filter: QiraatFilter,
        store: QiraatStore?,
        orderedRefs: [MarkedWordRef],
        wordFont: CTFont?,
        pageWordsProvider: (@MainActor (Int) -> [MushafWord])? = nil,
        fontStore: QCFFontStore? = nil,
        fontProvider: (@MainActor (Int) -> CTFont?)? = nil,
        referencesURL: URL? = nil,
        notesStore: QiraatNotesStore = .shared,
        liveSync: QiraatLiveSync = .shared,
        onWordChanged: ((MushafWord) -> Void)? = nil,
        reviewSection: (@MainActor (MushafWord) -> AnyView)? = nil,
        onClose: @escaping () -> Void
    ) {
        self.item = item
        self.catalog = catalog
        self.filter = filter
        self.store = store
        self.orderedRefs = orderedRefs
        self.wordFont = wordFont
        self.pageWordsProvider = pageWordsProvider
        self.fontStore = fontStore
        self.fontProvider = fontProvider
        self.referencesURL = referencesURL
        self.notesStore = notesStore
        self._liveSync = ObservedObject(wrappedValue: liveSync)
        self.onWordChanged = onWordChanged
        self.reviewSection = reviewSection
        self.onClose = onClose

        // Keep currentSelection populated immediately from tapped item.selection (never flash empty state).
        _currentWord = State(initialValue: item.word)
        _currentSelection = State(initialValue: item.selection)
        _currentWordFont = State(initialValue: wordFont)
        _activeRefs = State(initialValue: orderedRefs)
        _nav = State(initialValue: QiraatNavResolver.initialSnapshot(word: item.word, refs: orderedRefs))
    }

    private var effectiveReferences: QiraatReferenceStore {
        if !envReferences.isEmpty { return envReferences }
        return loadedReferences ?? .empty
    }

    private var navKey: QiraatNavKey {
        QiraatNavKey(wordID: currentWord.id, refIDs: activeRefs.map(\.id), filter: filter, revision: dataRevision)
    }

    private func refreshNav() async {
        let requestedKey = navKey
        guard nav.key != requestedKey else { return }
        let snapshot = await QiraatNavResolver.resolve(
            key: requestedKey,
            word: currentWord,
            refs: activeRefs,
            store: store,
            filter: filter,
            pageWordsProvider: pageWordsProvider
        )
        guard !Task.isCancelled, navKey == requestedKey else { return }
        withMotion { nav = snapshot }
    }

    private var currentItem: QiraatWordSelection {
        QiraatWordSelection(word: currentWord, selection: currentSelection)
    }

    private var currentRef: MarkedWordRef {
        MarkedWordRef(word: currentWord)
    }

    /// The header glyph is drawn at the size it was loaded at (40 pt) and follows the title metric up to 72 pt.
    private func scaledWordFont(_ font: CTFont) -> CTFont {
        _ = dynamicTypeSize // Recompute when the SwiftUI Dynamic Type environment changes.
        let baseSize = CTFontGetSize(font)
        let scaledSize = UIFontMetrics(forTextStyle: .title1).scaledValue(for: baseSize)
        return CTFontCreateCopyWithAttributes(font, min(scaledSize, VariantCard.maxWordSize), nil, nil)
    }

    public var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    QiraatSheetNavigator(
                        orderedRefs: nav.logicalRefs,
                        currentRef: currentRef,
                        canNavigatePrevious: nav.previous != nil,
                        canNavigateNext: nav.next != nil,
                        onSelectPrevious: navigateToPrevious,
                        onSelectNext: navigateToNext,
                        onSelect: { ref in selectWord(ref.word) }
                    )
                    header
                    sheetActions
                    if let reviewSection {
                        reviewSection(currentWord)
                    }
                    if !currentSelection.variants.isEmpty {
                        sectionHeading("الفرش")
                        ForEach(currentSelection.variants) { VariantCard(variant: $0, catalog: catalog, filter: filter) }
                    }
                    if !currentSelection.rulings.isEmpty {
                        sectionHeading("الأصول")
                        ForEach(currentSelection.rulings) { RulingCard(ruling: $0, catalog: catalog, filter: filter) }
                    }
                    if currentSelection.variants.isEmpty && currentSelection.rulings.isEmpty {
                        emptyState
                    }
                    QiraatReportErrorLink(report: QiraatErrorReport(item: currentItem))
                }
                .padding()
            }
            .modifier(SheetContentSurface(useGlass: !reduceTransparency))
            .navigationTitle("القراءات العشر")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("إغلاق", action: onClose).accessibilityIdentifier("qiraat-sheet-close")
                }
            }
        }
        // Right to left whatever the app language: the differing words, reading attributions and
        // scholarly references are Arabic Quranic content. A modal sheet does not inherit the
        // reader's direction, so it is set on the page itself.
        .environment(\.layoutDirection, .rightToLeft)
        .environment(\.qiraatReferences, effectiveReferences)
        .tint(Color(uiColor: .mushafBrown))
        .presentationDetents([.medium, .large], selection: $detent)
        .modifier(SheetPresentationSurface(useGlass: !reduceTransparency))
        .simultaneousGesture(
            DragGesture(minimumDistance: 25)
                .onEnded { value in
                    let h = value.translation.width
                    let v = value.translation.height
                    guard abs(h) > abs(v) * 1.5 else { return }
                    if h > 30 {
                        // Finger moving right -> next word, like turning a page of a right-to-left book
                        navigateToNext()
                    } else if h < -30 {
                        // Finger moving left -> previous word
                        navigateToPrevious()
                    }
                }
        )
        .task(id: navKey) { await refreshNav() }
        .task(id: referencesURL) { await loadReferencesIfNeeded() }
        .task(id: currentWord.page) { await loadInitialFontIfNeeded() }
        .onReceive(NotificationCenter.default.publisher(for: .qiraatPageDidChange)) { note in
            // Pages the previous/next lookup can reach (see `QiraatNavResolver`) feed `nav`.
            if let page = note.userInfo?["page"] as? Int, abs(page - currentWord.page) <= 5 {
                dataRevision += 1
            }
            // Live data for the word's page arrived (a background sync, or a face saved from this card):
            // show it now instead of keeping the selection the card opened with.
            guard pageWordsProvider != nil, note.userInfo?["page"] as? Int == currentWord.page else { return }
            let targetWord = currentWord
            Task { @MainActor in
                let refreshed = await resolveSelectionAsync(for: targetWord)
                guard currentWord.id == targetWord.id, refreshed != currentSelection else { return }
                withMotion { currentSelection = refreshed }
            }
        }
        .onChange(of: item.word.id) { _, _ in
            selectionTask?.cancel()
            withMotion {
                currentWord = item.word
                currentSelection = item.selection
                currentWordFont = wordFont
                activeRefs = orderedRefs
                nav = QiraatNavResolver.initialSnapshot(word: item.word, refs: orderedRefs)
            }
        }
        .onDisappear { selectionTask?.cancel() }
    }

    private func loadReferencesIfNeeded() async {
        guard envReferences.isEmpty, loadedReferences == nil, let referencesURL else { return }
        let store = await QiraatReferenceStoreLoader.shared.load(directory: referencesURL)
        guard !Task.isCancelled else { return }
        loadedReferences = store
    }

    private func loadInitialFontIfNeeded() async {
        guard currentWordFont == nil else { return }
        let page = currentWord.page
        let resolved = await resolveFont(for: page)
        guard !Task.isCancelled, currentWord.page == page, let resolved else { return }
        currentWordFont = resolved
    }

    private struct SendableFont: @unchecked Sendable {
        let font: CTFont
    }

    private func resolveFont(for page: Int) async -> CTFont? {
        if let fontStore {
            return await Task.detached(priority: .userInitiated) {
                (try? fontStore.font(page: page, size: 40)).map(SendableFont.init)
            }.value?.font
        }
        return fontProvider?(page)
    }

    /// «الفرش» (the words that differ) and «الأصول» (the rules that colour a word), as VoiceOver headings.
    private func sectionHeading(_ title: LocalizedStringKey) -> some View {
        Text(title)
            .font(.subheadline.bold())
            .foregroundStyle(Color(uiColor: .mushafBrown))
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, 4)
            .accessibilityAddTraits(.isHeader)
    }

    private var emptyState: some View {
        VStack(spacing: 8) {
            Image(systemName: "checkmark.seal")
                .scaledFont(size: 36, relativeTo: .largeTitle)
                .foregroundStyle(Color(uiColor: .mushafBrown))
            Text("لا خلاف في هذه الكلمة")
                .font(.headline)
                .foregroundStyle(Color(uiColor: .mushafBrown))
            Text("متفق عليها بين القراء العشرة ورواتهم")
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 32)
        .accessibilityIdentifier("qiraat-sheet-empty-state")
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                if let currentWordFont {
                    // The exact Mushaf glyph, in its own page's font.
                    Text(verbatim: currentWord.glyph)
                        .font(Font(scaledWordFont(currentWordFont)))
                        .foregroundStyle(Color(uiColor: .mushafInk))
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                        .allowsTightening(true)
                        .layoutPriority(1)
                        // The QCF glyph is a private-use code point VoiceOver cannot pronounce; read the word itself.
                        .accessibilityLabel(Text(verbatim: currentWord.textUthmani))
                        .accessibilityAddTraits(.isHeader)
                } else {
                    Text(verbatim: currentWord.textUthmani).scaledFont(size: 30, weight: .bold)
                }
                Spacer()
                Text(verbatim: currentWord.ayahKey.description)
                    .font(.caption.bold()).foregroundStyle(.secondary)
                    .environment(\.layoutDirection, .leftToRight)
            }
            QiraatSyncStatusView(status: syncStatus)
        }
        .padding(.bottom, 4)
        .overlay(alignment: .bottom) { Divider() }
    }

    private var sheetActions: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 8) {
                compareLink
                Spacer(minLength: 0)
                QiraatNoteButton(word: currentWord, store: notesStore)
            }
            VStack(alignment: .leading, spacing: 4) {
                compareLink
                QiraatNoteButton(word: currentWord, store: notesStore)
            }
        }
    }

    private var compareLink: some View {
        NavigationLink {
            QiraatCompareView(item: currentItem, store: store, catalog: catalog)
        } label: {
            Label("قارن", systemImage: "rectangle.split.2x1")
                .font(.body.bold())
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .accessibilityIdentifier("qiraat-compare-open")
    }

    private var syncStatus: QiraatSyncStatus {
        let state = liveSync.pageState(for: currentWord.page)
        return QiraatSyncStatus.make(
            outcome: state.latestOutcome,
            lastSuccess: state.lastConfirmation,
            now: Date(),
            isOffline: false
        )
    }

    private func navigateToPrevious() {
        if let prev = nav.previous {
            selectWord(prev)
        }
    }

    private func navigateToNext() {
        if let next = nav.next {
            selectWord(next)
        }
    }

    private func resolveSelectionAsync(for word: MushafWord) async -> QiraatSelection {
        guard let store else { return QiraatSelection(variants: [], rulings: []) }
        let pageWords = pageWordsProvider?(word.page) ?? []
        let ctx = await WordContextIndex.shared.context(
            page: word.page,
            filter: filter,
            qiraatStore: store,
            pageWords: pageWords
        )
        let wordCtx = ctx.words[word.id]
        return QiraatSelection(variants: wordCtx?.variants ?? [], rulings: wordCtx?.rulings ?? [])
    }

    private func selectWord(_ word: MushafWord) {
        selectionTask?.cancel()
        let pageChanged = word.page != currentWord.page

        // Fast path: when staying on the same page with a cached WordContextIndex, update immediately without flicker.
        if !pageChanged, let store,
           let cached = WordContextIndex.shared.cachedContext(store: store, page: word.page, filter: filter) {
            let wordCtx = cached.words[word.id]
            let newSelection = QiraatSelection(variants: wordCtx?.variants ?? [], rulings: wordCtx?.rulings ?? [])
            withMotion {
                currentWord = word
                currentSelection = newSelection
            }
            onWordChanged?(word)
            return
        }

        // Async path: resolve word selection, page refs, and page font off `@MainActor` (never blocking taps).
        let store = self.store
        let filter = self.filter
        let pageWordsProvider = self.pageWordsProvider
        let previousRefs = self.activeRefs
        let previousFont = self.currentWordFont

        selectionTask = Task { @MainActor in
            let pWords = pageWordsProvider?(word.page) ?? []
            let newSelection: QiraatSelection
            let newRefs: [MarkedWordRef]
            if let store {
                async let contextTask = WordContextIndex.shared.context(
                    page: word.page,
                    filter: filter,
                    qiraatStore: store,
                    pageWords: pWords
                )
                async let refsTask: [MarkedWordRef] = pageChanged
                    ? Task.detached(priority: .userInitiated) {
                        guard let marks = store.marks(page: word.page) else { return [] }
                        return QiraatWordOrder.markedWords(pages: [word.page], words: pWords, marks: marks, filter: filter)
                    }.value
                    : previousRefs

                let (ctx, resolvedRefs) = await (contextTask, refsTask)
                let wordCtx = ctx.words[word.id]
                newSelection = QiraatSelection(variants: wordCtx?.variants ?? [], rulings: wordCtx?.rulings ?? [])
                newRefs = resolvedRefs
            } else {
                newSelection = QiraatSelection(variants: [], rulings: [])
                newRefs = pageChanged ? [] : previousRefs
            }

            let newFont = pageChanged ? (await resolveFont(for: word.page) ?? previousFont) : previousFont
            guard !Task.isCancelled else { return }

            let resolvedSnapshot = await QiraatNavResolver.resolve(
                key: QiraatNavKey(wordID: word.id, refIDs: newRefs.map(\.id), filter: filter, revision: dataRevision),
                word: word,
                refs: newRefs,
                store: store,
                filter: filter,
                pageWordsProvider: pageWordsProvider
            )
            guard !Task.isCancelled else { return }

            withMotion {
                nav = resolvedSnapshot
                currentWord = word
                currentSelection = newSelection
                currentWordFont = newFont
                if pageChanged {
                    activeRefs = newRefs
                }
            }

            onWordChanged?(word)

            WordContextIndex.shared.cancelObsolete(around: word.page)
            if let store {
                WordContextIndex.shared.prefetch(
                    pages: [word.page - 1, word.page + 1],
                    filter: filter,
                    qiraatStore: store,
                    wordsMap: [
                        word.page - 1: pageWordsProvider?(word.page - 1) ?? [],
                        word.page + 1: pageWordsProvider?(word.page + 1) ?? []
                    ]
                )
            }
        }
    }
}

/// Identifies the inputs a `QiraatNavSnapshot` was built from.
private struct QiraatNavKey: Hashable, Sendable {
    let wordID: MushafWord.ID
    let refIDs: [MarkedWordRef.ID]
    let filter: QiraatFilter
    let revision: Int
}

/// The span-merged refs and the previous/next navigation targets for one word.
private struct QiraatNavSnapshot: Sendable {
    let key: QiraatNavKey?
    let logicalRefs: [MarkedWordRef]
    let previous: MushafWord?
    let next: MushafWord?
}

/// Asynchronous computation of `QiraatNavSnapshot`: computes span-merged refs and adjacent-page
/// prev/next marked words off `@MainActor`.
private enum QiraatNavResolver {
    static func initialSnapshot(word: MushafWord, refs: [MarkedWordRef]) -> QiraatNavSnapshot {
        let current = MarkedWordRef(word: word)
        return QiraatNavSnapshot(
            key: nil,
            logicalRefs: refs,
            previous: refs.previous(before: current)?.word,
            next: refs.next(after: current)?.word
        )
    }

    @MainActor
    static func resolve(
        key: QiraatNavKey,
        word: MushafWord,
        refs: [MarkedWordRef],
        store: QiraatStore?,
        filter: QiraatFilter,
        pageWordsProvider: (@MainActor (Int) -> [MushafWord])?
    ) async -> QiraatNavSnapshot {
        let current = MarkedWordRef(word: word)
        let pageWords = pageWordsProvider?(word.page) ?? []
        let pageContext: PageWordContext?
        if let store {
            pageContext = await WordContextIndex.shared.context(
                page: word.page,
                filter: filter,
                qiraatStore: store,
                pageWords: pageWords
            )
        } else {
            pageContext = nil
        }

        let computed = await Task.detached(priority: .userInitiated) {
            let logical = logicalRefs(refs, context: pageContext)
            let prevOnPage = previousLogicalWord(before: current, refs: refs, context: pageContext)
            let nextOnPage = nextLogicalWord(after: current, refs: refs, context: pageContext)
            return (logical, prevOnPage, nextOnPage)
        }.value

        var prevWord = computed.1
        if prevWord == nil, word.page > 1, let store {
            for p in stride(from: word.page - 1, through: max(1, word.page - 5), by: -1) {
                guard !Task.isCancelled else { break }
                let pWords = pageWordsProvider?(p) ?? []
                guard !pWords.isEmpty else { continue }
                let found = await Task.detached(priority: .userInitiated) { () -> MushafWord? in
                    guard let pMarks = store.marks(page: p) else { return nil }
                    return QiraatWordOrder.markedWords(pages: [p], words: pWords, marks: pMarks, filter: filter).last?.word
                }.value
                if let found {
                    prevWord = found
                    break
                }
            }
        }

        var nextWord = computed.2
        if nextWord == nil, word.page < mushafPageCount, let store {
            for p in (word.page + 1)...min(mushafPageCount, word.page + 5) {
                guard !Task.isCancelled else { break }
                let pWords = pageWordsProvider?(p) ?? []
                guard !pWords.isEmpty else { continue }
                let found = await Task.detached(priority: .userInitiated) { () -> MushafWord? in
                    guard let pMarks = store.marks(page: p) else { return nil }
                    return QiraatWordOrder.markedWords(pages: [p], words: pWords, marks: pMarks, filter: filter).first?.word
                }.value
                if let found {
                    nextWord = found
                    break
                }
            }
        }

        return QiraatNavSnapshot(
            key: key,
            logicalRefs: computed.0,
            previous: prevWord,
            next: nextWord
        )
    }

    private nonisolated static func logicalRefs(_ refs: [MarkedWordRef], context: PageWordContext?) -> [MarkedWordRef] {
        var result: [MarkedWordRef] = []
        for ref in refs {
            if let last = result.last, isSameLogicalSpan(wordA: last.word, wordB: ref.word, context: context) {
                continue
            }
            result.append(ref)
        }
        return result
    }

    private nonisolated static func isSameLogicalSpan(
        wordA: MushafWord,
        wordB: MushafWord,
        context: PageWordContext?
    ) -> Bool {
        guard wordA.ayahKey == wordB.ayahKey, let context else { return false }
        guard let ctxA = context.words[wordA.id], let ctxB = context.words[wordB.id] else { return false }
        let hasSharedSpanVariant = ctxA.variants.contains { v in
            v.endToken > v.startToken && ctxB.variants.contains(where: { $0.id == v.id })
        }
        let hasSharedSpanRuling = ctxA.rulings.contains { r in
            r.endToken > r.startToken && ctxB.rulings.contains(where: { $0.id == r.id })
        }
        guard hasSharedSpanVariant || hasSharedSpanRuling else { return false }
        let extraVariants = ctxB.variants.filter { !ctxA.variants.contains($0) }
        let extraRulings = ctxB.rulings.filter { !ctxA.rulings.contains($0) }
        return extraVariants.isEmpty && extraRulings.isEmpty
    }

    private nonisolated static func nextLogicalWord(
        after currentRef: MarkedWordRef,
        refs: [MarkedWordRef],
        context: PageWordContext?
    ) -> MushafWord? {
        guard let currentIndex = refs.firstIndex(where: { $0.id == currentRef.id }) else {
            return refs.first(where: { !QiraatWordOrder.comesBefore($0.word, currentRef.word) })?.word
        }
        var nextIndex = currentIndex + 1
        while nextIndex < refs.count {
            let candidate = refs[nextIndex].word
            if isSameLogicalSpan(wordA: currentRef.word, wordB: candidate, context: context) {
                nextIndex += 1
            } else {
                return candidate
            }
        }
        return nil
    }

    private nonisolated static func previousLogicalWord(
        before currentRef: MarkedWordRef,
        refs: [MarkedWordRef],
        context: PageWordContext?
    ) -> MushafWord? {
        guard let currentIndex = refs.firstIndex(where: { $0.id == currentRef.id }) else {
            return refs.last(where: { QiraatWordOrder.comesBefore($0.word, currentRef.word) })?.word
        }
        var prevIndex = currentIndex - 1
        while prevIndex >= 0 {
            let candidate = refs[prevIndex].word
            if prevIndex > 0 && isSameLogicalSpan(wordA: refs[prevIndex - 1].word, wordB: candidate, context: context) {
                prevIndex -= 1
            } else {
                return candidate
            }
        }
        return nil
    }
}

/// The sheet's content surface. The paper is a light tint (still opaque enough for the text's contrast)
/// so the sheet's own glass bar shows, with a soft scroll edge under it; the opaque paper when transparency is reduced.
private struct SheetContentSurface: ViewModifier {
    let useGlass: Bool

    func body(content: Content) -> some View {
        if useGlass {
            content
                .background(Color(uiColor: .mushafPaper).opacity(0.94))
                .scrollEdgeEffectStyle(.soft, for: .top)
                .scrollEdgeEffectStyle(.soft, for: .bottom)
        } else {
            content.background(Color(uiColor: .mushafPaper))
        }
    }
}

/// Clears the sheet's own background so the paper tint above and the system glass chrome carry it.
private struct SheetPresentationSurface: ViewModifier {
    let useGlass: Bool

    func body(content: Content) -> some View {
        if useGlass {
            content.presentationBackground(.clear)
        } else {
            content
        }
    }
}
