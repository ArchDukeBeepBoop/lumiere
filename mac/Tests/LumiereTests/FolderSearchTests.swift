import Foundation
import TestKit
import LumiereKit
import GRDB

@MainActor
func registerFolderSearchTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func setUp() async throws -> LibraryRepository {
        let session = JellyfinSession(
            serverURL: URL(string: "http://demo.local")!, serverName: "Test", serverId: "s1",
            userId: "u1", userName: "test", deviceId: "d1")
        let database = try LibraryDatabase(inMemory: true)
        let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
        func item(_ id: String, _ type: String, path: String, folder: Bool = false, name: String? = nil) throws -> ItemRecord {
            let json: [String: Any] = ["Id": id, "Name": name ?? id, "Type": type, "Path": path, "IsFolder": folder]
            var record = ItemRecord(from: try JellyfinClient.decoder.decode(JellyfinItem.self, from: JSONSerialization.data(withJSONObject: json)),
                                    serverId: "s1", syncedAt: Date())
            record.libraryId = "lib"
            return record
        }
        let rows = [
            try item("top", "Folder", path: "/V/Home", folder: true),
            try item("deep", "Video", path: "/V/Home/2019/[Trip] Beach/Sunset Walk.mp4"),
            try item("near", "Video", path: "/V/Home/sunset.mov"),
            try item("byTitle", "Video", path: "/V/Home/2020/IMG_0042.mp4", name: "Sunset over the bay"),
            try item("named", "Video", path: "/V/Home/Sunset Folder/clip.mp4"),
            try item("sub", "Folder", path: "/V/Home/2019/Sunset", folder: true),
            try item("elsewhere", "Video", path: "/V/Homework/sunset.mp4"),
        ]
        try await database.writer.write { db in for row in rows { try row.save(db) } }
        return repository
    }
    await t.suite("Folder mode searches below where you are") { t in
        // regression: the folder filter matched only the folder on screen, so a
        // file three folders down could not be found (2026-12-14).
        await t.test("regression: files at any depth are found, by file name or title, in file-name order") {
            let repository = try await setUp()
            let found = try await repository.filesBelow(libraryId: "lib", folderId: "top", matching: "sunset")
            t.expectEqual(found.map(\.id), ["byTitle", "deep", "near"])  // IMG_0042, Sunset Walk, sunset.mov
        }
        await t.test("a folder's name alone is not a match, nor is a folder, nor a neighbour sharing a prefix") {
            let repository = try await setUp()
            let found = Set(try await repository.filesBelow(libraryId: "lib", folderId: "top", matching: "sunset").map(\.id))
            t.expect(!found.contains("named") && !found.contains("sub") && !found.contains("elsewhere"), "\(found)")
        }
        await t.test("at the top, the whole library; brackets and percent signs are plain text") {
            let repository = try await setUp()
            t.expectEqual(try await repository.filesBelow(libraryId: "lib", folderId: nil, matching: "sunset").count, 4)
            t.expectEqual(try await repository.filesBelow(libraryId: "lib", folderId: nil, matching: "%").count, 0)
            t.expectEqual(try await repository.filesBelow(libraryId: "lib", folderId: "top", matching: "   ").count, 0)
        }
        t.test("the folder view searches below, in every view mode") {
            let view = source("Sources/Lumiere/Library/FolderBrowserView.swift")
            t.expect(view.contains("withDeepResults(entries.filter {") && view.contains("await searchBelow()"))
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView+Wall.swift")
                .contains("case .column: if deepResults == nil { columnContent } else { emptyOr(listContent) }"),
                     "columns never applied the filter at all")
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView+Search.swift").contains("let found = try? await"),
                     "a failed read must not blank the folder")
        }
    }
}
