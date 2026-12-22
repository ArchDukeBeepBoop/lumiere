import Foundation
import LumiereKit
import TestKit

/// Guards for what the 2026-12-21 audit found.
@MainActor
func registerAuditTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func eachAppFile(_ body: (String, String) -> Void) {
        let app = root.appendingPathComponent("Sources/Lumiere")
        let files = FileManager.default.enumerator(at: app, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? []
        t.expect(files.count > 100, "the scan found the app")
        for file in files where file.pathExtension == "swift" {
            body(file.lastPathComponent, (try? String(contentsOf: file, encoding: .utf8)) ?? "")
        }
    }

    t.suite("Audit") { t in
        // regression: three sheets drew providers' originals through AsyncImage,
        // which decodes them whole.
        t.test("regression: no picture is decoded larger than it is drawn") {
            eachAppFile { name, text in t.expect(!text.contains("AsyncImage("), "AsyncImage in \(name)") }
        }
        // regression: ranked collections opened by release year, so a top 100
        // was never in order.
        t.test("regression: a ranked collection opens in its ranking until another order is chosen") {
            let id = "audit-\(UUID().uuidString)"
            t.expectEqual(CollectionOrder.chosen(for: id, ranked: true), .manual)
            t.expect(CollectionOrder.chosen(for: id) != .manual)
            UserDefaults.standard.set("name", forKey: CollectionOrder.storageKey(id))
            t.expectEqual(CollectionOrder.chosen(for: id, ranked: true), .name)
            UserDefaults.standard.removeObject(forKey: CollectionOrder.storageKey(id))
        }
        // regression: Reset under Playback also put back eight Home settings,
        // and Home's named a key that does not exist.
        t.test("regression: Reset touches its own section only") {
            let text = source("Sources/Lumiere/Settings/SettingsReset.swift")
            let player = text.components(separatedBy: "static var player").last ?? ""
            t.expect(player.contains("Preference.skipSeconds.name"))
            for home in ["curatorNotes", "houseLights", "homeShowsBackdrop", "programmeLabels"] {
                t.expect(!player.contains(home), "\(home) is Home's")
            }
            t.expect(text.contains("Preference.showsAllShelves.name"))
        }
        // regression: the Favourites wall was replaced by a spinner, and its
        // place lost, every time anything in the library changed.
        t.test("regression: a page keeps what it shows through a reload") {
            t.expect(!source("Sources/Lumiere/Library/FavouritesView.swift").contains("isLoading = true\n        //"))
            t.expect(source("Sources/Lumiere/History/HistoryView.swift").contains("if failed, entries == nil"))
            t.expect(source("Sources/Lumiere/Storage/StorageView.swift").contains("if failed, stats == nil"))
            t.expect(source("Sources/Lumiere/Home/TagBrowseView.swift").contains("if failed, entries == nil"))
        }
        // regression: Play on a starred show handed the player the show itself.
        t.test("regression: a show on Favourites has no Play of its own") {
            t.expect(source("Sources/Lumiere/Library/FavouritesShelves.swift")
                .contains("entry.item.itemType == .series ? nil"))
        }
        t.test("no sparkle or wand icons") {
            eachAppFile { name, text in
                t.expect(!text.contains("\"sparkle") && !text.contains("\"wand."), "a sparkle or wand icon in \(name)")
            }
        }
    }
}
