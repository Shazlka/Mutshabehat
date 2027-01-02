import CoreGraphics
import MushafCore
import XCTest
@testable import Mutshabehat

final class QiraatWordWindowTests: XCTestCase {
    private let container = CGSize(width: 400, height: 800)
    private let popup = CGSize(width: 320, height: 200)

    func testTheDetailedSheetIsTheDefault() {
        XCTAssertEqual(QiraatWordWindowStyle(stored: ""), .detailed)
        XCTAssertEqual(QiraatWordWindowStyle(stored: "garbage"), .detailed)
        XCTAssertEqual(QiraatWordWindowStyle(stored: "simple"), .simple)
    }

    func testAWordOnAnUpperLineGetsThePopupBelowIt() {
        let word = CGRect(x: 180, y: 120, width: 40, height: 30)
        let p = QiraatPopupPlacement.make(anchor: word, popup: popup, container: container, topInset: 50, bottomInset: 30)
        XCTAssertEqual(p.side, .below)
        XCTAssertGreaterThanOrEqual(p.origin.y, word.maxY, "the word and its line stay visible")
    }

    func testAWordOnALowerLineGetsThePopupAboveIt() {
        let word = CGRect(x: 180, y: 600, width: 40, height: 30)
        let p = QiraatPopupPlacement.make(anchor: word, popup: popup, container: container, topInset: 50, bottomInset: 30)
        XCTAssertEqual(p.side, .above)
        XCTAssertLessThanOrEqual(p.origin.y + popup.height, word.minY)
    }

    func testTheLastLineFlipsUpAndTheFirstLineFlipsDownWhenTheChosenSideIsTooSmall() {
        let first = CGRect(x: 180, y: 60, width: 40, height: 30)
        XCTAssertEqual(QiraatPopupPlacement.make(anchor: first, popup: popup, container: container, topInset: 50, bottomInset: 30).side, .below)
        let last = CGRect(x: 180, y: 720, width: 40, height: 30)
        XCTAssertEqual(QiraatPopupPlacement.make(anchor: last, popup: popup, container: container, topInset: 50, bottomInset: 30).side, .above)
        // An upper word with a tall box that only fits above still flips.
        let tall = CGSize(width: 320, height: 500)
        let near = CGRect(x: 180, y: 380, width: 40, height: 30)
        XCTAssertEqual(QiraatPopupPlacement.make(anchor: near, popup: tall, container: container, topInset: 50, bottomInset: 30).side, .below)
    }

    func testTheBoxStaysOnScreenAndThePointerKeepsTheWord() {
        let edge = CGRect(x: 2, y: 300, width: 30, height: 30)
        let p = QiraatPopupPlacement.make(anchor: edge, popup: popup, container: container)
        XCTAssertGreaterThanOrEqual(p.origin.x, QiraatPopupPlacement.margin)
        XCTAssertEqual(p.origin.x + p.pointerX, edge.midX, accuracy: 20.5, "the pointer sits over the word")
    }

    func testAWordReachedWithTheArrowsDocksAtTheBottom() {
        let p = QiraatPopupPlacement.make(anchor: nil, popup: popup, container: container, bottomInset: 30)
        XCTAssertEqual(p.side, .docked)
        XCTAssertLessThanOrEqual(p.origin.y + popup.height, container.height - 30)
    }

    func testTheExpandedBoxIsNeverTallerThanSixtyPercent() {
        XCTAssertLessThanOrEqual(QiraatPopupPlacement.maxExpandedHeight(anchor: nil, container: container), 480)
        XCTAssertLessThanOrEqual(QiraatPopupPlacement.maxExpandedHeight(anchor: CGRect(x: 0, y: 400, width: 10, height: 10), container: container), 480)
    }

    func testTheExpandedBoxNeverCoversTheTappedWord() {
        for y in stride(from: 100.0, through: 720.0, by: 40.0) {
            let word = CGRect(x: 180, y: y, width: 40, height: 30)
            let height = QiraatPopupPlacement.maxExpandedHeight(anchor: word, container: container, topInset: 50, bottomInset: 30)
            let side = QiraatPopupPlacement.side(anchor: word, needed: height, container: container, topInset: 50, bottomInset: 30)
            let p = QiraatPopupPlacement.make(anchor: word, popup: CGSize(width: 400, height: height), container: container,
                                              topInset: 50, bottomInset: 30, forcedSide: side)
            let box = CGRect(origin: p.origin, size: CGSize(width: 400, height: height))
            XCTAssertFalse(box.intersects(word), "word at y=\(y)")
            XCTAssertLessThanOrEqual(height, container.height * 0.6 + 0.5)
        }
    }

    // MARK: Only what differs from Hafs

    private func variant(id: String, hafs: String, text: String, note: String? = nil, readers: [String]) -> QiraatVariant {
        QiraatVariant(id: id, surah: 1, ayah: 4, startToken: 1, endToken: 1, hafsText: hafs, variantText: text,
                      performanceNote: note, verificationStatus: "VERIFIED", readingIds: readers)
    }

    private func catalog() throws -> QiraatCatalog {
        let bundled = try XCTUnwrap(Bundle.main.url(forResource: "Qiraat", withExtension: nil))
        return try JSONDecoder().decode(QiraatCatalog.self, from: Data(contentsOf: bundled.appendingPathComponent("catalog.json")))
    }

    func testHafsMatchingReadingsAreLeftOut() throws {
        let catalog = try catalog()
        let selection = QiraatSelection(variants: [
            variant(id: "same", hafs: "مَٰلِكِ", text: "مَٰلِكِ", readers: ["Q05-R02"]),                       // like Hafs, no note
            variant(id: "diff", hafs: "مَٰلِكِ", text: "مَلِكِ", readers: ["Q01-R01", "Q01-R02", "Q05-R02"]), // a real difference
            variant(id: "ishmam", hafs: "قِيلَ", text: "قِيلَ", note: "إشمام", readers: ["Q02-R01"]),         // how it is read
        ])
        let content = QiraatPopupContent.make(selection, catalog: catalog, filter: .all)
        XCTAssertEqual(content.readings.map(\.id), ["diff", "ishmam"])
        XCTAssertFalse(content.readings[0].authorities.contains { $0.key.hasPrefix("Q05") }, "Hafs is not listed as a difference")
        XCTAssertEqual(content.readings[1].note, "إشمام")
    }

    func testAnActionOnlyHafsPerformsIsLeftOut() throws {
        let catalog = try catalog()
        let ruling = QiraatRuling(id: "r", category: "IMALAH_TAQLIL", categoryAr: "الممال والمقلل", color: "#D946EF",
                                  wordAnchored: true, surah: 1, ayah: 1, startToken: 1, endToken: 1, baseText: "x",
                                  verificationStatus: "VERIFIED", hasAlternate: false,
                                  attribution: [QiraatRulingAttribution(authorityId: "Q05-R02", action: "فتح"),
                                                QiraatRulingAttribution(authorityId: "Q06-R01", action: "إمالة")],
                                  readings: [])
        let content = QiraatPopupContent.make(QiraatSelection(rulings: [ruling]), catalog: catalog, filter: .all)
        XCTAssertEqual(content.rules.count, 1)
        XCTAssertEqual(content.rules[0].actions.map(\.action), ["إمالة"])
    }

    func testAWordWithNothingDifferentIsEmpty() throws {
        let content = QiraatPopupContent.make(QiraatSelection(variants: [variant(id: "s", hafs: "a", text: "a", readers: ["Q05-R02"])]),
                                              catalog: try catalog(), filter: .all)
        XCTAssertTrue(content.isEmpty)
    }
}
