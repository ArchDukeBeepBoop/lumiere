import SwiftUI
import LumiereKit
import LumierePlayer

/// The transport bar, in the plain manner of YouTube's (2026-12-20): the
/// scrubber across the full width, and under it one row — play, next, volume and
/// the time on the left; episodes, captions, one settings button, picture in
/// picture and full screen on the right. Nothing in the middle of the picture.
///
/// What left the bar, and where it went: chapter and ±seconds buttons (the
/// arrow keys, the Playback menu, the chapter marks on the scrubber); previous
/// episode (Up Next); the speed pill, the track summary and the subtitle-timing
/// button (the one settings panel, which the gear opens). Two panels offered
/// audio, subtitles and speed; the gear now opens the one, and its More
/// button the deeper settings.
struct PlayerControls: View {
    let model: PlayerModel
    let serverURL: URL
    let pipeline: ImagePipeline
    let itemId: String

    @Binding var showsSettings: Bool
    /// Which tab of the tracks panel is open, or nil for closed. Owned by
    /// `PlayerView` because the chrome must not auto-hide while it is up.
    @Binding var openTab: PlayerTrackPanel.Tab?
    /// Whether the Up Next list is showing. Its own state rather than a fifth tab —
    /// see `PlayerQueuePanel`.
    @Binding var showsQueue: Bool
    let onToggleFullScreen: () -> Void
    let onPictureInPicture: () -> Void
    /// Switches to another episode. Nil where there is nothing to switch to — the
    /// buttons are hidden in that case rather than present and inert.
    var onPlayEpisode: ((LibraryEntry) -> Void)?
    /// The whole player's size, not the bar's — the panel floats over the picture,
    /// so the picture is what it has to fit inside.
    var playerSize: CGSize = .zero

    @State var isScrubbing = false
    @State var scrubFraction: Double = 0
    @State var hoverFraction: Double?
    /// The subtitle track the captions button turns back on.
    @State private var captionsTrack: Int?

    var body: some View {
        VStack(spacing: Theme.Space.xs) {
            scrubber
                .frame(height: Theme.PlayerMetric.scrubHitHeight)
            ViewThatFits(in: .horizontal) {
                row(showsVolumeSlider: true)
                row(showsVolumeSlider: false)
            }
        }
        .padding(.horizontal, Theme.Space.lg)
        .padding(.top, Theme.Space.sm)
        .padding(.bottom, Theme.Space.xs)
        // No plate: the bottom scrim under this is what makes it legible.
        .animation(Theme.Motion.transition, value: openTab)
    }

    // MARK: - The row

    private func row(showsVolumeSlider: Bool) -> some View {
        HStack(spacing: Theme.Space.xs) {
            PlayerIconButton(systemName: model.isPlaying ? "pause.fill" : "play.fill",
                             help: model.isPlaying ? "Pause (Space)" : "Play (Space)") {
                Task { await model.togglePlayPause() }
            }
            if let next = model.nextEpisode {
                PlayerIconButton(systemName: "forward.end.fill", help: "Next episode") { onPlayEpisode?(next) }
            }
            volumeControl(showsSlider: showsVolumeSlider)
            timeText
                .padding(.leading, Theme.Space.sm)
            Spacer(minLength: Theme.Space.md)
            rightCluster
        }
    }

    /// "12:03 / 45:10 · ends 11:40 PM". The clock time stays: the question asked
    /// at night is rarely "how long" but "until when".
    private var timeText: some View {
        let elapsed = isScrubbing ? Timecode.string(scrubFraction * model.duration) : model.elapsedText
        return HStack(spacing: Theme.Space.xs) {
            Text("\(elapsed) / \(model.durationText)")
                .foregroundStyle(Theme.Palette.onPlayerChrome)
                .contentTransition(.numericText())
            Text("· \(endsAtText)")
                .foregroundStyle(Theme.Palette.onPlayerChromeSecondary)
            if let chapter = model.currentChapter?.name, !chapter.isEmpty {
                Text("· \(chapter)")
                    .foregroundStyle(Theme.Palette.onPlayerChromeSecondary)
                    .lineLimit(1)
            }
        }
        .font(Theme.Font.playerTimecode)
        .fixedSize(horizontal: false, vertical: true)
    }

    private var rightCluster: some View {
        HStack(spacing: Theme.Space.xxs) {
            if onPlayEpisode != nil {
                PlayerIconButton(systemName: "list.and.film", help: "Up Next and Bookmarks", isActive: showsQueue) {
                    openTab = nil
                    showsSettings = false
                    showsQueue.toggle()
                }
            }
            if !model.subtitleTracks.isEmpty {
                PlayerIconButton(systemName: model.selectedSubtitleTrack == nil ? "captions.bubble" : "captions.bubble.fill",
                                 help: model.selectedSubtitleTrack == nil ? "Subtitles on" : "Subtitles off",
                                 isActive: model.selectedSubtitleTrack != nil) {
                    toggleCaptions()
                }
            }
            // One settings button: audio, subtitles, speed, chapters and info, with
            // More for timing, look, picture and sound.
            PlayerIconButton(systemName: "gearshape.fill", help: "Settings", isActive: openTab != nil || showsSettings) {
                showsQueue = false
                if showsSettings { showsSettings = false; return }
                openTab = openTab == nil ? .audio : nil
            }
            PlayerIconButton(systemName: "pip", help: "Picture in Picture (P)", action: onPictureInPicture)
            PlayerIconButton(systemName: "arrow.up.left.and.arrow.down.right", help: "Full screen (F)",
                             action: onToggleFullScreen)
        }
    }

    /// Off, remembering the track; on, the remembered one, else the default, else the first.
    private func toggleCaptions() {
        if let current = model.selectedSubtitleTrack {
            captionsTrack = current
            Task { await model.selectSubtitleTrack(nil) }
        } else {
            let track = captionsTrack ?? model.subtitleTracks.first(where: { $0.isDefault })?.id ?? model.subtitleTracks.first?.id
            Task { await model.selectSubtitleTrack(track) }
        }
    }

    // MARK: - Volume

}
