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
        // regression: the release build compiles the tests too, and one that reached inside a
        // module failed there, a quarter of an hour into an install (2026-12-28).
        t.test("regression: no test needs a build that is not the released one") {
            let word = "@" + "testable"
            for folder in ["Sources/ControlTests", "Tests/LumiereTests"] {
                let names = (try? FileManager.default.contentsOfDirectory(atPath: root.appendingPathComponent(folder).path)) ?? []
                t.expect(names.count > 3, "the scan found \(folder)")
                for name in names { t.expect(!source("\(folder)/\(name)").contains(word), "\(word) in \(name)") }
            }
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
            let player = SettingsPane.playback.settings.map(\.key)
            t.expect(player.contains(Preference.skipSeconds.name))
            for home in ["curatorNotes", "houseLights", "homeShowsBackdrop", "programmeLabels", Preference.showsAllShelves.name] {
                t.expect(!player.contains(home) && SettingsBook.pane(of: home) == .home, "\(home) is Home's")
            }
            t.expect(source("Sources/Lumiere/Settings/SettingsPaneView.swift").contains("pane.settings.filter(store.isChanged)"),
                     "a page's Reset takes only that page's")
        }
        // regression: with pipefail, a grep that leaves early makes the pipe read as "not found".
        t.test("regression: no script asks a pipe with grep -q") {
            let scripts = FileManager.default.enumerator(at: root.appendingPathComponent("Scripts"), includingPropertiesForKeys: nil)?
                .allObjects as? [URL] ?? []
            for file in scripts where file.pathExtension == "sh" {
                let text = (try? String(contentsOf: file, encoding: .utf8)) ?? ""
                t.expect(text.range(of: #"\| *grep -[a-zA-Z]*q"#, options: .regularExpression) == nil, file.lastPathComponent)
            }
            t.expect(scripts.count > 10)
        }
        // regression: measuring memory stopped the app a film was playing in.
        t.test("regression: only the install stops the installed app") {
            for script in ["measure-memory", "walkthrough", "e2e-server", "bundle", "check", "scan"] {
                for line in source("Scripts/\(script).sh").split(separator: "\n") where line.contains("pkill") || line.contains("killall") {
                    t.expect(line.contains("build/Lumiere.app/"), "\(script): \(line)")
                }
            }
            t.expect(source("Scripts/measure-memory.sh").contains("Quit it first, then measure."))
        }
        // regression: an open window holds the media disk awake, and the install took that for a film.
        t.test("regression: the hold on the disk does not stop an install") {
            let name = "Lumiere keeps the media disk ready"
            t.expect(source("Sources/Lumiere/DiskKeeper.swift").contains("\"\(name)\" as CFString"))
            t.expect(source("Scripts/ship-all.sh").contains("pmset -g assertions | grep -v \"\(name)\" | grep -E"))
        }
        t.test("regression: an install stopped by the trial says why, whichever of its files found it") {
            t.expect(source("Scripts/ship-all.sh").contains("grep -E \"→|FAIL|_test.go\""))
        }
        // regression: macOS killed a part of the suite, unable to scan a name that was being replaced.
        t.test("regression: the test programs have their names before any of them starts") {
            let text = source("Scripts/check.sh")
            let named = text.range(of: "ln -f \"$BIN/LumiereTests\""), started = text.range(of: "LUMIERE_PART=\"$part")
            t.expect(named != nil && started != nil)
            if let named, let started {
                t.expect(named.upperBound < started.lowerBound)
                t.expect(text[named.upperBound..<started.lowerBound].contains("done"), "one loop does both")
            }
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
