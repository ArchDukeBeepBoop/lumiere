import SwiftUI
import LumiereKit

/// What is ready to watch: what to go on with, then shows and films on their libraries' own cards.
extension DownloadedView {

    func goingOn(_ entries: [LibraryEntry]) -> some View {
        ProgressShelf(row: .resume, title: "Continue Watching", entries: entries, serverURL: serverURL, pipeline: pipeline,
                      onPlay: { app.nowPlayingItemId = $0 }, metadata: { actions(for: $0) })
            // The shelf keeps a page's margin of its own.
            .padding(.horizontal, -Theme.Space.shelfInset)
    }

    func showCards(_ held: [DownloadedGroups.Show]) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            sectionTitle("Shows")
            LazyVGrid(columns: wide, alignment: .leading, spacing: Theme.Space.xl) {
                ForEach(held) { show in
                    // Its card needs the show itself; until that is read, its first episode stands in.
                    if let entry = shows[show.id] ?? show.episodes.first {
                        Button { openShow = openShow == show.id ? nil : show.id } label: {
                            under(show.line, isOpen: openShow == show.id) { card(entry) }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            if let show = held.first(where: { $0.id == openShow }) { open(show) }
        }
    }

    func filmCards(_ films: [LibraryEntry]) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            sectionTitle("Films")
            LazyVGrid(columns: wide, alignment: .leading, spacing: Theme.Space.xl) {
                ForEach(films) { film in
                    NavigationLink(value: DetailRoute.forEntry(film)) { card(film) }.buttonStyle(.plain)
                }
            }
        }
    }

    private func under(_ line: String, isOpen: Bool, @ViewBuilder card: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.xs) {
            card()
            Text(line)
                .font(Theme.Font.caption)
                .foregroundStyle(isOpen ? Theme.Palette.textPrimary : Theme.Palette.textSecondary)
        }
        .accessibilityAddTraits(isOpen ? .isSelected : [])
    }

    @ViewBuilder
    private func card(_ entry: LibraryEntry) -> some View {
        let style = CardStyle.style(for: entry.item, isAnime: entry.item.libraryId.map(animeLibraryIds.contains) ?? false, stored: storedStyles)
        if style == .poster {
            PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline, width: Theme.Art.shelfPosterWidth, metadata: actions(for: entry))
        } else {
            StyledCard(entry: entry, style: style, serverURL: serverURL, pipeline: pipeline, metadata: actions(for: entry))
        }
    }

    /// A show's episodes that are here, and how many more are to follow by themselves.
    private func open(_ show: DownloadedGroups.Show) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            HStack(spacing: Theme.Space.md) {
                Text(show.name).font(Theme.Font.cardTitle).foregroundStyle(Theme.Palette.textPrimary)
                Spacer(minLength: Theme.Space.md)
                if let entry = shows[show.id] {
                    Picker("Keep ready", selection: Binding(
                        get: { _ = keptShows; return KeptShows.count(show.id) },
                        set: { count in Task { await app.keepReady(entry, count) } }
                    )) {
                        ForEach(KeptShow.counts, id: \.self) { Text($0 == 0 ? "Off" : "Next \($0)").tag($0) }
                    }
                    .fixedSize()
                    .help("The next unwatched episodes come by themselves, and go once you've watched them.")
                    NavigationLink("All Episodes", value: DetailRoute.forEntry(entry))
                }
            }
            LazyVGrid(columns: columns, alignment: .leading, spacing: Theme.Space.xl) {
                ForEach(show.episodes) { entry in
                    NavigationLink(value: DetailRoute.forEntry(entry)) {
                        PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline, metadata: actions(for: entry))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(Theme.Space.lg)
        .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.card, style: .continuous))
    }

    /// Files moved or cleared away by something else. Counted, not named: some may be another room's.
    func missingNotice(_ ids: [String]) -> some View {
        HStack(spacing: Theme.Space.md) {
            VStack(alignment: .leading, spacing: 2) {
                Text(ids.count == 1 ? "One download is no longer on this Mac" : "\(ids.count) downloads are no longer on this Mac")
                    .font(Theme.Font.cardTitle).foregroundStyle(Theme.Palette.textPrimary)
                Text(ids.count == 1 ? "Its file was removed outside Lumiere." : "Their files were removed outside Lumiere.")
                    .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary)
            }
            Spacer(minLength: Theme.Space.md)
            Button("Download Again") { Task { await app.fetchAgain(ids) } }
            Button("Forget") { Task { for id in ids { await app.removeDownload(itemId: id) } } }
        }
        .padding(Theme.Space.md)
        .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.card, style: .continuous))
    }

    /// With nothing saved: the shows under way that could be kept here from now on.
    var readyOffers: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            Text("Keep a Show Ready").font(Theme.Font.cardTitle).foregroundStyle(Theme.Palette.textPrimary)
            ForEach(underWay) { show in
                HStack {
                    Text(show.item.name).font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary).lineLimit(1)
                    Spacer(minLength: Theme.Space.md)
                    Button("Keep Next 3") { Task { await app.keepReady(show, 3) } }
                }
            }
        }
        .frame(maxWidth: 420)
        .padding(.top, Theme.Space.xl)
    }

    @ViewBuilder
    func sheet(_ which: Sheet) -> some View {
        let saved = groups?.saved ?? []
        switch which {
        case .trip:
            TripSheet(repository: repository, pipeline: pipeline, serverURL: serverURL, app: app, here: saved.map(\.entry),
                      room: max(0, (freeBytes ?? 0) - DownloadSpace.reserveBytes), close: { sheet = nil })
        case .room:
            MakeRoomSheet(clearing: DownloadClearing(saved: saved), pipeline: pipeline, serverURL: serverURL, app: app, close: { sheet = nil })
        }
    }
}

/// In a show's menu: how many of its next episodes are always on this Mac.
struct KeepReadyMenu: View {
    let id: String
    let keep: (Int) async -> Void

    var body: some View {
        Picker("Keep Episodes Ready", selection: Binding(
            get: { KeptShows.count(id) }, set: { count in Task { await keep(count) } }
        )) {
            ForEach(KeptShow.counts, id: \.self) { Text($0 == 0 ? "Off" : "Next \($0) Episodes").tag($0) }
        }
        .pickerStyle(.menu)
    }
}
