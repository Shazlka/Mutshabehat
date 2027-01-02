import MushafCore
import UIKit

/// Where a word is on screen, for the «مبسّط» popup: each page controller registers itself while it shows its page, so the
/// popup can follow the reader to another word (the arrows in its details) and keep pointing at it.
@MainActor
final class QiraatWordFrameRegistry {
    static let shared = QiraatWordFrameRegistry()
    private let controllers = NSMapTable<NSNumber, PageController>.strongToWeakObjects()

    func register(_ controller: PageController, page: Int) { controllers.setObject(controller, forKey: page as NSNumber) }

    /// The word's frame in window space; nil when its page is not on screen (yet).
    func windowFrame(of word: MushafWord) -> CGRect? {
        controllers.object(forKey: word.page as NSNumber)?.windowFrame(of: word)
    }
}
