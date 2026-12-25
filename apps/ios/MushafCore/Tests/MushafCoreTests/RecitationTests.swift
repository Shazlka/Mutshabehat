import Testing
@testable import MushafCore

@Suite struct RecitationTests {
    @Test func comparesDictationWithBundledMushaf() throws {
        let db = try openDatabase()
        let verse = try #require(try db.ayahText(AyahKey(surah: 1, ayah: 2)))
        #expect(Recitation.compare(verse, "الحمد لله رب العالمين") == [])
        let beginning = try #require(try db.ayahText(AyahKey(surah: 2, ayah: 21)))
        let rest = beginning.split(separator: " ").dropFirst().joined(separator: " ")
        #expect(Recitation.compare(beginning, "يا أيها " + rest) == [])
    }

    @Test func foldsSpellingAndPauses() {
        #expect(Recitation.compare("ٱلْعَـٰلَمِينَ ۝", "العالمين،") == [])
        #expect(Recitation.compare("أول ثان", "أول،ثان") == [])
        #expect(Recitation.compare("أول", " ... ") == nil)
    }

    @Test func keepsPositionAndOriginalScript() {
        #expect(Recitation.compare("أول ثَانٍ ثالث رابع", "أول ثالث بدل") == [
            .init(position: 2, expected: "ثَانٍ", heard: nil),
            .init(position: 4, expected: "رابع", heard: "بدل")
        ])
        #expect(Recitation.compare("أول ثان", "أول زائد ثان ثان")?.map(\.heard) == ["زائد", "ثان"])
        #expect(Recitation.compare("أول ثان", "أول ثان زائد") == [
            .init(position: 3, expected: nil, heard: "زائد")
        ])
    }
}
