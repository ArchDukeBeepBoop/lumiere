import Foundation
import LumiereKit
import TestKit

@MainActor
func registerLogPrivacyTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("The app's log never names a private library") { t in
        // regression: "[sync] starting <name>" and "[home] after <name>" named the
        // private libraries in lumiere.log on every sync (2026-12-14).
        t.test("regression: a hidden name is replaced, longest first; others stay readable") {
            let line = Diagnostics.redacted("[sync] starting Room Shelf Extra, then Films",
                                            hiding: ["Room Shelf", "Room Shelf Extra"])
            t.expectEqual(line, "[sync] starting \(Diagnostics.hiddenName), then Films")
        }
        t.test("every line goes through it, and the app keeps the names current") {
            t.expect(source("Sources/LumiereKit/Media/Diagnostics.swift")
                .contains("let message = redacted(message, hiding: hidden.withLock { $0 })"))
            t.expect(source("Sources/Lumiere/AppModel.swift")
                .contains("var libraries: [LibraryRecord] = [] { didSet { hidePrivateNamesInLog() } }"))
            t.expect(source("Sources/Lumiere/AppModel+Privacy.swift").contains("func applyPrivacy() async {\n        hidePrivateNamesInLog()"))
        }
    }
}
