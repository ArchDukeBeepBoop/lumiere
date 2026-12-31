import AppKit
import SwiftUI
import LumiereKit

/// What making videos smaller has freed, the ones to look at before the Trash is emptied, and
/// what would free the most next. Nothing here changes a file.
struct HealthSmallerPage: View {
    let app: AppModel
    let desk: HealthDesk

    @State private var showsAll = false
    @State private var opened: Set<String> = []
    /// The video whose stills are on the page.
    @State private var looking: MadeSmaller.Video?

    var body: some View {
        HealthPageHeading(desk: desk, icon: "arrow.down.right.and.arrow.up.left", title: "Made Smaller", count: desk.smaller?.videos,
                          meaning: desk.smaller.map { "Smaller copies have freed \(Self.size($0.freed)). The space is yours once the originals are out of the Trash." } ?? "")
        if let trouble = desk.smallerTrouble {
            SettingsNote(trouble)
            Button("Try Again") { Task { await desk.loadSmaller(app) } }
        }
        if let smaller = desk.smaller {
            made(smaller)
            if !smaller.next.isEmpty { next(smaller.next) }
        } else if desk.smallerTrouble == nil {
            SettingsNote("Checking…")
        }
    }

    // MARK: To look at

    @ViewBuilder
    private func made(_ smaller: MadeSmaller) -> some View {
        let recent = smaller.groups(since: Date().addingTimeInterval(-MadeSmaller.week)), all = smaller.groups()
        let shown = showsAll || recent.isEmpty ? all : recent
        SettingsSection(title: showsAll || recent.isEmpty ? "All of them" : "This week") {
            VStack(alignment: .leading, spacing: Theme.Space.sm) {
                HStack(alignment: .firstTextBaseline) {
                    Text("Look at a few before you empty the Trash. If one looks wrong, put its original back from there.")
                        .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: Theme.Space.md)
                    if !recent.isEmpty, recent != all {
                        Button(showsAll ? "Show This Week" : "Show All") { showsAll.toggle() }.settingsLink()
                    }
                }
                .padding(.horizontal, Theme.Space.sm)
                LazyVStack(alignment: .leading, spacing: Theme.Space.xs) {
                    ForEach(shown) { group in
                        if group.isShow { show(group) } else if let film = group.videos.first { row(film, name: film.name) }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func show(_ group: MadeSmaller.Group) -> some View {
        let isOpen = opened.contains(group.id)
        HStack(spacing: Theme.Space.sm) {
            Button { if isOpen { opened.remove(group.id) } else { opened.insert(group.id) } } label: {
                HStack(spacing: Theme.Space.sm) {
                    Image(systemName: isOpen ? "chevron.down" : "chevron.right")
                        .font(Theme.Glyph.md(.semibold)).foregroundStyle(Theme.Palette.textMuted).frame(width: 12)
                    names(group.name, "\(group.videos.count) \(group.videos.count == 1 ? "episode" : "episodes")")
                    Spacer(minLength: Theme.Space.sm)
                    sizes(group.was, group.now)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(isOpen ? "Hide" : "Show") the episodes of \(group.name)")
            Button(isShowing(group) ? "Another" : "Look at One") {
                looking = group.videos.filter { $0 != looking }.randomElement() ?? group.videos.first
            }
            .help("Six pictures from an episode picked at random.")
        }
        .healthCard()
        if isOpen {
            ForEach(group.videos) { row($0, name: $0.title).padding(.leading, Theme.Space.lg) }
        } else if let looking, isShowing(group) {
            VStack(alignment: .leading, spacing: Theme.Space.sm) {
                Text(looking.title).font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                VideoStills(app: app, video: looking).id(looking.id)
            }
            .healthCard()
        }
    }

    private func isShowing(_ group: MadeSmaller.Group) -> Bool { looking.map(group.videos.contains) ?? false }

    private func row(_ video: MadeSmaller.Video, name: String) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            HStack(spacing: Theme.Space.sm) {
                names(name, nil).help(video.path)
                Spacer(minLength: Theme.Space.sm)
                sizes(video.was, video.now)
                Button(looking == video ? "Close" : "Look") { looking = looking == video ? nil : video }
                Menu {
                    Button("Open Its Page") { NotificationCenter.default.post(name: .openDetail, object: video.id) }
                    Button("Show in Finder") {
                        NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: video.path, isDirectory: false)])
                    }
                } label: {
                    Image(systemName: "ellipsis").font(Theme.Glyph.md(.semibold))
                }
                .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                .accessibilityLabel("More for \(name)")
            }
            if looking == video { VideoStills(app: app, video: video) }
        }
        .healthCard()
    }

    // MARK: Next

    private func next(_ titles: [MadeSmaller.Next]) -> some View {
        SettingsSection(title: "Likely to free the most next") {
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                Text("An estimate, from how your own videos came out. Testing one first tells you more.")
                    .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                    .padding(.horizontal, Theme.Space.sm).padding(.bottom, Theme.Space.xs)
                ForEach(titles) { title in
                    HealthLine(icon: title.type == "Series" ? "tv" : "film", title: title.name,
                               caption: (title.type == "Series" ? "\(title.files) \(title.files == 1 ? "episode" : "episodes"), " : "") + Self.size(title.bytes) + " now",
                               figure: "about " + Self.size(title.frees)) {
                        NotificationCenter.default.post(name: .openDetail, object: title.id)
                    }
                }
            }
        }
    }

