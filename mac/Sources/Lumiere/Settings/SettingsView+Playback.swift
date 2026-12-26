import SwiftUI
import LumiereKit

/// The Playback, Audio, Hot Keys and This Mac panes.
///
/// Split out of SettingsView.swift to keep it under the project's 300-line limit.
/// These four are read-mostly — three of them are almost entirely reference — so
/// they group naturally away from the panes that hold real state.
extension SettingsView {
    @ViewBuilder
    /// Playback, which now includes what used to be Audio and Hot Keys.
    ///
    /// Volume boost and the keyboard grammar were their own panes. Both answer
    /// "how does the player behave", which is one question, and splitting it
    /// three ways meant looking in three places to change how a film plays.
    var playbackForm: some View {
        SettingsCard(
            title: "Seeking",
            icon: "slider.horizontal.below.rectangle",
            subtitle: "How the picture follows a drag, a key, or two fingers"
        ) {
            Toggle("Play files straight from disk", isOn: $playsFromDisk)
            caption("When the server is on this Mac, files are opened from disk instead of streamed, which makes seeking faster.")
            DiskAwakeToggle()

            Toggle("Pause the sound while scrubbing", isOn: $pausesWhileScrubbing)
            caption("Paused, dragging is silent and playback resumes when you let go.")

            Toggle("Scroll sideways to seek", isOn: $scrollSeeks)
            caption("Two fingers left or right on the trackpad move through the video. A whole swipe is about a minute.")

            DoubleClickSkipToggle()
            SmoothMotionToggle()
            OffMainVideoToggle()

            PlayerExtrasSettings()

            SeasonRunSettings()

            Toggle("Remember a flipped picture for the whole show", isOn: $remembersFlip)
            caption("Flip the picture once from the player's settings and every "
                  + "episode of that show opens the same way. Off, each file "
                  + "starts unflipped.")

            Picker("Land a released scrubber", selection: $seekLanding) {
                ForEach(SeekLanding.allCases) { Text($0.title).tag($0.rawValue) }
            }
            caption("Exact lands on the frame you chose but can take a second on large 4K files. Arrow keys always jump to the nearest keyframe.")

            Divider().padding(.vertical, Theme.Space.xs)

            Picker("Skip buttons jump", selection: $skipSeconds) {
                ForEach(SkipInterval.choices, id: \.self) { Text("\($0) seconds").tag($0) }
            }
            caption("The buttons either side of Play, ⌘[ and ⌘], picture in picture, "
                  + "and the skip buttons in Control Center and on headphones.")

            Stepper("Arrow keys and J / L skip \(seekStepSeconds) s",
                    value: $seekStepSeconds, in: 1...120)
            Stepper("Shifted arrows skip \(seekLongStepSeconds) s",
                    value: $seekLongStepSeconds, in: 5...600, step: 5)
            caption("Holding a key coalesces the presses into one seek that "
                  + "lands exactly when the key comes up.")
        }
        .resettable(SettingsDefaults.player)

        SettingsCard(
            title: "Skipping",
            icon: "forward.end",
            subtitle: "When the player believes a credits mark"
        ) {
            Toggle("Follow linked openings and endings", isOn: $followsLinkedChapters)
            caption("Plays openings and endings that a release stores as separate files, as part of each episode.")

            Divider().padding(.vertical, Theme.Space.xs)

            Stepper(
                "Believe credits that begin within the last \(creditsWindowMinutes) min",
                value: $creditsWindowMinutes, in: 1...30
            )
            caption("Detected credits are often marked too early. Skip Credits appears only when the mark is this close to the end.")
        }

        SettingsCard(
            title: "Subtitles",
            icon: "captions.bubble",
            subtitle: "Which English track to reach for when several are offered"
        ) {
            Picker("Style", selection: $subtitleStyle) {
                ForEach(SubtitleStyle.all) { Text($0.title).tag($0.id) }
            }
            caption(SubtitleStyle.style(id: subtitleStyle).detail
                  + " Applies to SRT and VTT tracks. An ASS or SSA script keeps its "
                  + "own typesetting, so signs stay on what they label.")

            Picker("Size", selection: $subtitleSize) {
                ForEach(SubtitleSize.allCases) { Text($0.title).tag($0.rawValue) }
            }
            caption("Makes subtitles larger or smaller in any style. Styled ASS subtitles keep their positions.")

            Picker("Prefer", selection: $preferredSubtitleKind) {
                ForEach(SubtitleKind.allCases) { Text($0.title).tag($0.rawValue) }
            }
            caption("Picks the dialogue track over signs-and-songs, CC and SDH tracks in the same language.")
        }

        SubtitleFontsCard()

        SettingsCard(title: "Streaming", icon: "antenna.radiowaves.left.and.right") {
            Picker("Maximum bitrate", selection: $maxBitrateMbps) {
                Text("Unlimited").tag(0.0)
                Text("40 Mbps").tag(40.0)
                Text("20 Mbps").tag(20.0)
                Text("10 Mbps").tag(10.0)
                Text("4 Mbps").tag(4.0)
                // Below the 4 Mbps floor this picker used to stop at, which was
                // above the average bitrate of this library — so no cap on offer
                // could ever bite, and the transcode path was unreachable from the
                // UI. These are also the caps that mean something away from a LAN:
                // 2 Mbps is a hotel connection, 1 Mbps is tethered.
                Text("2 Mbps").tag(2.0)
                Text("1 Mbps").tag(1.0)
            }
            caption(maxBitrateMbps == 0
                    ? "No cap. Files play as they are, with no re-encoding on the server."
                    : "Files above this are re-encoded by the server, which costs it CPU.")
        }

        SettingsCard(title: "Engine", icon: "cpu") {
            LabeledContent("mpv", value: app.mpvVersion ?? "Not loaded")
            Toggle("Play everything in mpv", isOn: $prefersMPV)
                .toggleStyle(.switch)
            caption("mpv plays every file, the way opening one from the Finder does. "
                  + "Off, Apple's player takes the MP4s it can open and mpv the rest.")
            Text(app.mpvAvailable
                 ? "Handles the containers and codecs AVFoundation cannot open, which "
                 + "on a real library is most of them."
                 : "Without mpv, anything AVFoundation cannot open has to be "
                 + "transcoded by the server.")
                .font(Theme.Font.caption)
                .foregroundStyle(app.mpvAvailable ? Theme.Palette.textMuted : Theme.Palette.danger)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder
    var audioForm: some View {
        MusicPlaysCard()
        SettingsCard(title: "Volume boost", icon: "speaker.wave.3") {
            Picker("Default boost", selection: $defaultVolumeBoost) {
                Text("Off (100%)").tag(100.0)
                Text("125%").tag(125.0)
                Text("150%").tag(150.0)
                Text("200%").tag(200.0)
            }
            caption("Amplifies quiet sources past unity. Only the mpv engine can do "
                  + "this; AVFoundation clamps at 100%.")
        }
    }

    /// The letter keys you can change, then the keys every player shares.
    @ViewBuilder
    var hotKeysForm: some View {
        // The letter keys, changeable. See `KeyboardSettingsCard`.
        KeyboardSettingsCard()
        SettingsCard(title: "Fixed keys", icon: "keyboard.badge.ellipsis") {
            ForEach(hotKeys, id: \.0) { key, action in
                LabeledContent(action) {
                    Text(key)
                        .font(Theme.Font.timecode)
                        .foregroundStyle(Theme.Palette.textSecondary)
                }
            }
        }
    }

    /// Computed, so the step rows say what the Seeking card set.
    private var hotKeys: [(String, String)] { [
        ("Space", "Play or pause"),
        ("← / →", "Back or forward \(seekStepSeconds) seconds"),
        ("⇧← / ⇧→", "Back or forward \(seekLongStepSeconds) seconds"),
        ("⌘[ / ⌘]", "Back or forward \(SkipInterval.seconds(stored: skipSeconds)) seconds"),
        ("⌥← / ⌥→", "Previous or next chapter"),
        ("Scroll ← / →", "Seek with the trackpad or wheel"),
        ("↑ / ↓", "Volume up or down"),
        ("0 – 9", "Jump to that tenth of the way"),
        ("⌘B", "Bookmark this moment"),
        ("Esc", "Close the player"),
    ] }

    /// Shows what this machine can actually do, so a surprise later — a file that
    /// tone-maps, or one that decodes in software — is explainable rather than
    /// mysterious.
    var thisMacForm: some View {
        SettingsCard(title: "Hardware decoding", icon: "cpu") {
            LabeledContent("Architecture", value: app.capabilities.architecture)
            LabeledContent("H.264", value: app.capabilities.hardwareH264 ? "Hardware" : "Software")
            LabeledContent("HEVC", value: app.capabilities.hardwareHEVC ? "Hardware" : "Software")
            LabeledContent("VP9", value: app.capabilities.hardwareVP9 ? "Hardware" : "Software")
            LabeledContent("AV1", value: app.capabilities.hardwareAV1 ? "Hardware" : "Software")
            LabeledContent(
                "Dolby Vision",
                value: app.capabilities.dolbyVision ? "Native" : "Tone-mapped to HDR10"
            )
        }
    }
}

/// Double-click the sides to skip, as its own switch.
private struct DoubleClickSkipToggle: View {
    @AppStorage(Preference.doubleClickSidesSkip.name) private var on = Preference.doubleClickSidesSkip.defaultValue

    var body: some View {
        Toggle("Double-click the sides to skip", isOn: $on)
        Text("The left third goes back and the right third forward, by the arrow-key step. "
           + "Off, a double-click anywhere on the picture is full screen.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textSecondary)
    }
}

/// Smooth motion, as its own switch. See `SmoothMotion`.
private struct SmoothMotionToggle: View {
    @AppStorage(Preference.smoothMotion.name) private var on = Preference.smoothMotion.defaultValue

    var body: some View {
        Toggle("Smooth motion", isOn: $on)
        Text("Frames are timed to your display for even motion. Applies from the next video.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textSecondary)
    }
}


/// Where the picture is drawn. See `MPVLayerView`.
private struct OffMainVideoToggle: View {
    @AppStorage(Preference.videoOffMain.name) private var on = Preference.videoOffMain.defaultValue

    var body: some View {
        Toggle("Draw video on its own thread", isOn: $on)
        Text("Video is drawn apart from the rest of the app, so nothing else can make it stutter. Applies from the next video.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textSecondary)
    }
}
