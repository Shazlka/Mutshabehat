import SwiftUI

@main
struct MushafWatchApp: App {
    @State private var settings = ReaderSettings()
    private let quran = QuranText.load()

    var body: some Scene {
        WindowGroup {
            if let quran {
                WatchReaderView(quran: quran, settings: settings)
            } else {
                Text("تعذّر تحميل المصحف").multilineTextAlignment(.center)
            }
        }
    }
}
