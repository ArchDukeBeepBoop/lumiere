import SwiftUI
import LumiereKit

/// The environment hooks that open the app somewhere other than Home.
///
/// Split out of ShellView.swift, which had reached the project's 300-line limit
/// again once the sidebar's visibility state moved in. Nothing here is product
/// behaviour — it is the only way a headless build shell can reach a screen.
extension ShellView {

    /// `LUMIERE_OPEN=<itemId>` opens straight to an item.
    ///
    /// A verification hook: driving a click needs Accessibility permission, which
    /// a headless build shell does not have, so without this a detail page cannot
    /// be screenshotted at all.
    func openLaunchRoute() {
        Task { await DemoPicture.takeIfAsked(app) }
        let environment = ProcessInfo.processInfo.environment
        // LUMIERE_ROUTE=settings|search opens straight to a section, for the same
        // reason as the other hooks: driving a click needs Accessibility
        // permission a headless build shell does not have.
        switch environment["LUMIERE_ROUTE"] {
        case "settings": route = .settings
        case "search": route = .search
        case "downloaded":
            if DemoFixtures.isEnabled { DemoPicture.pretendDownloads(app) }
            route = .downloaded
        case .some(let value) where value.hasPrefix("library:"):
            // LUMIERE_ROUTE=library:<id> opens a full grid, which is the view the
            // memory audit needs — the home shelves never hold a whole library.
            let id = String(value.dropFirst("library:".count))
            let name = app.libraries.first { $0.id == id }?.name ?? "Library"
            // LUMIERE_FOLDER=/clips/Trips,/clips/Trips/Lakes: that folder of the demo's own library of folders.
            if DemoFixtures.isEnabled, let folders = environment["LUMIERE_FOLDER"] {
                PagePlace.memory.remember(path: folders.split(separator: ",").map {
                    .init(id: "folder-\($0)", name: (String($0) as NSString).lastPathComponent)
                }, library: id)
            }
            route = .library(id: id, name: name)
        case .some(let value) where value.hasPrefix("play:"):
            // LUMIERE_ROUTE=play:<id> starts playback at launch, for checking a
            // player path from a shell — a linked-chapter release, say — where
            // the evidence is a log line rather than a picture.
            let id = String(value.dropFirst("play:".count))
            Task {
                // After the repository is up; the player needs a client.
                for _ in 0..<50 where app.repository == nil {
                    try? await Task.sleep(for: .milliseconds(200))
                }
                app.nowPlayingItemId = id
            }
        default: break
        }
        if let itemId = environment["LUMIERE_OPEN"], !itemId.isEmpty {
            path.append(DetailRoute(itemId: itemId))
        }
        // LUMIERE_JUMP=<itemId> chooses "Show in Folder View" for a title of the demo.
        if DemoFixtures.isEnabled, let itemId = environment["LUMIERE_JUMP"] {
            Task {
                while app.visibleLibraries.isEmpty || app.repository == nil { try? await Task.sleep(for: .milliseconds(200)) }
                if let item = try? await app.repository?.entry(id: itemId)?.item { app.showInFolderView(item)?() }
            }
        }
        // LUMIERE_PLAY=<itemId> opens the player, for the same reason.
        if let itemId = environment["LUMIERE_PLAY"], !itemId.isEmpty {
            app.nowPlayingItemId = itemId
        }
    }

    /// The server found unreachable at launch: open on On This Computer, where
    /// everything works, rather than a Home that can only show the cache. Once
    /// per launch, and only while nobody has gone anywhere yet.
    func openComputerIfOffline(was: ConnectionState, now: ConnectionState) {
        guard was == .unknown, now.isOffline, !Self.launchRouteDecided,
              route == .home, path.isEmpty, Preference.opensComputerWhenOffline.value
        else { Self.launchRouteDecided = true; return }
        Self.launchRouteDecided = true
        route = .computer
    }

    @MainActor static var launchRouteDecided = false
}

// MARK: - Back

extension ShellView {
    var canGoBack: Bool { BackTrail.shared.canGoBack(pagesOpen: path.count) }

    func goBack() {
        BackTrail.shared.goBack(pagesOpen: path.count) { path.removeLast() }
    }
}
