import Foundation
import TestKit
import LumiereKit
import GRDB
import Synchronization

private func repository(_ url: URL = URL(string: "http://127.0.0.1:1")!) throws -> (LibraryRepository, LibraryDatabase) {
    let database = try LibraryDatabase(inMemory: true)
    let session = JellyfinSession(serverURL: url, serverName: "T", serverId: "s", userId: "u", userName: "u", deviceId: "d")
    return (LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t")), database)
}

private func seed(_ database: LibraryDatabase, _ ids: [String], type: String = "Movie") async throws {
    try await database.writer.write { db in
        for id in ids {
            try db.execute(sql: """
                INSERT INTO item (id, serverId, type, name, sortName, searchKey, isFolder, syncedAt, libraryId)
                VALUES (?, 's', ?, ?, ?, ?, 0, ?, 'lib')
                """, arguments: [id, type, id, id, id, Date()])
        }
    }
}

/// A read that failed is not an empty one, and an answer that comes late is not today's.
@MainActor
func registerNoAnswerTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    await t.suite("No answer is not nothing") { t in

        await t.test("regression: an empty page in the middle of a sync deletes nothing") {
            let server = ScriptedServer { request in
                let first = request.contains("StartIndex=0&") || request.contains("StartIndex=0 ") || !request.contains("StartIndex=")
                let items = first ? #"{"Id":"a","Name":"a","Type":"Movie"},{"Id":"b","Name":"b","Type":"Movie"}"# : ""
                return .init(body: #"{"Items":[\#(items)],"TotalRecordCount":4}"#)
            }
            let (repository, database) = try repository(server.url)
            try await seed(database, ["a", "b", "c", "d"])
            let report = try await repository.syncLibrary(id: "lib", mode: .full, pageSize: 2)
            t.expectEqual(report.outcome, .partial)
            t.expectEqual(await repository.cachedCount(libraryId: "lib"), 4)
        }

        await t.test("regression: a playlist with the same song twice opens") {
            let song = #"{"Id":"a","Name":"a","Type":"Audio"}"#
            let server = RefusingServer(status: "200 OK", body: #"{"Items":[\#(song),\#(song)],"TotalRecordCount":2}"#)
            let (repository, _) = try repository(server.url)
            t.expectEqual(try await repository.playlistEntries(id: "p").map(\.id), ["a", "a"])
        }

        await t.test("regression: no Undo for a deleted collection whose titles could not be read") {
            let server = ScriptedServer { request in
                if request.hasPrefix("DELETE") { return .init(status: "204 No Content") }
                // Its titles fail; asked for by id, it is gone.
                return .init(status: request.contains("ParentId=") ? "500 Internal Server Error" : "404 Not Found")
            }
            let (repository, database) = try repository(server.url)
            try await seed(database, ["set"], type: "BoxSet")
            _ = await DeletedCollections.shared.take()
            try await repository.deleteCollection(id: "set")
            t.expectNil(await DeletedCollections.shared.take())
        }

        await t.test("regression: an Undo that failed can be tried again, and makes one collection, not two") {
            let isAway = Mutex(true)
            let server = ScriptedServer { request in
                if request.hasPrefix("DELETE") { return .init(status: "204 No Content") }
                if request.hasPrefix("POST") {
                    return isAway.withLock { $0 } ? .init(status: "503 Service Unavailable") : .init(body: #"{"Id":"again"}"#)
                }
                guard request.contains("ParentId=") else { return .init(status: "500 Internal Server Error") }
                return .init(body: #"{"Items":[{"Id":"a","Name":"a","Type":"Movie"}],"TotalRecordCount":1}"#)
            }
            let (repository, database) = try repository(server.url)
            try await seed(database, ["set"], type: "BoxSet")
            try await repository.deleteCollection(id: "set")
            do {
                _ = try await repository.restoreDeletedCollection()
                t.expect(false, "the server was away")
            } catch {}
            isAway.withLock { $0 = false }
            t.expectEqual(try await repository.restoreDeletedCollection(), "set", "made, though it could not be read back")
            t.expectNil(try await repository.restoreDeletedCollection())
            t.expect(source("Sources/Lumiere/AppModel+LibraryChanges.swift").contains("The collection was not put back."))
        }

        t.test("regression: a page filled in from a failed read is not saved, nor shown as empty") {
            let sheet = source("Sources/Lumiere/Library/CollectionAuthoringSheet.swift")
            t.expect(!sheet.contains(#"?? "Collection""#), "Save renamed the collection to that, and locked it")
            t.expectEqual(sheet.components(separatedBy: "isLoading || entry == nil)").count, 3, "Delete and Save")
            t.expect(!source("Sources/Lumiere/Library/DownloadedView.swift").contains("entriesById(records.map(\\.itemId))) ?? []"))
        }

        await t.test("regression: a folder that cannot be read keeps its files") {
            let root = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-unread-\(UUID().uuidString)")
            let inner = root.appendingPathComponent("Season 1")
            try FileManager.default.createDirectory(at: inner, withIntermediateDirectories: true)
            try Data().write(to: inner.appendingPathComponent("one.mkv"))
            try Data().write(to: root.appendingPathComponent("two.mkv"))
            defer {
                try? FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: inner.path)
                try? FileManager.default.removeItem(at: root)
            }
            let (repository, _) = try repository()
            let library = try await repository.scanLocalFolder(at: root).libraryId
            t.expectEqual(await repository.cachedCount(libraryId: library), 3)

            try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: inner.path)
            try FileManager.default.removeItem(at: root.appendingPathComponent("two.mkv"))
            _ = try await repository.scanLocalFolder(at: root)
            t.expectEqual(await repository.cachedCount(libraryId: library), 2, "the file really gone goes, the unread one stays")

            try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: inner.path)
            try FileManager.default.removeItem(at: root)
            do {
                _ = try await repository.scanLocalFolder(at: root)
                t.expect(false, "a missing drive is an error")
            } catch {}
            t.expectEqual(await repository.cachedCount(libraryId: library), 2)
        }

        t.test("regression: a scan that stopped at its limit does not delete the rest") {
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-many-\(UUID().uuidString)")
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            defer { try? FileManager.default.removeItem(at: folder) }
            for name in ["1.mkv", "2.mkv", "3.mkv"] { try Data().write(to: folder.appendingPathComponent(name)) }
            t.expect(LocalLibraryScanner(root: folder, libraryId: "x", fileLimit: 2).scan().isCutShort)
            t.expect(!LocalLibraryScanner(root: folder, libraryId: "x", fileLimit: 9).scan().isCutShort)
            t.expect(source("Sources/LumiereKit/Local/LibraryRepository+Local.swift").contains("guard !result.isCutShort else { return }"))
        }

        t.test("regression: two shows of one name are two in Downloaded") {
            func episode(_ id: String, of show: String) throws -> LibraryEntry {
                let data = try JSONSerialization.data(withJSONObject: [
                    "Id": id, "Name": id, "Type": "Episode", "SeriesName": "Dark", "SeriesId": show,
                ])
                let item = try JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
                return LibraryEntry(item: ItemRecord(from: item, serverId: "s", syncedAt: Date()), userData: nil)
            }
            let records = ["a", "b", "c"].map {
                DownloadRecord(itemId: $0, serverId: "s", state: .complete, totalBytes: 1, receivedBytes: 1, requestedAt: Date())
            }
            let groups = DownloadedGroups(records: records, entries: [
                try episode("a", of: "one"), try episode("b", of: "two"), try episode("c", of: "one"),
            ])
            t.expectEqual(groups.shows.map(\.episodes.count).sorted(), [1, 2])
            t.expectEqual(groups.shows.map(\.name), ["Dark", "Dark"])
        }

        t.test("regression: no page writes to a row number it found before waiting") {
            let app = root.appendingPathComponent("Sources/Lumiere")
            let files = FileManager.default.enumerator(at: app, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? []
            var seen = 0
            for file in files where file.pathExtension == "swift" {
                let text = (try? String(contentsOf: file, encoding: .utf8)) ?? ""
                seen += text.contains("func refreshRow(") ? 1 : 0
                t.expect(!text.contains("entries[index] = fresh") && !text.contains("entries?[index] = fresh")
                    || file.lastPathComponent == "PersonRoleListing.swift", file.lastPathComponent)
            }
            t.expect(seen > 6, "found \(seen) pages")
        }

        t.test("regression: Home and folders keep what they show when a read fails or comes late") {
            let wall = source("Sources/Lumiere/Home/HomeModel+Wall.swift")
            t.expect(wall.contains("guard reset || !isLoadingMore"))
            t.expect(wall.contains("guard pass == wallPass else { return }"))
            t.expect(source("Sources/Lumiere/Home/HomeModel+Patch.swift").contains("wallPass += 1"))
            t.expect(source("Sources/Lumiere/Home/HomeModel+Latest.swift")
                .contains("read ?? (slots.isEmpty ? nil : [])"), "a later step that fails keeps what the earlier one found")
            t.expect(source("Sources/Lumiere/Home/HomeModel+Show.swift").contains("entries ?? libraryShelves.first"))
            t.expect(!source("Sources/Lumiere/Library/FolderBrowserView+Columns.swift").contains("columnRows(parent)) ?? []"))
            let episodes = source("Sources/Lumiere/Detail/DetailModel+Episodes.swift")
            t.expect(episodes.contains("guard seasonId == selectedSeasonId else { return }"))
            let state = source("Sources/Lumiere/Detail/DetailModel+WatchState.swift")
            t.expect(!state.contains("self.entry = try?"), "a title with no row here must not blank its page")
            t.expect(source("Sources/Lumiere/Detail/DetailModel+Changes.swift").contains("if let fresh, fresh != entry"))
        }

        t.test("regression: one library that fails does not take the app offline") {
            let sync = source("Sources/Lumiere/AppModel+Sync.swift")
            t.expect(sync.contains("if sawUnreachable { goOffline(message) } else {"))
            t.expect(!sync.contains("probing: sawUnreachable"))
        }

        t.test("regression: the end of a viewing is queued before it is sent") {
            let report = source("Sources/Lumiere/Player/PlayerModel+Reporting.swift")
            let queued = report.range(of: "enqueueWrite(itemId: itemId, kind: .played, value: true)")
            let sent = report.range(of: "client.markPlayed(itemId: itemId, played: true)")
            t.expect(queued != nil && sent != nil && queued!.lowerBound < sent!.lowerBound)
            let transport = source("Sources/Lumiere/Player/PlayerModel+Transport.swift")
            t.expect(transport.contains("await tellServer("))
            t.expect(transport.contains("guard engine != nil, duration > 0 else { return }"), "an arrow key while it opens")
            let flush = source("Sources/Lumiere/AppModel+Outbox.swift")
            t.expectEqual(flush.components(separatedBy: "isRefusedForGood(error)").count, 3)
        }

        t.test("regression: a looping film keeps its speed, and the music queue its place") {
            let engine = source("Sources/LumierePlayer/AVPlayerEngine.swift")
            t.expect(!engine.contains("player.play()"), "AVPlayer's own play() goes back to normal speed")
            t.expect(!engine.contains("seek(to: .zero) {"), "a completion handler in a main-actor type")
            t.expect(source("Sources/Lumiere/Music/MusicPlayerModel+Queue.swift")
                .contains("{ currentIndex -= 1; loadedThrough -= 1 }"))
            t.expect(source("Sources/Lumiere/Music/MusicPlayerModel.swift").contains("isPlaying = player != nil"))
        }

        t.test("regression: a backup is not put under a server that still runs") {
            let restorer = source("Sources/Lumiere/Control/BackupRestorer.swift")
            t.expect(restorer.contains("guard await server.stopAndWait() else"))
        }
    }
}
