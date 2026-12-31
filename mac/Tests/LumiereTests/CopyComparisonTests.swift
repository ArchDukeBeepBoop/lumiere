import Foundation
import LumiereKit
import TestKit

/// Two files of one thing side by side, and settling a season at once.
@MainActor
func registerCopyComparisonTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath, isDirectory: false)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func file(_ folder: String, _ name: String, size: Int = 100, height: Int = 1080) -> CopyDetails? {
        try? JSONDecoder().decode(CopyDetails.self, from: Data("""
            {"Folder":"\(folder)","File":"\(name)","Size":\(size),"Seconds":1450,"Height":\(height),"Codec":"hevc","Range":"HDR10",
             "BitRate":7800000,"Audio":[{"Language":"ja","Channels":2},{"Language":"","Channels":6}],"Subtitles":["en"],"Added":"2026-11-02T08:00:00Z"}
            """.utf8))
    }
    /// Episode `n` in each of these folders.
    func episode(_ n: Int, _ folders: [String]) -> LibraryHealthIssue.Sample {
        .init(id: "\(folders[0])-\(n)", name: "Marble Hall — S01E0\(n)", parts: folders.map {
            .init(id: "\($0)-\(n)", name: "copy", file: file("/tv/\($0)", "\(n).mkv", size: $0 == "BD" ? 1400 : 300, height: $0 == "BD" ? 1080 : 720))
        })
    }

    t.suite("Copies side by side") { t in
        t.test("what differs is told from what is the same") {
            let sample = episode(1, ["BD", "TV"])
            let rows = CopyComparison.rows(sample.parts ?? [], watched: ["BD-1": true], locale: Locale(identifier: "en_US"))
            func row(_ title: String) -> CopyComparison.Row? { rows.first { $0.title == title } }
            t.expectEqual(row("Picture")?.values, ["1080p HEVC HDR10", "720p HEVC HDR10"])
            t.expectEqual(row("Picture")?.differs, true)
            t.expectEqual(row("Quality")?.values, ["7.8 Mbps", "7.8 Mbps"])
            t.expectEqual(row("Quality")?.differs, false)
            t.expectEqual(row("Sound")?.values.first, "Japanese stereo\nUnnamed 5.1")
            t.expectEqual(row("Watched")?.values, ["Yes", "—"], "not read yet is not the same as not watched")
            t.expectEqual(row("Added")?.values.first, "2026-11-02")
        }
        t.test("with no details from the server there is nothing to compare") {
            t.expect(CopyComparison.rows([.init(id: "a", name: "A"), .init(id: "b", name: "B")], watched: [:]).isEmpty)
        }
        t.test("the rest of a season goes the same way, and nothing else does") {
            let season = (1...3).map { episode($0, ["BD", "TV"]) }
            let others = [episode(4, ["BD", "Web"]), episode(5, ["TV"]), episode(6, ["BD", "TV", "Web"])]
            guard let choice = CopyComparison.Choice(keeping: season[0].parts![1], of: season[0]) else { return t.expect(false, "no choice") }
            let alike = CopyComparison.alike(choice, in: season + others)
            t.expectEqual(alike.map(\.kept.id), ["TV-2", "TV-3"], "the copy in the same folder is the one kept")
            t.expectEqual(alike.flatMap(\.gone).map(\.id), ["BD-2", "BD-3"])
            t.expectEqual(CopyComparison.size([choice] + alike), 4200)
        }
        t.test("two copies in one folder say nothing of the rest") {
            let pair = LibraryHealthIssue.Sample(id: "x", name: "X", parts: [
                .init(id: "x", name: "x", file: file("/tv/S1", "a.mkv")), .init(id: "y", name: "y", file: file("/tv/S1", "b.mkv"))])
            let next = LibraryHealthIssue.Sample(id: "z", name: "Z", parts: [
                .init(id: "z", name: "z", file: file("/tv/S1", "c.mkv")), .init(id: "w", name: "w", file: file("/tv/S1", "d.mkv"))])
            guard let choice = CopyComparison.Choice(keeping: pair.parts![0], of: pair) else { return t.expect(false, "no choice") }
            t.expect(CopyComparison.alike(choice, in: [pair, next]).isEmpty)
        }
        t.test("one copy is always kept") {
            let sample = episode(1, ["BD", "TV"])
            t.expect(CopyComparison.Choice(keeping: .init(id: "elsewhere", name: ""), of: sample) == nil)
            t.expect(CopyComparison.Choice(keeping: sample.parts![0], of: episode(5, ["BD"])) == nil)
        }
        t.test("nothing goes before the question, it goes together, and what was watched is read first") {
            let sheet = source("Sources/Lumiere/Settings/Health/CopyCompareSheet.swift")
            t.expectEqual(sheet.components(separatedBy: "desk.keep(").count, 2)
            t.expect(sheet.contains("Button(\"Move to Trash\") { finish { await desk.keep(all, app) } }"))
            t.expect(sheet.contains("@State private var takesAlike = false"), "the rest of the season only when ticked")
            let desk = source("Sources/Lumiere/Settings/Health/HealthDesk+Copies.swift")
            let read = desk.range(of: "?.isPlayed == true"), gone = desk.range(of: "deleteToTrash(itemIds:"), told = desk.range(of: "setPlayed(")
            t.expect(read != nil && gone != nil && told != nil && read!.lowerBound < gone!.lowerBound && gone!.lowerBound < told!.lowerBound)
            t.expect(desk.contains("dismissHealth(kind: kind.id, keys: findings)") && desk.contains("restoreHealth(kind: kind.id, keys: findings)"),
                     "hiding settles the finding, and Undo brings it back")
            t.expect(source("Sources/Lumiere/Settings/Health/HealthDesk.swift").contains("comparing = nil"), "emptied with the room")
        }
    }

    t.suite("Changing the password") { t in
        t.test("regression: the other devices are signed out unless that is turned off, and a failure is told as it is") {
            let card = source("Sources/Lumiere/Settings/AccountCard.swift")
            t.expect(card.contains("@State private var signsOutOthers = true"))
            t.expect(card.contains("signsOutOthers: signsOutOthers"))
            t.expect(card.contains("httpError(status: 403, _)"), "only a refusal is a wrong password")
        }
    }
}
