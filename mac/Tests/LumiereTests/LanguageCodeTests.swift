import Foundation
import TestKit
import LumiereKit

/// A remembered language matches whatever spelling the next file uses. Every case
/// offers a wrong default to fall back to, so a miss cannot pass by accident — the
/// older test with a single track did exactly that.
@MainActor
func registerLanguageCodeTests(_ t: TestRunner) {

    struct Track: SubtitleTrackDescribing {
        let id: Int
        let language: String?
        let isDefault: Bool
        var title = ""
        var isForced = false
    }

    t.suite("Language codes") { t in

        t.test("a series remembered as ja keeps Japanese on an episode tagged jpn") {
            // The anime bug: mpv wrote "ja" for one episode, the next said "jpn", and
            // the English dub — the file's default — played instead.
            let tracks = [
                Track(id: 1, language: "eng", isDefault: true),
                Track(id: 2, language: "jpn", isDefault: false),
            ]
            t.expectEqual(TrackPreference.match(language: "ja", in: tracks), 2)
            t.expectEqual(TrackPreference.match(language: "Japanese", in: tracks), 2)
        }

        t.test("and the other way round") {
            let tracks = [
                Track(id: 1, language: "en", isDefault: true),
                Track(id: 2, language: "ja", isDefault: false),
            ]
            t.expectEqual(TrackPreference.match(language: "jpn", in: tracks), 2)
        }

        t.test("bibliographic and terminology codes are one language") {
            let tracks = [
                Track(id: 1, language: "eng", isDefault: true),
                Track(id: 2, language: "ger", isDefault: false),
                Track(id: 3, language: "fre", isDefault: false),
                Track(id: 4, language: "chi", isDefault: false),
            ]
            t.expectEqual(TrackPreference.match(language: "de", in: tracks), 2)
            t.expectEqual(TrackPreference.match(language: "fra", in: tracks), 3)
            t.expectEqual(TrackPreference.match(language: "zh-Hans", in: tracks), 4)
        }

        t.test("subtitles remembered as en find the eng dialogue track") {
            let tracks = [
                Track(id: 1, language: "jpn", isDefault: true, title: "Japanese"),
                Track(id: 2, language: "eng", isDefault: false, title: "Signs & Songs"),
                Track(id: 3, language: "eng", isDefault: false, title: "Full Subtitles"),
            ]
            t.expectEqual(
                TrackPreference.matchSubtitle(language: "en", preferring: .dialogue, in: tracks), 3
            )
        }

        t.test("unrelated languages sharing two letters stay apart") {
            // "jav" (Javanese) starts like "ja"; the old prefix test called them equal.
            t.expect(!LanguageCode.same("ja", "jav"))
            t.expect(LanguageCode.same("pt-BR", "por"))
            t.expect(!LanguageCode.same(nil, "eng"))
        }
    }
}
