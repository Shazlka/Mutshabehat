import XCTest
@testable import Mutshabehat

/// Which layout the reader uses: one page, a two-page spread, or (iPad landscape, «تعلّم») one page with the
/// Qiraat side bar.
final class ReaderLayoutTests: XCTestCase {
    func testPortraitAndNarrowScreensAreOnePageWhateverTheChoice() {
        for choice in LandscapeView.allCases {
            XCTAssertEqual(ReaderLayout.resolve(width: 1024, height: 1366, landscapeView: choice), .single)
            XCTAssertEqual(ReaderLayout.resolve(width: 874, height: 402, landscapeView: choice), .single)
        }
    }

    func testIPadLandscapeIsASpreadForReadingAndOnePageWithTheSideBarForLearning() {
        XCTAssertEqual(ReaderLayout.resolve(width: 1366, height: 1024, landscapeView: .reading), .spread)
        XCTAssertEqual(ReaderLayout.resolve(width: 1366, height: 1024, landscapeView: .learning), .learning)
        XCTAssertEqual(ReaderLayout.resolve(width: 1180, height: 820, landscapeView: .learning), .learning)
    }

    func testIPhoneDuoUnfoldedUsesSpreadInLandscapeAndFullScreenSingleInPortrait() {
        XCTAssertEqual(ReaderLayout.resolve(width: 951, height: 669, landscapeView: .reading), .spread)
        XCTAssertEqual(ReaderLayout.resolve(width: 951, height: 669, landscapeView: .learning), .learning)
        XCTAssertEqual(ReaderLayout.resolve(width: 669, height: 951, landscapeView: .reading), .single)
        XCTAssertEqual(ReaderLayout.resolve(width: 669, height: 951, landscapeView: .learning), .single)
    }

    func testSupportsLandscapeOnlyOnLargeOrUnfoldedDisplays() {
        XCTAssertTrue(ReaderLayout.supportsLandscape(width: 669, height: 951))
        XCTAssertTrue(ReaderLayout.supportsLandscape(width: 951, height: 669))
        XCTAssertTrue(ReaderLayout.supportsLandscape(width: 1024, height: 1366))
        XCTAssertFalse(ReaderLayout.supportsLandscape(width: 466, height: 678))
        XCTAssertFalse(ReaderLayout.supportsLandscape(width: 440, height: 956))
    }

    func testRailWidthIsCompactOnFoldableLandscape() {
        XCTAssertEqual(ReaderLayout.railWidth(for: 1366), 80)
        XCTAssertEqual(ReaderLayout.railWidth(for: 1024), 80)
        XCTAssertEqual(ReaderLayout.railWidth(for: 951), 68)
    }

    func testIsFoldablePhoneDetectsIPhoneDuoCoverAndUnfoldedScreensOnly() {
        XCTAssertTrue(ReaderLayout.isFoldablePhone(width: 466, height: 678, isPad: false))
        XCTAssertTrue(ReaderLayout.isFoldablePhone(width: 669, height: 951, isPad: false))
        XCTAssertTrue(ReaderLayout.isFoldablePhone(width: 951, height: 669, isPad: false))
        XCTAssertFalse(ReaderLayout.isFoldablePhone(width: 440, height: 956, isPad: false))
        XCTAssertFalse(ReaderLayout.isFoldablePhone(width: 420, height: 912, isPad: false))
        XCTAssertFalse(ReaderLayout.isFoldablePhone(width: 402, height: 874, isPad: false))
        XCTAssertFalse(ReaderLayout.isFoldablePhone(width: 375, height: 667, isPad: false))
        XCTAssertFalse(ReaderLayout.isFoldablePhone(width: 1366, height: 1024, isPad: true))
        XCTAssertFalse(ReaderLayout.isFoldablePhone(width: 744, height: 1133, isPad: true))
    }

    func testVerticalBarAndHingeHelpersAlignIPhoneDuoSpreadOnPhysicalHinge() {
        XCTAssertEqual(ReaderLayout.verticalBarWidth(physicalRightSafe: 84, isPad: false), 84)
        XCTAssertEqual(ReaderLayout.verticalBarWidth(physicalRightSafe: 0, isPad: false), 0)
        XCTAssertEqual(ReaderLayout.verticalBarWidth(physicalRightSafe: 84, isPad: true), 0)

        XCTAssertEqual(ReaderLayout.verticalBarStatusClearance(width: 951, height: 669), 116)
        XCTAssertEqual(ReaderLayout.verticalBarStatusClearance(width: 466, height: 678), 164)
        XCTAssertEqual(ReaderLayout.verticalBarStatusClearance(width: 669, height: 951), 164)

        let fullWidth: CGFloat = 951
        let rightSafe: CGFloat = 79
        let leftSafe: CGFloat = 0
        let leftRail = ReaderLayout.hingeBalancedLeftWidth(physicalLeftSafe: leftSafe, physicalRightSafe: rightSafe)
        XCTAssertEqual(leftRail, 79)
        let pagerMinX = leftSafe + leftRail
        let pagerWidth = fullWidth - leftSafe - rightSafe - leftRail
        let pagerMidX = pagerMinX + pagerWidth / 2
        XCTAssertEqual(pagerMidX, fullWidth / 2, accuracy: 0.001)
    }

    func testReadingIsTheDefaultAndAnUnknownStoredValueFallsBackToIt() {
        XCTAssertEqual(LandscapeView(stored: ""), .reading)
        XCTAssertEqual(LandscapeView(stored: "something"), .reading)
        XCTAssertEqual(LandscapeView(stored: "learning"), .learning)
    }

    /// The side bar is wide enough for a variant card and never takes more than a third of the screen.
    func testTheSideBarWidth() {
        XCTAssertEqual(ReaderLayout.sideBarWidth(screenWidth: 1366), 400)
        XCTAssertEqual(ReaderLayout.sideBarWidth(screenWidth: 1024), 1024 / 3, accuracy: 0.5)
    }
}

/// How a page turns: curl or slide, and why a spread always curls.
final class PageTurnStyleTests: XCTestCase {
    func testCurlIsTheDefaultAndAnUnknownStoredValueFallsBackToIt() {
        XCTAssertEqual(PageTurnStyle(stored: ""), .curl)
        XCTAssertEqual(PageTurnStyle(stored: "flip"), .curl)
        XCTAssertEqual(PageTurnStyle(stored: "slide"), .slide)
    }

    func testASpreadAlwaysCurlsBecauseUIKitCannotSlideTwoFacingPages() {
        XCTAssertEqual(PageTurnStyle.slide.effective(spread: true), .curl)
        XCTAssertEqual(PageTurnStyle.slide.effective(spread: false), .slide)
        XCTAssertEqual(PageTurnStyle.curl.effective(spread: false), .curl)
    }

    func testReduceMotionSlidesASinglePageButCannotSlideASpread() {
        XCTAssertEqual(PageTurnStyle.curl.effective(spread: false, reduceMotion: true), .slide)
        XCTAssertEqual(PageTurnStyle.curl.effective(spread: true, reduceMotion: true), .curl)
    }
}
