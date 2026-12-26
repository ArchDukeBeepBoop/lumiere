import Foundation
import LumiereKit
import TestKit

/// Nothing kept by name, or held in a shared store, crosses between the rooms.
@MainActor
func registerSharedStoreRoomTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    await t.suite("Names stay in their room") { t in
        // regression: every starred studio showed on the regular Favourites,
        // the private room's included (2026-12-21).
        await t.test("regression: a private library's studio is not named outside the room") {
            let database = try LibraryDatabase(inMemory: true)
            try await database.writer.write { db in
                for (id, library, studio) in [("a", "main", "Bones"), ("b", "private", "Quiet Works"),
                                              ("c", "main", "Shared"), ("d", "private", "Shared"),
                                              ("e", nil, "Quiet Works")] as [(String, String?, String)] {
                    try db.execute(sql: """
                        INSERT INTO item (id, serverId, type, name, sortName, libraryId, studios, isFolder, syncedAt)
                        VALUES (?, 's', 'Series', ?, ?, ?, ?, 0, ?)
                        """, arguments: [id, "Show " + id, id, library, "Other\n" + studio, Date()])
                }
            }
            let session = JellyfinSession(
                serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x",
                serverId: "s", userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(
                database: database, client: JellyfinClient(session: session, token: "t"))
            let starred = ["Bones", "quiet works", "Shared", "Bone"]
            await repository.setScope(privateIds: ["private"], roomIds: [])
            t.expectEqual(await repository.studiosInRoom(starred), ["Bones", "Shared"])
            t.expectEqual(await repository.showsInRoom(["Show a", "Show b"]), ["Show a"])
            await repository.setScope(privateIds: [], roomIds: ["private"])
            t.expectEqual(await repository.studiosInRoom(starred), ["quiet works", "Shared"])
            t.expectEqual(await repository.showsInRoom(["Show a", "Show b"]), ["Show b"])
        }
        t.test("regression: starred studios and pinned collections are each room's own") {
            for key in ["favouriteStudios", "homePinnedCollections"] {
                t.expect(RoomPreferences.keys.contains(key), key)
            }
            t.expect(source("Sources/Lumiere/Library/FavouriteStudios.swift").contains("ForEach(store.shown"))
        }
        t.test("regression: pinned rows and launch messages go through the privacy rule") {
            t.expect(source("Sources/Lumiere/Home/PinnedCollectionRows.swift").contains("repository.visible("))
            t.expect(source("Sources/Lumiere/AppModel+Playback.swift").contains("repository.visible([entry])"))
            t.expect(source("Sources/Lumiere/AppModel+SyncControl.swift").contains("showsInRoom("))
        }
        t.test("regression: every shared store is emptied on a room change, or says why not") {
            // Hold no library title, or are told of the room themselves.
            let exempt: Set<String> = [
                "PlaylistImportPrompt", "OpenInbox", "MusicMiniPlayer", "HomeAmbient", "LibraryHealthWatch",
                "HoverReset", "DockTarget", "ServerStartup", "PictureInPicture",
                "NowPlaying", "MusicNowPlaying", // inRoom
                "DiskKeeper", // files to wake the disk with, never shown or logged
            ]
            let clears = source("Sources/Lumiere/RoomShared.swift")
            t.expect(source("Sources/Lumiere/AppModel+Privacy.swift").contains("RoomShared.clear()"))
            let app = root.appendingPathComponent("Sources/Lumiere")
            let files = FileManager.default.enumerator(at: app, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? []
            var found = 0
            for file in files where file.pathExtension == "swift" {
                for line in ((try? String(contentsOf: file, encoding: .utf8)) ?? "").components(separatedBy: "\n") {
                    guard let at = line.range(of: "static let shared = ") else { continue }
                    let name = String(line[at.upperBound...].prefix { $0.isLetter })
                    found += 1
                    t.expect(exempt.contains(name) || clears.contains("\(name).shared."), "\(name) keeps the last room's")
                }
            }
            t.expect(found > 10, "the scan found the stores")
        }
    }
}
