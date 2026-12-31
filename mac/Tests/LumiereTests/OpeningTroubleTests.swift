import Foundation
import TestKit
import LumiereKit

/// Files that will not play, and what is said about them.
@MainActor
func registerOpeningTroubleTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    // regression: three titles were a gigabyte of zeros each, and the player said "loading failed" (2026-12-28).
    await t.suite("A file that will not play says why") { t in
        await t.test("regression: an empty download is told from a damaged film, a disk that is away and a file that is gone") {
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent("trouble-\(UUID().uuidString)")
            try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            defer { try? FileManager.default.removeItem(at: folder) }
            func file(_ name: String, _ body: Data) -> URL {
                let url = folder.appendingPathComponent(name)
                try? body.write(to: url)
                return url
            }
            let empty = file("empty.mkv", Data(count: 100 << 10) + Data("the last piece did arrive".utf8))
            let nothing = file("nothing.mkv", Data())
            let damaged = file("damaged.mkv", Data("not a film".utf8))
            let disc = file("disc.iso", Data(count: 32 << 10) + Data(repeating: 1, count: 40 << 10))
            let locked = file("locked.mkv", Data("film".utf8))
            try? FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: locked.path)
            func trouble(_ url: URL) async -> OpeningTrouble? { await OpeningTrouble.of(url, headers: [:]) }
            t.expectEqual(await trouble(empty), .empty)
            t.expectEqual(await trouble(nothing), .empty)
            t.expectEqual(await trouble(damaged), nil)
            t.expectEqual(await trouble(disc), nil)
            t.expectEqual(await trouble(locked), .outOfReach)
            t.expectEqual(await trouble(folder.appendingPathComponent("moved.mkv")), .gone)
            t.expectEqual(await trouble(URL(fileURLWithPath: "/Volumes/not-here/film.mkv")), .outOfReach)
        }
        t.test("the server's answers for the same three, and none for an answer that says nothing of the file") {
            t.expectEqual(OpeningTrouble(status: 422), .empty)
            t.expectEqual(OpeningTrouble(status: 503), .outOfReach)
            t.expectEqual(OpeningTrouble(status: 404), .gone)
            for status in [200, 206, 401, 500] { t.expectEqual(OpeningTrouble(status: status), nil) }
        }
        t.test("every way of failing to open asks, and Library Health says it too") {
            let session = source("Sources/Lumiere/Player/PlayerModel+Session.swift")
            t.expect(session.contains("fail(message)") && session.contains("self?.fail(error.localizedDescription)"))
            t.expect(!session.contains("state = .failed(message)") && !session.contains("state = .failed(error"))
            t.expect(source("Sources/Lumiere/Player/PlayerModel+Local.swift").contains("fail(ConnectionState.message(for: error))"))
            t.expect(source("Sources/Lumiere/Settings/Health/HealthFindingRow.swift").contains("sample.lines(as: kind.id).detail"))
            let json = Data(#"{"ID":"a","Name":"Film","Path":"/f.mkv","Why":"empty"}"#.utf8)
            let sample = try? JSONDecoder().decode(LibraryHealthIssue.Sample.self, from: json)
            t.expectEqual(sample?.trouble, "This file is empty. Its download never finished.")
        }
    }
}
