import Foundation

/// The Quran text bundled in the watch app (quran-watch.json, built by scripts/build_watch_quran.py).
struct WatchSurah: Decodable, Identifiable, Sendable {
    let n: Int
    let name: String
    let page: Int
    let ayahs: [String]
    var id: Int { n }
}

struct WatchAyah: Identifiable, Sendable, Hashable {
    let surah: Int
    let number: Int
    let text: String
    var id: String { WatchPosition(surah: surah, ayah: number).key }
}

struct WatchPosition: Codable, Hashable, Sendable {
    var surah: Int
    var ayah: Int
    var key: String { "\(surah):\(ayah)" }
    static let start = WatchPosition(surah: 1, ayah: 1)
}

struct QuranText: Sendable {
    let surahs: [WatchSurah]

    static func load(bundle: Bundle = .main) -> QuranText? {
        guard let url = bundle.url(forResource: "quran-watch", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let file = try? JSONDecoder().decode(File.self, from: data),
              file.surahs.count == 114 else { return nil }
        return QuranText(surahs: file.surahs)
    }

    /// The opening basmala (the first ayah of al-Fatihah), shown before every surah except 1 and 9. It is not an ayah of those surahs.
    var basmala: String? { surahs.first?.ayahs.first }

    private struct File: Decodable { let surahs: [WatchSurah] }

    func ayahs(of surah: Int) -> [WatchAyah] {
        guard surahs.indices.contains(surah - 1) else { return [] }
        return surahs[surah - 1].ayahs.enumerated().map {
            WatchAyah(surah: surah, number: $0.offset + 1, text: $0.element)
        }
    }

    /// The position clamped to a real ayah.
    func valid(_ p: WatchPosition) -> WatchPosition {
        guard surahs.indices.contains(p.surah - 1) else { return .start }
        let count = surahs[p.surah - 1].ayahs.count
        return WatchPosition(surah: p.surah, ayah: min(max(p.ayah, 1), count))
    }
}
