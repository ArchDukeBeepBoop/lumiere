import Foundation

/// Where things are in Settings. The first seven hold choices; the last two hold
/// jobs and lists, which are not choices and used to be mixed in with them.
public enum SettingsPane: String, CaseIterable, Identifiable, Sendable {
    case start, look, home, playback, sound, library, privacy
    case server, upkeep

    public var id: String { rawValue }
    public var isChoices: Bool { self != .server && self != .upkeep }

    public var title: String {
        switch self {
        case .start: "At a Glance"
        case .look: "Look"
        case .home: "Home"
        case .playback: "Playback"
        case .sound: "Subtitles & Sound"
        case .library: "Library"
        case .privacy: "Private Room"
        case .server: "Server"
        case .upkeep: "Upkeep"
        }
    }

    public var icon: String {
        switch self {
        case .start: "pin"
        case .look: "paintbrush"
        case .home: "house"
        case .playback: "play.rectangle"
        case .sound: "captions.bubble"
        case .library: "books.vertical"
        case .privacy: "lock"
        case .server: "server.rack"
        case .upkeep: "wrench.and.screwdriver"
        }
    }

    public var summary: String {
        switch self {
        case .start: "The settings you keep here, and what changed lately."
        case .look: "Colours, titles, and what cards and pages say."
        case .home: "Its layout, its shelves, and their order."
        case .playback: "What plays next, skipping, controls and the picture."
        case .sound: "Subtitles, languages, volume and music."
        case .library: "Names, order, collections and files."
        case .privacy: "Its lock, its look, and what shows outside it."
        case .server: "Folders, schedule, keys, account and devices."
        case .upkeep: "Repairs, artwork, removed and hidden titles."
        }
    }

    public var groups: [SettingsGroup] {
        switch self {
        case .start: []
        case .look: SettingsBook.look
        case .home: SettingsBook.home
        case .playback: SettingsBook.playback
        case .sound: SettingsBook.sound
        case .library: SettingsBook.library
        case .privacy: SettingsBook.privacy
        case .server: SettingsBook.server
        case .upkeep: SettingsBook.upkeep
        }
    }

    public var pages: [SettingsPage] { SettingsPage.allCases.filter { $0.pane == self } }
    public var settings: [Setting] { groups.flatMap(\.settings) }
}

public struct SettingsGroup: Identifiable, Sendable {
    public let title: String
    public let settings: [Setting]
    public var id: String { title }

    /// What is on screen and how many are one click further. A setting that was
    /// changed is never folded away, and one alone is not worth a click.
    public func split(showsAll: Bool, isChanged: (Setting) -> Bool) -> (shown: [Setting], folded: Int) {
        let shown = settings.filter { showsAll || $0.isEveryday || isChanged($0) }
        let folded = settings.count - shown.count
        return folded == 1 ? (settings, 0) : (shown, folded)
    }
}

/// Every setting, once.
public enum SettingsBook {
    public static let all: [Setting] = SettingsPane.allCases.flatMap(\.settings)
    private static let byKey = Dictionary(all.map { ($0.key, $0) }, uniquingKeysWith: { first, _ in first })
    private static let paneByKey: [String: SettingsPane] = Dictionary(
        SettingsPane.allCases.flatMap { pane in pane.settings.map { ($0.key, pane) } }, uniquingKeysWith: { first, _ in first })

    public static func setting(_ key: String) -> Setting? { byKey[key] }
    public static func pane(of key: String) -> SettingsPane? { paneByKey[key] }
    public static func group(of key: String) -> String? {
        paneByKey[key]?.groups.first { $0.settings.contains { $0.key == key } }?.title
    }

    /// Those that differ from how Lumiere comes.
    public static func changed(in defaults: UserDefaults = .standard) -> [Setting] {
        all.filter { $0.isChanged(in: defaults) }
    }

    /// Whether a setting it depends on lets this one do anything, and if not, what would.
    public static func blocker(of setting: Setting, value: (Setting) -> SettingValue) -> String? {
        guard let need = setting.need, let other = self.setting(need.key), !need.values.contains(value(other)) else { return nil }
        let wanted = need.values.map { other.describe($0) }.joined(separator: " or ")
        return "Works when “\(other.label)” is \(wanted)."
    }

    /// Settings kept by a page, a list or the app itself, which are not rows here,
    /// and why. A test holds every stored choice to this or to the book.
    public static let notHere: [String: String] = [
        "settingsShowsAll": "a switch on the first page",
        "metalVideo": "waits for an mpv that embeds",
        "cardStyles": "chosen per library on the Library Cards page",
        "computerShowsPreview": "a button on On This Computer",
        "homeSectionOrder": "the Home Screen Order page",
        "folderModeLibraries": "each library's own view button",
        "gridModeLibraries": "each library's own view button",
        "playerSidebarTab": "the tab last open",
        "favouritesSort": "the page's own menu",
        "historyFilter": "the page's own menu",
        "storageBoard": "the page's own menu",
    ]
}

// MARK: Pinned

/// The settings kept on the first page. A short set to begin with; every row can be
/// put there or taken off.
public enum PinnedSettings {
    public static let storageKey = "settingsPinned"
    public static let initial = ["appearance", "homeLayout", Preference.playsNextAutomatically.name,
                                 Preference.autoSkipsIntros.name, "subtitleSize", "maxBitrateMbps"]

    public static func keys(in defaults: UserDefaults = .standard) -> [String] {
        guard let stored = defaults.string(forKey: storageKey) else { return initial }
        return stored.split(separator: ",").map(String.init).filter { SettingsBook.setting($0) != nil }
    }

    public static func toggle(_ key: String, in defaults: UserDefaults = .standard) {
        var kept = keys(in: defaults)
        if let index = kept.firstIndex(of: key) { kept.remove(at: index) } else { kept.append(key) }
        defaults.set(kept.joined(separator: ","), forKey: storageKey)
    }
}
