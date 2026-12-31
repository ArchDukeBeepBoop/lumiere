import Foundation
import LumiereKit
import TestKit

/// The looks for plain subtitles, and the fonts they ask for.
@MainActor
func registerSubtitleStyleTests(_ t: TestRunner) {
    let fonts = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("Resources/Fonts", isDirectory: true)
    let files = FileManager.default

    t.suite("Subtitle styles") { t in
        t.test("every style states the same options, so none is left over from the one before") {
            let stated = SubtitleStyle.all.map { $0.mpvOptions.map(\.0) }
            t.expect(stated.allSatisfy { $0 == stated[0] })
            for name in ["sub-font", "sub-blur", "sub-border-color", "sub-bold"] { t.expect(stated[0].contains(name), name) }
        }
        t.test("Italic is a semibold italic with a soft shadow and no hard outline") {
            let options = Dictionary(uniqueKeysWithValues: SubtitleStyle.style(id: "italic").mpvOptions)
            t.expectEqual(options["sub-font"], "Source Sans Pro SemiBold Italic")
            t.expectEqual(options["sub-blur"], "3.0")
            t.expectEqual(options["sub-border-color"], "#A0000000")
            t.expect((Double(options["sub-border-size"] ?? "") ?? 0) > 0, "with nothing to blur, mpv blurs the letters")
            t.expectEqual(Dictionary(uniqueKeysWithValues: SubtitleStyle.style(id: "streaming").mpvOptions)["sub-blur"], "0.0")
        }
        t.test("the font it asks for is in the app, with its licence") {
            let file = fonts.appendingPathComponent("SourceSansPro-SemiBoldItalic.ttf", isDirectory: false)
            t.expectEqual(SubtitleFonts.fullNames(in: file), [SubtitleStyle.style(id: "italic").fontFamily])
            t.expect(files.fileExists(atPath: fonts.appendingPathComponent("SourceSansPro-LICENSE.txt").path))
        }
    }

    t.suite("Subtitle fonts") { t in
        func folder(_ names: [String], marker: String? = nil) throws -> URL {
            let url = files.temporaryDirectory.appendingPathComponent("fonts-\(UUID().uuidString)", isDirectory: true)
            try files.createDirectory(at: url, withIntermediateDirectories: true)
            for name in names { try Data(name.utf8).write(to: url.appendingPathComponent(name)) }
            try marker?.write(to: url.appendingPathComponent(".seeded"), atomically: true, encoding: .utf8)
            return url
        }
        func held(_ url: URL) -> [String] {
            ((try? files.contentsOfDirectory(atPath: url.path)) ?? []).filter { $0 != ".seeded" }.sorted()
        }
        let shipped = SubtitleFonts.first + ["New.ttf", "New-LICENSE.txt"]

        // regression: the folder was filled once and never again, so a style added later was drawn in another font.
        t.test("regression: a font new to the app reaches a folder filled long ago") {
            let app = try folder(shipped)
            let mine = try folder(["AsapCondensed-Bold.ttf", "NetflixSans-Bold.otf"], marker: "")
            defer { [app, mine].forEach { try? files.removeItem(at: $0) } }
            SubtitleFonts.seed(from: app, into: mine)
            t.expectEqual(held(mine), ["AsapCondensed-Bold.ttf", "NetflixSans-Bold.otf", "New.ttf"], "and the one deleted stays deleted")
            try files.removeItem(at: mine.appendingPathComponent("New.ttf"))
            SubtitleFonts.seed(from: app, into: mine)
            t.expectEqual(held(mine), ["AsapCondensed-Bold.ttf", "NetflixSans-Bold.otf"], "the new one can be deleted too")
        }
        t.test("a new folder gets every font, and the user's own of the same name is kept") {
            let app = try folder(shipped)
            let mine = try folder([])
            defer { [app, mine].forEach { try? files.removeItem(at: $0) } }
            try Data("mine".utf8).write(to: mine.appendingPathComponent("New.ttf"))
            SubtitleFonts.seed(from: app, into: mine)
            t.expectEqual(held(mine), (SubtitleFonts.first + ["New.ttf"]).sorted())
            t.expectEqual(try String(contentsOf: mine.appendingPathComponent("New.ttf"), encoding: .utf8), "mine")
        }
    }
}
