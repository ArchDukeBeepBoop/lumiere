import Foundation
import TestKit
import LumiereKit

/// The Home banner's title.
@MainActor
func registerHeroTitleTests(_ t: TestRunner) {
    func show(_ name: String, year: Int) -> LibraryEntry {
        let json: [String: Any] = ["Id": "s", "Name": name, "Type": "Series", "ProductionYear": year,
                                   "IsFolder": true, "Path": "/Volumes/M/Anime/\(name)"]
        let data = try! JSONSerialization.data(withJSONObject: json)
        let decoded = try! JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
        return LibraryEntry(item: ItemRecord(from: decoded, serverId: "s1", syncedAt: Date()), userData: nil)
    }

    t.suite("Home banner title") { t in
        t.test("regression: the banner does not repeat the year its own line already shows") {
            // With Title style on "Metadata filename" the banner read
            // "A Certain Dark Item (2026)" over "2026 · Action & Adventure".
            let entry = show("A Certain Dark Item", year: 2026)
            t.expectEqual(TitleFormatter.title(for: entry.item, style: .metadataFilename),
                          "A Certain Dark Item (2026)")  // the cards, as chosen
            t.expectEqual(HeroTitle.title(for: entry, folderLibraryIds: []), "A Certain Dark Item")
        }
    }
}

/// The sidebar's Genres row is drawn like every other row.
@MainActor
func registerSidebarGenresTests(_ t: TestRunner) {
    t.suite("Sidebar Genres row") { t in
        t.test("regression: the Genres menu draws its own label, not a borderless pop-up") {
            // `.borderlessButton` rendered half the rows' height with a smaller,
            // off-centre icon. Read from the source: the view cannot be laid out here.
            let file = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
                .appendingPathComponent("Sources/Lumiere/Shell/PillSidebar.swift")
            guard let source = try? String(contentsOf: file, encoding: .utf8) else {
                t.expect(false, "PillSidebar.swift not found"); return
            }
            t.expect(!source.contains(".menuStyle(.borderlessButton)"), "the Genres menu is borderless again")
        }
    }
}

/// Every card in a row is the same height.
@MainActor
func registerCardTitleLinesTests(_ t: TestRunner) {
    t.suite("Card title lines") { t in
        t.test("regression: a two-line title style keeps both lines on every card") {
            // Only overrides reserved the second line, so under "Metadata filename"
            // a one-line title made a shorter card than a two-line neighbour and the
            // subtitles across a row sat at different heights.
            let filename = CardTitleLines.lines(style: .metadataFilename, hasOverride: false)
            t.expectEqual(filename.limit, 2)
            t.expect(filename.reservesSpace, "a one-line filename must still take two lines")
        }
        t.test("the metadata title stays a single line") {
            t.expectEqual(CardTitleLines.lines(style: .metadataTitle, hasOverride: false),
                          .init(limit: 1, reservesSpace: false))
            t.expect(CardTitleLines.lines(style: .metadataTitle, hasOverride: true).reservesSpace)
        }
    }
}

/// A card's hover ends when the app or window stops listening for the pointer —
/// through one observer for the app, never one per card.
@MainActor
func registerCardHoverTests(_ t: TestRunner) {
    t.suite("Card hover") { t in
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        func source(_ path: String) -> String {
            (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
        }
        t.test("regression: a card's hover ends when the app resigns active or the window loses key") {
            // A grid card stayed enlarged with the pointer at the Dock.
            let reset = source("Sources/Lumiere/Design/HoverReset.swift")
            t.expect(reset.contains("didResignActiveNotification") && reset.contains("didResignKeyNotification"))
            t.expect(source("Sources/Lumiere/Design/Cards.swift").contains("HoverReset.shared.epoch"))
        }
        t.test("regression: no card subscribes to notifications itself") {
            // Hundreds of per-card subscriptions pinned the main thread at 100%:
            // every notification AppKit posted scanned all of them.
            t.expect(!source("Sources/Lumiere/Design/Cards.swift").contains("NotificationCenter"),
                     "PosterCard subscribes to NotificationCenter again")
        }
    }
}

/// A detail page's headings.
@MainActor
func registerHeadingTitleTests(_ t: TestRunner) {
    t.suite("Page headings") { t in
        t.test("regression: an episode's heading is its name, not its whole filename") {
            // Under "Metadata filename" a show page's episode line read
            // "The 100 Girlfriends … - 1x01 - The 2 Girlfriends ….mkv", a second
            // giant line that pushed the page's buttons under its footer.
            let json: [String: Any] = ["Id": "e", "Name": "The 2 Girlfriends", "Type": "Episode",
                                       "SeriesName": "The 100 Girlfriends", "ParentIndexNumber": 1,
                                       "IndexNumber": 1, "Path": "/Volumes/M/Anime/x/ep.mkv"]
            let data = try! JSONSerialization.data(withJSONObject: json)
            let decoded = try! JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
            let episode = LibraryEntry(item: ItemRecord(from: decoded, serverId: "s1", syncedAt: Date()), userData: nil)
            t.expect(TitleFormatter.title(for: episode.item, style: .metadataFilename).contains("1x01"))
            t.expectEqual(HeadingTitle.title(for: episode, folderLibraryIds: []), "The 2 Girlfriends")
        }
    }
}

/// The Reset badge on a changed settings section.
@MainActor
func registerSettingsResetBadgeTests(_ t: TestRunner) {
    t.suite("Settings Reset badge") { t in
        t.test("regression: the Reset badge sits clear of a collapsed section's chevron") {
            // At an 8-point inset "Reset" overlapped the chevron on Playback › Seeking,
            // whose chevron takes the row's last 24 points. Read from the source.
            let file = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
                .appendingPathComponent("Sources/Lumiere/Settings/SettingsReset.swift")
            let source = (try? String(contentsOf: file, encoding: .utf8)) ?? ""
            t.expect(source.contains(".padding(.trailing, Theme.Space.xxl)"),
                     "the Reset badge's trailing inset no longer clears the chevron")
        }
    }
}
