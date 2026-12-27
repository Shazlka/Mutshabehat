import CoreGraphics
import MushafCore

/// What an iPad in landscape shows: two facing pages for reading, or one page with the Qiraat side bar for learning.
enum LandscapeView: String, CaseIterable {
    case reading
    case learning

    static let storageKey = "mushaf:landscapeView:v1"

    /// Reading unless «تعلّم» was chosen.
    init(stored: String) { self = LandscapeView(rawValue: stored) ?? .reading }
}

/// How a page turns: the iBooks-style curl, or a plain slide. UIKit can only curl two facing pages, so a
/// spread (iPad landscape) always curls.
enum PageTurnStyle: String, CaseIterable {
    case curl
    case slide

    static let storageKey = "mushaf:pageTurn:v1"

    /// Curl unless «انزلاق» was chosen.
    init(stored: String) { self = PageTurnStyle(rawValue: stored) ?? .curl }

    /// The style that is really used: a spread cannot slide, and with Reduce Motion on a single page always slides
    /// (a finger drag would otherwise still play the full 3D curl).
    func effective(spread: Bool, reduceMotion: Bool = false) -> PageTurnStyle {
        spread ? .curl : (reduceMotion ? .slide : self)
    }
}

/// The reader's layout for a screen of this size.
enum ReaderLayout: Equatable {
    case single
    case spread
    /// One page, and the Qiraat side bar beside it.
    case learning

    /// A spread wherever the web shows one (`Spread.isSpread`, iPad landscape); there «تعلّم» swaps it for one page
    /// and the side bar.
    static func resolve(width: Double, height: Double, landscapeView: LandscapeView) -> ReaderLayout {
        guard Spread.isSpread(width: width, height: height) else { return .single }
        return landscapeView == .learning ? .learning : .spread
    }

    /// Whether a display is large enough to rotate into landscape (iPad or an unfolded foldable display
    /// such as iPhone Duo's 669×951 internal screen; excludes standard iPhones and folded cover screens).
    static func supportsLandscape(width: Double, height: Double) -> Bool {
        min(width, height) >= 580
    }

    /// Wide-aspect phone display (iPhone Duo cover 466×678 or unfolded 669×951 / 951×669),
    /// distinct from tall candy-bar iPhones (≤ 440 pt short edge, ~0.46 aspect) and iPads.
    static func isFoldablePhone(width: Double, height: Double, isPad: Bool) -> Bool {
        guard !isPad else { return false }
        let shortSide = min(width, height)
        let longSide = max(width, height)
        guard longSide > 0 else { return false }
        return shortSide >= 450 && (shortSide / longSide) >= 0.62
    }

    /// Width of iOS 27's system vertical status bar on the physical right edge (iPhone Duo), 0 when absent.
    static func verticalBarWidth(physicalRightSafe: CGFloat, isPad: Bool) -> CGFloat {
        guard !isPad, physicalRightSafe >= 50 else { return 0 }
        return physicalRightSafe
    }

    /// Top clearance inside the right vertical bar so controls sit cleanly under clock, battery, Wi-Fi, and SIM icons
    /// (measured from device: ~98 pt in landscape, ~150 pt in portrait).
    static func verticalBarStatusClearance(width: Double, height: Double) -> CGFloat {
        width > height ? 116 : 164
    }

    /// Left-side width that balances the right vertical bar so a centered spread's spine lands on `fullWidth / 2` (the hinge).
    static func hingeBalancedLeftWidth(physicalLeftSafe: CGFloat, physicalRightSafe: CGFloat) -> CGFloat {
        max(0, physicalRightSafe - physicalLeftSafe)
    }

    /// Inner gutter on each side of the fold crease in landscape spread on a foldable screen.
    static let foldableHingeHalfGap: CGFloat = 8

    /// The information rail (left) and the action rail (right) of wide landscape: 80 pt on iPad,
    /// 68 pt on a foldable landscape screen (< 1024 pt wide) so two facing pages stay large.
    static let railWidth: CGFloat = 80
    static func railWidth(for screenWidth: CGFloat) -> CGFloat {
        screenWidth >= 1024 ? railWidth : 68
    }

    /// 400 pt, wide enough for a variant card, and never more than a third of the screen.
    static func sideBarWidth(screenWidth: CGFloat) -> CGFloat { min(400, screenWidth / 3) }
}
