import Foundation
import TestKit
import LumiereKit

/// Home opening on its banner, not on the row below it.
@MainActor
func registerHeroSpaceTests(_ t: TestRunner) {
    t.suite("Home's banner space") { t in
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        func source(_ path: String) -> String {
            (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
        }

        t.test("regression: Home holds the banner's height until its titles are chosen") {
            // The banner's titles are chosen after the shelves load. It took no room
            // until then, so it filled in above Continue Watching and macOS kept the
            // row in place: Home opened with the banner scrolled out of sight.
            let space = HeroSpace.resolve(hasEntries: false, spotlightAnswered: false, showsBackdrop: true)
            t.expectEqual(space, .reserved)
            t.expect(space.occupiesTop)
        }
        t.test("regression: the room held for the banner is the banner's own frame") {
            // A placeholder one point shorter than the banner would move the page
            // when the banner replaced it — the same bug, smaller.
            let spotlight = source("Sources/Lumiere/Home/HeroSpotlight.swift")
            t.expect(spotlight.contains("case .reserved") && spotlight.contains(".heroBackdropFrame()"),
                     "HeroSpotlight no longer holds the banner's room while it loads")
            t.expect(source("Sources/Lumiere/Home/HeroBackdrop.swift").contains(".heroBackdropFrame()"),
                     "the banner and the room held for it are sized separately again")
        }
        t.test("regression: nothing scrolls Home back to its top behind the person's back") {
            // The earlier fix scrolled to the top when the banner arrived, and never
            // worked on screen. Holding the room means there is nothing to undo.
            for layout in ["HeroHomeView", "ClassicHomeView"] {
                let file = source("Sources/Lumiere/Home/\(layout).swift")
                t.expect(!file.isEmpty, "\(layout).swift moved — point this test at it")
                t.expect(!file.contains("staysAtTopUntilScrolled"), "\(layout) scrolls itself again")
                t.expect(file.contains("heroSpace.occupiesTop"),
                         "\(layout) decides its top inset without HeroSpace")
            }
        }
        t.test("a spotlight that has answered with nothing gives the room back") {
            // A library too small to feature: no blank third of the screen.
            t.expectEqual(HeroSpace.resolve(hasEntries: false, spotlightAnswered: true, showsBackdrop: true), .none)
        }
        t.test("titles to show draw the banner") {
            t.expectEqual(HeroSpace.resolve(hasEntries: true, spotlightAnswered: true, showsBackdrop: true), .banner)
            // A refresh in flight keeps the banner it has rather than blanking it.
            t.expectEqual(HeroSpace.resolve(hasEntries: true, spotlightAnswered: false, showsBackdrop: true), .banner)
        }
        t.test("regression: with the Spotlight off, the first shelf keeps its inset") {
            // The inset was decided by whether there were banner titles, not by
            // whether a banner was drawn: switched off, the titles were still
            // there, so the first row started hard against the title bar.
            let space = HeroSpace.resolve(hasEntries: true, spotlightAnswered: true, showsBackdrop: false)
            t.expectEqual(space, .none)
            t.expect(!space.occupiesTop)
        }
        t.test("regression: a spotlight whose every read failed has not answered") {
            // `try?` made a failed read an empty library: the banner emptied, its
            // room was given back, and the next load pushed it in above the shelves.
            t.expect(Spotlight.answered([nil, nil]) == nil, "two failed reads counted as an answer")
            t.expectEqual(Spotlight.answered([nil, []])?.count, 0)
            // Nothing to ask is an answer: a server with no video libraries.
            t.expectEqual(Spotlight.answered([])?.count, 0)
        }
    }
}
