import Foundation
import GRDB
import LumiereKit
import TestKit

/// On This Computer, the file browser (2026-12-24).
@MainActor
func registerComputerContinueTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    /// A folder of episodes, a subfolder, and things a player has no use for.
    func folder() throws -> URL {
        let at = FileManager.default.temporaryDirectory.appendingPathComponent("browse-\(UUID().uuidString)").resolvingSymlinksInPath()
        try FileManager.default.createDirectory(at: at.appendingPathComponent("Extras/Deep"), withIntermediateDirectories: true)
        for name in ["Show.S01E10.mkv", "Show.S01E2.mkv", "Show.S01E1.mkv", "notes.txt", ".hidden.mkv", "Extras/Deep/Show_interview.mp4"] {
            try Data("x".utf8).write(to: at.appendingPathComponent(name))
        }
        return at
    }

    await t.suite("On This Computer") { t in
        // regression: the cards were wide pictures, and a file on this Mac has
        // none, so the row was empty boxes (2026-12-24).
        t.test("regression: no Continue cards on the page") {
            let view = source("Sources/Lumiere/Computer/ComputerView.swift")
            t.expect(!view.isEmpty && !view.contains("WideCard("))
            t.expect(!view.contains("resumeEntries("))
        }
        t.test("regression: where a file was left can be forgotten, one or several") {
            t.expect(source("Sources/Lumiere/Computer/ComputerTable.swift").contains("Button(\"Forget Where I Left Off\") { forget(items) }"))
            t.expect(source("Sources/Lumiere/Computer/ComputerView.swift").contains("app.clearWatchHistory(itemId: id)"))
            t.expect(source("Sources/LumiereKit/Library/LibraryRepository+WatchState.swift")
                .contains("if LocalLibrary.isLocal(itemId: itemId) { return true }"))
        }
        t.test("a folder lists folders and what plays, and one that cannot be read is not an empty one") {
            let at = try folder()
            defer { try? FileManager.default.removeItem(at: at) }
            t.expectEqual(Set(try FolderListing.list(at).map(\.name)), ["Extras", "Show.S01E1.mkv", "Show.S01E2.mkv", "Show.S01E10.mkv"])
            t.expect((try? FolderListing.list(at.appendingPathComponent("gone"))) == nil)
        }
        t.test("search looks in every folder below, words in any order, dots as spaces") {
            let at = try folder()
            defer { try? FileManager.default.removeItem(at: at) }
            t.expectEqual(FolderListing.search("interview show", under: at).map(\.name), ["Show_interview.mp4"])
            t.expectEqual(FolderListing.search("show s01e1", under: at).count, 2)
            t.expectEqual(FolderListing.search("  ", under: at).count, 0)
        }
        t.test("a folder offers the file left part-way, else the one after the last watched") {
            func file(_ name: String) -> BrowseItem { BrowseItem(url: URL(fileURLWithPath: "/m/" + name), name: name, isFolder: false) }
            let files = ["10.mkv", "2.mkv", "1.mkv"].map(file)
            let one = files[2].url, two = files[1].url, ten = files[0].url
            t.expectNil(FolderListing.offer(in: files, places: [:]))
            let watched = FilePlace(itemId: "x", isWatched: true)
            t.expectEqual(FolderListing.offer(in: files, places: [one: watched, two: watched]), .next(ten))
            t.expectNil(FolderListing.offer(in: files, places: [ten: watched]))
            t.expectEqual(FolderListing.offer(in: files, places: [one: watched, two: FilePlace(itemId: "y", seconds: 60)]), .resume(two))
        }
        await t.test("a row shows the place reached, by the file's row or the title it is") {
            let (repository, database) = try makeRepository()
            try insert(database, id: "film", name: "The Film", played: true)
            let known = URL(fileURLWithPath: "/m/Films/the.film.mkv"), new = URL(fileURLWithPath: "/m/new.mkv")
            try await database.writer.write { try $0.execute(sql: "UPDATE item SET path = '/m/Films/the.film.mkv'") }
            let places = try await repository.filePlaces(for: [known, new])
            t.expectEqual(places[known]?.title, "The Film")
            t.expectEqual(places[known]?.isWatched, true)
            t.expectNil(places[new])
            // With its library private and the room closed, nothing names it.
            await repository.setScope(privateIds: ["lib"], roomIds: [])
            t.expectNil(try await repository.filePlaces(for: [known])[known])
        }
        await t.test("browsing with the room closed does not name what is private") {
            let (repository, database) = try makeRepository()
            try insert(database, id: "p", name: "P")
            try insert(database, id: "q", name: "Q")
            try await database.writer.write { try $0.execute(sql: """
                UPDATE item SET path = '/m/Room/Set/p.mkv', libraryId = 'room' WHERE id = 'p';
                UPDATE item SET path = '/m/Films/q.mkv' WHERE id = 'q';
                """) }
            let m = URL(fileURLWithPath: "/m")
            func found(_ path: String) -> BrowseItem { BrowseItem(url: URL(fileURLWithPath: path), name: path, isFolder: false) }
            let files = [found("/m/Room/Set/other.mkv"), found("/m/Films/q.mkv")]
            await repository.setScope(privateIds: ["room"], roomIds: [])
            t.expectEqual(try await repository.privateNames(in: m), ["Room"])
            t.expectEqual(try await repository.withoutPrivateFiles(files).map(\.name), ["/m/Films/q.mkv"])
            await repository.setScope(privateIds: [], roomIds: ["room"])
            t.expectEqual(try await repository.privateNames(in: m), [])
        }
        t.test("what is inside a file is read from ffprobe's answer, and no answer is not an empty file") {
            let look = FileLook(probe: Data("""
                {"streams":[
                 {"codec_type":"video","codec_name":"mjpeg","width":600,"height":900,"disposition":{"attached_pic":1}},
                 {"codec_type":"video","codec_name":"hevc","width":3840,"height":1600,"color_transfer":"smpte2084","disposition":{"attached_pic":0}},
                 {"codec_type":"audio","tags":{"language":"jpn"}},{"codec_type":"audio","tags":{"language":"jpn"}},
                 {"codec_type":"subtitle"}],"format":{"duration":"5400.5"}}
                """.utf8))
            t.expectEqual(look?.quality, "4K HDR")
            t.expectEqual(look?.audio.count, 1)
            t.expectEqual(look?.seconds, 5400.5)
            t.expectNil(FileLook(probe: Data()))
            t.expectNil(FileLook(probe: Data(#"{"streams":[]}"#.utf8)))
            let times = FileLook.stillTimes(seconds: 1000)
            t.expectEqual(times.count, 6)
            t.expect(times.first! > 0 && times.last! < 1000)
        }
        await t.test("the carried tools read a real file, opening only that file") {
            let fixture = root.appendingPathComponent("fixtures/sample_h264.mkv")
            guard FileManager.default.fileExists(atPath: fixture.path), let item = FolderListing.item(fixture) else { return }
            let hasTools = FileManager.default.isExecutableFile(
                atPath: NSHomeDirectory() + "/.lumiere/media/current/bin/ffprobe")
            guard hasTools else { return }
            let look = await FileLooks.shared.look(at: item)
            t.expect((look?.height ?? 0) > 0, "no details")
            t.expect(await FileLooks.shared.still(of: fixture, at: 1) != nil, "no still")
        }
        t.test("a file's name is never an option or an address to the tools") {
            let looks = source("Sources/LumiereKit/Local/FileLooks.swift")
            t.expectEqual(looks.components(separatedBy: "\"file:\" + url.path").count, 3)
            t.expect(looks.contains("[\"-protocol_whitelist\", \"file\"]"))
            t.expect(!looks.contains("/bin/sh"))
        }
    }
}
