import SwiftUI
import LumiereKit

/// What comes next, at the credits: a programme card in the prompt corner.
///
/// It used to be Apple TV's stage — the picture stepped back into a corner and
/// the next episode took the screen. Its buttons sat where the transport bar
/// draws, and since the bar grew a full-width scrubber the bar took the clicks:
/// Keep Watching did nothing (2026-12-21). Now the picture keeps the screen, the
/// house lights come up a little (`HouseLights.creditsLevel`), and this card sits
/// above the bar, drawn after it, in the corner the skip offers use — so nothing
/// can cover it. The eyebrow, the type and the lamp are the programme's.
struct UpNextStage: View {
    let next: LibraryEntry
    let pipeline: ImagePipeline
    let serverURL: URL
    let isPlaying: Bool
    /// From `EndOfEpisodeOffer`: the one countdown, when there is one.
    let countsDown: Bool
    let onPlayNow: () -> Void
    let onKeepWatching: () -> Void

    @State private var countdown: Int?
    @Environment(\.displayScale) private var scale

    static let width: CGFloat = 320

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            RemoteImage(
                request: .backdrop(for: next, serverURL: serverURL, width: Self.width, scale: scale),
                pipeline: pipeline
            )
            .aspectRatio(16 / 9, contentMode: .fill)
            .frame(width: Self.width, height: Self.width * 9 / 16)
            .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.tile, style: .continuous))
            ProgrammeEyebrow(text: "NEXT", onArtwork: true)
            Text(episodeLine)
                .font(Theme.Font.cardTitle)
                .foregroundStyle(Theme.Palette.onPlayerChrome)
                .lineLimit(2)
            HStack(spacing: Theme.Space.md) {
                Button(action: onPlayNow) {
                    Text(countdown.map { "Play · \($0)" } ?? "Play")
                        .font(Theme.Font.cardTitle)
                        .foregroundStyle(Theme.PlayerPalette.primaryGlyph)
                        .padding(.horizontal, Theme.Space.lg)
                        .padding(.vertical, Theme.Space.sm)
                        .background(Theme.Palette.accentOnArtwork, in: Capsule())
                }
                .buttonStyle(.plain)
                .keyboardShortcut(.defaultAction)
                Button("Keep Watching", action: onKeepWatching)
                    .buttonStyle(.plain)
                    .font(Theme.Font.cardTitle)
                    .foregroundStyle(Theme.Palette.onPlayerChromeSecondary)
            }
        }
        .padding(Theme.Space.md)
        .frame(width: Self.width + Theme.Space.md * 2, alignment: .leading)
        .background(Theme.PlayerPalette.surfaceBottom,
                    in: RoundedRectangle(cornerRadius: Theme.Radius.playControl, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: Theme.Radius.playControl, style: .continuous)
                .strokeBorder(Theme.PlayerPalette.surfaceStroke)
        }
        .task(id: [isPlaying, countsDown]) { await countDown() }
    }

    private var episodeLine: String {
        let number = [next.item.parentIndexNumber.map { "S\($0)" }, next.item.indexNumber.map { "E\($0)" }]
            .compactMap { $0 }.joined(separator: " · ")
        return number.isEmpty ? next.item.name : "\(number)  \(next.item.name)"
    }

    /// The same ten seconds, paused with the picture, and the same "Still
    /// watching?" limit as the small offer it stands in for.
    private func countDown() async {
        guard countsDown, SleepTimer.mode != .afterEpisode, !StillWatching.isAsking else {
            countdown = nil
            return
        }
        if countdown == nil { countdown = 10 }
        while isPlaying, let left = countdown, left > 0 {
            try? await Task.sleep(for: .seconds(1))
            guard !Task.isCancelled, isPlaying else { return }
            countdown = left - 1
        }
        if countdown == 0 {
            countdown = nil
            if StillWatching.mayAdvance() { onPlayNow() }
        }
    }
}
