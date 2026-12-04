import AppFoundation
import DesignSystem
import Foundation
@testable import MushafCore
import SwiftUI
import XCTest
@testable import QiraatFeature

@MainActor
final class QiraatFeatureTests: XCTestCase {
    private var tempDirectories: [URL] = []

    override func tearDown() async throws {
        for dir in tempDirectories {
            try? FileManager.default.removeItem(at: dir)
        }
        tempDirectories.removeAll()
        try await super.tearDown()
    }

    private func makeTempDir(_ prefix: String = "qiraat-feature-test") throws -> URL {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("\(prefix)-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        tempDirectories.append(dir)
        return dir
    }

    private func sampleCatalog() throws -> QiraatCatalog {
        let json = """
        {
          "schemaVersion": 1,
          "source": "api",
          "fetchedAt": "2026-10-10T00:00:00Z",
          "pageCount": 604,
          "readers": [
            {"id": "Q01", "nameAr": "نافع المدني", "nameArShort": "نافع", "color": "#2563EB", "sortOrder": 1},
            {"id": "Q02", "nameAr": "ابن كثير المكي", "nameArShort": "ابن كثير", "color": "#16A34A", "sortOrder": 2},
            {"id": "Q05", "nameAr": "عاصم الكوفي", "nameArShort": "عاصم", "color": "#EA580C", "sortOrder": 5}
          ],
          "narrators": [
            {"id": "Q01-R01", "readerId": "Q01", "nameAr": "قالون", "color": "#60A5FA", "sortOrder": 1},
            {"id": "Q01-R02", "readerId": "Q01", "nameAr": "ورش", "color": "#1D4ED8", "sortOrder": 2},
            {"id": "Q02-R01", "readerId": "Q02", "nameAr": "البزي", "color": "#4ADE80", "sortOrder": 1},
            {"id": "Q02-R02", "readerId": "Q02", "nameAr": "قنبل", "color": "#15803D", "sortOrder": 2},
            {"id": "Q05-R01", "readerId": "Q05", "nameAr": "شعبة", "color": "#FB923C", "sortOrder": 1},
            {"id": "Q05-R02", "readerId": "Q05", "nameAr": "حفص", "color": "#C2410C", "sortOrder": 2}
          ],
          "multiReaderColor": "#3F6212",
          "performanceColor": "#4F46E5",
          "unresolvedColor": "#8a8a8a"
        }
        """
        return try JSONDecoder().decode(QiraatCatalog.self, from: Data(json.utf8))
    }

    // MARK: - QiraatNotesStore O(1) index & serialized async load

    func testNotesStoreSyncInitAndO1DictionaryIndex() throws {
        let dir = try makeTempDir("notes-sync")
        let url = dir.appendingPathComponent("notes.sqlite")
        let store = QiraatNotesStore(url: url)

        XCTAssertTrue(store.isLoaded)
        XCTAssertNil(store.loadError)

        try store.setNote("Test note 1", page: 1, surah: 1, ayah: 1, token: 1)
        try store.setFavorite(true, page: 2, surah: 2, ayah: 5, token: 3)

        let note1 = try XCTUnwrap(store.note(surah: 1, ayah: 1, token: 1))
        XCTAssertEqual(note1.note, "Test note 1")
        XCTAssertFalse(note1.favorite)

        let note2 = try XCTUnwrap(store.note(surah: 2, ayah: 5, token: 3))
        XCTAssertTrue(note2.favorite)
        XCTAssertEqual(note2.note, "")

        XCTAssertNil(store.note(surah: 1, ayah: 1, token: 99))

        try store.delete(id: note1.id)
        XCTAssertNil(store.note(surah: 1, ayah: 1, token: 1))
        XCTAssertNotNil(store.note(surah: 2, ayah: 5, token: 3))
    }

    func testNotesStoreAsyncLoadSerializesEarlyWritesBehindInitialLoadCompletion() async throws {
        let dir = try makeTempDir("notes-async")
        let url = dir.appendingPathComponent("notes.sqlite")

        // Seed initial DB on disk synchronously, then close.
        var seededID: String!
        var seededCreatedAt: Date!
        do {
            let seed = QiraatNotesStore(url: url)
            try seed.setFavorite(true, page: 1, surah: 1, ayah: 4, token: 1)
            let existing = try XCTUnwrap(seed.note(surah: 1, ayah: 4, token: 1))
            seededID = existing.id
            seededCreatedAt = existing.createdAt
        }

        // Open asynchronously (the `.shared` init path), then write immediately before awaiting load.
        let asyncStore = QiraatNotesStore(url: url, loadAsynchronously: true)
        try asyncStore.setNote("Updated behind initial load", page: 1, surah: 1, ayah: 4, token: 1)
        try asyncStore.setFavorite(true, page: 1, surah: 1, ayah: 5, token: 2)
        await asyncStore.awaitInitialLoad()

        XCTAssertTrue(asyncStore.isLoaded)
        XCTAssertNil(asyncStore.loadError)

        // Pre-existing row identity and favorite flag must be preserved across serialized write.
        let merged = try XCTUnwrap(asyncStore.note(surah: 1, ayah: 4, token: 1))
        XCTAssertEqual(merged.id, seededID)
        XCTAssertEqual(merged.createdAt, seededCreatedAt)
        XCTAssertTrue(merged.favorite)
        XCTAssertEqual(merged.note, "Updated behind initial load")

        let added = try XCTUnwrap(asyncStore.note(surah: 1, ayah: 5, token: 2))
        XCTAssertTrue(added.favorite)
        XCTAssertEqual(try asyncStore.list().count, 2)
    }

    // MARK: - QiraatLegend non-evicting 604-page scan

    func testLegendScanAndUsulCategoriesDoNotEvictQiraatStoreLRU() throws {
        let dir = try makeTempDir("legend-non-evicting")
        let catalog = try sampleCatalog()
        try JSONEncoder().encode(catalog).write(to: dir.appendingPathComponent("catalog.json"))

        func pageJSON(_ number: Int, category: String? = nil, categoryAr: String? = nil, color: String? = nil) -> Data {
            let rulings: String
            if let category, let categoryAr, let color {
                rulings = """
                [{"id":"r-\(number)","category":"\(category)","categoryAr":"\(categoryAr)","color":"\(color)","wordAnchored":true,"surah":2,"ayah":\(number),"startToken":1,"endToken":1,"baseText":"كلمة","verificationStatus":"VERIFIED","hasAlternate":false,"attribution":[{"authorityId":"Q01-R02","action":"إمالة"}],"readings":[{"readingId":"Q01-R02","action":"إمالة","isDefault":true}]}]
                """
            } else {
                rulings = "[]"
            }
            let raw = """
            {"pageNumber":\(number),"variants":[],"rulings":\(rulings),"rules":[]}
            """
            return Data(raw.utf8)
        }

        let p1URL = dir.appendingPathComponent("page-001.json")
        let p2URL = dir.appendingPathComponent("page-002.json")
        try pageJSON(1).write(to: p1URL)
        try pageJSON(2).write(to: p2URL)
        try pageJSON(3, category: "IMALAH_TAQLIL", categoryAr: "الممال والمقلل", color: "#C026D3")
            .write(to: dir.appendingPathComponent("page-003.json"))
        try pageJSON(4, category: "TARQIQ_RA", categoryAr: "ترقيق الراء", color: "#B45309")
            .write(to: dir.appendingPathComponent("page-004.json"))

        // Capacity of 2: warm pages 1 and 2 into the store's LRU cache, then remove their files on disk.
        let store = try QiraatStore(directory: dir, capacity: 2)
        XCTAssertNotNil(store.page(1))
        XCTAssertNotNil(store.page(2))
        try FileManager.default.removeItem(at: p1URL)
        try FileManager.default.removeItem(at: p2URL)

        // Scanning all pages via QiraatLegend must read pages 3 & 4 without evicting pages 1 & 2 from `store`.
        let categories = QiraatLegend.usulCategories(store: store)
        XCTAssertEqual(categories.map(\.code), ["IMALAH_TAQLIL", "TARQIQ_RA"])

        let scanned = QiraatLegend.scan(store: store)
        XCTAssertEqual(scanned.categories.map(\.code), ["IMALAH_TAQLIL", "TARQIQ_RA"])

        XCTAssertNotNil(store.page(1), "page 1 must still be cached in QiraatStore LRU after legend scan")
        XCTAssertNotNil(store.page(2), "page 2 must still be cached in QiraatStore LRU after legend scan")

        // Verify hidesUsul is respected by decodePageWithoutEviction.
        store.hidesUsul = true
        let hiddenPage3 = try XCTUnwrap(QiraatLegend.decodePageWithoutEviction(3, from: store))
        XCTAssertTrue(hiddenPage3.rulings.isEmpty)
        XCTAssertTrue(QiraatLegend.usulCategories(store: store).isEmpty)

        // Verify QiraatLegendMark.of and QiraatLegend.entries remain intact.
        XCTAssertEqual(QiraatLegendMark.of(.single(color: "#000000")), .solidLine)
        XCTAssertEqual(QiraatLegendMark.of(.multiReader(colors: [])), .segmentedLine)
        XCTAssertEqual(QiraatLegendMark.of(.performance), .performanceLine)
        XCTAssertEqual(QiraatLegendMark.of(.unresolved), .unresolvedLine)
        XCTAssertFalse(QiraatLegend.entries(catalog: catalog, usulCategories: categories).isEmpty)
    }

    // MARK: - QiraatClassificationLine & QiraatClassification

    func testClassificationLineCleanupPreservesChipsAndClassificationLogic() {
        let variant = QiraatVariant(
            id: "v1",
            surah: 1,
            ayah: 4,
            startToken: 1,
            endToken: 1,
            hafsText: "مَٰلِكِ",
            variantText: "مَلِكِ",
            differenceType: "HARAKAH",
            verificationStatus: "VERIFIED",
            readingIds: ["Q01-R01"]
        )
        let variantLine = QiraatClassificationLine(variant: variant)
        XCTAssertEqual(variantLine.chips.count, 1)
        XCTAssertEqual(variantLine.chips[0].localizationKey, "qiraat.difference.HARAKAH")
        XCTAssertEqual(QiraatClassification.classification(for: variant), "فرش الحروف › تشكيل")

        let ruling = QiraatRuling(
            id: "r1",
            category: "IMALAH_TAQLIL",
            categoryAr: "الممال والمقلل",
            color: "#C026D3",
            wordAnchored: true,
            surah: 2,
            ayah: 1,
            startToken: 1,
            endToken: 1,
            baseText: "هدى",
            verificationStatus: "VERIFIED",
            hasAlternate: false,
            attribution: [QiraatRulingAttribution(authorityId: "Q06-R01", action: "إمالة")],
            readings: []
        )
        let rulingLine = QiraatClassificationLine(ruling: ruling)
        XCTAssertEqual(rulingLine.chips.map(\.name), ["الممال والمقلل", "إمالة"])
        XCTAssertEqual(rulingLine.chips.first?.colorHex, "#C026D3")
        XCTAssertEqual(QiraatClassification.classification(for: ruling), "أصول القراءات › الممال والمقلل › إمالة")
    }

    // MARK: - Catalog & Sync Helpers

    func testSortedReadersAndLiveSyncHelpers() throws {
        let catalog = try sampleCatalog()
        XCTAssertEqual(catalog.sortedReaders.map(\.id), ["Q01", "Q02", "Q05"])
        XCTAssertEqual(AuthorityPill.initial(ofName: "الإمام الكسائي"), "ك")
        XCTAssertEqual(QiraatBulkSync.order(around: 3, total: 5), [3, 4, 2, 5, 1])

        let decoded = try QiraatLiveSync.decodeVersions(Data(#"{"pages":[{"page":1,"version":"abc"},{"page":2,"version":42}]}"#.utf8))
        XCTAssertEqual(decoded, [1: "abc", 2: "42"])

        let status = QiraatSyncStatus.make(outcome: .updated, lastSuccess: nil, now: Date(), isOffline: false)
        XCTAssertEqual(status.kind, .current)
    }

    func testQiraatSheetAcceptsReviewSectionSlotWithoutReviewEditor() throws {
        let catalog = try sampleCatalog()
        let word = MushafWord(
            id: "w1",
            page: 1,
            line: 1,
            indexInLine: 1,
            ayahKey: AyahKey(surah: 1, ayah: 4),
            indexInAyah: 1,
            charType: .word,
            glyph: "a",
            textUthmani: "مَٰلِكِ"
        )
        let selection = QiraatWordSelection(word: word, selection: QiraatSelection(variants: [], rulings: []))
        let sheet = QiraatSheet(
            item: selection,
            catalog: catalog,
            filter: .all,
            store: nil,
            orderedRefs: [],
            wordFont: nil,
            reviewSection: { tapped in AnyView(Text(verbatim: tapped.textUthmani)) },
            onClose: {}
        )
        XCTAssertNotNil(sheet.reviewSection)
    }
}
