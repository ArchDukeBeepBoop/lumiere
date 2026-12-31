import Foundation
import LumiereKit
import TestKit

/// What smaller copies have freed, in Library Health.
@MainActor
func registerMadeSmallerTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath, isDirectory: false)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    let json = #"""
    {"Freed": 3000, "Videos": 9, "Made": [
      {"Id":"a2","Name":"The Bridge","Show":"Marble Hall","Season":1,"Episode":2,"Path":"/tv/a2.mkv","Library":"tv","Was":1000,"Now":400,"At":"2026-12-30T04:14:00Z","Seconds":1400},
      {"Id":"f","Name":"Harbour Lights","Path":"/films/f.mkv","Library":"films","Was":2000,"Now":900,"At":"2026-12-29T04:14:00Z","Seconds":5400},
      {"Id":"a1","Name":"Pilot","Show":"Marble Hall","Season":1,"Episode":1,"Path":"/tv/a1.mkv","Library":"tv","Was":1000,"Now":500,"At":"2026-12-12T04:14:00Z","Seconds":1400}],
     "Next": [{"Id":"s","Name":"The Long Orchard","Type":"Series","Library":"tv","Files":48,"Bytes":9000,"Frees":5000},
              {"Id":"x","Name":"Night Ferry","Type":"Movie","Library":"other","Files":1,"Bytes":900,"Frees":500}]}
    """#
    let smaller = try! JSONDecoder().decode(MadeSmaller.self, from: Data(json.utf8))
    let now = try! Date("2026-12-30T12:00:00Z", strategy: .iso8601)

    await t.suite("Made smaller") { t in
        t.test("a show’s videos stand together, and a week leaves out the older ones") {
            let all = smaller.groups()
            t.expectEqual(all.map(\.name), ["Marble Hall", "Harbour Lights"])
            t.expectEqual(all.map(\.isShow), [true, false])
            t.expectEqual(all.first?.was, 2000)
            t.expectEqual(all.first?.now, 900)
            let week = smaller.groups(since: now.addingTimeInterval(-MadeSmaller.week))
            t.expectEqual(week.flatMap(\.videos).map(\.id), ["a2", "f"])
            t.expectEqual(week.first?.videos.first?.title, "S1 E2 · The Bridge")
            t.expectEqual(week.last?.videos.first?.title, "Harbour Lights")
        }
        t.test("nothing is named from a library that may not be named here") {
            let named = smaller.naming { $0 == "tv" }
            t.expectEqual(named.made.map(\.id), ["a2", "a1"])
            t.expectEqual(named.next.map(\.id), ["s"])
            t.expectEqual(named.freed, 3000, "how much was freed names nothing")
            t.expectEqual(named.stillToFree, 5000)
            let desk = source("Sources/Lumiere/Settings/Health/HealthDesk+Smaller.swift")
            t.expect(desk.contains("found.naming { nameable($0, app) }"))
            t.expect(desk.contains("guard inRoom == app.isShowingPrivateLibraries else { return }"))
            t.expect(source("Sources/Lumiere/Settings/Health/HealthDesk.swift").contains("(smaller, smallerTrouble) = (nil, nil)"),
                     "the next room does not see this one's")
        }
        await t.test("a server that does not answer is an error, not nothing freed") {
            let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:1")!, serverName: "Gone", serverId: "s1",
                                          userId: "u1", userName: "test", deviceId: "d1")
            var threw = false
            do { _ = try await JellyfinClient(session: session, token: "t").madeSmaller(privateRoom: false) } catch { threw = true }
            t.expect(threw)
        }
        t.test("looking at a video neither plays it nor changes a file") {
            let page = source("Sources/Lumiere/Settings/Health/HealthSmallerPage.swift")
            t.expect(page.contains("FileLooks.shared.still") && page.contains("PlayerFirst.holdWhilePlaying"))
            for word in ["deleteToTrash", "nowPlayingItemId", "\"play:", "trashItem", "removeItem"] { t.expect(!page.contains(word), word) }
            t.expect(ServerCompatibility.requiredLevel >= 30)
            t.expect(SettingsSearch.matches("space freed").contains { $0.id == "page:" + SettingsPage.health.rawValue })
        }
        t.test("regression: a copy that only draws a page is never seen") {
            let app = source("Sources/Lumiere/LumiereApp.swift")
            t.expect(app.contains("if UnseenCopy.isOn { NSApp.setActivationPolicy(.prohibited) }"))
            t.expect(app.contains("MenuBarExtra(isInserted: .constant(!UnseenCopy.isOn))"))
            t.expect(source("Sources/Lumiere/Control/ClientGate.swift").contains("if UnseenCopy.isOn { HidesUnseenCopy() }"))
            t.expect(source("Sources/Lumiere/Control/ClientState.swift").contains("!= policy, !UnseenCopy.isOn"))
        }
    }
}
