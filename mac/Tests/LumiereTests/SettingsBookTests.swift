import Foundation
import TestKit
import LumiereKit

/// Settings is drawn from one list. These hold the list to what a person needs of it:
/// everything is in it, can be found, can be changed, and can be put back.
@MainActor
func registerSettingsBookTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func text(_ url: URL) -> String { (try? String(contentsOf: url, encoding: .utf8)) ?? "" }
    func files(_ folder: String) -> [URL] {
        (FileManager.default.enumerator(at: root.appendingPathComponent(folder), includingPropertiesForKeys: nil)?
            .compactMap { $0 as? URL } ?? []).filter { $0.pathExtension == "swift" }
    }
    func names(_ pattern: String, in text: String) -> [String] {
        let regex = try? NSRegularExpression(pattern: pattern)
        return (regex?.matches(in: text, range: NSRange(text.startIndex..., in: text)) ?? [])
            .compactMap { Range($0.range(at: 1), in: text).map { String(text[$0]) } }
    }
    func foundBy(_ query: String) -> [String] { SettingsSearch.matches(query).map(\.id) }

    t.suite("Settings: the book") { t in
        // regression: the search list, the Reset lists and the panes were written by hand,
        // apart from each other, and many settings were missing from one or another.
        t.test("regression: every setting the app keeps is in the book, or says where else it is") {
            var kept = Set(files("Sources/LumiereKit").flatMap {
                names(#"[^A-Za-z](?:Key|IntKey|StringKey)\("([A-Za-z]+)""#, in: text($0))
            })
            t.expect(kept.count > 90, "the preferences moved or changed shape: point this test at them")
            for file in files("Sources/Lumiere") { kept.formUnion(names(#"@AppStorage\("([A-Za-z]+)""#, in: text(file))) }
            for key in kept.sorted() where (SettingsBook.setting(key) != nil) == (SettingsBook.notHere[key] != nil) {
                t.expect(false, "\(key) is in \(SettingsBook.setting(key) == nil ? "neither" : "both"): "
                         + "add it to SettingsBook, or to notHere with the reason")
            }
            for key in SettingsBook.notHere.keys { t.expect(SettingsBook.setting(key) == nil, key) }
        }
        t.test("each is there once, in one group, with a name of its own") {
            t.expectEqual(Set(SettingsBook.all.map(\.key)).count, SettingsBook.all.count)
            for pane in SettingsPane.allCases {
                t.expectEqual(Set(pane.settings.map(\.label)).count, pane.settings.count, pane.title)
                t.expectEqual(Set(pane.groups.map(\.title)).count, pane.groups.count, pane.title)
            }
        }
        t.test("each says which room it belongs to") {
            for setting in SettingsBook.all {
                t.expect(RoomPreferences.keys.contains(setting.key) != RoomPreferences.sharedKeys.contains(setting.key), setting.key)
            }
        }
        t.test("what Lumiere comes with is a choice that can be made") {
            for setting in SettingsBook.all {
                switch (setting.control, setting.fallback) {
                case (.toggle, .flag), (.elsewhere, _), (.text, .text): break
                case (.choices(let choices), let value):
                    t.expect(choices.count > 1 && choices.contains { $0.value == value }, setting.key)
                    t.expectEqual(Set(choices.map(\.value)).count, choices.count, setting.key)
                case (.stepper(let range, let step, _), .whole(let value)):
                    t.expect(range.contains(value) && (value - range.lowerBound) % step == 0, setting.key)
                case (.slider(let range, _), .number(let value)): t.expect(range.contains(value), setting.key)
                case (.swatches, .text(let name)): t.expect(AccentTheme(rawValue: name) != nil, setting.key)
                default: t.expect(false, "\(setting.key): its control cannot hold its value")
                }
            }
        }
        t.test("a setting that needs another names one that exists, and a value it can have") {
            for setting in SettingsBook.all {
                guard let need = setting.need else { continue }
                guard let other = SettingsBook.setting(need.key) else { t.expect(false, setting.key); continue }
                for value in need.values {
                    switch other.control {
                    case .toggle: t.expect(value == .flag(true) || value == .flag(false), setting.key)
                    case .choices(let choices): t.expect(choices.contains { $0.value == value }, setting.key)
                    default: t.expect(false, setting.key)
                    }
                }
                t.expect(other.need?.key != setting.key, "\(setting.key) and \(other.key) wait for each other")
            }
        }
        t.test("explanations are short and plain") {
            for setting in SettingsBook.all {
                t.expect(setting.help.count <= 110, "\(setting.key): \(setting.help.count)")
                t.expect(setting.label.count <= 48, "\(setting.key): \(setting.label.count)")
                t.expect(!setting.help.lowercased().contains("scrubbing preview"), setting.key)
            }
        }
    }

    t.suite("Settings: finding and folding") { t in
        t.test("regression: every setting and page is found by its own name") {
            for setting in SettingsBook.all { t.expect(foundBy(setting.label).contains(setting.key), setting.label) }
            for page in SettingsPage.allCases { t.expect(foundBy(page.title).contains("page:" + page.rawValue), page.title) }
        }
        t.test("and by the words people use for it") {
            for (query, key) in [("dark mode", "appearance"), ("oled", PaperTheme.storageKey), ("autoplay", Preference.playsNextAutomatically.name),
                                 ("screensaver", Preference.screensaverMinutes.name), ("night mode", Preference.reducesLoudSounds.name),
                                 ("bitrate", "maxBitrateMbps"), ("ticket", Preference.homeVariedShelves.name), ("10 seconds", Preference.skipSeconds.name),
                                 ("damaged", Preference.marksIncompleteVideos.name), ("dub", Preference.animeDefaultsToJapanese.name)] {
                t.expect(foundBy(query).prefix(5).contains(key), "\(query): \(foundBy(query).prefix(5))")
            }
        }
        t.test("typing more narrows, and nonsense finds nothing") {
            t.expect(foundBy("subtitle size").count < foundBy("subtitle").count)
            t.expectEqual(foundBy("subtitle size").first, "subtitleSize")
            t.expect(foundBy("zebra").isEmpty && foundBy("   ").isEmpty)
        }
        t.test("a changed setting is never folded away, and one row is not worth a click") {
            for group in SettingsPane.allCases.flatMap(\.groups) {
                for setting in group.settings {
                    let split = group.split(showsAll: false) { $0.key == setting.key }
                    t.expect(split.shown.contains { $0.key == setting.key }, setting.key)
                    t.expect(split.folded != 1, group.title)
                    t.expectEqual(split.folded, group.settings.count - split.shown.count, group.title)
                }
                t.expectEqual(group.split(showsAll: true) { _ in false }.shown.count, group.settings.count)
                t.expect(!group.split(showsAll: false) { _ in false }.shown.isEmpty || group.settings.count > 1, group.title)
            }
        }
        t.test("a page opens on far fewer rows than it holds") {
            let all = SettingsBook.all.count
            let first = SettingsPane.allCases.flatMap(\.groups).map { $0.split(showsAll: false) { _ in false }.shown.count }.reduce(0, +)
            t.expect(Double(first) < Double(all) * 0.6, "\(first) of \(all)")
        }
        t.test("a setting that can do nothing yet says what would let it") {
            let count = SettingsBook.setting("unwatchedMarker")!
            t.expect(SettingsBook.blocker(of: count) { $0.fallback } == nil)
            let why = SettingsBook.blocker(of: count) { $0.key == "showsUnwatchedBadges" ? .flag(false) : $0.fallback }
            t.expectEqual(why, "Works when “Mark what is unwatched” is On.")
        }
    }

    t.suite("Settings: changing and undoing") { t in
        t.test("a value is written, read back, and stored as nothing when it is the default") {
            let d = scratchDefaults()
            for setting in SettingsBook.all {
                let other: SettingValue = switch setting.fallback {
                case .flag(let on): .flag(!on)
                case .whole(let figure): .whole(figure + 1)
                case .number(let figure): .number(figure + 1)
                case .text(let text): .text(text + "x")
                }
                setting.write(other, to: d)
                t.expect(setting.isChanged(in: d) && setting.value(in: d) == other, setting.key)
                setting.write(setting.fallback, to: d)
                t.expect(d.object(forKey: setting.key) == nil && !setting.isChanged(in: d), setting.key)
            }
        }
        t.test("a stored value of the wrong kind reads as the default") {
            let d = scratchDefaults()
            d.set("loud", forKey: "defaultVolumeBoost")
            t.expectEqual(SettingsBook.setting("defaultVolumeBoost")!.value(in: d), .number(100))
        }
        t.test("pinning: a set to begin with, then yours, an empty one included") {
            let d = scratchDefaults()
            t.expect(PinnedSettings.initial.allSatisfy { SettingsBook.setting($0) != nil })
            PinnedSettings.toggle("subtitleStyle", in: d)
            t.expectEqual(PinnedSettings.keys(in: d), PinnedSettings.initial + ["subtitleStyle"])
            for key in PinnedSettings.keys(in: d) { PinnedSettings.toggle(key, in: d) }
            t.expect(PinnedSettings.keys(in: d).isEmpty)
        }
    }
    /// The room's settings are the real store's: only what this test touches, before and after.
    func clean() {
        cleanRoomDefaults()
        for key in ["subtitleSize", Preference.roomDimsCovers.name, SettingsJournal.storageKey] {
            UserDefaults.standard.removeObject(forKey: key)
        }
    }
    t.suite("Settings: what changed lately") { t in
        t.test("each change is kept with what it was, newest first") {
            let d = scratchDefaults(), journal = SettingsJournal(defaults: d)
            journal.start()
            d.set("large", forKey: "subtitleSize")
            journal.settle(now: Date(timeIntervalSince1970: 1000))
            d.set(true, forKey: Preference.smoothMotion.name)
            journal.settle(now: Date(timeIntervalSince1970: 2000))
            t.expectEqual(journal.changes.map(\.key), [Preference.smoothMotion.name, "subtitleSize"])
            t.expectEqual(journal.changes.last?.before, .text(SubtitleSize.normal.rawValue))
            t.expectEqual(journal.changes.last?.after, .text("large"))
            let again = SettingsJournal(defaults: d)
            again.start()
            t.expectEqual(again.changes, journal.changes, "kept over a relaunch")
        }
        t.test("trying three sizes is one change, and going back is none") {
            let d = scratchDefaults(), journal = SettingsJournal(defaults: d)
            journal.start()
            for (at, seconds) in [(1000.0, 20), (1010, 30), (1020, 45)] {
                d.set(seconds, forKey: Preference.seekStepSeconds.name)
                journal.settle(now: Date(timeIntervalSince1970: at))
            }
            t.expectEqual(journal.changes.count, 1)
            t.expectEqual(journal.changes.first?.before, .whole(Preference.seekStepSeconds.defaultValue))
            t.expectEqual(journal.changes.first?.after, .whole(45))
            d.removeObject(forKey: Preference.seekStepSeconds.name)
            journal.settle(now: Date(timeIntervalSince1970: 1030))
            t.expect(journal.changes.isEmpty)
        }
        t.test("a size dragged on a grid is not in the list, and nothing is before start") {
            let d = scratchDefaults(), journal = SettingsJournal(defaults: d)
            d.set("large", forKey: "subtitleSize")
            journal.settle()
            t.expect(journal.changes.isEmpty)
            journal.start()
            d.set(240.0, forKey: "gridTileWidth")
            journal.settle()
            t.expect(journal.changes.isEmpty)
        }
        // The list names what was changed in the private room, so it stays there.
        t.test("changing rooms is not a change, and each room has its own list") {
            let d = UserDefaults.standard, journal = SettingsJournal.shared
            clean()
            journal.start()
            journal.rebase()
            d.set("large", forKey: "subtitleSize")
            RoomPreferences.enter()
            let atDoor = journal.changes
            d.set("small", forKey: "subtitleSize")
            d.set(true, forKey: Preference.roomDimsCovers.name)
            journal.settle()
            let inside = journal.changes.map(\.key)
            RoomPreferences.leave()
            t.expect(inside.contains("subtitleSize"))
            t.expectEqual(d.string(forKey: "subtitleSize"), "large")
            t.expectEqual(journal.changes.map(\.after), [.text("large")], "what was done outside, and only that")
            t.expect(atDoor.count <= 1, "arriving is not a change")
            // One room's value given to the other, only when asked.
            let size = SettingsBook.setting("subtitleSize")!
            t.expectEqual(RoomPreferences.otherRoomsValue(of: size), .text("small"))
            RoomPreferences.useInBothRooms(size)
            t.expectEqual(RoomPreferences.otherRoomsValue(of: size), .text("large"))
            t.expect(RoomPreferences.otherRoomsValue(of: SettingsBook.setting("appearance")!) == nil
                     || RoomPreferences.keys.contains("appearance"), "a shared setting has no other room")
            clean()
            journal.rebase()
        }
    }

    t.suite("Settings: the pages") { t in
        @MainActor func source(_ path: String) -> String { text(root.appendingPathComponent("Sources/Lumiere/" + path)) }
        t.test("a change does the same wherever it is made") {
            let store = source("Settings/SettingsStore.swift")
            for key in ["\"appearance\"", "Preference.roomStaleDays.name", "Preference.roomGlobalHideKey.name", "Preference.roomMasksNowPlaying.name",
                        "Preference.roomUsesOwnTheme.name, Preference.roomThemeWarm.name", "Preference.roomLeavesNoPictures.name",
                        "Preference.widgetShowsResume.name", "Preference.looksUpPrivateLibraries.name", "Preference.remembersRecentFiles.name"] {
                t.expect(store.contains("case \(key):"), key)
            }
            for file in ["SettingRow", "SettingsGlance", "SettingsPaneView"] {
                t.expect(!source("Settings/\(file).swift").contains("UserDefaults"), "\(file) goes round SettingsStore")
            }
        }
        // regression: moving pages left "Restore it from Settings › Library" pointing nowhere.
        t.test("regression: every place in Settings that a sentence names is there") {
            let panes = Set(SettingsPane.allCases.map(\.title))
            var seen = 0
            for file in files("Sources") where !file.path.contains("/Tests/") {
                for line in text(file).components(separatedBy: "\n") where line.contains("\"") && !line.contains("System Settings") {
                    guard !line.trimmingCharacters(in: .whitespaces).hasPrefix("//"),
                          let path = names(#"(?:in|from|change it in) Settings › ([^."]+)"#, in: line).first else { continue }
                    let parts = path.components(separatedBy: " › ")
                    let pane = panes.first { parts[0].hasPrefix($0) }
                    t.expect(pane != nil, "\(file.lastPathComponent): no page called \(parts[0])")
                    if parts.count > 1 {
                        t.expect(SettingsPage.allCases.contains { parts[1].hasPrefix($0.title) && $0.pane.title == pane },
                                 "\(file.lastPathComponent): \(path)")
                    }
                    seen += 1
                }
            }
            t.expect(seen >= 8, "\(seen)")
        }
        t.test("pictures the app draws of itself are of the demo library only") {
            t.expect(source("Shell/DemoPicture.swift").contains("guard DemoFixtures.isEnabled, let path"))
        }
        t.test("no page of Settings keeps a switch of its own for something in the book") {
            for file in files("Sources/Lumiere/Settings") {
                for line in text(file).components(separatedBy: "\n") where line.contains("Toggle(") || line.contains("Picker(") {
                    for key in ["isGlass", "$allowsRemoval", "$ranked", "$syncsOnDownload"] {
                        t.expect(!line.contains(key), "\(file.lastPathComponent): \(line)")
                    }
                }
            }
        }
    }
}
