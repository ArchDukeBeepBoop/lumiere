import Foundation
import LumiereKit

/// What follows a session, whether it was restored or has just been signed in to. One
/// path: a fresh sign-in had its own, and never closed the private room by itself.
@MainActor
extension AppModel {

    func signedIn(_ client: JellyfinClient) async {
        homeDidLoad = false
        await attach(client)
        await openLibrary()
    }

    func openLibrary() async {
        guard let client else { return }
        Task { if let warning = await ServerCompatibility.check(client.session.serverURL) { report(warning) } }
        // Before anything is read. A private library that is filtered out one query
        // too late has already been on screen.
        await launchStep("privacy") { await self.applyPrivacy() }
        launchStatus = "Reading your library"
        await launchStep("reading the libraries") { await self.loadCachedLibraries() }
        if libraries.isEmpty {
            launchStatus = "Building your library for the first time"
            // The pages fill while the first read runs.
            startLibraryChangeListener()
        }
        await launchStep("launch jobs") { await self.applyLaunchJobs() }
        // Before the sync, which would otherwise pull the server's watch state down
        // over anything watched while it was away. See `AppModel+Outbox`.
        await launchStep("sending what was watched offline") { await self.flushPlaybackOutbox() }
        watchRoomIdle()
        // The rest after the home screen has its content: both want the repository at
        // this moment and only one is being looked at. See `AppModel+Foreground`.
        if !libraries.isEmpty { await waitForHomeLoad() }
        await catchUpAtLaunch()
        await restoreMusicQueue()
        await topUpKept()
        if libraryChangeTask == nil { startLibraryChangeListener() }
    }
}
