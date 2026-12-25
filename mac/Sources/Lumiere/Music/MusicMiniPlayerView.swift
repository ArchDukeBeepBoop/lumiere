import SwiftUI
import LumiereKit

/// What the MiniPlayer shows: the artwork, filling the window, and under the
/// pointer the title, a scrubber and the transport — Apple Music's MiniPlayer.
/// Up Next opens below the artwork, and the window grows to hold it.
struct MusicMiniPlayerView: View {
    @Bindable var music: MusicPlayerModel
    let pipeline: ImagePipeline
    let serverURL: URL
    let onExpand: () -> Void
    let onEnd: () -> Void
    let onFloatChange: (Bool) -> Void
    /// The window grows to hold Up Next and gives the height back after — the
    /// artwork keeps its size. Squeezed into the same square, the list shrank
    /// the cover instead of appearing below it.
    let onQueueToggle: (_ shows: Bool, _ height: CGFloat) -> Void
    static let queueHeight: CGFloat = 260

    @Environment(\.displayScale) private var scale
    @State private var isHovering = false
    @State private var showsQueue = false
    @AppStorage(Preference.miniPlayerFloats.name) private var floats = Preference.miniPlayerFloats.defaultValue

    var body: some View {
        VStack(spacing: 0) {
            artwork
                .aspectRatio(1, contentMode: .fit)
                .overlay { if isHovering { controls.transition(.opacity) } }
                .onHover { isHovering = $0 }
                .animation(Theme.Motion.hover, value: isHovering)
            if showsQueue { queue }
        }
        .background(Theme.Palette.canvas)
        .onChange(of: floats) { onFloatChange(floats) }
        .onChange(of: showsQueue) { onQueueToggle(showsQueue, Self.queueHeight) }
    }

    @ViewBuilder
    private var artwork: some View {
        if let entry = music.current {
            GeometryReader { geometry in
                RemoteImage(
                    request: .poster(for: entry, serverURL: serverURL, width: geometry.size.width, scale: scale),
                    pipeline: pipeline
                )
                .frame(width: geometry.size.width, height: geometry.size.height)
                .clipped()
            }
        } else {
            Theme.Palette.surface
        }
    }

    private var controls: some View {
        ZStack {
            LinearGradient(colors: [Theme.Palette.onArtwork.opacity(0), Theme.Palette.onArtworkStrong],
                           startPoint: .center, endPoint: .bottom)
                .allowsHitTesting(false)
            VStack(spacing: Theme.Space.sm) {
                HStack {
                    icon("arrow.up.left.and.arrow.down.right", help: "Expand", action: onExpand)
                    Spacer()
                    icon(floats ? "pin.fill" : "pin", help: floats ? "Stop Floating on Top" : "Float on Top") {
                        floats.toggle()
                    }
                    icon("list.bullet", help: showsQueue ? "Hide Up Next" : "Up Next") {
                        showsQueue.toggle()
                    }
                    icon("xmark", help: "Close the music player", action: onEnd)
                }
                Spacer()
                if let entry = music.current {
                    VStack(spacing: 2) {
                        Text(entry.item.name).font(Theme.Font.cardTitle).lineLimit(1)
                        Text(entry.item.albumArtist ?? entry.item.album ?? "")
                            .font(Theme.Font.caption).lineLimit(1)
                            .foregroundStyle(Theme.Palette.onArtworkTextMuted)
                    }
                    .foregroundStyle(Theme.Palette.onArtworkText)
                }
                scrubber
                HStack(spacing: Theme.Space.xl) {
                    icon("backward.fill", help: "Previous") { music.previous() }
                        .disabled(!music.canGoBack)
                    icon(music.isPlaying ? "pause.fill" : "play.fill",
                         help: music.isPlaying ? "Pause" : "Play", large: true) { music.togglePlayPause() }
                    icon("forward.fill", help: "Next") { music.next() }
                        .disabled(!music.canGoForward)
                }
            }
            .padding(Theme.Space.md)
        }
    }

    private var scrubber: some View {
        Slider(
            value: Binding(get: { music.position }, set: { music.seek(to: $0) }),
            in: 0...max(1, music.duration)
        )
        .controlSize(.mini)
        .tint(Theme.Palette.onArtworkText)
        .labelsHidden()
    }

    /// Up Next: what follows, tap to jump there.
    private var queue: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Up Next")
                .font(Theme.Font.cardTitle)
                .foregroundStyle(Theme.Palette.textPrimary)
                .padding(.horizontal, Theme.Space.md)
                .padding(.vertical, Theme.Space.sm)
            Divider()
            if music.currentIndex + 1 >= music.queue.count {
                Text("Nothing after this song.")
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.textMuted)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                queueList
            }
        }
        .frame(height: Self.queueHeight)
    }

    private var queueList: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(Array(music.queue.enumerated()).dropFirst(music.currentIndex + 1), id: \.element.id) { index, entry in
                    Button { music.jump(to: index) } label: {
                        VStack(alignment: .leading, spacing: 1) {
                            Text(entry.item.name).font(Theme.Font.body).lineLimit(1)
                                .foregroundStyle(Theme.Palette.textPrimary)
                            Text(entry.item.albumArtist ?? "").font(Theme.Font.caption).lineLimit(1)
                                .foregroundStyle(Theme.Palette.textMuted)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, Theme.Space.md)
                        .padding(.vertical, Theme.Space.xs)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private func icon(_ symbol: String, help: String, large: Bool = false,
                      action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(large ? Theme.Glyph.lg(.semibold) : Theme.Glyph.sm(.semibold))
                .foregroundStyle(Theme.Palette.onArtworkText)
                .frame(width: large ? 40 : 26, height: large ? 40 : 26)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .labelledHelp(help)
    }
}
