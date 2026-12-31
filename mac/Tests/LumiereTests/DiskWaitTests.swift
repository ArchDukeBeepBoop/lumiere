import Foundation
import GRDB
import TestKit
import LumiereKit

/// Nothing the window or a page waits for asks a disk.
///
/// The media drive stops after ten idle minutes and the next read holds for up
/// to 45 seconds. Until 2026-12-27 each card in a library named by folder asked
/// it for its title on the main thread, 8 ms with the drive turning.
@MainActor
func registerDiskWaitTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    /// The source files under a folder that hold one of `words`, by name, in
    /// lines without their comments.
    func files(_ folder: String, holding words: [String]) -> [(name: String, lines: [String])] {
        let base = root.appendingPathComponent(folder)
        let walk = FileManager.default.enumerator(at: base, includingPropertiesForKeys: nil)
        return (walk?.allObjects as? [URL] ?? []).filter { $0.pathExtension == "swift" }.compactMap { url in
            guard let text = try? NSString(contentsOf: url, encoding: String.Encoding.utf8.rawValue),
                  words.contains(where: { text.range(of: $0).location != NSNotFound }) else { return nil }
            return (url.lastPathComponent, text.components(separatedBy: "\n").map { line in
                line.trimmingCharacters(in: .whitespaces).hasPrefix("//") ? "" : line
            })
        }
    }
    /// What waits for a disk to answer.
    let waits = ["FileManager.default.fileExists", "FileManager.default.attributesOfItem", "FileManager.default.contentsOfDirectory",
                 "FileManager.default.displayName", ".mountedVolumeURLs", ".isReadableFile", "Data(contentsOf:", "NSImage(contentsOf:",
                 ".resourceValues(", "LocalLibrary.id(for: url.path", "LocalLibrary.id(for: $0.path", "LocalLibrary.libraryId(for: url.path",
                 "LocalLibraryScanner("]

    t.suite("No page waits on a disk") { t in
        t.test("regression: a card's folder name is read as text, and is the name it always was") {
            func named(_ path: String?, folder: Bool) -> String? {
                var item = ItemRecord(id: "1", serverId: "s", type: folder ? "Series" : "Movie", name: "x", sortName: "x",
                                      searchKey: "x", isFolder: folder, syncedAt: Date())
                item.path = path
                return LibraryTitleOrder.folderName(item)
            }
            t.expectEqual(named("/Volumes/Media/Anime/Show Vol. 2", folder: true), "Show Vol. 2")
            t.expectEqual(named("/Volumes/Media/Anime/Show Vol. 2/", folder: true), "Show Vol. 2")
            t.expectEqual(named("/Volumes/Media/Films/A Film (2001).mkv", folder: false), "A Film (2001)")
            t.expectEqual(named("/Volumes/Media/Films/Mr. Film.2001.mkv", folder: false), "Mr. Film.2001")
            t.expectEqual(named("/Volumes/Média/Ébène: 夜", folder: true), "Ébène: 夜")
            t.expectNil(named("", folder: true))
            t.expectNil(named(nil, folder: true))
        }

        // `URL(fileURLWithPath:)` without `isDirectory` asks the disk which it is.
        t.test("regression: a path becomes an address without asking the disk what it is") {
            // Follows links, so it has to ask; called on the disk's own queue.
            let exempt = ["LocalLibrary.swift", "DemoFixtures.swift"]
            var found: [String] = []
            for folder in ["Sources/Lumiere", "Sources/LumiereKit", "Sources/LumierePlayer"] {
                for file in files(folder, holding: ["URL(fileURLWithPath:"]) where !exempt.contains(file.name) {
                    for (n, line) in file.lines.enumerated() where line.contains("URL(fileURLWithPath:") {
                        let next = n + 1 < file.lines.count ? file.lines[n + 1] : ""
                        if !(line + next).contains("isDirectory:") { found.append("\(file.name):\(n + 1)") }
                    }
                }
            }
            t.expectEqual(found, [])
        }

        t.test("the app asks a disk only on its queue, or for a file of its own") {
            let own = [
                "CrashNotice.swift": "macOS's reports, on this Mac's own disk, once at launch",
                "ServerAgent.swift": "the launch agent's file, on this Mac's own disk",
                "ServerLog.swift": "the server's log, on this Mac's own disk",
                "PlayerModel+MenuExtras.swift": "the frame mpv has just written to the temporary folder",
            ]
            var found: [String] = []
            for file in files("Sources/Lumiere", holding: waits) where own[file.name] == nil {
                for (n, line) in file.lines.enumerated() where waits.contains(where: line.contains) {
                    let near = file.lines[max(0, n - 8)...n].joined()
                    if !near.contains("DiskQueue.read") && !near.contains("Task.detached") { found.append("\(file.name):\(n + 1)") }
                }
            }
            t.expectEqual(found, [])
        }

        // The repository is one actor: while it waits, every page does.
        t.test("the library never waits on a disk itself") {
            var found: [String] = []
            for file in files("Sources/LumiereKit", holding: waits) where file.name.hasPrefix("LibraryRepository") {
                var isStatic = false, body: [String] = [], began = 0
                func close() {
                    let text = body.joined(separator: "\n")
                    if !isStatic, waits.contains(where: text.contains), !text.contains("DiskQueue.read") {
                        found.append("\(file.name):\(began)")
                    }
                }
                for (n, line) in file.lines.enumerated() {
                    if line.hasPrefix("    "), !line.hasPrefix("     "), line.contains("func ") {
                        close()
                        (isStatic, body, began) = (line.contains("static "), [], n + 1)
                    }
                    body.append(line)
                }
                close()
            }
            t.expectEqual(found, [])
        }
    }

    await t.suite("A waiting disk") { t in
        await t.test("regression: a page opens while the library's files are being looked for") {
            let database = try LibraryDatabase(inMemory: true)
            try await database.writer.write { db in
                var file = ItemRecord(id: "local:1", serverId: LocalLibrary.serverId, type: "Video", name: "x", sortName: "x",
                                      searchKey: "x", isFolder: false, syncedAt: Date())
                file.path = "/Volumes/Asleep/x.mkv"
                try file.insert(db)
            }
            let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x", serverId: "s",
                                          userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            let asked = DispatchSemaphore(value: 0), awake = DispatchSemaphore(value: 0)
            // The disk answers once the page has opened, or after three seconds.
            async let gone = repository.pruneMissingLocalFiles(exists: { _ in
                asked.signal()
                return awake.wait(timeout: .now() + 3) == .success
            })
            await DiskQueue.read { asked.wait() }
            let began = Date()
            t.expectNotNil(try await repository.entry(id: "local:1"))
            t.expect(Date().timeIntervalSince(began) < 1, "the page did not wait for the disk")
            for _ in 0..<4 { awake.signal() }
            t.expectEqual(try await gone, 0)
        }

        await t.test("an answer comes back, and so does a failure") {
            struct Gone: Error {}
            t.expectEqual(await DiskQueue.read { 7 }, 7)
            do {
                _ = try await DiskQueue.read { () throws -> Int in throw Gone() }
                t.expect(false, "a failure is not an answer")
            } catch { t.expect(error is Gone) }
            t.expect(await DiskQueue.exists(#filePath))
            t.expect(!(await DiskQueue.exists("/Volumes/not-here/a")))
        }
    }
}
