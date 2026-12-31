import Foundation

/// Each room with its own settings.
///
/// The private room had the library's settings — its layout, its shelves,
/// how the player behaves — and changing one inside changed it outside too.
/// Now each room keeps its own copy: entering the private room puts the
/// library's values aside and the room's in their place, and leaving swaps
/// them back. Every screen reads its settings as it always has and simply
/// gets the room's, and Settings opened inside the room edits the room's.
///
/// The first time in, the room starts as a copy of the library's settings.
/// Every setting is in `keys`, swapped, or in `sharedKeys`, with the reason
/// both rooms share it; a test holds every setting to one or the other.
@MainActor
public enum RoomPreferences {
    public static let keys: [String] = [
        // Preference.*
        "allowsRemoval", "animeDefaultsToJapanese", "autoSkipsIntros", "changeCheckSeconds",
        "seeAllPosterWidth", "seeAllStillWidth", "seeAllFrameWidth", "collectionDefaultOrder", "filterPageSort", "librarySorts", "ratingsOnTiles", "computerShowsPreview", "computerPlace", "personPageSort", "storageBoard", "historyFilter", "favouritesSort", "continuesAcrossSeasons", "creditsWindowMinutes",
        "episodesFollowFilename", "explainsSpotlight", "followsLinkedChapters", "framesEpisodes",
        "hidesSingleFilmCollections", "homeFollowsHover", "homeVariedShelves", "cardStyles", "progressLook", "curatorNotes", "programmeLabels", "houseLights", "homeShowsAllShelves", "homeShowsBackdrop",
        "includesSpecialsInOrder", "latestIncludesVideos", "leadsWithProgress", "mergesUpNext",
        "offersRecapSkip", "pausesWhileScrubbing", "playsFromDisk", "playsNextAutomatically",
        "remembersFlip", "roundsRatings", "screensaverMinutes", "scrollSeeks", "seekLanding",
        "seekLongStepSeconds", "seekStepSeconds", "separatesExtras", "showsOriginalTitle",
        "shufflePlaysAtOnce", "skipSeconds", "stillWatchingAfter", "subtitleSearchLanguage",
        "subtitleSyncMaxShiftSeconds", "subtitleSyncOnDownload", "subtitleSyncTrustPercent",
        "typeAwareCardLines", "watchedAtCredits", "enhancesDialogue", "reducesLoudSounds", "showsUpNextStage", "offersNextAfterClips",
        "doubleClickSidesSkip", "osdShowsShortcut", "smoothMotion", "playerTintsFromArtwork",
        "synopsisUnderStills", "ranksTopTen", "marksIncompleteVideos",
        // Settings stored under their own names
        "defaultVolumeBoost", "folderModeLibraries", "folderCovers", "folderArrangement", "glassBackground",
        "glassOpacity", "gridModeLibraries", "gridTileWidth", "homeLayout", "locksUploadedArtwork",
        "maxBitrateMbps", "preferredSubtitleKind", "showsSidebar", "showsUnwatchedBadges",
        "subtitleFontFamily", "subtitleSize", "subtitleStyle", "titleStyle", "unifiedEpisodeArt",
        "chromeStyle", "discreetArtLibraryChoices", "folderViewMode", "homeSectionOrder",
        "homeHiddenSections", "recentlyAddedLibraryChoices", "shelfRulesByLibrary", "unwatchedMarker",
        // What was searched for and what was kept from it: the room's searches
        // name what is in the room, and were listed outside it until 2026-12-15.
        "recentSearches", "savedSearches",
        // The shows whose next episodes are kept on this Mac: which they are is the room's.
        KeptShows.storageKey,
        // Studios starred and collections pinned: both name what is in the room.
        "favouriteStudios", "homePinnedCollections",
        // The first page of Settings: what each room keeps there, and what changed in it.
        PinnedSettings.storageKey, SettingsJournal.storageKey,
    ]

    /// Settings both rooms share, and why. Ten added after the rooms split were
    /// in neither list, and so were shared without anyone deciding it —
    /// double-click to skip, changed inside the room, changed outside too.
    public static let sharedKeys: [String] = [
        // What defines the room itself: its lock, its look, what it blocks.
        "roomRequiresUnlock", "roomLockMinutes", "roomClosesOnLock", "roomLeavesNoPictures", "roomStaleDays", "roomUsesOwnTheme", "roomThemeWarm", "roomDimsCovers", "roomBlocksCapture",
        "roomBlursCovers", "roomAmbientGlow", "roomDamask", "roomBackdropPercent", "roomLook", "roomHidesTitles", "roomGlobalHideKey", "roomMasksNowPlaying", "looksUpPrivateLibraries", "widgetShowsResume",
        // Which server the list of private libraries was made for.
        "privateLibrariesServer", "nothingPrivateServer",
        // The app's appearance and theme, which the room draws its own over.
        "appearance", PaperTheme.storageKey, AccentTheme.storageKey, "paperGrain", "paperRules",
        // How Settings itself is shown.
        "settingsShowsAll",
        // Read at launch, which is always outside the room.
        "showsWhatsNew", "opensComputerWhenOffline",
        // The Mac's rather than a room's, on the Director's word (2026-11-20):
        // which player opens files, and music's play counts and mini player.
        "prefersMPV", "countsMusicPlays", "miniPlayerFloats",
        "musicEvensVolume", "musicKeepsPlaying", "musicRemembersQueue",
        // How this Mac's GPU draws video: a fact about the machine, not a taste.
        "metalVideo", "videoOffMain",
        // The same disk, whichever room its films are in.
        "keepsDiskAwake", "keepsDiskAwakeBehind",
        // Files opened from disk, and the player sidebar's last tab: bookkeeping.
        "remembersRecentFiles", "playerSidebarTab",
        // The server's menu icon (from LumiereControl, 2026-11-23): this Mac's, not a room's.
        "menuShowsContinue", "menuShowsWork", "menuShowsDisk", "menuShowsSharing",
        "menuShowsBackups",
        "showInDock", "hasOfferedLoginItem", "notifyWhenServerStops", "backupMirrorPath", "cachePath",
    ]

