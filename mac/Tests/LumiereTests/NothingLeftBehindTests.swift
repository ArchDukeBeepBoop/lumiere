import Foundation
import LumiereKit
import TestKit

/// What the app leaves on the disk, and what a file may make it do.
@MainActor
func registerNothingLeftBehindTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    await t.suite("Nothing left behind") { t in
        // regression: posters offered in Identify, private ones too, stayed in
        // macOS's own web cache (2026-12-24).
        t.test("regression: no web session keeps what it fetches") {
            let files = FileManager.default.enumerator(at: root.appendingPathComponent("Sources"), includingPropertiesForKeys: nil)?
                .compactMap { $0 as? URL }.filter { $0.pathExtension == "swift" } ?? []
            t.expect(files.count > 100, "found no sources to check")
            for file in files where file.lastPathComponent != "QuietSession.swift" {
                let text = (try? String(contentsOf: file, encoding: .utf8)) ?? ""
                t.expect(!text.contains("URLSession.shared") && !text.contains("URLSessionConfiguration.default"),
                         "\(file.lastPathComponent) can leave a copy on disk; use QuietSession")
            }
            let config = QuietSession.configuration()
            t.expect(config.urlCache == nil && config.httpCookieStorage == nil && config.urlCredentialStorage == nil)
            t.expect(source("Sources/Lumiere/LumiereApp.swift").contains("QuietSession.forgetOldCache()"))
        }
        // regression: covers seen in the private room stayed as files in Caches (2026-12-24).
        await t.test("regression: a picture fetched in the room is drawn and not kept") {
            guard let png = Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==") else { return }
            let server = pictureServer(png)
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent("room-pictures-\(UUID().uuidString)")
            defer { try? FileManager.default.removeItem(at: folder) }
            guard let pipeline = try? ImagePipeline(diskDirectory: folder) else { return t.expect(false, "no pipeline") }
            func request(_ id: String) -> ImageRequest {
                ImageRequest(serverURL: server.url, itemId: id, kind: .primary, tag: "t", displayWidth: 100, aspectRatio: 1)
            }
            await pipeline.setKeepsPictures(false)
            let drawn = await pipeline.image(for: request("room"))
            await pipeline.warmDisk(request("room"))
            t.expect(drawn != nil, "the room still shows its covers")
            t.expectEqual(await pipeline.diskByteCount(), 0)
            await pipeline.setKeepsPictures(true)
            _ = await pipeline.image(for: request("library"))
            t.expect(await pipeline.diskByteCount() > 0, "outside the room they are kept as before")
        }
        t.test("the room says so to the pipeline, and the setting is shared") {
            t.expect(source("Sources/Lumiere/AppModel+Privacy.swift").contains("setKeepsPictures(!(showing"))
            t.expect(RoomPreferences.sharedKeys.contains(Preference.roomLeavesNoPictures.name))
            t.expect(source("Sources/LumiereKit/Library/LibraryRepository+Artwork.swift").contains("privacyFilter()"))
        }
    }
    t.suite("What a file may open") { t in
        // regression: a file named .mkv holding a playlist made mpv open the web
        // address inside it (2026-12-24). The real mpv is asked in --smoke-test.
        t.test("regression: only the address asked for opens") {
            let film = "/Volumes/Films/Film.mkv"
            t.expect(OpenedAddress.mayOpen(film, asked: film))
            t.expect(!OpenedAddress.mayOpen("http://example.com/seen.ts", asked: film))
            t.expect(!OpenedAddress.mayOpen("/etc/passwd", asked: "http://127.0.0.1:8098/Videos/1/stream.mkv?static=true"))
        }
        // Every local film was refused on the first try: mpv opens a file by its path (2026-12-24).
        t.test("regression: a file asked for by its URL opens by its path") {
            t.expect(OpenedAddress.mayOpen("/Volumes/Films/A film é #1.mkv", asked: URL(fileURLWithPath: "/Volumes/Films/A film é #1.mkv").absoluteString))
            t.expect(!OpenedAddress.mayOpen("/Volumes/Films/Other.mkv", asked: "file:///Volumes/Films/Film.mkv"))
        }
        t.test("a playlist opened on purpose still plays") {
            t.expect(OpenedAddress.mayOpen("http://example.com/one.ts", asked: "http://example.com/tv.m3u8?key=1"))
        }
        t.test("the player asks the guard before every open") {
            t.expect(source("Sources/LumierePlayer/MPVEngine.swift").contains("openGuard.expect(request.url.absoluteString)"))
            t.expect(source("Sources/LumierePlayer/MPVEngine+Options.swift").contains("openGuard.install(on: handle)"))
            t.expect(source("Sources/LumierePlayer/MPVEngine+Events.swift").contains("openGuard.answer("))
            t.expect(source("Sources/Lumiere/SmokeTest.swift").contains("OpenGuard.selfTest()"))
        }
    }
    t.suite("Work nobody sees") { t in
        // regression: Home rebuilt behind the lock screen every 20 s, 6.5 s each (2026-12-24).
        t.test("regression: changes out of sight wait, and cost one refresh on return") {
            var changes = UnseenChanges()
            t.expect(changes.arrived(seen: true))
            t.expect(!changes.seenAgain(), "nothing is owed")
            for _ in 0..<5 { t.expect(!changes.arrived(seen: false)) }
            t.expect(changes.seenAgain())
            t.expect(!changes.seenAgain(), "once, not five times")
        }
        t.test("the change feed asks") {
            t.expect(source("Sources/Lumiere/AppModel+ChangeFeed.swift").contains("screensTakeChanges()"))
        }
    }
    t.suite("Signing") { t in
        // regression: the app and its server shipped without the hardened runtime (2026-12-24).
        t.test("regression: every program is signed with the hardened runtime, and the gate checks") {
            let sign = source("Scripts/lib/sign.sh")
            let calls = sign.components(separatedBy: "\n").filter { $0.contains("codesign --force") }
            t.expectEqual(calls.count, 5)
            t.expect(calls.allSatisfy { $0.contains("--options runtime") })
            for script in ["Scripts/bundle.sh", "Scripts/install.sh"] {
                t.expect(source(script).contains("sign_app ") && !source(script).contains("codesign --force"), script)
            }
            t.expect(source("Scripts/verify-bundle.sh").contains("flags=.*runtime"))
        }
        // regression: the server read files with Homebrew's ffprobe, which has no more Intel builds (2026-12-24).
        t.test("regression: a release carries its own ffprobe and ffmpeg, and proves they run") {
            t.expect(source("Scripts/bundle.sh").contains("$FFMPEG_PREFIX/bin/ffprobe") && source("Scripts/bundle.sh").contains("$FFMPEG_PREFIX/bin/ffmpeg"))
            t.expect(source("Scripts/verify-bundle.sh").contains("for tool in ffprobe ffmpeg"))
        }
        t.test("the media libraries are pinned: https, a version and a checksum for each") {
            let lines = source("Scripts/media/sources.txt").split(separator: "\n").filter { !$0.hasPrefix("#") }
            t.expect(lines.count >= 11, "found only \(lines.count)")
            for line in lines {
                let part = line.split(separator: " ")
                t.expect(part.count == 4 && part[2].count == 64 && part[3].hasPrefix("https://"), String(line))
            }
        }
    }
}