    // MARK: Parts

    private func names(_ name: String, _ detail: String?) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(name).font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary).lineLimit(1).truncationMode(.middle)
            if let detail { Text(detail).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted) }
        }
    }

    private func sizes(_ was: Int64, _ now: Int64) -> some View {
        Text("\(Self.size(was)) to \(Self.size(now))")
            .font(Theme.Font.caption).monospacedDigit().foregroundStyle(Theme.Palette.textSecondary)
    }

    static func size(_ bytes: Int64) -> String { ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file) }
}

/// Six pictures out of a video, large enough to judge it by. In memory only, and what was
/// watched of it is left as it is.
private struct VideoStills: View {
    let app: AppModel
    let video: MadeSmaller.Video
    @State private var stills: [(at: Double, picture: CGImage)] = []
    @State private var isDone = false

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: Theme.Space.sm), count: 2), spacing: Theme.Space.sm) {
                ForEach(stills, id: \.at) { still in
                    Image(decorative: still.picture, scale: 1).resizable().aspectRatio(contentMode: .fit)
                        .overlay(alignment: .bottomTrailing) {
                            Text(Timecode.string(still.at)).font(Theme.Font.caption).monospacedDigit()
                                .foregroundStyle(Theme.Palette.onArtworkText)
                                .padding(.horizontal, Theme.Space.xs).background(Theme.Palette.onArtworkStrong)
                        }
                        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
                }
            }
            if !isDone {
                SettingsNote(app.isPresentingMedia ? "Waiting until nothing plays." : "Reading the video…")
            } else if stills.isEmpty {
                SettingsNote("Could not read this video. Is its drive connected?")
            }
        }
        .task {
            for time in FileLook.stillTimes(seconds: video.seconds) {
                _ = await PlayerFirst.holdWhilePlaying({ app.isPresentingMedia })
                guard !Task.isCancelled else { return }
                if let picture = await FileLooks.shared.still(of: URL(fileURLWithPath: video.path, isDirectory: false), at: time, width: 960),
                   !Task.isCancelled { stills.append((time, picture)) }
            }
            if !Task.isCancelled { isDone = true }
        }
    }
}

private extension View {
    func healthCard() -> some View {
        frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, Theme.Space.md)
            .padding(.vertical, Theme.Space.sm)
            .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
    }
}
