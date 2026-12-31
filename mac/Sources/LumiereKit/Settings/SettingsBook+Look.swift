import Foundation

extension SettingsBook {
    private static let solid = ["standard", CinemaTheme.navy]

    static let look: [SettingsGroup] = [
        SettingsGroup(title: "Colours", settings: [
            Setting("appearance", "Appearance", "", .choices([
                .named("auto", "Auto", "Follows your Mac."), .named("light", "Light"), .named("dark", "Dark"),
            ]), .text("auto"), words: "dark light mode night system", everyday: true),
            Setting(PaperTheme.storageKey, "Theme", "", .choices([
                .named("standard", "Standard"),
                .named(PaperTheme.paper, "Paper", "Warm paper and dark ink. Always light, never see-through."),
                .named(BlackTheme.black, "Black", "True black for OLED screens. Always dark, never see-through."),
                .named(CinemaTheme.navy, "Navy", "The dark navy Lumiere had before its warm black."),
            ]), .text("standard"), words: "oled black paper navy colour color background", everyday: true),
            Setting(AccentTheme.storageKey, "Accent colour", "Buttons, the scrubber, selections and highlights.", .swatches,
                    .text(AccentTheme.lamp.rawValue), words: "color highlight tint gold blue purple", everyday: true),
            Setting("glassBackground", "See-through window", "The desktop, blurred, behind the window.", .toggle, .flag(true),
                    words: "glass blur transparent translucent frosted background",
                    need: Setting.Need(key: PaperTheme.storageKey, values: solid.map { .text($0) })),
            Setting("glassOpacity", "How much shows through", "", .slider(0.35...0.95, isReversed: true), .number(0.62),
                    words: "glass opacity tint transparency", need: .on("glassBackground")),
            Setting("chromeStyle", "Player controls and panels", "", .choices([
                .named("liquid", "Liquid Glass"), .named("solid", "Frosted"),
            ]), .text("liquid"), words: "glass liquid frosted material"),
            Setting("paperGrain", "Paper grain", "", .slider(0...1, isReversed: false), .number(0.55), words: "texture",
                    need: .value(PaperTheme.storageKey, PaperTheme.paper)),
            Setting("paperRules", "Line under section titles", "", .toggle, .flag(true), words: "rule paper",
                    need: .value(PaperTheme.storageKey, PaperTheme.paper)),
        ]),
        SettingsGroup(title: "Cards", settings: [
            Setting("titleStyle", "Titles show", "", .choices(TitleStyle.allCases.map {
                .named($0.rawValue, $0.title, $0.explanation)
            }), .text(TitleStyle.metadataTitle.rawValue), words: "filename file name original naming", everyday: true),
            Setting("showsUnwatchedBadges", "Mark what is unwatched", "", .toggle, .flag(true),
                    words: "badge dot corner new unseen indicator", everyday: true),
            Setting("unwatchedMarker", "Unwatched mark on shows", "The number of episodes left stays visible on any poster.", .choices([
                .named("corner", "Corner"), .named("count", "Episodes left"),
            ]), .text("corner"), words: "badge count unwatched", need: .on("showsUnwatchedBadges")),
            .toggle(Preference.marksIncompleteVideos, "Mark videos that are not complete",
                    "A warning sign on a video whose file is empty, damaged or cut short.",
                    words: "incomplete broken damaged missing symbol warning corrupt"),
            .toggle(Preference.ratingsOnTiles, "Ratings under posters", "The star and figure under each title.",
                    words: "score stars rating", everyday: true),
            .toggle(Preference.roundsRatings, "Round ratings", "“9” instead of “8.6”.", words: "decimal score stars whole"),
            .toggle(Preference.typeAwareCardLines, "Studio under anime, length under films",
                    "Off, every title shows its year.", words: "runtime year caption line"),
            Setting("unifiedEpisodeArt", "Same picture for every episode", "Uses the show’s artwork where an episode has no still of its own.",
                    .toggle, .flag(false), words: "thumbnail still backdrop"),
        ]),
        SettingsGroup(title: "A title’s page", settings: [
            .toggle(Preference.synopsisUnderStills, "Synopsis under each episode", "Off, the top of the page describes the episode picked.",
                    words: "description overview", everyday: true),
            .toggle(Preference.leadsWithProgress, "Start with where you are", "“Episode 7 of 24”, once you have started.",
                    words: "progress resume left"),
            .toggle(Preference.showsOriginalTitle, "Original title under the name", "The romaji or native title, where it differs.",
                    words: "japanese romaji native"),
        ]),
        SettingsGroup(title: "Sizes", settings: [
            Setting("gridTileWidth", "Posters in a library", "", .elsewhere("The slider in a library’s bar."), .number(170), words: "size bigger smaller grid"),
            Setting(FolderCover.storageKey, "How folders are drawn", "", .elsewhere("The view menu in a folder library."), .text(""),
                    words: "cover plain square wide prints tile shape"),
            Setting(FolderArrangement.storageKey, "Order of a folder library", "", .elsewhere("The order menu in a folder library."), .text(""),
                    words: "sort arrange newest longest name"),
            Setting(Preference.seeAllPosterWidth.name, "Posters on See All", "", .elsewhere("The slider on a See All page."),
                    .whole(Preference.seeAllPosterWidth.defaultValue), words: "size bigger smaller"),
            Setting(Preference.seeAllStillWidth.name, "Stills on See All", "", .elsewhere("The slider on a See All page."),
                    .whole(Preference.seeAllStillWidth.defaultValue), words: "size bigger smaller"),
            Setting(Preference.seeAllFrameWidth.name, "Loose videos on See All", "", .elsewhere("The slider on a See All page."),
                    .whole(Preference.seeAllFrameWidth.defaultValue), words: "size bigger smaller"),
            Setting("showsSidebar", "Sidebar kept open", "", .elsewhere("The pin at the top of the sidebar."), .flag(false), words: "pill collapse expand"),
        ]),
    ]

