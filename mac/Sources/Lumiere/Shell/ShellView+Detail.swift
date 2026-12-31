import SwiftUI
import LumiereKit

/// The destination every poster in the app pushes to.
///
/// One page rather than one per section, which is why it sits here rather than in
/// any of them: a film reached from a shelf, a search result and a collection are
/// the same page, and the navigation stack is shared so the back path is a single
/// history rather than one per tab.
///
/// Split from ShellView.swift for the project's 300-line limit.
extension ShellView {

    /// Opens an id that arrived without its entry: Return on a cover, the Dock
    /// menu, the widget, Shuffle's Open. Goes through `DetailRoute.forEntry` like
    /// a click does, so an episode opens its show with that episode chosen. The
    /// bare id opened a page with no seasons and no show around it.
    func openDetail(id: String) async {
        var route = DetailRoute(itemId: id)
        if let repository = app.repository, let entry = try? await repository.entry(id: id) {
            route = .forEntry(entry)
        }
        path.append(route)
    }

    /// An id from outside Lumiere: the widget's, or a link anyone may have written. With
    /// the room closed it opens nothing of the room's.
    func openLinked(id: String) async {
        if !app.isShowingPrivateLibraries, await app.repository?.isPrivateTitle(id) != false {
            app.report("Lumiere can't open that title from a link.")
            return
        }
        await openDetail(id: id)
    }

    @ViewBuilder
    func detailPage(for route: DetailRoute) -> some View {
        if let repository = app.repository,
           let pipeline = app.imagePipeline,
           let serverURL = app.serverURL {
            DetailView(
                itemId: route.itemId,
                focusEpisodeId: route.focusEpisodeId,
                repository: repository,
                pipeline: pipeline,
                serverURL: serverURL,
                capabilities: app.capabilities,
                serverName: app.client?.session.serverName ?? "Library",
                onPlay: { app.nowPlayingItemId = $0 },
                app: app
            )
        }
    }

    /// A genre card's destination. Same shape as `detailPage(for:)` and for the
    /// same reason: the three services it needs only exist once the cache is open
    /// and the server has been reached, and a `navigationDestination` cannot be
    /// conditional on that.
    @ViewBuilder
    func historyPage() -> some View {
        if let repository = app.repository { HistoryView(repository: repository, app: app) }
    }

    @ViewBuilder
    func tagPage(for route: TagRoute) -> some View {
        if let repository = app.repository, let pipeline = app.imagePipeline, let serverURL = app.serverURL {
            TagBrowseView(tag: route.name, repository: repository, pipeline: pipeline, serverURL: serverURL)
        }
    }

    @ViewBuilder
    func genrePage(for route: GenreRoute) -> some View {
        if let repository = app.repository,
           let pipeline = app.imagePipeline,
           let serverURL = app.serverURL {
            GenreBrowseView(
                genre: route.name,
                isStudio: route.isStudio,
                repository: repository,
                pipeline: pipeline,
                serverURL: serverURL
            )
        }
    }

    /// Everything started and not finished. See `ResumeBrowseView`.
    @ViewBuilder
    func resumePage(_ route: ResumeRoute) -> some View {
        Group {
            if let repository = app.repository,
               let pipeline = app.imagePipeline,
               let serverURL = app.serverURL {
                ResumeBrowseView(
                    shelf: route.shelf,
                    repository: repository, pipeline: pipeline, serverURL: serverURL
                )
            }
        }
    }

    @ViewBuilder
    var roomCollectionsPage: some View {
        if let repository = app.repository,
           let pipeline = app.imagePipeline,
           let serverURL = app.serverURL {
            RoomCollectionsView(repository: repository, pipeline: pipeline, serverURL: serverURL)
        }
    }

    /// Everything with an episode waiting. See `NextUpBrowseView`.
    @ViewBuilder
    var nextUpPage: some View {
        if let repository = app.repository,
           let pipeline = app.imagePipeline,
           let serverURL = app.serverURL {
            NextUpBrowseView(
                repository: repository, pipeline: pipeline, serverURL: serverURL
            )
        }
    }

    /// The fifty most recent additions to one library.
    @ViewBuilder
    func latestPage(for route: LatestRoute) -> some View {
        if let repository = app.repository,
           let pipeline = app.imagePipeline,
           let serverURL = app.serverURL {
            LatestBrowseView(
                libraryId: route.libraryId,
                libraryName: route.libraryName,
                repository: repository,
                pipeline: pipeline,
                serverURL: serverURL
            )
        }
    }

    /// A cast member's destination. Same three services, same reason as above.
    @ViewBuilder
    func personPage(for route: PersonRoute) -> some View {
        if let repository = app.repository,
           let pipeline = app.imagePipeline,
           let serverURL = app.serverURL {
            PersonView(
                route: route,
                repository: repository,
                pipeline: pipeline,
                serverURL: serverURL
            )
        }
    }

    /// One of the private room's playlists, in the same browser as Playlists.
    @ViewBuilder
    func roomPlaylistPage(_ route: RoomPlaylistRoute) -> some View {
        if let repository = app.repository, let pipeline = app.imagePipeline, let serverURL = app.serverURL {
            ServerBrowserView(
                libraryId: route.id, title: route.name, repository: repository, pipeline: pipeline,
                serverURL: serverURL, onPlay: { app.nowPlayingItemId = $0 },
                onPlayAudio: { entries, index in app.music.play(entries, startingAt: index) },
                collectionType: "playlists", app: app
            )
            .id(route.id)
        }
    }
}
