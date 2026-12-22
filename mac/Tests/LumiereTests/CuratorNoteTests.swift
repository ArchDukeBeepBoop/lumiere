import Foundation
import LumiereKit
import TestKit

/// The curator's voice (IDENTITY.md §4).
@MainActor
func registerCuratorNoteTests(_ t: TestRunner) {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "America/Toronto")!
    // Saturday 19 December 2026, evening.
    let now = Date(timeIntervalSince1970: 1_797_724_800)
    func day(_ back: Double) -> Date { now.addingTimeInterval(-back * 86_400) }

    func entry(_ id: String, name: String, series: String? = nil, year: Int? = nil, added: Date? = nil,
               runtimeMinutes: Double? = nil, atMinute: Double = 0, played: Date? = nil) -> LibraryEntry {
        var json: [String: Any] = ["Id": id, "Name": name, "Type": series == nil ? "Movie" : "Episode"]
        if let series { json["SeriesName"] = series }
        if let year { json["ProductionYear"] = year }
        if let runtimeMinutes { json["RunTimeTicks"] = Int64(runtimeMinutes * 60 * 10_000_000) }
        var user: [String: Any] = ["Played": false, "PlaybackPositionTicks": Int64(atMinute * 60 * 10_000_000)]
        if let played { user["LastPlayedDate"] = ISO8601DateFormatter().string(from: played) }
        json["UserData"] = user
        let item = try! JellyfinClient.decoder.decode(JellyfinItem.self, from: JSONSerialization.data(withJSONObject: json))
        var record = ItemRecord(from: item, serverId: "s", syncedAt: now)
        record.contentDate = added
        let data = UserDataRecord(itemId: id, from: item.userData, updatedAt: now)
        return LibraryEntry(item: record, userData: data)
    }

    t.suite("The curator's voice") { t in
        t.test("Continue Watching names where you left the latest, in words") {
            let entries = [entry("a", name: "Ep 1", series: "Cunk on Cinema", runtimeMinutes: 30, atMinute: 20, played: day(4)),
                           entry("b", name: "Older", runtimeMinutes: 100, atMinute: 10, played: day(20))]
            t.expectEqual(CuratorNote.resume(entries, now: now, calendar: calendar, voiced: true),
                          "You left Cunk on Cinema with ten minutes to go, on Tuesday.")
        }
        t.test("dates read as a person says them") {
            t.expectEqual(CuratorNote.resume([entry("a", name: "Heat", runtimeMinutes: 170, atMinute: 2, played: day(0))],
                                             now: now, calendar: calendar, voiced: true),
                          "You left Heat with over an hour to go, today.")
            t.expectEqual(CuratorNote.resume([entry("a", name: "Heat", runtimeMinutes: 170, atMinute: 168, played: day(400))],
                                             now: now, calendar: calendar, voiced: true),
                          "You left Heat with two minutes to go, in November 2025.")
        }
        t.test("no date, nothing to say: a resume never guesses when") {
            t.expectEqual(CuratorNote.resume([entry("a", name: "Heat", runtimeMinutes: 170, atMinute: 30)],
                                             now: now, calendar: calendar, voiced: true), nil)
        }
        t.test("arrivals: how many this week, else what most share, else silence") {
            let fresh = (0..<5).map { entry("n\($0)", name: "N\($0)", year: 2026, added: day(Double($0))) }
            t.expectEqual(CuratorNote.arrivals(fresh, now: now, voiced: true), "Five arrived this week.")
            let nineties = (0..<5).map { entry("o\($0)", name: "O\($0)", year: 1993 + $0, added: day(40)) }
            t.expectEqual(CuratorNote.arrivals(nineties, now: now, voiced: true), "Mostly from the 1990s.")
            let current = (0..<5).map { entry("c\($0)", name: "C\($0)", year: 2026, added: day(40)) }
            t.expectEqual(CuratorNote.arrivals(current, now: now, voiced: true), nil, "this decade is no news")
            let mixed = [1960, 1975, 1988, 1999, 2012].enumerated().map { entry("m\($0.offset)", name: "M", year: $0.element, added: day(40)) }
            t.expectEqual(CuratorNote.arrivals(mixed, now: now, voiced: true), nil)
        }
        t.test("the hero line: new episodes, the next film, both, or nothing") {
            t.expectEqual(CuratorNote.hero(newEpisodes: 2, nextFilm: nil, voiced: true), "Two new episodes of shows you are watching.")
            t.expectEqual(CuratorNote.hero(newEpisodes: 0, nextFilm: "Dune: Part Two", voiced: true),
                          "The next film in a series you started: Dune: Part Two.")
            t.expectEqual(CuratorNote.hero(newEpisodes: 0, nextFilm: nil, voiced: true), nil)
        }
        t.test("Next Up speaks only when two or more have news") {
            let e = [entry("a", name: "A"), entry("b", name: "B"), entry("c", name: "C")]
            t.expectEqual(CuratorNote.nextUp(e, newIds: ["a", "b"], voiced: true), "Two of these arrived since you last watched.")
            t.expectEqual(CuratorNote.nextUp(e, newIds: ["a"], voiced: true), nil)
        }
        t.test("a note too long to be a remark is not said") {
            let long = String(repeating: "Very Long Title ", count: 6)
            t.expectEqual(CuratorNote.resume([entry("a", name: long, runtimeMinutes: 100, atMinute: 10, played: day(1))],
                                             now: now, calendar: calendar, voiced: true), nil)
        }
        // regression guard: the voice names titles, and nothing outside the room may say what is in it.
        t.test("never in the private room: unvoiced, every note is silent") {
            let e = [entry("a", name: "A", runtimeMinutes: 30, atMinute: 5, played: day(1)), entry("b", name: "B")]
            t.expectEqual(CuratorNote.hero(newEpisodes: 3, nextFilm: "X", voiced: false), nil)
            t.expectEqual(CuratorNote.resume(e, now: now, calendar: calendar, voiced: false), nil)
            t.expectEqual(CuratorNote.nextUp(e, newIds: ["a", "b"], voiced: false), nil)
            t.expectEqual(CuratorNote.arrivals(e + e + e, now: now, voiced: false), nil)
        }
    }
}

@MainActor
func registerCuratorWiringTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("The curator's voice on Home") { t in
        // regression: the old news line named the next film of a series inside the private room (2026-12-19).
        t.test("regression: Home's notes are silent in the room, and follow their switch") {
            let curator = source("Sources/Lumiere/Home/HomeModel+Curator.swift")
            t.expect(curator.contains("var voiced: Bool { !inRoom && Preference.curatorNotes.value }"))
            t.expect(!source("Sources/Lumiere/Home/HomeModel+Series.swift").contains("var newsLine"))
            t.expect(RoomPreferences.keys.contains(Preference.curatorNotes.name))
            t.expect(Preference.curatorNotes.defaultValue)
        }
        t.test("every layout draws the hero note, and both shelf layouts the shelf notes") {
            for file in ["HeroHomeView+Rows", "ClassicHomeView+Rows", "HomeView+CompactRows"] {
                t.expect(source("Sources/Lumiere/Home/\(file).swift").contains("HomeNewsLine(text: model.heroNote)"), file)
            }
            for file in ["HeroHomeView+Rows", "ClassicHomeView+Rows"] {
                t.expect(source("Sources/Lumiere/Home/\(file).swift").contains("model.note(for:"), file)
            }
            t.expect(source("Sources/Lumiere/Design/Cards+ShelfTitle.swift").contains(".font(Theme.Font.voice)"))
        }
    }
}
