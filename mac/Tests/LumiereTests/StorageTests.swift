import Foundation
import LumiereKit
import TestKit

/// The storage page (2026-12-21).
@MainActor
func registerStorageTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    await t.suite("Storage") { t in
        t.test("the server's answer decodes, a null list as empty, and GB per hour is worked out") {
            let json = #"""
            {"Bytes": 4000000000, "Files": 3, "Hours": 2, "Libraries": [{"Id":"Anime","Name":"Anime","Titles":1,"Files":3,"Bytes":4000000000}],
             "Largest": [{"Id":"a","Name":"A","Type":"Series","Library":"Anime","Bytes":4000000000,"Files":3,"Played":3,"Hours":2,"Rating":5.5,"Year":2020}],
             "LowestRated": null, "Watched": null, "NeverWatched": null, "Heaviest": null}
            """#
            let stats = try! JSONDecoder().decode(LibraryStats.self, from: Data(json.utf8))
            t.expectEqual(stats.largest.first?.gigabytesPerHour, 2)
            t.expectEqual(stats.watched.count, 0)
            t.expectEqual(stats.libraries.first?.titles, 1)
        }
        // Hardening rule 3: a server that can't answer is not "nothing to free".
        await t.test("regression: an unreachable server is an error, not an empty storage page") {
            let session = JellyfinSession(
                serverURL: URL(string: "http://127.0.0.1:1")!, serverName: "Gone", serverId: "s1",
                userId: "u1", userName: "test", deviceId: "d1")
            var threw = false
            do { _ = try await JellyfinClient(session: session, token: "t").libraryStats(privateRoom: false) } catch { threw = true }
            t.expect(threw)
            t.expect(source("Sources/Lumiere/Storage/StorageView.swift").contains("Couldn’t reach the server for storage"))
        }
        t.test("storage follows the room, is in the sidebar, and never deletes on its own") {
            let view = source("Sources/Lumiere/Storage/StorageView.swift")
            t.expect(view.contains("privateRoom: app.isShowingPrivateLibraries"))
            t.expect(source("Sources/Lumiere/Shell/PillSidebar.swift").contains("row(\"Storage\""))
            let both = view + source("Sources/Lumiere/Storage/StorageTable.swift")
            t.expect(!both.contains("deleteItem") && !both.contains("deleteToTrash"), "it points; deleting stays on the title page")
            t.expect(ServerCompatibility.requiredLevel >= 20)
        }
    }
}
