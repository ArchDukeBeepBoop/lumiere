import Foundation

extension SettingsBook {
    static let library: [SettingsGroup] = [
        SettingsGroup(title: "Episodes", settings: [
            .toggle(Preference.episodesFollowFilename, "Order episodes by filename", "Off, by episode number.", words: "sort sequence", everyday: true),
            .toggle(Preference.framesEpisodes, "Openings first, endings last", "Creditless openings and endings go around the season. Off, both at the end.",
                    words: "op ed ncop nced creditless"),
            .toggle(Preference.separatesExtras, "Keep Extras apart", "OVAs, recaps and openings after the seasons, not beside Season 1.",
                    words: "specials season 0 ova"),
        ]),
        SettingsGroup(title: "Collections", settings: [
            .choice(Preference.collectionDefaultOrder, "Collections open in", "Until you choose an order on a collection’s own page.",
                    CollectionOrder.allCases.filter { $0 != .personal }.map { .named($0.rawValue, $0.title) },
                    words: "sort order release year", everyday: true),
            .toggle(Preference.hidesSingleFilmCollections, "Hide collections of one film", "", words: "single", everyday: true),
        ]),
        SettingsGroup(title: "Files", settings: [
            .toggle(Preference.allowsRemoval, "Offer Remove and Delete", "On right-click menus. Delete moves files to the Trash.",
                    words: "trash erase", everyday: true),
            Setting("locksUploadedArtwork", "Keep artwork I upload", "No later lookup replaces it.", .toggle, .flag(true),
                    words: "lock freeze poster upload"),
            .toggle(Preference.remembersRecentFiles, "Remember files I open", "On This Computer’s list, and Open Recent. Off forgets the list.",
                    words: "recent history finder"),
            .toggle(Preference.opensComputerWhenOffline, "Open On This Computer when the server is away", "", words: "offline launch"),
        ]),
    ]

    static let privacy: [SettingsGroup] = [
        SettingsGroup(title: "Lock", settings: [
            .toggle(Preference.roomRequiresUnlock, "Ask for Touch ID or your password", "", words: "unlock open lock", everyday: true),
            .choice(Preference.roomLockMinutes, "Close when Lumiere is in the background", "",
                    [(0, "At once"), (5, "After 5 minutes"), (30, "After 30 minutes"), (-1, "Never")], words: "lock timeout", everyday: true),
            .toggle(Preference.roomClosesOnLock, "Close when the Mac sleeps or locks", "", words: "screen lid", everyday: true),
            .toggle(Preference.roomGlobalHideKey, "⌃⌘H hides the room from any app", "Only while the room is open.", words: "panic shortcut key"),
        ]),
        SettingsGroup(title: "What shows outside it", settings: [
            .toggle(Preference.roomBlocksCapture, "Keep out of screenshots and sharing", "", words: "screen recording capture", everyday: true),
            .toggle(Preference.roomMasksNowPlaying, "Control Center says only “Lumiere”", "No title and no picture.", words: "now playing media keys"),
            .toggle(Preference.widgetShowsResume, "Continue Watching in desktop widgets", "", words: "notification center widget"),
            .toggle(Preference.roomLeavesNoPictures, "Leave no pictures on this Mac’s disk", "", words: "cache covers trace"),
            .toggle(Preference.looksUpPrivateLibraries, "Look titles up on the movie database", "Off, they are named from their filenames.",
                    words: "tmdb metadata online"),
        ]),
        SettingsGroup(title: "Its look", settings: [
            .choice(Preference.roomLook, "The room’s Home", "",
                    [.named(RoomLook.discreet.rawValue, "Discreet browser"), .named(RoomLook.classic.rawValue, "Classic", "The main Home, greyed.")],
                    words: "layout", everyday: true),
            .toggle(Preference.roomBlursCovers, "Blur covers until pointed at", "", words: "poster hide", everyday: true),
            .toggle(Preference.roomDimsCovers, "Dim covers until pointed at", "", words: "poster dark", need: .off(Preference.roomBlursCovers)),
            .toggle(Preference.roomHidesTitles, "Hide titles until pointed at", "", words: "names",
                    need: .value(Preference.roomLook.name, RoomLook.discreet.rawValue)),
            .toggle(Preference.roomUsesOwnTheme, "Quieter colours in the room", "", words: "theme dark"),
            Setting(Preference.roomThemeWarm.name, "The room’s colours", "", .choices([
                Setting.Choice(value: .flag(true), title: "Warm", note: nil), Setting.Choice(value: .flag(false), title: "Cool grey", note: nil),
            ]), .flag(true), words: "theme warm cool grey", need: .on(Preference.roomUsesOwnTheme)),
            .toggle(Preference.roomAmbientGlow, "Glow from the artwork", "On a title’s page.", words: "ambient light"),
            .toggle(Preference.roomDamask, "Damask pattern", "Behind the room’s pages.", words: "background wallpaper"),
            .choice(Preference.roomBackdropPercent, "Height of the room’s backdrop", "", [(100, "Full"), (80, "80%"), (60, "60%")], words: "hero size"),
            .choice(Preference.roomStaleDays, "The room’s Continue Watching goes back", "",
                    [(7, "7 days"), (30, "30 days"), (90, "90 days"), (0, "For ever")], words: "old stale left a while ago"),
        ]),
    ]

    static let server: [SettingsGroup] = [
        SettingsGroup(title: "News from the server", settings: [
            .choice(Preference.changeCheckSeconds, "Check for changes", "How soon something added or watched elsewhere reaches Home.",
                    [(10, "Every 10 seconds"), (30, "Every 30 seconds"), (120, "Every 2 minutes"), (0, "Every 15 minutes")],
                    words: "refresh update sync poll", everyday: true),
        ]),
        SettingsGroup(title: "The menu bar icon", settings: [
            Setting("showInDock", "Show Lumiere in the Dock", "Off, it is only in the menu bar.", .toggle, .flag(true), words: "hide dock icon", everyday: true),
            Setting("notifyWhenServerStops", "Tell me if the server stops", "Only when it stops by itself.", .toggle, .flag(true),
                    words: "notification alert notify", everyday: true),
            .toggle(Preference.menuShowsContinue, "Continue Watching in the menu", "Three titles, never one from the private room.",
                    words: "menu bar icon dropdown extra", everyday: true),
            .toggle(Preference.menuShowsWork, "Background work in the menu", "What the server is doing, and Pause.", words: "menu bar icon dropdown extra"),
            .toggle(Preference.menuShowsDisk, "Media disk in the menu", "It is still shown when it is not connected.", words: "menu bar icon dropdown extra drive"),
            .toggle(Preference.menuShowsSharing, "Address in the menu", "Where a phone or TV finds the server.", words: "menu bar icon dropdown extra network sharing"),
            .toggle(Preference.menuShowsBackups, "Backups in the menu", "They are still shown when one is late.", words: "menu bar icon dropdown extra restore"),
        ]),
    ]

    static let upkeep: [SettingsGroup] = [
        SettingsGroup(title: "Updates", settings: [
            .toggle(Preference.showsWhatsNew, "Show What’s New after an update", "Three changes, once.", words: "release notes card", everyday: true),
        ]),
    ]
}
