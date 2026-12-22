import Foundation
import TestKit
import LumiereKit

/// Which synopsis the backdrop reads. It has moved twice, so each rule is pinned.
@MainActor
func registerHeroSynopsisTests(_ t: TestRunner) {
    t.suite("Backdrop synopsis") { t in
        t.test("synopsis under the stills: a series page's backdrop reads the show") {
            t.expectEqual(HeroSynopsis.text(episode: "Ep.", show: "Show.", isSeriesPage: true, showsFirst: true), "Show.")
        }
        t.test("setting off: the backdrop reads the selected episode") {
            t.expectEqual(HeroSynopsis.text(episode: "Ep.", show: "Show.", isSeriesPage: true, showsFirst: false), "Ep.")
        }
        t.test("a film's page reads the film whatever the setting") {
            t.expectEqual(HeroSynopsis.text(episode: "Film.", show: "Film.", isSeriesPage: false, showsFirst: true), "Film.")
        }
        t.test("regression: never blank while either synopsis exists") {
            // The old "episode synopsis is missing": an empty preferred text must
            // fall back, never leave the backdrop with nothing to say.
            t.expectEqual(HeroSynopsis.text(episode: "Ep.", show: "  ", isSeriesPage: true, showsFirst: true), "Ep.")
            t.expectEqual(HeroSynopsis.text(episode: nil, show: "Show.", isSeriesPage: true, showsFirst: false), "Show.")
            t.expectEqual(HeroSynopsis.text(episode: nil, show: nil, isSeriesPage: true, showsFirst: true), nil)
        }
    }
}
