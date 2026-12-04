import AppFoundation
import Foundation
import MutshabehatFeature
import SwiftUI
import XCTest

final class MutshabehatFeatureTests: XCTestCase {
    private var tempFiles: [URL] = []

    override func tearDown() {
        for url in tempFiles {
            for suffix in ["", "-wal", "-shm"] {
                try? FileManager.default.removeItem(atPath: url.path + suffix)
            }
        }
        tempFiles.removeAll()
        super.tearDown()
    }

    private func makeTempDBURL(_ prefix: String = "mutshabehat_feature") -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(prefix)_\(UUID().uuidString).sqlite")
        tempFiles.append(url)
        return url
    }

    // MARK: - ArabicDiffAlgorithm Dagger Alef Normalization

    func testArabicDiffAlgorithmDaggerAlefNormalization() {
        // Dagger alef (U+0670) must be substituted with standard alef before stripping harakat.
        let stripped = ArabicDiffAlgorithm.stripTashkeel("ٱلرَّحْمَٰنِ")
        XCTAssertEqual(stripped, "ٱلرحمان")

        let normalizedWithDagger = ArabicDiffAlgorithm.normalizeArabic("ذَٰلِكَ")
        let normalizedWithAlef = ArabicDiffAlgorithm.normalizeArabic("ذالك")
        XCTAssertEqual(normalizedWithDagger, "ذالك")
        XCTAssertEqual(normalizedWithDagger, normalizedWithAlef)

        let diffTokens = ArabicDiffAlgorithm.computeWordDiff(textA: "ذَٰلِكَ الكتاب", textB: "ذالك الكتاب")
        XCTAssertEqual(diffTokens.count, 2)
        XCTAssertEqual(diffTokens[0].status, .same)
        XCTAssertEqual(diffTokens[1].status, .same)
    }

    // MARK: - MutshabehatPartStyle ("normal" vs .blank)

    func testMutshabehatPartStyleNormalVsBlank() {
        // "normal" must map to nil so plain mushaf text stays unstyled without background or underline.
        XCTAssertNil(MutshabehatPartStyle(rawType: "normal"))
        XCTAssertEqual(MutshabehatPartStyle(rawType: "blank"), .blank)
        XCTAssertNil(MutshabehatPartStyle.blank.nonColorUnderline)
        XCTAssertNil(MutshabehatPartStyle.blank.spokenKind)

        let normalPart = PersonalPart(id: "1", type: "normal", text: "نِعْمَةَ", sortOrder: 0)
        let blankPart = PersonalPart(id: "2", type: "blank", text: "ٱللَّهِ", sortOrder: 1)
        let diffPart = PersonalPart(id: "3", type: "diff", text: "مُوسَىٰ", sortOrder: 2)

        let attributed = ArabicDiffView.buildAttributedText(for: [normalPart, blankPart, diffPart])
        let runs = Array(attributed.runs)
        XCTAssertGreaterThanOrEqual(runs.count, 3)

        // First run is "normal": no backgroundColor, no underlineStyle.
        XCTAssertNil(runs[0].backgroundColor)
        XCTAssertNil(runs[0].underlineStyle)

        // Blank run: gets .blank backgroundColor, no underlineStyle.
        let blankRun = runs.first { String(attributed[$0.range].characters) == "ٱللَّهِ" }
        XCTAssertNotNil(blankRun?.backgroundColor)
        XCTAssertNil(blankRun?.underlineStyle)

        // Diff run: gets backgroundColor and underlineStyle.
        let diffRun = runs.first { String(attributed[$0.range].characters) == "مُوسَىٰ" }
        XCTAssertNotNil(diffRun?.backgroundColor)
        XCTAssertNotNil(diffRun?.underlineStyle)
    }

    // MARK: - MutshabehatRepository Async CRUD & Import

    func testMutshabehatRepositoryAsyncCRUDAndImport() async throws {
        let dbURL = makeTempDBURL()
        let repo = MutshabehatRepository(url: dbURL)

        let groupId = UUID().uuidString
        let group = PersonalGroup(
            id: groupId,
            title: "اختبار المستودع",
            color: "#EF4444",
            status: "published",
            favorite: false,
            completed: false,
            note: "ملاحظة",
            verses: [
                PersonalVerse(
                    id: UUID().uuidString,
                    groupId: groupId,
                    surah: "البقرة",
                    ayah: 255,
                    parts: [
                        PersonalPart(id: UUID().uuidString, type: "shared", text: "الله لا إله إلا هو", sortOrder: 0),
                        PersonalPart(id: UUID().uuidString, type: "normal", text: "الحي القيوم", sortOrder: 1)
                    ]
                )
            ]
        )

        try await repo.saveGroup(group)
        let fetched = try await repo.fetchPersonalGroups()
        XCTAssertEqual(fetched.count, 1)
        XCTAssertEqual(fetched.first?.title, "اختبار المستودع")

        let surahs = try await repo.allSurahNames()
        XCTAssertEqual(surahs, ["البقرة"])

        let favOnlyBefore = try await repo.fetchPersonalGroups(favoritesOnly: true)
        XCTAssertTrue(favOnlyBefore.isEmpty)

        let toggled = try await repo.toggleFavorite(groupId: groupId)
        XCTAssertTrue(toggled)

        let favOnlyAfter = try await repo.fetchPersonalGroups(favoritesOnly: true)
        XCTAssertEqual(favOnlyAfter.map(\.id), [groupId])

        let automatedJSON = ##"[{"id":7,"title":"آلية ١","color":"#3B82F6","surahs":["آل عمران"],"verses":[{"surah":"آل عمران","ayah":2,"parts":[{"type":"normal","text":"الله لا إله إلا هو الحي القيوم"}]}]}]"##
        let importedCount = try await repo.importAutomatedJSON(data: Data(automatedJSON.utf8))
        XCTAssertEqual(importedCount, 1)

        let automated = try await repo.fetchAutomatedGroups()
        XCTAssertEqual(automated.count, 1)
        XCTAssertEqual(automated.first?.copied, false)

        let copied = try await repo.copyToPersonal(automatedId: 7)
        XCTAssertTrue(copied)

        let automatedAfterCopy = try await repo.fetchAutomatedGroups()
        XCTAssertEqual(automatedAfterCopy.first?.copied, true)

        let allPersonalAfterCopy = try await repo.fetchPersonalGroups()
        XCTAssertEqual(allPersonalAfterCopy.count, 2)

        try await repo.deleteGroup(groupId: groupId)
        let fetchedDeleted = try await repo.fetchPersonalGroup(id: groupId)
        XCTAssertNil(fetchedDeleted)

        await repo.close()
    }

    func testMutshabehatDatabaseSeedInjection() throws {
        let seedURL = makeTempDBURL("seed")
        do {
            let seedDB = MutshabehatDatabase(url: seedURL)
            try seedDB.saveGroup(PersonalGroup(id: "seed-1", title: "مجموعة البذرة", verses: []))
            seedDB.close()
        }

        let targetURL = makeTempDBURL("seeded_target")
        let targetDB = MutshabehatDatabase(url: targetURL, seedDatabaseURL: seedURL)
        defer { targetDB.close() }
        XCTAssertEqual(targetDB.fetchPersonalGroup(id: "seed-1")?.title, "مجموعة البذرة")
    }

    // MARK: - Magazine Block Building & Theme

    func testMagazineBlockBuildingWithoutSingleOrCompact() {
        struct Item: Identifiable, Equatable { let id: Int }

        XCTAssertTrue(buildMagazineBlocks(from: [Item]()).isEmpty)

        let sizes: [MagazineCardSize] = [.hero, .tall]
        XCTAssertEqual(sizes.count, 2)

        for count in 1...7 {
            let items = (1...count).map(Item.init)
            let blocks = buildMagazineBlocks(from: items)
            var flattened: [Int] = []
            for block in blocks {
                switch block {
                case .hero(let item):
                    flattened.append(item.id)
                case .pair(let first, let second):
                    flattened.append(first.id)
                    flattened.append(second.id)
                }
            }
            XCTAssertEqual(flattened, Array(1...count), "Count \(count) should preserve every item in order")
        }

        // Specifically verify 3 items -> [.hero(1), .pair(2, 3)] and 2 items -> [.hero(1), .hero(2)]
        let twoBlocks = buildMagazineBlocks(from: [Item(id: 1), Item(id: 2)])
        XCTAssertEqual(twoBlocks.map(\.id), ["hero-1", "hero-2"])

        let threeBlocks = buildMagazineBlocks(from: [Item(id: 1), Item(id: 2), Item(id: 3)])
        XCTAssertEqual(threeBlocks.map(\.id), ["hero-1", "pair-2-3"])

        // Deterministic theme color caching
        let c1 = MutshabehatMagazineTheme.color(for: "g1", customColor: "#55b94f")
        let c2 = MutshabehatMagazineTheme.color(for: "g1", customColor: "#55b94f")
        XCTAssertEqual(c1, c2)
        let custom1 = MutshabehatMagazineTheme.color(for: "g2", customColor: "#EF4444")
        let custom2 = MutshabehatMagazineTheme.color(for: "g3", customColor: " #ef4444 ")
        XCTAssertEqual(custom1, custom2)
    }
}
