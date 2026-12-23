import Foundation
import LumiereKit
import TestKit

/// One Back button, and what it does next (2026-12-23).
@MainActor
func registerBackButtonTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Back") { t in
        t.test("nothing open: no button, and pressing it does nothing") {
            let trail = BackTrail()
            t.expect(!trail.canGoBack(pagesOpen: 0))
            trail.goBack(pagesOpen: 0) { t.expect(false, "closed a page that isn't there") }
        }
        // regression: Back did nothing inside a folder, an album or a saved search (2026-12-23).
        t.test("regression: Back steps out of a folder with no page open") {
            let trail = BackTrail(), id = UUID()
            var depth = 2
            trail.offer(id, isPushed: false) { depth -= 1 }
            t.expect(trail.canGoBack(pagesOpen: 0))
            trail.goBack(pagesOpen: 0) { t.expect(false, "closed a page instead") }
            t.expect(depth == 1)
            trail.withdraw(id)
            t.expect(!trail.canGoBack(pagesOpen: 0))
        }
        t.test("a title opened from inside a folder closes first; the folder waits under it") {
            let trail = BackTrail()
            var stepped = false, closed = false
            trail.offer(UUID(), isPushed: false) { stepped = true }
            trail.goBack(pagesOpen: 1) { closed = true }
            t.expect(closed && !stepped)
        }
        t.test("a page with folders of its own steps out of them before it closes") {
            let trail = BackTrail()
            var stepped = false
            trail.offer(UUID(), isPushed: true) { stepped = true }
            trail.goBack(pagesOpen: 1) { t.expect(false, "closed the page") }
            t.expect(stepped)
        }
        // regression: macOS's own arrow sat in the toolbar the app hides, so it came and went (2026-12-23).
        t.test("regression: no page brings macOS's back arrow, and the app has one Back button") {
            let shell = source("Sources/Lumiere/Shell/ShellView.swift")
            let pages = shell.components(separatedBy: ".navigationDestination(for:").count - 1
            t.expect(pages > 0 && shell.components(separatedBy: ".pushedPage()").count - 1 == pages,
                     "a page without .pushedPage()")
            t.expect(source("Sources/Lumiere/Shell/BackButton.swift").contains("navigationBarBackButtonHidden(true)"))
            t.expect(shell.components(separatedBy: "BackButton(").count == 2)
        }
        t.test("every section that steps into things offers its way out") {
            for file in ["Library/FolderBrowserView", "Library/ServerBrowserView", "Search/SearchView", "Settings/SettingsView"] {
                t.expect(source("Sources/Lumiere/\(file).swift").contains(".stepsBack(while:"), file)
            }
        }
    }
}
