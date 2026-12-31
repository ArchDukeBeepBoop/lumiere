import Foundation
import TestKit
import LumiereKit

/// One end-of-episode offer, one countdown.
@MainActor
func registerEndOfEpisodeOfferTests(_ t: TestRunner) {
    t.suite("End of episode") { t in
        t.test("regression: Keep Watching on Up Next does not bring a second countdown back") {
            let kept = EndOfEpisodeOffer.surface(nextOffered: true, stageEnabled: true, keptWatching: true, autoplays: true)
            t.expect(kept == .pill(countsDown: false))
        }
        t.test("regression: with the stage up, only the stage counts down") {
            let up = EndOfEpisodeOffer.surface(nextOffered: true, stageEnabled: true, keptWatching: false, autoplays: true)
            t.expect(up == .stage(countsDown: true))
        }
        t.test("regression: Skip Credits is not offered beside Next Episode") {
            t.expect(!EndOfEpisodeOffer.showsSkip(label: "Skip Credits", nextOffered: true))
            t.expect(EndOfEpisodeOffer.showsSkip(label: "Skip Credits", nextOffered: false))
            t.expect(EndOfEpisodeOffer.showsSkip(label: "Skip Intro", nextOffered: true))
        }
        t.test("regression: a home video ends with no card, unless asked for or the player has stopped to ask") {
            func offered(_ clip: Bool, _ wanted: Bool, _ asking: Bool) -> Bool {
                EndOfEpisodeOffer.isOffered(afterClip: clip, clipsOffered: wanted, isAskingAtTheEnd: asking)
            }
            t.expect(!offered(true, false, false))
            t.expect(offered(true, true, false))
            t.expect(offered(true, false, true), "stopped for want of anyone there, it has to say so")
            t.expect(offered(false, false, false), "an episode keeps its card")
            t.expect(!Preference.offersNextAfterClips.defaultValue)
        }
        t.test("the pill counts down without the stage, and nothing does with autoplay off") {
            t.expect(EndOfEpisodeOffer.surface(nextOffered: true, stageEnabled: false, keptWatching: false, autoplays: true)
                    == .pill(countsDown: true))
            t.expect(EndOfEpisodeOffer.surface(nextOffered: true, stageEnabled: true, keptWatching: false, autoplays: false)
                    == .stage(countsDown: false))
            t.expect(EndOfEpisodeOffer.surface(nextOffered: false, stageEnabled: true, keptWatching: false, autoplays: true) == .none)
        }
    }
}
