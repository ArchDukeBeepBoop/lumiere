import SwiftUI
import LumiereKit

/// What the browser shows: a spinner, an explanation, a wall of covers, or a list.
///
/// Split from ServerBrowserView.swift for the project's 300-line rule.
extension ServerBrowserView {

    @ViewBuilder
    var content: some View {
        if isLoading {
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if loadFailed {
            // Distinct from empty on purpose: nothing here is cached, so an
            // unreachable server means "we could not ask", not "there is nothing".
            //
            // Two wordings, because the app now knows which case it is in. When it
            // is already in offline mode the request was never sent, and saying
            // "couldn't reach the server" would imply it tried and something went
            // wrong just now — it did not, and there is a reconnect probe running
            // that will bring this screen back on its own.
            if app?.isOffline == true {
                EmptyStateView(reason: .empty(
                    icon: "wifi.slash",
                    title: "Not available offline",
                    detail: "Music and playlists are read from the server as you browse "
                          + "rather than cached, so there is nothing to show until it is "
                          + "back. This will fill in when it reconnects."
                ))
            } else {
                EmptyStateView(reason: .empty(
                    icon: "wifi.exclamationmark",
                    title: "Couldn't reach the server",
                    detail: "Music and playlists are read live rather than cached, so this "
                          + "needs the server awake."
                ))
            }
        } else if isMusicPage {
            musicPage
        } else if showsScopePicker, scope == .genres {
            // Genres as artwork cards, each pictured by one of its albums.
            MusicGenreGrid(repository: repository, libraryId: libraryId, serverURL: serverURL,
                           pipeline: pipeline,
                           onOpen: { path.append((id: $0.name, name: $0.name, kind: .musicGenre)) })
        } else if entries.isEmpty, !appliedFilter.isEmpty {
            EmptyStateView(reason: .empty(
                icon: "magnifyingglass", title: "Nothing matches",
                detail: "No \(scope.title.lowercased()) here have “\(appliedFilter)” in their name."
            ))
        } else if entries.isEmpty {
            EmptyStateView(reason: .empty(
                icon: "music.note.list",
                title: "No music here",
                detail: "This library has nothing in it yet. Music appears as "
                      + "your server finishes scanning it."
            ))
        } else if usesTileGrid {
            // Albums and artists are recognised by their covers, so they get a wall
            // of square tiles rather than a column of names.
            MusicTileGrid(entries: entries, context: musicContext,
                          onReachedEnd: { await loadMoreIfNeeded(currentItem: $0) }) {
                if appliedFilter.isEmpty {
                    if scope == .albums { TopAlbumsRow(context: musicContext) } else { TopArtistsRow(context: musicContext) }
                }
            }
            .keepsPlace(placeKey, recording: appliedFilter.isEmpty)
        } else {
            // A reader wraps the list so the alphabet rail has something to scroll.
            ScrollViewReader { proxy in
                ScrollView {
                        LazyVStack(spacing: 0, pinnedViews: [.sectionHeaders]) {
                            Section {
                            ForEach(rows) { item in
                                switch item {
                                case .item(let entry):
                                    selectable(entry)
                                        .id(entry.id)
                                        .task { await loadMoreIfNeeded(currentItem: entry) }
                                    Divider().padding(.leading, 68)
                                case .series(let id, let name, let episodes):
                                    seriesRow(id: id, name: name, episodes: episodes)
                                    Divider().padding(.leading, 68)
                                    if expandedSeries.contains(id) {
                                        ForEach(episodes) { episode in
                                            menued(row(episode, indented: true), for: episode)
                                            Divider().padding(.leading, 96)
                                        }
                                    }
                                }
                            }
                            } header: {
                                // Pinned, so the column names stay above the tracks
                                // they name however far the list is scrolled — the
                                // header is only useful while you can still see rows.
                                trackColumnHeader
                                    .background(Theme.Palette.canvas)
                            }
                        }
                    .padding(.vertical, Theme.Space.sm)

                    if entries.count < total {
                        ProgressView()
                            .controlSize(.small)
                            .padding(.vertical, Theme.Space.lg)
                    }
                }
                .keepsPlace(placeKey, order: "\(trackSort)\(trackSortAscending)", recording: appliedFilter.isEmpty)
                // Overlaid: a track list must not become narrower the moment it
                // grows past thirty rows.
                .overlay(alignment: .trailing) {
                    // Every list here, not only tracks: an artist wall and a
                    // playlist of four hundred rows are just as long.
                    // Only in name order: a rail cannot point into a list sorted by
                    // album or by length. See `TrackSort.supportsAlphabetRail`.
                    if entries.count > 30, trackSort.supportsAlphabetRail {
                        AlphabetRail(
                            destinations: railDestinations,
                            proxy: proxy,
                            prepare: { await loadThrough(letter: $0) }
                        )
                    }
                }
            }
        }
    }

    var placeKey: String { "server:\(currentId):\(scope)" }
}
