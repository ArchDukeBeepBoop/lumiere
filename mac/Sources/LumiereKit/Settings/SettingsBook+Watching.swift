import Foundation

extension SettingsBook {
    static let playback: [SettingsGroup] = [
        SettingsGroup(title: "What plays next", settings: [
            .toggle(Preference.playsNextAutomatically, "Play the next episode by itself", "", words: "autoplay automatic binge", everyday: true),
            .toggle(Preference.showsUpNextStage, "Show the next episode at the credits", "With its picture, while the credits run small.",
                    words: "up next stage corner", everyday: true),
            .toggle(Preference.offersNextAfterClips, "Offer the next one after home videos too",
                    "And in any library shown as folders, such as 3D. Off, they end with no card and no countdown.",
                    words: "keep watching card countdown clips folder", everyday: true),
            .choice(Preference.stillWatchingAfter, "Ask “Still watching?”", "",
                    [(0, "Never")] + [2, 3, 4, 5, 8].map { ($0, "After \($0) episodes") },
                    words: "pause asleep", need: .on(Preference.playsNextAutomatically)),
            .toggle(Preference.watchedAtCredits, "Watched once the credits start", "Without marked credits, the last 5% counts.",
                    words: "mark finished played complete"),
            .toggle(Preference.continuesAcrossSeasons, "Carry on into the next season", "Next and Previous cross from season to season.",
                    words: "following"),
            .toggle(Preference.includesSpecialsInOrder, "Include specials on the way", "", words: "season 0 ova order",
                    need: .on(Preference.continuesAcrossSeasons)),
        ]),
        SettingsGroup(title: "Skipping", settings: [
            .toggle(Preference.autoSkipsIntros, "Skip intros by themselves", "After you have skipped a season’s intro three times.",
                    words: "opening automatic op", everyday: true),
            .toggle(Preference.offersRecapSkip, "Offer to skip recaps and previews", "", words: "button previously on"),
            .toggle(Preference.followsLinkedChapters, "Play linked openings and endings",
                    "For releases that keep them in separate files.", words: "ordered chapters segment mkv matroska vlc"),
            .stepper(Preference.creditsWindowMinutes, "Believe credits in the last",
                     "Marks are often too early. Skip Credits appears only this close to the end.", 1...30, unit: "min",
                     words: "outro ending window segment"),
        ]),
        SettingsGroup(title: "Controls", settings: [
            .choice(Preference.skipSeconds, "Skip buttons", "Beside Play, ⌘[ and ⌘], and on headphones.",
                    SkipInterval.choices.map { ($0, "\($0) seconds") }, words: "forward back jump 10 15", everyday: true),
            .stepper(Preference.seekStepSeconds, "Arrow keys, J and L", "", 1...120, unit: "s", words: "step seek keyboard jump", everyday: true),
            .stepper(Preference.seekLongStepSeconds, "With Shift held", "", 5...600, step: 5, unit: "s", words: "arrow long step seek keyboard"),
            .toggle(Preference.doubleClickSidesSkip, "Double-click the sides to skip", "Off, a double-click anywhere is full screen.", words: "left right third"),
            .toggle(Preference.scrollSeeks, "Swipe sideways to seek", "Two fingers on the trackpad.", words: "scroll wheel gesture"),
            .toggle(Preference.pausesWhileScrubbing, "Silent while scrubbing", "The sound comes back when you let go.", words: "drag pause stutter"),
            .choice(Preference.seekLanding, "Let go of the scrubber", "Exact can take a second on large files.",
                    SeekLanding.allCases.map { .named($0.rawValue, $0.title) }, words: "land keyframe precise 4k lag"),
            .toggle(Preference.osdShowsShortcut, "Name the key in messages", "“Subtitles +0.1 s” says which key did it.", words: "on-screen osd shortcut"),
            .toggle(Preference.playerTintsFromArtwork, "Colour the player from the artwork", "", words: "tint accent poster"),
        ]),
        SettingsGroup(title: "Picture and files", settings: [
            Setting("maxBitrateMbps", "Quality limit when streaming", "Files above it are converted by the server.", .choices(
                [.figure(0, "None")] + [40, 20, 10, 4, 2, 1].map { .figure($0, "\(Int($0)) Mbps") }), .number(0),
                words: "bitrate bandwidth transcode data mobile hotel cap", everyday: true),
            .toggle(Preference.remembersFlip, "Remember a flipped picture for the show", "", words: "mirror rotate"),
            .toggle(Preference.smoothMotion, "Smooth motion", "Frames timed to your display. From the next video.", words: "judder interpolation 24 fps"),
            .toggle(Preference.playsFromDisk, "Open files straight from disk", "When the server is on this Mac. Seeking is faster.",
                    words: "local direct http stream"),
            .toggle(Preference.keepsDiskAwake, "Keep the media disk awake", "It rests 20 minutes after you leave the Mac.",
                    words: "sleep spin hard drive usb slow start"),
            .toggle(Preference.keepsDiskAwakeBehind, "Also while other apps are in front", "As long as Lumiere’s window is open.",
                    words: "disk sleep background", need: .on(Preference.keepsDiskAwake)),
            .toggle(Preference.prefersMPV, "Play everything in mpv", "Off, Apple’s player takes the MP4s it can open.", words: "engine avplayer decoder"),
            .toggle(Preference.videoOffMain, "Draw video on its own thread", "Nothing else in the app can make it stutter. From the next video.",
                    words: "opengl stutter"),
        ]),
    ]

