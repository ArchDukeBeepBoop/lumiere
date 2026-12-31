import AppKit
import LumiereKit
import TestKit

/// Library Health's catalogue, its plan and its page.
@MainActor
func registerHealthPageTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath, isDirectory: false)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func issues(_ json: String) -> [LibraryHealthIssue] {
        (try? JSONDecoder().decode([LibraryHealthIssue].self, from: Data(json.utf8))) ?? []
    }

    t.suite("Library Health’s list of kinds") { t in
        t.test("everything the server looks for is in the list, and nothing else is") {
            let folder = root.deletingLastPathComponent().appendingPathComponent("LumiereServer/internal/store")
            guard let files = try? FileManager.default.contentsOfDirectory(atPath: folder.path) else { return }
            let text = files.filter { $0.hasSuffix(".go") && !$0.hasSuffix("_test.go") }
                .map { (try? String(contentsOf: folder.appendingPathComponent($0), encoding: .utf8)) ?? "" }.joined()
            var reported: Set<String> = []
            for pattern in [/HealthIssue\{Kind: "(\w+)"/, /\{"([A-Z]\w+)", `type/, /s\.healthIssue\("(\w+)"/] {
                for match in text.matches(of: pattern) { reported.insert(String(match.1)) }
            }
            t.expect(reported.count > 15, "the scan found the server's kinds: \(reported.count)")
            let known = Set(HealthKind.all.map(\.id))
            t.expectEqual(reported.subtracting(known).sorted(), [])
            t.expectEqual(known.subtracting(reported).sorted(), [])
        }
        t.test("each says what it means, and has a way on") {
            t.expectEqual(Set(HealthKind.all.map(\.id)).count, HealthKind.all.count)
            for kind in HealthKind.all {
                t.expect(kind.meaning.hasSuffix(".") && kind.meaning.count > 20, kind.id)
                t.expect((kind.group == .mends) == (kind.mend != nil), "\(kind.id): only what Lumiere can mend is listed as that")
            }
            for mend in HealthMend.allCases {
                t.expect(HealthKind.all.contains { $0.mend == mend }, "\(mend) mends nothing")
            }
        }
        t.test("regression: every icon is one macOS has") {
            // A name it does not know draws an empty square, and says nothing.
            for icon in HealthKind.all.map(\.icon) + SettingsPage.allCases.map(\.icon) + SettingsPane.allCases.map(\.icon) {
                t.expect(NSImage(systemSymbolName: icon, accessibilityDescription: nil) != nil, icon)
            }
        }
        t.test("a kind from a newer server is still shown in words") {
            t.expectEqual(HealthKind.named("BlankShows").title, "Blank shows")
            t.expectEqual(HealthKind.named("BlankShows").group, .yours)
        }
        t.test("what each kind offers is drawn, and the Trash always asks") {
            let row = source("Sources/Lumiere/Settings/Health/HealthFindingRow.swift")
            for offer in ["compare", "finder", "trash", "hide", "identify", "useOrder", "moveToSeason", "findSeries"] {
                t.expect(row.contains("case .\(offer):"), offer)
            }
            t.expect(row.contains("trash(part, true)") && row.contains("trash(.init(id: sample.id, name: title), false)"))
            t.expect(row.contains("Button(\"Ignore\")"), "anything can be ignored")
        }
    }

    t.suite("Library Health’s plan") { t in
        let report = issues("""
        [{"Kind":"Unreadable","Count":4,"Here":2,"Samples":[]},
         {"Kind":"MisfiledEpisodes","Count":7,"Here":7,"Samples":[]},
         {"Kind":"EmptySeries","Count":1,"Here":1,"Samples":[]},
         {"Kind":"UnlistedEpisodes","Count":2,"Here":2,"Samples":[]},
         {"Kind":"UnnamedEpisodes","Count":5,"Here":0,"Samples":[]},
         {"Kind":"DuplicateFilms","Count":2,"Here":2,"Samples":[]},
         {"Kind":"MissingArtwork","Count":0,"Here":0,"Off":true,"Samples":[]},
         {"Kind":"MissingEpisodes","Count":900,"Here":800,"Samples":[]}]
        """)
        t.test("only what is in this room is counted and mended") {
            t.expectEqual(HealthPlan.steps(report).map(\.mend), [.moveToSeasons, .readFolders])
            t.expectEqual(HealthPlan.steps(report).map(\.count), [7, 3])
            t.expectEqual(HealthPlan.found(report, in: .first).map(\.shown), [2])
            t.expectEqual(HealthPlan.well(report).map(\.kind), ["UnnamedEpisodes"])
        }
        t.test("the verdict is one sentence, and episodes not here yet are no fault") {
            t.expectEqual(HealthPlan.verdict(report), "1 thing to look at first, 3 that Lumiere can mend, 1 for you to decide.")
            t.expectEqual(HealthPlan.verdict(report.filter { $0.kind == "MissingEpisodes" }), "Nothing is wrong.")
        }
        t.test("nothing in the plan deletes a file") {
            for mend in HealthMend.allCases { t.expect(!mend.says.contains("Trash") && !mend.says.contains("delete"), mend.title) }
            t.expect(!source("Sources/Lumiere/Settings/Health/HealthDesk+Mending.swift").contains("deleteToTrash"))
        }
        t.test("a finding reads as a title and what is wrong with it") {
            let gap = LibraryHealthIssue.Sample(id: "a", name: "Marble Hall — 4 missing: season 2: 5, 7–9 missing")
            t.expectEqual(gap.lines(as: "MissingEpisodes").title, "Marble Hall")
            t.expectEqual(gap.lines(as: "MissingEpisodes").detail, "4 missing: season 2: 5, 7–9 missing")
            let stray = LibraryHealthIssue.Sample(id: "b", name: "TV — not under any show", path: "/tv/x/Pilot.mkv")
            t.expectEqual(stray.lines(as: "UnplacedFiles").title, "Pilot.mkv")
            let cut = LibraryHealthIssue.Sample(id: "c", name: "Harbour — Part One", why: "cut")
            t.expectEqual(cut.lines(as: "Incomplete").title, "Harbour — Part One", "a title of its own is left whole")
            t.expectEqual(cut.lines(as: "Incomplete").detail, IncompleteVideo.note("cut"))
        }
        t.test("a long list is narrowed by any word, and gaps are told from what has aired since") {
            func part(_ name: String) -> LibraryHealthIssue.Part { .init(id: name, name: name) }
            let shows: [LibraryHealthIssue.Sample] = [
                .init(id: "1", name: "Marble Hall — 1 missing", parts: [part("season 1: 3 missing")]),
                .init(id: "2", name: "Harbour Lights — 2 missing", parts: [part("season 4: 9, 10 aired since")]),
                .init(id: "3", name: "Harbour Bells — 3 missing", parts: [part("season 1: 2 missing; 8, 9 aired since")]),
            ]
            t.expectEqual(HealthPlan.matching(shows, "harb").map(\.id), ["2", "3"])
            t.expectEqual(HealthPlan.matching(shows, "bells harb").map(\.id), ["3"])
            t.expectEqual(HealthPlan.matching(shows, "", gaps: .holes).map(\.id), ["1", "3"])
            t.expectEqual(HealthPlan.matching(shows, "", gaps: .aired).map(\.id), ["2", "3"])
        }
    }

    t.suite("Library Health in Settings") { t in
        t.test("a search opens the finding itself") {
            func health(_ words: String) -> [String] {
                SettingsSearch.matches(words).compactMap { if case .health(let kind) = $0 { kind.id } else { nil } }
            }
            t.expect(health("videos stored twice").first == "DuplicateCopies", "\(health("videos stored twice"))")
            t.expect(health("missing episodes").contains("MissingEpisodes"))
            t.expectEqual(Set(health("duplicate")), ["DuplicateFilms", "DuplicateEpisodes", "DuplicateCopies", "DuplicateCollections"])
            for query in ["private", "leak", "names", "found outside"] {
                t.expect(!health(query).contains("PrivateNames"), "a search must not say that there is something to look for")
            }
        }
        t.test("changes are read again, failures are told, and a room keeps its own") {
            let desk = source("Sources/Lumiere/Settings/Health/HealthDesk.swift")
            let mending = source("Sources/Lumiere/Settings/Health/HealthDesk+Mending.swift")
            t.expect(!mending.contains("try? await client"), "a failed change is told, never dropped")
            t.expect(desk.components(separatedBy: "guard inRoom == app.isShowingPrivateLibraries else { return }").count == 3,
                     "an answer for the room just left is thrown away")
            t.expect(desk.contains("if app.isPrivateListUnknown"), "until it is known which libraries are private, nothing is named")
            t.expect(source("Sources/Lumiere/RoomShared.swift").contains("HealthDesk.shared.clearForRoomChange()"))
        }
        t.test("ignored findings decode, a season under its show’s gaps") {
            let json = #"[{"Kind":"MissingEpisodesSeason","Key":"s","Name":"Marble Hall — Season 2","Library":"v"},{"Kind":"DuplicateFilms","Key":"*","Name":"","Library":""}]"#
            let found = (try? JSONDecoder().decode([IgnoredFinding].self, from: Data(json.utf8))) ?? []
            t.expectEqual(found.map(\.healthKind), ["MissingEpisodes", "DuplicateFilms"])
            t.expectEqual(found.map(\.isWholeKind), [false, true])
        }
    }
}
