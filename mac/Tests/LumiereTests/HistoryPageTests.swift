import Foundation
import GRDB
import LumiereKit
import TestKit

/// The History page (2026-12-21): the old "Watched lately" wall showed
/// finished things only, two hundred at most, with no way to remove a run.
@MainActor
func registerHistoryPageTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func entry(_ id: String, played: Bool, at date: Date) throws -> (ItemRecord, UserDataRecord) {
        let json: [String: Any] = ["Id": id, "Name": id, "Type": "Movie", "IsFolder": false]
        let item = ItemRecord(from: try JellyfinClient.decoder.decode(
            JellyfinItem.self, from: JSONSerialization.data(withJSONObject: json)), serverId: "s1", syncedAt: date)
        var data = UserDataRecord(itemId: id, from: nil, updatedAt: date)
        data.played = played
        data.lastPlayedDate = date
        return (item, data)
    }

    await t.suite("History page") { t in
        // regression: history held finished titles only; an abandoned film had
        // no record anywhere once it slid off Continue Watching.
        await t.test("regression: history holds the unfinished too, newest first") {
            let session = JellyfinSession(serverURL: URL(string: "http://demo.local")!, serverName: "T",
                                          serverId: "s1", userId: "u1", userName: "t", deviceId: "d1")
            let database = try LibraryDatabase(inMemory: true)
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            let now = Date()
            let rows = [try entry("old", played: true, at: now.addingTimeInterval(-86_400 * 3)),
                        try entry("new", played: false, at: now)]
            try await database.writer.write { db in
                for (item, data) in rows { try item.save(db); try data.save(db) }
            }
            let history = try await repository.history()
            t.expectEqual(history.map(\.id), ["new", "old"])
        }
        t.test("history is grouped as a person remembers it") {
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = TimeZone(identifier: "UTC")!
            let now = ISO8601DateFormatter().date(from: "2026-12-21T12:00:00Z")!
            func at(_ s: String) -> LibraryEntry {
                let json: [String: Any] = ["Id": s, "Name": s, "Type": "Movie", "IsFolder": false]
                let item = ItemRecord(from: try! JellyfinClient.decoder.decode(
                    JellyfinItem.self, from: JSONSerialization.data(withJSONObject: json)), serverId: "s1", syncedAt: now)
                var data = UserDataRecord(itemId: s, from: nil, updatedAt: now)
                data.played = true
                data.lastPlayedDate = ISO8601DateFormatter().date(from: s)
                return LibraryEntry(item: item, userData: data)
            }
            let groups = HistoryDays.group(["2026-12-21T09:00:00Z", "2026-12-20T09:00:00Z", "2026-12-17T09:00:00Z",
                                            "2026-11-02T09:00:00Z", "2025-03-01T09:00:00Z"].map(at),
                                           now: now, calendar: calendar)
            t.expectEqual(groups.map(\.title), ["Today", "Yesterday", "Thursday", "November", "March 2025"])
        }
        t.test("History is in the sidebar, removes a selection, asks before removing several, follows the room") {
            let view = source("Sources/Lumiere/History/HistoryView.swift")
            t.expect(source("Sources/Lumiere/Shell/PillSidebar.swift").contains("row(\"History\""))
            t.expect(view.contains("List(selection: $selection)") && view.contains(".onDeleteCommand"))
            t.expect(view.contains("confirmationDialog"))
            t.expect(view.contains("app.clearWatchHistory(itemId: id)"), "the shared rule, not a copy")
            t.expect(source("Sources/LumiereKit/Library/LibraryRepository+HistoryPage.swift").contains("await visible("))
            t.expect(source("Sources/Lumiere/Home/ResumeBrowseView.swift").contains("NavigationLink(value: HistoryRoute())"))
        }
    }
}
