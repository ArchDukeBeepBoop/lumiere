import SwiftUI
import LumiereKit

/// Songs in a column: the number, the name, who is on it, how long it runs.
/// The one playing shows a speaker in place of its number.
struct MusicTrackList: View {
    let songs: [LibraryEntry]
    let context: MusicContext
    /// Numbered by place in the list, not by track: a chart.
    var isRanked = false
    /// The album's artist, not repeated on every line of their own album.
    var hidesArtist: String?
    var showsCover = false
    @Environment(\.displayScale) private var scale

    var body: some View {
        LazyVStack(spacing: 0) {
            ForEach(Array(songs.enumerated()), id: \.element.id) { index, song in
                MusicTrackRow(isCurrent: context.app?.music.current?.id == song.id) {
                    context.play(songs, index)
                } content: { isLit in
                    row(song, index: index, isLit: isLit)
                }
                .contextMenu { context.menu(song) }
            }
        }
    }

    private func row(_ song: LibraryEntry, index: Int, isLit: Bool) -> some View {
        let isCurrent = context.app?.music.current?.id == song.id
        return HStack(spacing: Theme.Space.md) {
            Group {
                if isCurrent {
                    Image(systemName: "speaker.wave.2.fill").font(Theme.Glyph.xs())
                } else if isLit {
                    Image(systemName: "play.fill").font(Theme.Glyph.xs())
                } else {
                    Text(isRanked ? String(index + 1) : song.item.indexNumber.map(String.init) ?? "")
                        .font(Theme.Font.captionLarge).monospacedDigit()
                }
            }
            .foregroundStyle(isCurrent ? Theme.Palette.accent : Theme.Palette.textMuted)
            .frame(width: 28, alignment: .trailing)
            if showsCover {
                RemoteImage(request: .poster(for: song, serverURL: context.serverURL, width: 40, scale: scale),
                            pipeline: context.pipeline)
                    .frame(width: 40, height: 40)
                    .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.badge))
            }
            VStack(alignment: .leading, spacing: 1) {
                Text(song.item.name)
                    .font(Theme.Font.body)
                    .foregroundStyle(isCurrent ? Theme.Palette.accent : Theme.Palette.textPrimary)
                if let artists = artists(of: song) {
                    Text(artists).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                }
            }
            .lineLimit(1)
            Spacer(minLength: Theme.Space.md)
            if song.userData?.isFavorite == true {
                Image(systemName: "star.fill").font(Theme.Glyph.sm()).foregroundStyle(Theme.Palette.accent)
            }
            Text(song.item.runtimeSeconds.map(Timecode.string) ?? "")
                .font(Theme.Font.captionLarge).monospacedDigit()
                .foregroundStyle(Theme.Palette.textMuted)
        }
    }

    private func artists(of song: LibraryEntry) -> String? {
        let line = song.item.artistList.joined(separator: ", ")
        return line.isEmpty || line == hidesArtist ? nil : line
    }
}

/// The line itself, lit while pointed at.
private struct MusicTrackRow<Content: View>: View {
    let isCurrent: Bool
    let action: () -> Void
    @ViewBuilder let content: (Bool) -> Content
    @State private var isHovering = false

    var body: some View {
        Button(action: action) {
            content(isHovering)
                .padding(.horizontal, Theme.Space.sm)
                .padding(.vertical, Theme.Space.sm)
                .background(isHovering ? Theme.Palette.surface : .clear,
                            in: RoundedRectangle(cornerRadius: Theme.Radius.control))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { isHovering = $0 }
    }
}

/// Play, Shuffle, Radio: the same three on an album and an artist.
struct MusicPlayButtons: View {
    let onPlay: () -> Void
    let onShuffle: () -> Void
    let onRadio: () -> Void

    var body: some View {
        HStack(spacing: Theme.Space.sm) {
            Button(action: onPlay) {
                label("Play", icon: "play.fill")
                    .foregroundStyle(Theme.Palette.playButtonLabel)
                    .background(Theme.Palette.playButton, in: Capsule())
            }
            Button(action: onShuffle) { quiet("Shuffle", icon: "shuffle") }
            Button(action: onRadio) { quiet("Radio", icon: "dot.radiowaves.left.and.right") }
                .help("Music that goes with this, from your library")
        }
        .buttonStyle(.plain)
    }

    private func quiet(_ title: String, icon: String) -> some View {
        label(title, icon: icon)
            .foregroundStyle(Theme.Palette.textPrimary)
            .background(Theme.Palette.surfaceRaised, in: Capsule())
    }

    private func label(_ title: String, icon: String) -> some View {
        Label(title, systemImage: icon)
            .font(Theme.Font.detailMeta)
            .padding(.horizontal, Theme.Space.lg)
            .frame(height: 36)
            .contentShape(Capsule())
    }
}