    /// Listed in `keys` on 2026-11-19, when snapshots began naming the keys
    /// they hold. A snapshot from before speaks for every key but these; for
    /// these, the value both rooms shared until then stays in both.
    static let listedWithSnapshotRecords: Set<String> = [
        "doubleClickSidesSkip", "osdShowsShortcut", "smoothMotion", "playerTintsFromArtwork",
        "synopsisUnderStills", "ranksTopTen",
    ]

    /// Kept by each room from nothing, never copied across: what was searched
    /// for and kept names what is in that room. A room starts with none, and a
    /// snapshot that does not hold one means none — even one written before
    /// these followed the room. Until 2026-12-16 a room never given its own
    /// was handed the library's saved searches.
    public static let startsEmpty: Set<String> = ["recentSearches", "savedSearches", KeptShows.storageKey]

    private static let activeKey = "roomPreferencesActive"
    private static let libraryKey = "roomPreferences.library"
    private static let roomKey = "roomPreferences.room"
    /// Inside a snapshot: the keys it speaks for.
    private static let listedEntry = "roomPreferences.listed"
    private static var defaults: UserDefaults { .standard }

    public static var isActive: Bool { defaults.bool(forKey: activeKey) }

    public static func enter() {
        guard !isActive else { return }
        SettingsJournal.shared.acrossRooms(swapIn)
    }

    private static func swapIn() {
        defaults.set(snapshot(), forKey: libraryKey)
        // A room never entered before starts as a copy: nothing to load.
        if let room = defaults.dictionary(forKey: roomKey) { restore(room) }
        for key in startsEmpty where defaults.dictionary(forKey: roomKey)?[key] == nil {
            defaults.removeObject(forKey: key)
        }
        defaults.set(true, forKey: activeKey)
    }

    public static func leave() {
        guard isActive else { return }
        SettingsJournal.shared.acrossRooms(swapOut)
    }

    private static func swapOut() {
        var room = snapshot()
        // A copy of the library's carried in before the room kept its own is
        // the library's, not the room's: it is not kept as the room's.
        let library = defaults.dictionary(forKey: libraryKey) ?? [:]
        let earlier = defaults.dictionary(forKey: roomKey) ?? [:]
        for key in startsEmpty where earlier[key] == nil
            && (room[key] as? NSObject) != nil && (room[key] as? NSObject) == (library[key] as? NSObject) {
            room.removeValue(forKey: key)
        }
        defaults.set(room, forKey: roomKey)
        restore(defaults.dictionary(forKey: libraryKey) ?? [:])
        defaults.set(false, forKey: activeKey)
    }

    /// Lumiere always starts outside the room. Quit from inside it, the
    /// room's values are still in place — put the library's back.
    public static func recoverAtLaunch() { leave() }

    /// The other room's own value for a setting each room keeps, or nil: it has none
    /// of its own yet, or the setting is shared.
    public static func otherRoomsValue(of setting: Setting) -> SettingValue? {
        guard keys.contains(setting.key), let other = defaults.dictionary(forKey: isActive ? libraryKey : roomKey) else { return nil }
        return SettingValue(other[setting.key], like: setting.fallback) ?? setting.fallback
    }

    /// Gives the other room this room's value too.
    public static func useInBothRooms(_ setting: Setting) {
        let store = isActive ? libraryKey : roomKey
        guard keys.contains(setting.key), var other = defaults.dictionary(forKey: store) else { return }
        other[setting.key] = setting.value(in: defaults).object
        defaults.set(other, forKey: store)
    }

    private static func snapshot() -> [String: Any] {
        var out: [String: Any] = [listedEntry: keys]
        for key in keys { if let value = defaults.object(forKey: key) { out[key] = value } }
        return out
    }

    /// A key the snapshot speaks for and does not hold was unset in that room,
    /// and goes back to its default — a Reset inside the room stays reset. A
    /// key listed since the snapshot was written is left as it is: removing it
    /// put the room's double-click to skip back on, though both rooms had it off.
    private static func restore(_ values: [String: Any]) {
        let spoken = Set(values[listedEntry] as? [String] ?? keys.filter { !listedWithSnapshotRecords.contains($0) })
            .union(startsEmpty)
        for key in keys {
            if let value = values[key] {
                defaults.set(value, forKey: key)
            } else if spoken.contains(key) {
                defaults.removeObject(forKey: key)
            }
        }
    }
}
