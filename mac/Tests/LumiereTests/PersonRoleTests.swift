import Foundation
import TestKit
import LumiereKit

/// A person's page by role, and one row of cast and crew.
@MainActor
func registerPersonRoleTests(_ t: TestRunner) {
    func person(_ id: String, _ type: String) -> Person {
        let json = #"{"Id":"\#(id)","Name":"\#(id)","Type":"\#(type)"}"#
        return try! JSONDecoder().decode(Person.self, from: Data(json.utf8))
    }

    t.suite("Person page sections") { t in
        t.test("regression: short appearances are part of 'Appears in'") {
            // A guest role in one episode reached no person page at all.
            t.expect(PersonRole.appearsIn.personTypes.contains("GuestStar"))
            t.expect(PersonRole.appearsIn.personTypes.contains("Actor"))
            t.expectEqual(PersonRole.allCases.first, .appearsIn)
        }
        t.test("every kind of credit the server keeps has exactly one section") {
            let kinds = PersonRole.allCases.flatMap(\.personTypes)
            t.expectEqual(Set(kinds), ["Actor", "GuestStar", "Director", "Writer", "Producer"])
            t.expectEqual(kinds.count, Set(kinds).count)
        }
    }

    t.suite("Cast and crew row") { t in
        t.test("regression: by importance: main cast, side characters, director, writers, crew") {
            // The Director's order (2026-11-29); the episode's credits led the row before.
            let show = [person("a1", "Actor"), person("a2", "Actor"), person("p1", "Producer"),
                        person("d-show", "Director")]
            let episode = [person("w1", "Writer"), person("g1", "GuestStar"), person("d-ep", "Director")]
            let row = CastAndCrew.row(show: show, episode: episode).map { $0.id ?? "" }
            t.expectEqual(row, ["a1", "a2", "g1", "d-ep", "d-show", "w1", "p1"])
        }
        t.test("regression: the row still changes with the episode: its guests and director are its own") {
            // The 2026-11-27 guarantee, kept: two episodes do not share one row.
            let show = [person("a1", "Actor"), person("d-show", "Director")]
            let one = CastAndCrew.row(show: show, episode: [person("g1", "GuestStar"), person("d1", "Director")])
            let two = CastAndCrew.row(show: show, episode: [person("g2", "GuestStar"), person("d2", "Director")])
            t.expectEqual(one.map { $0.id ?? "" }, ["a1", "g1", "d1", "d-show"])
            t.expectEqual(two.map { $0.id ?? "" }, ["a1", "g2", "d2", "d-show"])
        }
        t.test("the main cast keeps its billing order") {
            let show = [person("lead", "Actor"), person("second", "Actor"), person("third", "Actor")]
            t.expectEqual(CastAndCrew.row(show: show, episode: []).map { $0.id ?? "" }, ["lead", "second", "third"])
        }
        t.test("regression: the episode's director still comes before the show's other directors") {
            // The guarantee of the earlier fix (directors thirtieth, after every producer).
            let row = CastAndCrew.row(show: [person("p1", "Producer"), person("d-show", "Director")],
                                      episode: [person("d-ep", "Director")]).map { $0.id ?? "" }
            t.expectEqual(row, ["d-ep", "d-show", "p1"])
        }
        t.test("an episode with no credits leaves the show's row whole, never blank") {
            // The earlier guarantee: a series page falls back to the show's people.
            let show = [person("a1", "Actor"), person("d1", "Director")]
            t.expectEqual(CastAndCrew.row(show: show, episode: []).map { $0.id ?? "" }, ["a1", "d1"])
        }
        t.test("each person once per kind of credit; an actor who also directs is both") {
            let show = [person("x", "Actor"), person("x", "Director"), person("y", "Actor")]
            let episode = [person("y", "Actor")]
            let row = CastAndCrew.row(show: show, episode: episode).map { "\($0.id ?? "")/\($0.type ?? "")" }
            t.expectEqual(row, ["y/Actor", "x/Actor", "x/Director"])
        }
    }
}
