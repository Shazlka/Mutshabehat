import Foundation

public enum Recitation {
    public struct Difference: Equatable, Sendable {
        /// One-based word index. An insertion is before this position, possibly after the last word.
        public let position: Int
        public let expected: String?
        public let heard: String?
    }

    private struct Word {
        let text: String
        let keys: Set<String>

        init(vocative: String) {
            text = vocative
            keys = ["يايها"]
        }

        init?(_ text: String) {
            let key = QuranSearchNormalizer.canonical(text)
            guard key.contains(where: \.isLetter) else { return nil }
            self.text = text
            // A dagger alef may be spelled out in dictation. Preserve the Mushaf spelling for feedback.
            let expanded = text.unicodeScalars.map { $0.value == 0x0670 ? "ا" : String($0) }.joined()
            keys = [key, QuranSearchNormalizer.canonical(expanded), QuranSearchNormalizer.imlai(key)]
        }
    }

    /// Only compare a completed utterance. No usable transcript is different from a perfect match.
    public static func compare(_ reference: String, _ transcript: String) -> [Difference]? {
        let separators = CharacterSet.whitespacesAndNewlines.union(.punctuationCharacters)
        let target = reference.components(separatedBy: separators).compactMap(Word.init)
        // Dictation splits the vocative that the Mushaf prints as one word.
        var heard: [Word] = []
        for word in transcript.components(separatedBy: separators).compactMap(Word.init) {
            if let previous = heard.last, previous.keys.contains("يا"), word.keys.contains("ايها") {
                heard[heard.count - 1] = Word(vocative: previous.text + " " + word.text)
            } else {
                heard.append(word)
            }
        }
        let n = target.count, m = heard.count
        guard n > 0, m > 0, n <= 512, m <= 512 else { return nil }

        // Word edit distance keeps the rest of the ayah aligned after a missed or repeated word.
        var cost = Array(repeating: Array(0...m), count: n + 1)
        for i in 1...n {
            cost[i][0] = i
            for j in 1...m {
                let same = !target[i-1].keys.isDisjoint(with: heard[j-1].keys)
                cost[i][j] = same ? cost[i-1][j-1] : 1 + min(cost[i-1][j-1], cost[i-1][j], cost[i][j-1])
            }
        }
        var result: [Difference] = []
        var i = n, j = m
        while i > 0 || j > 0 {
            if j > 0 && cost[i][j] == cost[i][j-1] + 1 {
                j -= 1
                result.append(.init(position: i + 1, expected: nil, heard: heard[j].text))
            } else if i > 0 && cost[i][j] == cost[i-1][j] + 1 {
                i -= 1
                result.append(.init(position: i + 1, expected: target[i].text, heard: nil))
            } else {
                i -= 1
                j -= 1
                if cost[i+1][j+1] != cost[i][j] {
                    result.append(.init(position: i + 1, expected: target[i].text, heard: heard[j].text))
                }
            }
        }
        return result.reversed()
    }
}
