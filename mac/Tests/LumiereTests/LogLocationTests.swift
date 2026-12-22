import Foundation
import TestKit
import LumiereKit

/// Where the diagnostic log lives. See `LogLocation`.
@MainActor
func registerLogLocationTests(_ t: TestRunner) {
    t.suite("Log location") { t in
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        func source(_ path: String) -> String {
            (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
        }
        func scratchHome() -> URL {
            FileManager.default.temporaryDirectory.appendingPathComponent("log-home-\(UUID().uuidString)")
        }
        func put(_ text: String, _ url: URL) {
            try? FileManager.default.createDirectory(
                at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? text.write(to: url, atomically: true, encoding: .utf8)
        }
        func text(_ url: URL) -> String? { try? String(contentsOf: url, encoding: .utf8) }

        t.test("regression: the log lives where cleaners do not empty it") {
            // PureMac emptied ~/Library/Logs on 2026-11-16 and took the log with it:
            // the record read instead of opening the app, and the home timings.
            let dir = LogLocation.directory(home: URL(fileURLWithPath: "/Users/someone"))
            t.expectEqual(dir.path, "/Users/someone/Library/Application Support/Lumiere/logs")
            t.expect(!dir.path.contains("/Library/Logs"))
        }
        t.test("regression: the app writes its log where LogLocation says, and the menu shows that file") {
            // The Help menu kept its own copy of the path; one copy is what moves.
            t.expect(source("Sources/LumiereKit/Media/Diagnostics.swift").contains("LogLocation.directory"),
                     "Diagnostics picks its own folder again")
            let help = source("Sources/Lumiere/Menu/HelpCommands.swift")
            t.expect(!help.isEmpty, "HelpCommands.swift moved — point this test at it")
            // A string literal, as the old menu had: prose may name the old folder.
            t.expect(help.contains("Diagnostics.fileURL") && !help.contains("\"Library/Logs"),
                     "Show Log in Finder names a path of its own")
        }
        t.test("a log left in the old place is brought across, and the old folder goes") {
            let home = scratchHome()
            defer { try? FileManager.default.removeItem(at: home) }
            let old = LogLocation.legacyDirectory(home: home)
            put("today", old.appendingPathComponent("lumiere.log"))
            put("before", old.appendingPathComponent("lumiere.log.1"))
            LogLocation.adoptLegacyLog(home: home)
            let new = LogLocation.directory(home: home)
            t.expectEqual(text(new.appendingPathComponent("lumiere.log")), "today")
            t.expectEqual(text(new.appendingPathComponent("lumiere.log.1")), "before")
            t.expect(!FileManager.default.fileExists(atPath: old.path), "the emptied old folder is left behind")
        }
        t.test("a log already in the new place is never replaced by an old one") {
            let home = scratchHome()
            defer { try? FileManager.default.removeItem(at: home) }
            let old = LogLocation.legacyDirectory(home: home)
            let new = LogLocation.directory(home: home)
            put("stale", old.appendingPathComponent("lumiere.log"))
            put("current", new.appendingPathComponent("lumiere.log"))
            LogLocation.adoptLegacyLog(home: home)
            t.expectEqual(text(new.appendingPathComponent("lumiere.log")), "current")
            // Not moved, so not lost: the old file stays where it was.
            t.expectEqual(text(old.appendingPathComponent("lumiere.log")), "stale")
        }
        t.test("no old folder, nothing done") {
            let home = scratchHome()
            defer { try? FileManager.default.removeItem(at: home) }
            LogLocation.adoptLegacyLog(home: home)
            t.expect(!FileManager.default.fileExists(atPath: LogLocation.directory(home: home).path),
                     "a folder was made for a log that did not exist")
        }
    }
}
