import SwiftUI
import LumiereKit

/// The song's name and who made it, each a way to its page: the name to its
/// album, an artist to theirs.
struct MusicCredits: View {
    let song: LibraryEntry
    let app: AppModel
    var isLarge = false
    /// The time after the names, where there is no scrubber to say it.
    var clock = false

    var body: some View {
        VStack(alignment: .leading, spacing: isLarge ? 4 : 0) {
            Button { app.openAlbum(of: song) } label: {
                Text(song.item.name)
                    .font(isLarge ? Theme.Font.title : Theme.Font.cardTitle)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .lineLimit(isLarge ? 2 : 1)
                    .multilineTextAlignment(.leading)
            }
            .help(song.item.album.map { "Open \($0)" } ?? song.item.name)
            HStack(spacing: Theme.Space.xs) {
                if !artists.isEmpty {
                    Button { Task { await app.openArtist(named: artists[0]) } } label: {
                        Text(artists.joined(separator: ", ")).lineLimit(1)
                    }
                    .help("Open \(artists[0])")
                }
                if clock {
                    Text((artists.isEmpty ? "" : "· ") + Timecode.string(app.music.position)
                         + " / " + Timecode.string(app.music.duration))
                        .monospacedDigit()
                        .fixedSize()
                }
            }
            .font(isLarge ? Theme.Font.body : Theme.Font.caption)
            .foregroundStyle(isLarge ? Theme.Palette.textSecondary : Theme.Palette.textMuted)
        }
        .buttonStyle(.plain)
    }

    private var artists: [String] {
        let named = song.item.artistList
        return named.isEmpty ? [song.item.albumArtist].compactMap { $0 } : named
    }
}

struct MusicStarButton: View {
    let song: LibraryEntry
    let app: AppModel

    var body: some View {
        let isStarred = app.isStarred(song)
        Button { app.toggleStar(song) } label: {
            Image(systemName: isStarred ? "star.fill" : "star")
                .font(Theme.Glyph.md())
                .foregroundStyle(isStarred ? Theme.Palette.accent : Theme.Palette.textSecondary)
                .frame(width: 26, height: 22)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .labelledHelp(isStarred ? "Remove from Favourites" : "Add to Favourites")
    }
}

/// Radio from this song, its pages, and the sleep timer.
struct MusicMoreMenu: View {
    let song: LibraryEntry
    let app: AppModel

    var body: some View {
        let sleep = app.music.sleep
        Menu {
            Button("Start Radio") { Task { await app.playRadio(.item(song.id), named: song.item.name) } }
            Divider()
            if song.item.album != nil { Button("Go to Album") { app.openAlbum(of: song) } }
            if let artist = song.item.artistList.first ?? song.item.albumArtist {
                Button("Go to Artist") { Task { await app.openArtist(named: artist) } }
            }
            Divider()
            Menu("Sleep Timer") {
                ForEach([15, 30, 45, 60, 90], id: \.self) { minutes in
                    Button("In \(minutes) Minutes") {
                        app.music.setSleep(.at(Date().addingTimeInterval(Double(minutes) * 60)))
                    }
                }
                Button("When This Song Ends") { app.music.setSleep(.endOfSong) }
                if sleep != nil {
                    Divider()
                    Button("Turn Off") { app.music.setSleep(nil) }
                }
            }
        } label: {
            Image(systemName: sleep == nil ? "ellipsis" : "moon.zzz")
                .font(Theme.Glyph.md())
                .foregroundStyle(sleep == nil ? Theme.Palette.textSecondary : Theme.Palette.accent)
                .frame(width: 26, height: 22)
                .contentShape(Rectangle())
        }
        .menuStyle(.button)
        .buttonStyle(.plain)
        .menuIndicator(.hidden)
        .fixedSize()
        .labelledHelp(help(sleep))
    }

    private func help(_ sleep: MusicPlayerModel.Sleep?) -> String {
        switch sleep {
        case nil: return "Radio, album, artist and sleep timer"
        case .endOfSong: return "Stopping when this song ends"
        case .at(let date): return "Stopping at \(date.formatted(date: .omitted, time: .shortened))"
        }
    }
}
