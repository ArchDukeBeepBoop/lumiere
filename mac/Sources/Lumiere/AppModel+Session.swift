import Foundation
import LumiereKit

/// Ending a session and starting one.
///
/// Split out of AppModel.swift for the 300-line rule. Kept together because they are
/// two halves of one fact: everything `attach` builds — database, repository, image
/// pipeline, downloads, the music player's credentials — `signOut` has to take back
/// apart, and a thing added to one and forgotten in the other is another account's
/// data surviving into the next session.
@MainActor
extension AppModel {

    /// What the last sign-out is still taking apart. The next sign-in waits for it, or the
    /// wipe would take the new account's rows.
    @MainActor private enum Ending { static var task: Task<Void, Never>? }

    func signOut() async {
        SessionStore.clear()
        closeFilm()
        closeMusic()
        // Nothing to rebuild for.
        homeModel = nil
        await leaveRoom()
        forgetSyncPlaces()
        // Best effort: with the server out of reach, its 90 idle days end it.
        if let client { Task { try? await client.endOwnSignIn() } }
        let old = (database: database, downloads: downloads, prefetcher: prefetcher,
                   pipeline: imagePipeline, sync: syncTask)
        cancelSync()
        cancelAutoSync()
        // It holds the old client through the repository and would keep probing a server
        // this session no longer has any business asking about.
        cancelReconnectWatch()
        privateListTask?.cancel()
        libraryChangeTask?.cancel()
        libraryChangeTask = nil
        connection = .unknown
        justReconnected = false
        reconnectAttempts = 0
        isPrivateListUnknown = false
        client = nil
        repository = nil
        imagePipeline = nil
        setTransfers(downloads: nil, prefetcher: nil)
        downloadRecords = []
        missingDownloads = []
        UserDefaults.standard.removeObject(forKey: KeptShows.storageKey)
        database = nil
        libraries = []

        // Another account's items must never survive into the next session.
        Ending.task = Task {
            // Stopped before the database goes, not after: each holds the old client and
            // would keep writing rows into a database being wiped.
            await old.downloads?.endAll()
            await old.prefetcher?.cancel()
            await old.sync?.value
            do { try await old.database?.reset() } catch {
                Diagnostics.log("[session] the local copy could not be cleared: \(error)")
                startupError = "This Mac's copy of the library could not be cleared. \(error.localizedDescription)"
            }
            await old.pipeline?.clearAll()
        }
    }

    // MARK: - Wiring

    /// Not private: `signOut` and `attach` live in AppModel+Session.swift, and Swift's
    /// `private` is file-scoped, so `restoreSession` over in AppModel.swift could not
    /// see it. Internal to this module, not to the app.
    func attach(_ client: JellyfinClient) async {
        await Ending.task?.value
        self.client = client
        // Artwork requests need the same auth header as the API; Jellyfin rejects
        // unauthenticated image requests on most configurations. Snapshotting the
        // header here is safe because a new token always arrives as a new client,
        // which re-attaches.
        let headers = await client.streamingHeaders
        do {
            let database = try LibraryDatabase(url: try LibraryDatabase.defaultURL())
            self.database = database
            let repository = LibraryRepository(database: database, client: client)
            self.repository = repository
            await repository.announceWatchStateChanges()
            let pipeline = try ImagePipeline(headers: headers)
            self.imagePipeline = pipeline
            await forgetOldRoomPictures(pipeline)
            setTransfers(
                downloads: try DownloadManager(database: database, client: client),
                prefetcher: ArtworkPrefetcher(
                    pipeline: pipeline, serverURL: client.session.serverURL
                )
            )
            // AVPlayer fetches audio outside this client's URLSession, so it needs
            // the token itself rather than the auth header everything else uses.
            music.configure(
                serverURL: client.session.serverURL,
                deviceId: client.session.deviceId,
                token: await client.accessToken
            )
            await refreshDownloads()
        } catch {
            startupError = "Couldn't open the local library cache. \(error.localizedDescription)"
        }
    }
}
