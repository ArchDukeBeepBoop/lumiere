import SwiftUI
import LumiereKit

/// The pane beside the list: what is in the picked file before you open it —
/// six moments from it, its length, quality, sound and subtitles, and where
/// you left off. Click a moment to play from there.
///
/// The pictures are made when a file is picked and kept only while it is:
/// nothing is written to disk, and nothing is made while something plays.
struct ComputerPreview: View {
    let model: ComputerModel
    let app: AppModel
    let play: ([URL], Double?) -> Void

    static let width: CGFloat = 320

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.lg) {
                if model.picked.count > 1 {
                    several(model.picked)
                } else if let item = model.picked.first {
                    if item.isFolder { folder(item) } else { ComputerFilePreview(item: item, model: model, app: app, play: play) }
                } else {
                    Text("Pick a file to see inside it.")
                        .foregroundStyle(Theme.Palette.textSecondary)
                }
            }
            .font(Theme.Font.body)
            .padding(Theme.Space.lg)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(width: Self.width)
        .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.panel, style: .continuous))
    }

    @ViewBuilder
    private func several(_ items: [BrowseItem]) -> some View {
        Text("\(items.count) picked").font(Theme.Font.libraryTitle)
        let length = items.reduce(0) { $0 + $1.length }
        Text([ByteCountFormatter.string(fromByteCount: items.reduce(0) { $0 + $1.size }, countStyle: .file),
              length > 0 ? Timecode.string(length) : nil].compactMap { $0 }.joined(separator: " · "))
            .foregroundStyle(Theme.Palette.textSecondary)
        Button("Play in Order") { play(items.map(\.url), nil) }.buttonStyle(.borderedProminent).tint(Theme.Palette.accent)
    }

    @ViewBuilder
    private func folder(_ item: BrowseItem) -> some View {
        Text(item.name).font(Theme.Font.libraryTitle)
        HStack {
            Button("Open") { model.go(to: .folder(item.url)) }
            Button("Play Everything Inside") { play([item.url], nil) }
        }
    }
}

struct ComputerFilePreview: View {
    let item: BrowseItem
    let model: ComputerModel
    let app: AppModel
    let play: ([URL], Double?) -> Void

    struct Still: Identifiable { let id: Double; let picture: CGImage }
    @State private var stills: [Still] = []
    @State private var cover: NSImage?
    @State private var look: FileLook?
    @State private var wasRead = false
    @Environment(\.displayScale) private var scale

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            pictures
            Text(model.reached[item.url]?.title ?? ComputerNames.title(for: item.url))
                .font(Theme.Font.libraryTitle)
                .foregroundStyle(Theme.Palette.textPrimary)
                .textSelection(.enabled)
            buttons
            facts
        }
        .task(id: item.url) { await read() }
    }

    @ViewBuilder
    private var pictures: some View {
        if let cover {
            Image(nsImage: cover).resizable().aspectRatio(contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
        } else if !stills.isEmpty {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: Theme.Space.sm), GridItem(.flexible())], spacing: Theme.Space.sm) {
                ForEach(stills) { still in
                    Button { play([item.url], still.id) } label: {
                        Image(decorative: still.picture, scale: 1).resizable().aspectRatio(contentMode: .fit)
                            .overlay(alignment: .bottomTrailing) {
                                Text(Timecode.string(still.id))
                                    .font(Theme.Font.caption).monospacedDigit()
                                    .foregroundStyle(Theme.Palette.onArtworkText)
                                    .padding(.horizontal, Theme.Space.xs)
                                    .background(Theme.Palette.onArtworkStrong)
                            }
                            .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .labelledHelp("Play from \(Timecode.string(still.id))")
                }
            }
        }
    }

    private var buttons: some View {
        HStack {
            let place = model.reached[item.url]
            if let place, place.isStarted {
                Button("Resume at \(Timecode.string(place.seconds))") { play([item.url], nil) }
                    .buttonStyle(.borderedProminent).tint(Theme.Palette.accent)
                Button("Start Over") { play([item.url], 0) }
            } else {
                Button("Play") { play([item.url], nil) }
                    .buttonStyle(.borderedProminent).tint(Theme.Palette.accent)
            }
        }
        .disabled(item.isMissing)
    }

    @ViewBuilder
    private var facts: some View {
        if item.isMissing {
            Text("Not found. Is its drive connected?").foregroundStyle(Theme.Palette.textSecondary)
        } else if let look {
            Grid(alignment: .leadingFirstTextBaseline, horizontalSpacing: Theme.Space.md, verticalSpacing: Theme.Space.xs) {
                fact("Length", look.seconds > 0 ? Timecode.string(look.seconds) : nil)
                fact("Picture", [look.quality, look.video?.uppercased()].compactMap { $0 }.joined(separator: " · "))
                fact("Sound", look.audio.joined(separator: ", "))
                fact("Subtitles", look.subtitles.joined(separator: ", "))
                fact("Size", ByteCountFormatter.string(fromByteCount: item.size, countStyle: .file))
                fact("Where", item.url.deletingLastPathComponent().path)
            }
        } else if wasRead, item.url.isFileURL {
            Text("Lumiere could not read this file’s details. It may still play.")
                .foregroundStyle(Theme.Palette.textSecondary)
        }
    }

    @ViewBuilder
    private func fact(_ name: String, _ value: String?) -> some View {
        if let value, !value.isEmpty {
            GridRow {
                Text(name).foregroundStyle(Theme.Palette.textMuted)
                Text(value).foregroundStyle(Theme.Palette.textPrimary).textSelection(.enabled)
            }
        }
    }

    private func read() async {
        stills = []
        cover = nil
        look = model.looks[item.url]
        wasRead = false
        // Holding an arrow key down passes files without starting work on each.
        try? await Task.sleep(for: .milliseconds(200))
        guard !Task.isCancelled, !item.isMissing, item.url.isFileURL else { return }
        _ = await PlayerFirst.holdWhilePlaying({ app.isPresentingMedia })
        if LocalLibrary.audioExtensions.contains(item.url.pathExtension.lowercased()) {
            cover = await RecentThumbnails.image(for: item.url, size: CGSize(width: 288, height: 288), scale: scale)
        }
        if look == nil { look = await FileLooks.shared.look(at: item) }
        guard !Task.isCancelled else { return }
        wasRead = true
        guard let look, look.height > 0 else { return }
        for time in FileLook.stillTimes(seconds: look.seconds) {
            guard !Task.isCancelled, !app.isPresentingMedia else { return }
            if let picture = await FileLooks.shared.still(of: item.url, at: time), !Task.isCancelled {
                stills.append(Still(id: time, picture: picture))
            }
        }
    }
}
