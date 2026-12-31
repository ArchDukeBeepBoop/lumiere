import Foundation
import GRDB
import LumiereKit
import TestKit

/// Scripts/lib/missing-pictures.sh, which the scan asks after every install.
@MainActor
func registerMissingPictureTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    /// What the script prints for a server's data folder.
    func count(_ data: URL) throws -> String {
        let run = Process(), out = Pipe()
        run.executableURL = root.appendingPathComponent("Scripts/lib/missing-pictures.sh")
        run.arguments = [data.path]
        run.standardOutput = out
        run.standardError = FileHandle.nullDevice
        try run.run()
        let answer = out.fileHandleForReading.readDataToEndOfFile()
        run.waitUntilExit()
        return String(decoding: answer, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    t.suite("Missing pictures") { t in
        // regression: 79,000 pictures were gone for half a day before anyone was told.
        t.test("regression: a picture on record with no file is counted") {
            let data = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-\(UUID().uuidString)")
            defer { try? FileManager.default.removeItem(at: data) }
            let folder = data.appendingPathComponent("cache/images/metadata")
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try Data("jpeg".utf8).write(to: folder.appendingPathComponent("here.jpg"))
            let database = try DatabaseQueue(path: data.appendingPathComponent("library.db").path)
            try database.write { db in
                try db.execute(sql: """
                    CREATE TABLE meta (key TEXT, value TEXT); CREATE TABLE item (id TEXT); CREATE TABLE person (person_id TEXT);
                    CREATE TABLE image (item_id TEXT, path TEXT);
                    INSERT INTO item VALUES ('a'), ('b'), ('c'); INSERT INTO person VALUES ('p');
                    """)
                try db.execute(sql: "INSERT INTO meta VALUES ('cache_root', ?)", arguments: [data.path + "/cache"])
                for (id, path) in [
                    ("a", folder.path + "/here.jpg"), ("b", folder.path + "/gone.jpg"),
                    ("p", data.path + "/cache/images/people/gone.jpg"),
                    ("left the library", folder.path + "/gone.jpg"), ("c", "/Volumes/Films/poster.jpg"),
                ] {
                    try db.execute(sql: "INSERT INTO image VALUES (?, ?)", arguments: [id, path])
                }
            }
            t.expectEqual(try count(data), "2")
        }
        t.test("with nothing to read, it says nothing rather than none") {
            t.expectEqual(try count(FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)), "")
        }
        t.test("the scan asks it, and the report counts the times") {
            func script(_ name: String) -> String {
                (try? String(contentsOf: root.appendingPathComponent("Scripts/\(name).sh"), encoding: .utf8)) ?? ""
            }
            t.expect(script("scan").contains("lib/missing-pictures.sh"))
            t.expect(script("report").contains("pictures: files are gone"))
        }
    }
}
