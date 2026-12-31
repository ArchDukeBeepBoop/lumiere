import Foundation
import TestKit
import LumiereKit

/// The Downloaded page's arrangement, and the disk-space guard.
@MainActor
func registerDownloadedGroupsTests(_ t: TestRunner) {

    func entry(_ id: String, _ type: String, show: String? = nil, season: Int? = nil, episode: Int? = nil, seconds: Int? = nil) throws -> LibraryEntry {
        var object: [String: Any] = ["Id": id, "Name": id, "Type": type]
        if let seconds { object["RunTimeTicks"] = seconds * 10_000_000 }
        if let show { object["SeriesName"] = show }
        if let season { object["ParentIndexNumber"] = season }
        if let episode { object["IndexNumber"] = episode }
        let data = try JSONSerialization.data(withJSONObject: object)
        let item = try JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
        return LibraryEntry(item: ItemRecord(from: item, serverId: "s", syncedAt: Date()), userData: nil)
    }
    func record(_ id: String, _ state: DownloadRecord.State, bytes: Int64 = 0) -> DownloadRecord {
        DownloadRecord(itemId: id, serverId: "s", state: state, totalBytes: bytes, receivedBytes: bytes, requestedAt: Date())
    }

    t.suite("Downloaded page") { t in

        t.test("regression: downloads are grouped — in progress, films, then each show's episodes in order") {
            let entries = [try entry("film", "Movie"),
                           try entry("e2", "Episode", show: "Elsbeth", season: 1, episode: 2),
                           try entry("e1", "Episode", show: "Elsbeth", season: 1, episode: 1),
                           try entry("a1", "Episode", show: "Andor", season: 1, episode: 1),
                           try entry("busy", "Movie")]
            let groups = DownloadedGroups(records: [
                record("film", .complete, bytes: 4_000), record("e2", .complete, bytes: 1_000),
                record("e1", .complete, bytes: 1_000), record("a1", .complete, bytes: 500),
                record("busy", .downloading)], entries: entries)
            t.expectEqual(groups.pending.map(\.id), ["busy"])
            t.expectEqual(groups.films.map(\.id), ["film"])
            t.expectEqual(groups.shows.map(\.name), ["Andor", "Elsbeth"])
            t.expectEqual(groups.shows.last?.episodes.map(\.id), ["e1", "e2"])
            t.expectEqual(groups.bytesOnDisk, 6_500)
        }

        t.test("regression: short clips not yet seen are not called watched") {
            @MainActor func about(_ seconds: [Int]) throws -> String {
                var (entries, records): ([LibraryEntry], [DownloadRecord]) = ([], [])
                for (n, length) in seconds.enumerated() {
                    entries.append(try entry("clip\(n)", "Movie", seconds: length))
                    records.append(record("clip\(n)", .complete))
                }
                return DownloadedGroups(records: records, entries: entries).about
            }
            t.expect(try about([40]).hasPrefix("Less than a minute to watch · "))
            t.expect(try about([40, 50, 30]).hasPrefix("2 min to watch · "))
        }

        t.test("a download whose title is hidden or missing is not shown") {
            let groups = DownloadedGroups(records: [record("gone", .complete)], entries: [])
            t.expectEqual(groups.isEmpty, true)
        }

        // regression: 8 finished downloads had no file since 24 December, and the banner still said "8 downloads still play".
        t.test("regression: a download whose file is gone is counted apart, and nothing says it plays") {
            let groups = DownloadedGroups(records: [record("here", .complete, bytes: 700), record("lost", .complete, bytes: 900),
                                                    record("other", .complete, bytes: 900)],
                                          entries: [try entry("here", "Movie"), try entry("lost", "Movie")], missing: ["lost", "other"])
            t.expectEqual(groups.films.map(\.id), ["here"])
            t.expectEqual(groups.missing.sorted(), ["lost", "other"], "one no longer in the library too: nothing else could forget it")
            t.expectEqual(groups.bytesOnDisk, 700)
            t.expect(!DownloadedGroups(records: [record("lost", .complete)], entries: [], missing: ["lost"]).isEmpty)
            let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            let offline = try String(contentsOf: root.appendingPathComponent("Sources/Lumiere/AppModel+Offline.swift"), encoding: .utf8)
            t.expect(offline.contains("$0.state == .complete && !missingDownloads.contains($0.itemId)"))
        }

        t.test("regression: a download that would leave under 5 GB free does not start") {
            t.expectEqual(DownloadSpace.allows(freeBytes: 30_000_000_000, remainingBytes: 20_000_000_000), true)
            t.expectEqual(DownloadSpace.allows(freeBytes: 30_000_000_000, remainingBytes: 26_000_000_000), false)
        }
    }
}
