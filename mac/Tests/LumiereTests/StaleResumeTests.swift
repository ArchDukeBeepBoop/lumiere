import Foundation
import LumiereKit
import TestKit

@MainActor
func registerStaleResumeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    let now = Date(timeIntervalSince1970: 2_000_000_000)
    func entry(_ id: String, daysAgo: Double?) -> LibraryEntry {
        let json: [String: Any] = ["Id": id, "Name": id, "Type": "Video"]
        let data = try! JSONSerialization.data(withJSONObject: json)
        let item = try! JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
        var user = UserDataRecord(itemId: id, from: nil, updatedAt: now)
        user.lastPlayedDate = daysAgo.map { now.addingTimeInterval(-$0 * 86_400) }
        return LibraryEntry(item: ItemRecord(from: item, serverId: "s", syncedAt: now), userData: user)
    }
    t.suite("The room's Continue Watching keeps to what is current") { t in
        // regression: 132 of the room's 196 half-watched titles were untouched for
        // over a month and filled Continue Watching (2026-12-14).
        t.test("regression: titles left longer than the chosen days move beneath, in their order") {
            let list = [entry("a", daysAgo: 1), entry("b", daysAgo: 45), entry("c", daysAgo: 29), entry("d", daysAgo: 400)]
            let parts = StaleResume.split(list, days: 30, now: now)
            t.expect(parts.current.map(\.id) == ["a", "c"], "\(parts.current.map(\.id))")
            t.expect(parts.older.map(\.id) == ["b", "d"], "\(parts.older.map(\.id))")
        }
        t.test("Forever keeps everything in Continue Watching") {
            let list = [entry("a", daysAgo: 1), entry("b", daysAgo: 900)]
            t.expect(StaleResume.split(list, days: 0, now: now).older.isEmpty)
        }
        t.test("no date of its own falls back to when the record changed, never to 'long ago'") {
            let parts = StaleResume.split([entry("x", daysAgo: nil)], days: 7, now: now)
            t.expect(parts.current.map(\.id) == ["x"])
        }
        t.test("only the room splits it; the regular Home is unchanged") {
            let patch = source("Sources/Lumiere/Home/HomeModel+Patch.swift")
            t.expect(patch.contains("days: inRoom ? Preference.roomStaleDays.value : 0"))
            t.expect(source("Sources/Lumiere/Home/HomeModel+Rebuild.swift").contains("takeResume(freshResume)"))
            t.expect(RoomPreferences.sharedKeys.contains(Preference.roomStaleDays.name))
        }
        t.test("every Home layout and the room's own Home draw what moved") {
            for file in ["Home/ClassicHomeView+Rows.swift", "Home/HeroHomeView+Rows.swift", "Home/HomeView+CompactRows.swift"] {
                t.expect(source("Sources/Lumiere/" + file).contains("\"Left a while ago\", model.leftAWhile"), file)
            }
            t.expect(source("Sources/Lumiere/Home/RoomHomeView.swift").contains("StaleResume.split(entries, days: staleDays)"))
            t.expect(source("Sources/Lumiere/Home/HomeModel+Cap.swift").contains("resume.isEmpty && leftAWhile.isEmpty"),
                     "a room with only older titles lost the whole section")
        }
    }
}
