import SwiftUI
import LumiereKit

/// The controls over the floating picture, shown only under the pointer.
///
/// The browsers' set: back to the player and close at the top corners; skip
/// back, play/pause and skip forward in the middle; a progress line with the
/// time and a mute button along the bottom. The rest of the picture is a drag
/// handle, and a double-click on it returns to the player.
struct PiPControls: View {
    let pip: PictureInPicture
    /// The same skip buttons as beside Play, so the same interval. See `SkipInterval`.
    @AppStorage(Preference.skipSeconds.name) private var skipSeconds = Preference.skipSeconds.defaultValue

    var body: some View {
        // Only the controls are here: the picture itself is the drag handle and
        // the hover tracker underneath (`PiPDragView`), so empty space passes
        // the pointer through to it.
        ZStack {
            if pip.isHovering, let model = pip.model {
                overlay(model)
                    .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .animation(Theme.Motion.hover, value: pip.isHovering)
    }

    private func overlay(_ model: PlayerModel) -> some View {
        ZStack {
            LinearGradient(colors: [Theme.PlayerPalette.scrimTop, .clear, Theme.PlayerPalette.scrimBottom],
                           startPoint: .top, endPoint: .bottom)
                .allowsHitTesting(false)
            VStack {
                HStack {
                    button("arrow.up.left.and.arrow.down.right", help: "Back to the Player") {
                        pip.returnToPlayer()
                    }
                    Spacer()
                    button("xmark", help: "Close") { pip.close() }
                }
                Spacer()
                HStack(spacing: Theme.Space.xl) {
                    let skip = SkipInterval.seconds(stored: skipSeconds)
                    button(SkipInterval.symbol(skip, forward: false), help: SkipInterval.help(skip, forward: false)) {
                        Task { await model.seek(to: max(0, model.position - Double(skip))) }
                    }
                    button(model.isPlaying ? "pause.fill" : "play.fill",
                           help: model.isPlaying ? "Pause" : "Play", large: true) {
                        Task { await model.togglePlayPause() }
                    }
                    button(SkipInterval.symbol(skip, forward: true), help: SkipInterval.help(skip, forward: true)) {
                        Task { await model.seek(to: min(model.duration, model.position + Double(skip))) }
                    }
                }
                Spacer()
                HStack(spacing: Theme.Space.sm) {
                    Text(Timecode.string(model.position))
                    progress(model)
                    Text(model.durationText)
                    button(model.isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill",
                           help: model.isMuted ? "Unmute" : "Mute") {
                        Task { await model.toggleMute() }
                    }
                }
                .font(Theme.Font.playerDetail.monospacedDigit())
                .foregroundStyle(Theme.Palette.onPlayerChrome)
            }
            .padding(Theme.Space.sm)
        }
    }

    private func progress(_ model: PlayerModel) -> some View {
        GeometryReader { geometry in
            let fraction = model.duration > 0 ? min(1, max(0, model.position / model.duration)) : 0
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.PlayerPalette.segmentTrack)
                Capsule().fill(Theme.Palette.onPlayerChrome)
                    .frame(width: geometry.size.width * fraction)
            }
            .frame(height: 4)
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            // A click on the line goes there, as the browsers' bar does.
            .onTapGesture { location in
                guard model.duration > 0, geometry.size.width > 0 else { return }
                let target = model.duration * Double(location.x / geometry.size.width)
                Task { await model.seek(to: target) }
            }
        }
        .frame(height: 16)
    }

    private func button(_ symbol: String, help: String, large: Bool = false,
                        action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(large ? Theme.Glyph.lg(.semibold) : Theme.Glyph.sm(.semibold))
                .foregroundStyle(Theme.Palette.onPlayerChrome)
                .frame(width: large ? 44 : 28, height: large ? 44 : 28)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .labelledHelp(help)
    }
}
