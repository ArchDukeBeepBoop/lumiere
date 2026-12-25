import Foundation
import LumiereKit
import TestKit

/// The See All pages: one library at a time, and cards the size you like (2026-12-25).
@MainActor
func registerSeeAllTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ name: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent("Sources/Lumiere/Home/\(name).swift"), encoding: .utf8)) ?? ""
    }
    func entry(_ id: String, _ library: String?) -> LibraryEntry {
        let item = try! JellyfinClient.decoder.decode(
            JellyfinItem.self, from: Data(#"{"Id":"\#(id)","Name":"\#(id)","Type":"Movie"}"#.utf8))
        var record = ItemRecord(from: item, serverId: "s1", syncedAt: Date())
        record.libraryId = library
        return LibraryEntry(item: record, userData: nil)
    }
    t.suite("See All pages") { t in
        let sections = LibraryGrouping.sections(
            entries: [entry("a", "films"), entry("b", "anime"), entry("c", "films")],
            order: [(id: "films", name: "Films"), (id: "anime", name: "Anime")])
        t.test("one library is shown, or all of them") {
            t.expectEqual(LibraryGrouping.showing("films", of: sections).flatMap(\.entries).map(\.id), ["a", "c"])
            t.expectEqual(LibraryGrouping.showing(nil, of: sections).count, 2)
        }
        t.test("a picked library that has emptied shows the rest, not a blank page") {
            t.expectEqual(LibraryGrouping.showing("gone", of: sections).count, 2)
        }
        t.test("every page has both controls, and none fixes its card size") {
            for page in ["ResumeBrowseView", "NextUpBrowseView", "TagBrowseView", "RoomCollections", "LatestBrowseView",
                         "GenreBrowseView"] {
                let text = source(page)
                t.expect(text.contains("SeeAllHeader(") || text.contains("SeeAllSizeSlider("), "\(page) sizes its cards")
                t.expect(text.contains("$library") || text.contains("$shelfFilter"), "\(page) picks a library")
                t.expect(!text.contains("width: Theme.Art."), "\(page) has no fixed width")
            }
        }
        // regression: See All on a Latest shelf returned before reading once it had rows, so a sync's new ones never came.
        t.test("regression: a sync's new titles reach an open Latest page") {
            let page = source("LatestBrowseView")
            t.expect(!page.contains("guard entries.isEmpty else { return }"))
            t.expect(page.contains("guard mine == loadNumber else { return }"))
        }
        t.test("each room keeps its own sizes") {
            for key in [Preference.seeAllPosterWidth, Preference.seeAllStillWidth, Preference.seeAllFrameWidth] {
                t.expect(RoomPreferences.keys.contains(key.name))
            }
        }
    }
}
