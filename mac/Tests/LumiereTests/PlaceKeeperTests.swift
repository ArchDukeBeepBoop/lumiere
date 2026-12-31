import Foundation
import LumiereKit
import TestKit

/// Pages keep their place: after a video, after a redraw, and on coming back.
@MainActor
func registerPlaceKeeperTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    /// A page read down to 1,500 of 9,000.
    func reading() -> PlaceKeeper {
        var keeper = PlaceKeeper()
        _ = keeper.begin(at: nil)
        _ = keeper.moved(to: 0, reach: 9000)
        t.expectEqual(keeper.moved(to: 1500, reach: 9000), .record(1500))
        return keeper
    }

    t.suite("A page keeps its place") { t in
        // regression: closing a video redrew the page several times and left it at the top (2026-12-27).
        t.test("regression: a page emptied and filled again goes back, however often") {
            var keeper = reading()
            for _ in 1...4 {
                // Emptied: the height goes first, the offset in the next report.
                t.expectEqual(keeper.moved(to: 1500, reach: 0), .jump(0))
                t.expectEqual(keeper.moved(to: 0, reach: 0), .none, "0 is not a place anyone scrolled to")
                t.expectEqual(keeper.moved(to: 0, reach: 9000), .jump(1500))
                t.expectEqual(keeper.moved(to: 1500, reach: 9000), .none)
            }
        }
        t.test("regression: a rebuilt page never records the 0 it starts at") {
            var keeper = PlaceKeeper()
            t.expectEqual(keeper.begin(at: 1500), .none)
            t.expectEqual(keeper.moved(to: 0, reach: 0), .none)
            t.expectEqual(keeper.moved(to: 0, reach: 9000), .jump(1500))
        }
        t.test("a list read page by page is followed down until it is long enough") {
            var keeper = PlaceKeeper()
            _ = keeper.begin(at: 1500)
            t.expectEqual(keeper.moved(to: 0, reach: 600), .jump(600))
            t.expectEqual(keeper.moved(to: 600, reach: 600), .none)
            t.expectEqual(keeper.moved(to: 600, reach: 1200), .jump(1200))
            t.expectEqual(keeper.moved(to: 1200, reach: 1800), .jump(1500))
            t.expectEqual(keeper.moved(to: 1500, reach: 1800), .none)
            t.expectEqual(keeper.moved(to: 1520, reach: 1800), .record(1520))
        }
        t.test("the reader scrolling wins over the place being put back") {
            var keeper = PlaceKeeper()
            _ = keeper.begin(at: 1500)
            _ = keeper.moved(to: 0, reach: 600)
            _ = keeper.moved(to: 600, reach: 600)
            t.expectEqual(keeper.moved(to: 420, reach: 600), .record(420))
            t.expectEqual(keeper.moved(to: 420, reach: 9000), .record(420), "not dragged back")
        }
        t.test("a page that went away records nothing") {
            var keeper = reading()
            keeper.end()
            t.expectEqual(keeper.moved(to: 0, reach: 9000), .none)
            t.expectEqual(keeper.begin(at: 1500), .jump(1500))
        }
        t.test("a height that never settles is given up on") {
            var keeper = PlaceKeeper()
            _ = keeper.begin(at: 5000)
            var jumps = 0
            for i in 0..<200 where keeper.moved(to: 0, reach: 1000 + Double(i % 2) * 50) != .none { jumps += 1 }
            t.expect(jumps <= PlaceKeeper.jumpLimit)
        }
        t.test("a new order forgets the old place and length") {
            var memory = FolderPlaceMemory()
            memory.remember(offset: 900, for: "a")
            memory.remember(count: 480, for: "a")
            t.expectEqual(memory.count("a"), 480)
            memory.forget("a")
            t.expectEqual(memory.offset("a"), nil)
            t.expectEqual(memory.count("a"), 0)
        }
    }

    t.suite("Every page uses it") { t in
        t.test("regression: a change under an open folder shows no spinner and clears no search") {
            let place = source("Sources/Lumiere/Library/FolderBrowserView+Place.swift")
            t.expect(place.contains("if isOpening {\n            isLoading = true\n            shelfFilter = \"\""))
            t.expect(place.contains("let isOpening = loadedId != id"))
            t.expectEqual(source("Sources/Lumiere/Library/FolderBrowserView.swift").contains("isLoading = true\n        shelfFilter"), false)
        }
        // regression: the panes were emptied and never read again, leaving spinners.
        t.test("regression: columns are read again in place after a change") {
            let view = source("Sources/Lumiere/Library/FolderBrowserView.swift")
            t.expect(view.contains("await refreshColumns()"))
            t.expect(!view.contains("columnCache.removeAll()"))
        }
        // regression: Back from a title ten pages down a library read one page and lost the place.
        t.test("regression: a library is read back as long as it was") {
            t.expect(source("Sources/Lumiere/Library/LibraryGridView+Loading.swift").contains("limit: max(pageSize, kept)"))
        }
        t.test("regression: no page scrolls without keeping its place, or says why not") {
            let exempt: Set<String> = [
                "FolderBrowserView+List.swift", "FolderBrowserView+Wall.swift", // keepingPlace
                "MusicTileGrid.swift", // its caller's
            ]
            var pages = 0
            for folder in ["Home", "Library", "Search", "Storage", "Music/Pages", "Detail", "History"] {
                let url = root.appendingPathComponent("Sources/Lumiere/" + folder)
                for file in (try? FileManager.default.contentsOfDirectory(at: url, includingPropertiesForKeys: nil)) ?? [] {
                    let name = file.lastPathComponent
                    let text = (try? String(contentsOf: file, encoding: .utf8)) ?? ""
                    // Sheets and pickers open at their top on purpose.
                    guard text.contains("ScrollView {"), !name.contains("Sheet"), !name.contains("Editor"),
                          !name.contains("Panel"), !name.contains("Picker"), !exempt.contains(name) else { continue }
                    pages += 1
                    t.expect(text.contains(".keepsPlace("), "\(folder)/\(name) loses its place")
                }
            }
            t.expect(pages > 15, "the scan found the pages")
        }
    }
}
