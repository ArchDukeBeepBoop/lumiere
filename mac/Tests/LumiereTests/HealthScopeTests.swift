import Foundation
import LumiereKit
import TestKit

@MainActor
func registerHealthScopeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    let json = """
    {"Issues": [{"Kind": "DuplicateCopies", "Count": 3, "Samples": [
        {"ID": "p", "Name": "private", "Path": "", "Library": "room"},
        {"ID": "r", "Name": "regular", "Path": "", "Library": "films"},
        {"ID": "u", "Name": "unknown", "Path": ""}]}]}
    """
    struct Report: Decodable { let Issues: [LibraryHealthIssue] }
    let issues = (try? JSONDecoder().decode(Report.self, from: Data(json.utf8)))?.Issues ?? []
    t.suite("Library Health keeps each room's titles in that room") { t in
        t.test("each example's library is read from the server") {
            t.expect(issues.first?.samples.map(\.library) == ["room", "films", nil])
        }
        // regression: Settings › Library Health listed private titles by name
        // outside the room (2026-12-14).
        t.test("regression: outside the room, no private example; inside, only the room's") {
            let outside = LibraryHealthIssue.scoped(issues, privateIds: ["room"], inRoom: false)
            t.expect(outside.first?.samples.map(\.id) == ["r", "u"], "\(outside.first?.samples.map(\.id) ?? [])")
            let inside = LibraryHealthIssue.scoped(issues, privateIds: ["room"], inRoom: true)
            t.expect(inside.first?.samples.map(\.id) == ["p"], "\(inside.first?.samples.map(\.id) ?? [])")
            t.expect(outside.first?.count == 3 && inside.first?.count == 3, "counts name nothing and stay whole")
        }
        t.test("with no private libraries, nothing is filtered") {
            t.expect(LibraryHealthIssue.scoped(issues, privateIds: [], inRoom: false).first?.samples.count == 3)
        }
        t.test("the card scopes what it shows, and offers the Trash for each stored-twice copy") {
            let desk = source("Sources/Lumiere/Settings/Health/HealthDesk.swift")
            t.expect(desk.contains("LibraryHealthIssue.scoped($0, privateIds: app.privateLibraryIds, inRoom: app.isShowingPrivateLibraries)"))
            t.expect(HealthKind.named("DuplicateCopies").offers.contains(.trashCopy))
            let page = source("Sources/Lumiere/Settings/Health/LibraryHealthPage.swift")
            t.expect(page.contains("trashing = file") && page.components(separatedBy: "deleteToTrash").count == 2)
            for other in ["HealthDesk", "HealthDesk+Mending", "HealthKindPage", "HealthFindingRow", "HealthPlanCard"] {
                t.expect(!source("Sources/Lumiere/Settings/Health/\(other).swift").contains("deleteToTrash"),
                         "\(other) moves a file to the Trash without asking")
            }
            t.expect(page.contains("Text(trashingNote)") && page.contains("[path, size,"),
                     "regression: the question named no file and called it missing")
        }
    }
}