    static let sound: [SettingsGroup] = [
        SettingsGroup(title: "Subtitles", settings: [
            Setting("subtitleSize", "Subtitle size", "In any style. Styled subtitles keep their places.", .choices(SubtitleSize.allCases.map {
                .named($0.rawValue, $0.title)
            }), .text(SubtitleSize.normal.rawValue), words: "subtitle bigger smaller large text font captions", everyday: true),
            Setting("subtitleStyle", "Subtitle style", "Styled ASS subtitles keep their own.", .choices(SubtitleStyle.all.map {
                .named($0.id, $0.title)
            }), .text("default"), words: "subtitle font outline captions look", everyday: true),
            Setting("preferredSubtitleKind", "Subtitles to prefer", "When a file has several in one language.", .choices(SubtitleKind.allCases.map {
                .named($0.rawValue, $0.title)
            }), .text(SubtitleKind.dialogue.rawValue), words: "subtitle forced signs songs dialogue sdh cc", everyday: true),
            .toggle(Preference.animeDefaultsToJapanese, "Anime in Japanese with English subtitles",
                    "When neither the show nor its library has a choice.", words: "dub sub language audio", everyday: true),
            Setting("subtitleFontFamily", "Subtitle font", "", .elsewhere("The Subtitle Fonts page below."), .text(""), words: "subtitle typeface"),
        ]),
        SettingsGroup(title: "Finding subtitles", settings: [
            Setting(Preference.subtitleSearchLanguage.name, "Languages to look for", "Two letters each, with commas between: en, ja.",
                    .text(prompt: "en"), .text(Preference.subtitleSearchLanguage.defaultValue), words: "subtitle download opensubtitles search", everyday: true),
            .toggle(Preference.subtitleSyncOnDownload, "Match the timing to the sound", "Checked as each one is downloaded.", words: "subtitle sync offset"),
            .stepper(Preference.subtitleSyncTrustPercent, "Apply a match when at least", "A right one is usually 50–90% sure.", 10...90, step: 5,
                     unit: "% sure", words: "subtitle sync confidence trust", need: .on(Preference.subtitleSyncOnDownload)),
            .stepper(Preference.subtitleSyncMaxShiftSeconds, "Look for a match within", "Wider finds more. Narrower is faster.", 5...300, step: 5,
                     unit: "s", words: "subtitle sync range shift", need: .on(Preference.subtitleSyncOnDownload)),
        ]),
        SettingsGroup(title: "Sound", settings: [
            Setting("defaultVolumeBoost", "Volume boost", "For quiet films. Only in mpv.", .choices(
                [.figure(100, "Off"), .figure(125, "125%"), .figure(150, "150%"), .figure(200, "200%")]), .number(100),
                words: "loud quiet gain amplify", everyday: true),
            .toggle(Preference.enhancesDialogue, "Clearer voices", "", words: "enhance dialogue speech"),
            .toggle(Preference.reducesLoudSounds, "Quieter loud sounds", "", words: "night mode compress reduce explosions"),
        ]),
        SettingsGroup(title: "Music", settings: [
            .toggle(Preference.musicEvensVolume, "Every song at the same level", "Each song is measured the first time it plays.",
                    words: "loudness normalise normalize volume replaygain", everyday: true),
            .toggle(Preference.musicKeepsPlaying, "Keep playing similar music", "When the queue ends. Off, it stops.", words: "radio autoplay", everyday: true),
            .toggle(Preference.musicRemembersQueue, "Remember the queue", "It comes back paused when you open Lumiere.", words: "resume restore"),
            .toggle(Preference.countsMusicPlays, "Count songs I play", "The Top 10s follow it.", words: "scrobble plays history"),
            .toggle(Preference.miniPlayerFloats, "Mini player above other windows", "", words: "float on top pin"),
        ]),
    ]
}
