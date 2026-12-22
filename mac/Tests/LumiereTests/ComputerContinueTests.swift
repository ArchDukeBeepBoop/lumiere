import Foundation
import TestKit

/// On This Computer's Continue row (2026-12-21).
@MainActor
func registerComputerContinueTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    t.suite("On This Computer: Continue") { t in
        // regression: the row's cards had no menu, so nothing could leave
        // Continue except by finishing it (2026-12-21).
        t.test("regression: a local file can be removed from Continue, one or all") {
            let view = source("Sources/Lumiere/Computer/ComputerView.swift")
            t.expect(view.contains(".contextMenu { cardMenu(entry, inContinue: title == \"Continue\") }"))
            t.expect(view.contains("Button(\"Remove from Continue\")"))
            t.expect(view.contains("Button(\"Clear\") { Task { await forget(entries) } }"))
            t.expect(view.contains("app.clearWatchHistory(itemId: entry.id)"))
        }
        t.test("forgetting a local file's place asks no server") {
            let repo = source("Sources/LumiereKit/Library/LibraryRepository+WatchState.swift")
            t.expect(repo.contains("if LocalLibrary.isLocal(itemId: itemId) { return true }"))
        }
    }
}
