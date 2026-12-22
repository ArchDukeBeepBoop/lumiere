import Foundation
import TestKit
import LumiereKit
import GRDB

/// The private room: inside, only its libraries; outside, never them.
@MainActor
func registerRoomTests(_ t: TestRunner) async {
    await t.suite("Private room") { t in
        await t.test("inside, lists hold only the room's libraries; outside, none of them") {
            let database = try LibraryDatabase(inMemory: true)
            try await database.writer.write { db in
                for (id, library) in [("film", "main"), ("clip", "private")] {
                    try db.execute(sql: """
                        INSERT INTO item (id, serverId, type, name, sortName, libraryId, isFolder, syncedAt)
                        VALUES (?, 's', 'Movie', ?, ?, ?, 0, ?)
                        """, arguments: [id, id, id, library, Date()])
                }
            }
            let session = JellyfinSession(
                serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x",
                serverId: "s", userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(
                database: database, client: JellyfinClient(session: session, token: "t"))
            await repository.setPrivateLibraryIds(["private"])
            t.expectEqual(try await repository.entries(types: [.movie], limit: 10).map(\.id), ["film"])
            await repository.setPrivateLibraryIds([])
            await repository.setRoomLibraryIds(["private"])
            t.expectEqual(try await repository.entries(types: [.movie], limit: 10).map(\.id), ["clip"])
        }

        await t.test("the next film in a series is the room's only if its film is") {
            let database = try LibraryDatabase(inMemory: true)
            try await database.writer.write { db in
                for (id, library) in [("sequel", "animeMovies"), ("roomSequel", "private")] {
                    try db.execute(sql: """
                        INSERT INTO item (id, serverId, type, name, sortName, libraryId, isFolder, syncedAt)
                        VALUES (?, 's', 'Movie', ?, ?, ?, 0, ?)
                        """, arguments: [id, id, id, library, Date()])
                }
            }
            // The server answers Continue the Series with both films.
            let server = RefusingServer(status: "200 OK", body: #"{"Items":[{"Id":"sequel","Name":"sequel","Type":"Movie"},{"Id":"roomSequel","Name":"roomSequel","Type":"Movie"}],"TotalRecordCount":2}"#)
            let session = JellyfinSession(
                serverURL: server.url, serverName: "x",
                serverId: "s", userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(
                database: database, client: JellyfinClient(session: session, token: "t"))
            await repository.setRoomLibraryIds(["private"])
            t.expectEqual(await repository.seriesNextUp().map(\.id), ["roomSequel"])
            await repository.setRoomLibraryIds([])
            await repository.setPrivateLibraryIds(["private"])
            t.expectEqual(await repository.seriesNextUp().map(\.id), ["sequel"])
        }
    }
}

@MainActor
func registerRoomPreferenceTests(_ t: TestRunner) async {
    t.suite("Room settings") { t in
        t.test("each room keeps its own, and the first visit starts from the library's") {
            let d = UserDefaults.standard
            RoomPreferences.recoverAtLaunch()
            d.set("hero", forKey: "homeLayout")
            d.set(true, forKey: "homeShowsBackdrop")
            RoomPreferences.enter()
            t.expectEqual(d.string(forKey: "homeLayout"), "hero")
            d.set("compact", forKey: "homeLayout")
            d.set(false, forKey: "homeShowsBackdrop")
            RoomPreferences.leave()
            t.expectEqual(d.string(forKey: "homeLayout"), "hero")
            t.expectEqual(d.bool(forKey: "homeShowsBackdrop"), true)
            RoomPreferences.enter()
            t.expectEqual(d.string(forKey: "homeLayout"), "compact")
            t.expectEqual(d.bool(forKey: "homeShowsBackdrop"), false)
            RoomPreferences.recoverAtLaunch()
            t.expectEqual(d.string(forKey: "homeLayout"), "hero")
            cleanRoomDefaults()
        }

        t.test("regression: every setting says whether it follows the room") {
            // Ten settings added after the rooms split were in neither list,
            // and so were shared without anyone deciding it.
            let root = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            func text(_ url: URL) -> String { (try? String(contentsOf: url, encoding: .utf8)) ?? "" }
            func names(_ pattern: String, in text: String) -> Set<String> {
                let regex = try? NSRegularExpression(pattern: pattern)
                let matches = regex?.matches(in: text, range: NSRange(text.startIndex..., in: text)) ?? []
                return Set(matches.compactMap { Range($0.range(at: 1), in: text).map { String(text[$0]) } })
            }
            var settings = names(#"(?:Key|IntKey|StringKey)\("([A-Za-z]+)""#,
                                 in: text(root.appendingPathComponent("Sources/LumiereKit/Library/Preferences.swift")))
            t.expect(settings.count > 60, "Preferences.swift moved or changed shape — point this test at it")
            settings.formUnion(names(#"Entry\(key: "([A-Za-z]+)""#,
                                     in: text(root.appendingPathComponent("Sources/Lumiere/Settings/SettingsCatalog.swift"))))
            settings.insert(PaperTheme.storageKey)
            // And every value a view keeps under a name of its own.
            let views = FileManager.default.enumerator(at: root.appendingPathComponent("Sources/Lumiere"),
                                                       includingPropertiesForKeys: nil)
            while let file = views?.nextObject() as? URL {
                if file.pathExtension == "swift" { settings.formUnion(names(#"@AppStorage\("([A-Za-z]+)""#, in: text(file))) }
            }
            let swapped = Set(RoomPreferences.keys)
            let shared = Set(RoomPreferences.sharedKeys)
            for name in settings.sorted() where swapped.contains(name) == shared.contains(name) {
                t.expect(false, "\(name) is in \(swapped.contains(name) ? "both lists" : "neither list"): "
                       + "add it to RoomPreferences.keys or .sharedKeys")
            }
        }

        t.test("regression: double-click to skip, changed inside the room, stays changed only there") {
            let d = UserDefaults.standard
            cleanRoomDefaults()
            d.set(false, forKey: "doubleClickSidesSkip")
            RoomPreferences.enter()
            d.set(true, forKey: "doubleClickSidesSkip")
            RoomPreferences.leave()
            t.expect(d.object(forKey: "doubleClickSidesSkip") as? Bool == false, "the library's changed with the room's")
            RoomPreferences.enter()
            t.expect(d.object(forKey: "doubleClickSidesSkip") as? Bool == true, "the room lost its own")
            RoomPreferences.recoverAtLaunch()
            cleanRoomDefaults()
        }

        t.test("regression: a room saved before a setting followed it keeps the value both rooms had") {
            // The room as Lumiere left it before 2026-11-19: no list of the keys
            // it holds, and none of the six that were shared then. Removing the
            // missing one put the room's double-click to skip back on.
            let d = UserDefaults.standard
            cleanRoomDefaults()
            d.set(["homeLayout": "compact"], forKey: "roomPreferences.room")
            d.set(false, forKey: "doubleClickSidesSkip")
            RoomPreferences.enter()
            t.expect(d.object(forKey: "doubleClickSidesSkip") as? Bool == false, "the shared value was dropped")
            t.expectEqual(d.string(forKey: "homeLayout"), "compact")
            RoomPreferences.leave()
            t.expect(d.object(forKey: "doubleClickSidesSkip") as? Bool == false, "the library lost the shared value")
            cleanRoomDefaults()
        }

        t.test("a setting reset inside the room stays reset") {
            // The swap's own guarantee, kept through the change above: a key the
            // room's snapshot speaks for and does not hold is the default there.
            let d = UserDefaults.standard
            cleanRoomDefaults()
            d.set(false, forKey: "doubleClickSidesSkip")
            RoomPreferences.enter()
            d.removeObject(forKey: "doubleClickSidesSkip")
            RoomPreferences.leave()
            t.expect(d.object(forKey: "doubleClickSidesSkip") as? Bool == false, "the library's was lost")
            RoomPreferences.enter()
            t.expect(d.object(forKey: "doubleClickSidesSkip") == nil, "the room's Reset came undone")
            RoomPreferences.recoverAtLaunch()
            cleanRoomDefaults()
        }
    }
}

@MainActor
private func cleanRoomDefaults() {
    RoomPreferences.recoverAtLaunch()
    for key in ["homeLayout", "homeShowsBackdrop", "doubleClickSidesSkip", "roomPreferences.library",
                "roomPreferences.room", "roomPreferencesActive"] { UserDefaults.standard.removeObject(forKey: key) }
}
