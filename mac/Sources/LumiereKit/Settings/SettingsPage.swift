import Foundation

/// Lists, tools and forms that are pages of their own. The raw value is the title.
public enum SettingsPage: String, CaseIterable, Identifiable, Sendable {
    case changes = "Everything You Changed", setupGuide = "Setup Guide"
    case homeOrder = "Home Screen Order", libraryCards = "Library Cards", topTen = "Top 10 Rows"
    case recentlyAdded = "Recently Added", shelfContents = "Shelf Contents", pinnedCollections = "Collections on Home"
    case keyboard = "Keyboard", showPresets = "Show Presets"
    case subtitleFonts = "Subtitle Fonts", subtitleDownloads = "Subtitle Downloads", languages = "Default Languages"
    case titleOrder = "Title Order", themes = "Theme Collections", franchises = "Anime Franchises", defaultPlayer = "Default Player"
    case privateLibraries = "Private Libraries", discreetArt = "Continue Watching Artwork"
    case macServer = "Server on This Mac", folders = "Libraries & Folders", localFolders = "Folders on This Mac", schedule = "Server Schedule"
    case providers = "Metadata Providers", serverMetadata = "Server Metadata", account = "Account & Devices"
    case health = "Library Health", overview = "About This Library", missingArtwork = "Missing Artwork"
    case offlineArtwork = "Offline Artwork", artworkCache = "Artwork Cache", removed = "Removed Items"
    case hiddenTitles = "Hidden from Shelves", hiddenCollections = "Hidden Collections"
    case homeTiming = "Home Screen Timing", thisMac = "This Mac"

    public var id: String { rawValue }
    public var title: String { rawValue }

    public var pane: SettingsPane {
        switch self {
        case .changes, .setupGuide: .start
        case .homeOrder, .libraryCards, .topTen, .recentlyAdded, .shelfContents, .pinnedCollections: .home
        case .keyboard, .showPresets: .playback
        case .subtitleFonts, .subtitleDownloads, .languages: .sound
        case .titleOrder, .themes, .franchises, .defaultPlayer: .library
        case .privateLibraries, .discreetArt: .privacy
        case .macServer, .folders, .localFolders, .schedule, .providers, .serverMetadata, .account: .server
        case .health, .overview, .missingArtwork, .offlineArtwork, .artworkCache, .removed, .hiddenTitles,
             .hiddenCollections, .homeTiming, .thisMac: .upkeep
        }
    }

    private var about: (icon: String, subtitle: String, words: String) {
        switch self {
        case .changes: ("checklist", "Every setting that differs from how Lumiere comes", "reset default differ")
        case .setupGuide: ("list.bullet.clipboard", "Libraries, rooms and first choices, step by step", "start wizard begin")
        case .homeOrder: ("list.bullet.indent", "What comes first, and what is hidden", "reorder arrange move shelf row hide position")
        case .libraryCards: ("rectangle.on.rectangle", "What each library’s titles look like", "ticket volume tape cel shape")
        case .topTen: ("trophy", "Which libraries each one ranks", "chart rank best")
        case .recentlyAdded: ("clock", "Which libraries it draws from", "new latest exclude")
        case .shelfContents: ("line.3.horizontal.decrease.circle", "What counts for each library’s shelf", "rules exclude folder minimum length qualify samples")
        case .pinnedCollections: ("pin", "Each one its own row", "collection shelf")
        case .keyboard: ("keyboard", "The player’s keys, and changing them", "shortcut hot key bind")
        case .showPresets: ("slider.horizontal.3", "What you saved for one show", "subtitle timing audio delay forget")
        case .subtitleFonts: ("textformat", "Choose one, or add your own", "typeface ttf otf install japanese cjk")
        case .subtitleDownloads: ("arrow.down.circle", "The key, and what is waiting", "opensubtitles key queue find srt captions")
        case .languages: ("globe", "Sound and subtitles for each library", "audio dub sub japanese english track")
        case .titleOrder: ("textformat.abc", "English, romaji or folder names", "name romaji japanese")
        case .themes: ("rectangle.stack", "Collections by what titles are about", "keyword tag mood")
        case .franchises: ("point.3.connected.trianglepath.dotted", "Every season, film and spin-off together", "anilist series collection")
        case .defaultPlayer: ("desktopcomputer", "Open videos from Finder in Lumiere", "double-click file finder mac")
        case .privateLibraries: ("eye.slash", "Which libraries the room holds", "hide hidden discreet conceal secret")
        case .discreetArt: ("photo.on.rectangle.angled", "Libraries that never show a frame", "still backdrop discreet")
        case .macServer: ("power", "Login, backups, storage, log and version", "start restart stop launch second copy mirror restore cache pictures folder build about")
        case .folders: ("externaldrive", "Each library, and the folders it reads", "add remove rename path drive")
        case .localFolders: ("folder.badge.plus", "Played without a server", "offline disk usb external")
        case .schedule: ("clock.arrow.2.circlepath", "When it scans, and when it works", "background night watched percent drive rest")
        case .providers: ("key", "Your own keys, for fixing a wrong match", "api tmdb tvdb myanimelist token scraper")
        case .serverMetadata: ("text.magnifyingglass", "Names, descriptions and posters", "scrape anilist tmdb poster unnamed")
        case .account: ("person.crop.circle", "Password, signing out, and what each device runs", "version update sign out log out user address jellyfin")
        case .health: ("stethoscope", "What is wrong, and mending it", "broken duplicate empty repair scan fix corrupt blank space freed smaller converted")
        case .overview: ("chart.bar", "How much there is, and how much is watched", "size count statistics stats largest")
        case .missingArtwork: ("photo", "Find posters, or replace them all", "fetch covers scrape")
        case .offlineArtwork: ("arrow.down.circle", "Every poster, for when the server is off", "download aeroplane airplane")
        case .artworkCache: ("photo.stack", "What pictures take on this Mac", "disk space storage clear")
        case .removed: ("trash", "Taken out of the library, files untouched", "restore undo delete")
        case .hiddenTitles: ("eye.slash", "Kept out of Continue Watching and Up Next", "unhide forget restore")
        case .hiddenCollections: ("rectangle.stack.badge.minus", "Kept out of Lumiere, not deleted", "unhide show")
        case .homeTiming: ("stopwatch", "How long the last rebuilds took", "speed slow")
        case .thisMac: ("cpu", "What it plays in hardware", "hevc h265 av1 hdr dolby vision mpv version codec")
        }
    }

    public var icon: String { about.icon }
    public var subtitle: String { about.subtitle }
    var words: String { about.words }
}
