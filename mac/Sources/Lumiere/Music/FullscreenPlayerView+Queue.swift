import SwiftUI
import LumiereKit

/// The queue side of the full player: what played, what is on, what is next.
/// Drag a waiting song to move it.
extension FullscreenPlayerView {

    var queuePanel: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            HStack {
                let waiting = music.queue.count - music.currentIndex - 1
                Text(waiting > 0 ? "\(waiting) to come" : "Nothing after this song")
                    .font(Theme.Font.captionLarge)
                    .foregroundStyle(Theme.Palette.textMuted)
                Spacer()
                if waiting > 0 {
                    Button("Clear") { music.clearUpNext() }
                        .buttonStyle(.plain)
                        .font(Theme.Font.captionLarge)
                        .foregroundStyle(Theme.Palette.accent)
                        .help("Remove everything after this song")
                }
            }
            ScrollViewReader { proxy in
                List {
                    ForEach(Array(music.queue.enumerated()), id: \.element.id) { index, entry in
                        queueRow(index: index, entry: entry)
                            .contextMenu { queueMenu(index: index, entry: entry) }
                            .moveDisabled(index <= music.currentIndex)
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                            .listRowInsets(EdgeInsets())
                    }
                    .onMove { from, to in
                        if let from = from.first { music.move(from: from, to: to) }
                    }
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
                .onAppear { if let id = music.current?.id { proxy.scrollTo(id, anchor: .top) } }
            }
        }
    }

    /// Tapped rather than a button: a button in a list takes the drag for itself.
    func queueRow(index: Int, entry: LibraryEntry) -> some View {
        let isCurrent = index == music.currentIndex
        return HStack(spacing: Theme.Space.sm) {
            Group {
                if isCurrent {
                    Image(systemName: "speaker.wave.2.fill").font(Theme.Glyph.xs())
                } else {
                    Text("\(index + 1)").font(Theme.Font.caption)
                }
            }
            .foregroundStyle(isCurrent ? Theme.Palette.accent : Theme.Palette.textMuted)
            .frame(width: 28, alignment: .trailing)

            VStack(alignment: .leading, spacing: 1) {
                Text(entry.item.name)
                    .font(Theme.Font.body)
                    .foregroundStyle(isCurrent ? Theme.Palette.accent : Theme.Palette.textPrimary)
                if let artist = entry.item.albumArtist ?? entry.item.artistList.first {
                    Text(artist).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                }
            }
            .lineLimit(1)
            Spacer(minLength: Theme.Space.sm)
            if music.similarIds.contains(entry.id) {
                Image(systemName: "dot.radiowaves.left.and.right")
                    .font(Theme.Glyph.sm())
                    .foregroundStyle(Theme.Palette.textMuted)
                    .help("Added to keep the music going")
            }
            if let seconds = entry.item.runtimeSeconds {
                Text(Timecode.string(seconds))
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.textMuted)
                    .monospacedDigit()
            }
        }
        .padding(.vertical, 5)
        .opacity(index < music.currentIndex ? 0.55 : 1)
        .contentShape(Rectangle())
        .onTapGesture { music.jump(to: index) }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { music.jump(to: index) }
    }

    @ViewBuilder
    func queueMenu(index: Int, entry: LibraryEntry) -> some View {
        if index > music.currentIndex + 1 {
            Button("Play Next") { music.playNext([entry]) }
        }
        Button(app.isStarred(entry) ? "Remove from Favourites" : "Add to Favourites") { app.toggleStar(entry) }
        if repository != nil { Button("Add to Playlist…") { playlistTarget = entry } }
        Divider()
        Button("Remove from Queue") { music.remove(at: index) }
    }
}
