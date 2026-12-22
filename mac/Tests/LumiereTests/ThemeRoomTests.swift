import Foundation
import LumiereKit
import TestKit

/// Theme collections, room by room (server level 18, 2026-12-20).
@MainActor
func registerThemeRoomTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    t.suite("Theme collections by room") { t in
        // regression: one list served both rooms (2026-12-20).
        t.test("regression: the private room asks for and saves its own list") {
            t.expectEqual(JellyfinClient.themeRoom(true), [URLQueryItem(name: "private", value: "1")])
            t.expectEqual(JellyfinClient.themeRoom(false), [])
            let card = source("Sources/Lumiere/Settings/ThemeCollectionsCard.swift")
            t.expect(card.contains("collectionThemes(privateRoom: privateRoom)"))
            t.expect(card.contains("saveCollectionThemes(themes, privateRoom: privateRoom)"))
            t.expect(card.contains(".task(id: privateRoom)"), "switching rooms must reload the list")
        }
        // regression: a failed read showed an empty list, and Save sent it
        // back over the real one.
        t.test("regression: a list that failed to load cannot be saved") {
            let card = source("Sources/Lumiere/Settings/ThemeCollectionsCard.swift")
            t.expect(!card.contains("try? await app.client?.collectionThemes"), "a failure read as no themes")
            t.expect(card.contains("guard let client = app.client, loaded == true else { return }"))
        }
        t.test("a theme's name matching round-trips, and an older list reads as off") {
            let theme = CollectionTheme(name: "Pilots", keywords: ["pilot"], matchNames: true)
            let data = try! JSONEncoder().encode(theme)
            t.expect(String(decoding: data, as: UTF8.self).contains("\"MatchNames\":true"))
            let old = #"{"Slug":"heists","Name":"Heists","Keywords":["heist"],"Enabled":true,"Custom":false}"#
            let decoded = try? JSONDecoder().decode(CollectionTheme.self, from: Data(old.utf8))
            t.expectEqual(decoded?.matchNames, false)
        }
        t.test("the app needs the level that has rooms") {
            t.expect(ServerCompatibility.requiredLevel >= 18)
        }
    }
}

/// The ranked special collections in Settings (2026-12-21).
@MainActor
func registerSpecialCollectionTests(_ t: TestRunner) {
    t.suite("Special collections") { t in
        t.test("a ranked built-in decodes its rule and says what it is ranked by") {
            let json = #"{"Slug":"top-openings","Name":"Top 100 Anime Openings","Keywords":null,"Enabled":true,"Custom":false,"Rule":"openings","Count":100}"#
            let theme = try! JSONDecoder().decode(CollectionTheme.self, from: Data(json.utf8))
            t.expectEqual(theme.rule, "openings")
            t.expectEqual(theme.keywords, [])
            t.expect(theme.ruleSummary?.contains("AniList") == true)
            let plain = try! JSONDecoder().decode(CollectionTheme.self, from: Data(#"{"Slug":"x","Name":"X","Keywords":["a"],"Enabled":true}"#.utf8))
            t.expectEqual(plain.ruleSummary, nil)
        }
    }
}
