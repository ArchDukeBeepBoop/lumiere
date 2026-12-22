import Foundation
import GRDB
import TestKit
import LumiereKit

/// Tests for three player fixes that shipped without one. Each fails against the
/// behaviour it replaced.
@MainActor
func registerEarlierFixRegressionTests(_ t: TestRunner) async {

    struct Track { let id: Int; let isSelected: Bool }

    await t.suite("Earlier player fixes") { t in

        t.test("regression: a lone audio and subtitle track is ticked though never picked") {
            // The old player knew only hand-picked tracks: nil here, nothing ticked.
            let tracks = [Track(id: 1, isSelected: true)]
            t.expectEqual(TrackSelection.seeded(current: nil, tracks: tracks,
                                                id: \.id, isSelected: \.isSelected), 1)
        }

        t.test("a track picked by hand is never overridden by the engine's") {
            let tracks = [Track(id: 1, isSelected: true), Track(id: 2, isSelected: false)]
            t.expectEqual(TrackSelection.seeded(current: 2, tracks: tracks,
                                                id: \.id, isSelected: \.isSelected), 2)
            // Subtitles off and the engine showing none: still off.
            let none = [Track(id: 3, isSelected: false)]
            t.expectEqual(TrackSelection.seeded(current: nil, tracks: none,
                                                id: \.id, isSelected: \.isSelected), nil)
        }

        t.test("regression: a file opened from Finder saves its place on this Mac") {
            // Local files never started, so nothing saved; and they must never be
            // reported to a server that has not heard of them.
            let plan = PlaybackSave.plan(started: true, itemId: "local:abc", mediaSourceId: "local:abc")
            t.expectEqual(plan, PlaybackSave.Plan(local: true, server: false))
        }

        t.test("a library title saves locally and reports to the server") {
            t.expectEqual(PlaybackSave.plan(started: true, itemId: "e1", mediaSourceId: "src"),
                          PlaybackSave.Plan(local: true, server: true))
            // No media source yet: still saved here, nothing to report against.
            t.expectEqual(PlaybackSave.plan(started: true, itemId: "e1", mediaSourceId: nil),
                          PlaybackSave.Plan(local: true, server: false))
            t.expectEqual(PlaybackSave.plan(started: false, itemId: "e1", mediaSourceId: "src"),
                          PlaybackSave.Plan(local: false, server: false))
        }

        await t.test("regression: a folder video's Next and Previous are its folder, in Finder order") {
            let session = JellyfinSession(
                serverURL: URL(string: "http://demo.local")!, serverName: "Test", serverId: "s1",
                userId: "u1", userName: "test", deviceId: "d1"
            )
            let database = try LibraryDatabase(inMemory: true)
            let repository = LibraryRepository(
                database: database, client: JellyfinClient(session: session, token: "t"))
            func item(_ id: String, _ type: String, parent: String?, path: String?) throws -> ItemRecord {
                var json: [String: Any] = ["Id": id, "Name": id, "Type": type]
                if let parent { json["ParentId"] = parent }
                if let path { json["Path"] = path }
                let data = try JSONSerialization.data(withJSONObject: json)
                return ItemRecord(from: try JellyfinClient.decoder.decode(JellyfinItem.self, from: data),
                                  serverId: "s1", syncedAt: Date())
            }
            // Out of name order on purpose, with 10 after 9; plus a film under a
            // whole library, which must get no neighbours.
            let rows = [
                try item("lib", "CollectionFolder", parent: nil, path: nil),
                try item("folder", "Folder", parent: "lib", path: "/V/Clips"),
                try item("c10", "Video", parent: "folder", path: "/V/Clips/Clip 10.mp4"),
                try item("c2", "Video", parent: "folder", path: "/V/Clips/Clip 2.mp4"),
                try item("c9", "Video", parent: "folder", path: "/V/Clips/Clip 9.mp4"),
                try item("film", "Movie", parent: "lib", path: "/M/Film/Film.mkv"),
                try item("other", "Movie", parent: "lib", path: "/M/Other/Other.mkv"),
            ]
            try await database.writer.write { db in for row in rows { try row.save(db) } }

            let siblings = try await repository.folderSiblings(of: "c9")
            t.expectEqual(siblings.map(\.id), ["c2", "c9", "c10"])
            let film = try await repository.folderSiblings(of: "film")
            t.expect(film.isEmpty, "a film under its library has no folder neighbours")
        }
    }
}