    static let home: [SettingsGroup] = [
        SettingsGroup(title: "Layout", settings: [
            Setting("homeLayout", "Home layout", "", .choices([
                .named("classic", "Classic", "Wide Continue Watching cards, then a row for each library."),
                .named("hero", "Hero", "One large backdrop, then rows under it."),
                .named("compact", "Compact", "A small Continue Watching row, then a dense wall of posters."),
            ]), .text("classic"), words: "front page classic hero compact", everyday: true),
            .toggle(Preference.homeShowsBackdrop, "Spotlight at the top", "Off, Home opens straight on its shelves.",
                    words: "hero banner backdrop featured big picture", everyday: true),
            .toggle(Preference.explainsSpotlight, "Say why the spotlight chose a title", "One line under its name.",
                    words: "hero reason featured", need: .on(Preference.homeShowsBackdrop)),
            .toggle(Preference.homeFollowsHover, "Background follows the pointer", "Takes the artwork of the title pointed at.",
                    words: "hover ambient"),
            .toggle(Preference.showsAllShelves, "Show every shelf", "Off, Home stops at seven and says how many more there are.",
                    words: "cap seven rows held back", everyday: true),
        ]),
        SettingsGroup(title: "Cards", settings: [
            .toggle(Preference.homeVariedShelves, "Cards made for each library",
                    "Tickets for films, manga volumes for anime, tapes for series. Off, every shelf is posters.",
                    words: "ticket volume tape cel contact sheet poster shape", everyday: true),
            .choice(Preference.progressLook, "Continue Watching and Up Next",
                    "The first is what you stopped in the middle of, the second what comes next.",
                    ProgressLook.allCases.map { .named($0.rawValue, $0.name) },
                    words: "film frame ticket torn clapperboard programme", everyday: true),
            .toggle(Preference.ranksTopTen, "Numbers on Top 10 rows", "Larger posters, each beside its place.", words: "rank chart ten"),
            .toggle(Preference.programmeLabels, "Labels over rows", "Now Showing, Next, New Arrivals.", words: "small capitals heading"),
            .toggle(Preference.curatorNotes, "Notes about your library", "One line beside a shelf, only when it is true. Never in the private room.",
                    words: "curator sentence"),
        ]),
        SettingsGroup(title: "Rows", settings: [
            .toggle(Preference.mergesUpNext, "One Up Next row", "Next episodes, next films and nearly finished shows together. Off, three rows.",
                    words: "next up continue series finish season", everyday: true),
            .toggle(Preference.latestIncludesVideos, "Loose videos count as new", "Videos that are neither films nor episodes.",
                    words: "latest 3d my videos folder"),
            .toggle(Preference.shufflePlaysAtOnce, "Shuffle plays at once", "Off, it shows its pick first.", words: "random surprise"),
        ]),
        SettingsGroup(title: "Mood", settings: [
            .toggle(Preference.houseLights, "Dim the room when a film starts", "The sidebar dims, and the film fades up from black.",
                    words: "house lights fade", everyday: true),
            .choice(Preference.screensaverMinutes, "Backdrops when idle on Home", "",
                    [(0, "Never"), (2, "After 2 minutes"), (5, "After 5 minutes"), (10, "After 10 minutes"), (20, "After 20 minutes")],
                    words: "screensaver screen saver"),
        ]),
    ]
}
