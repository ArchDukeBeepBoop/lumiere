import AppKit
import LumiereKit

/// A page in the Music library: an album, an artist or a genre.
struct MusicPlace: Equatable {
    let id: String
    let name: String
    let kind: JellyfinItem.ItemType
}

/// What music needs of the rest of the app: plays counted, radio, the queue
/// kept between launches, and the way from a song to its album or artist.
extension AppModel {
    private static let queueKey = "musicQueue"

    /// Called from `init`, so it holds before a server is reachable.
    /// `[weak self]` because the model is a stored property of this one.
    func adoptMusicPlayback() {
        music.onPlaybackStateChange = { [weak self] in self?.playbackStateChanged() }
        music.onSongHeard = { [weak self] song in
            guard Preference.countsMusicPlays.value, let client = self?.client else { return }
            // Quiet on failure: a play missed while offline only nudges a ranking.
            Task { try? await client.markPlayed(itemId: song.id, played: true) }
        }
        music.onChange = { [weak self] in
            self?.keepMusicQueue()
            MusicNowPlaying.shared.update()
        }
        music.onTrouble = { [weak self] message in self?.report(message) }
        music.loudnessOf = { [weak self] id in await self?.client?.loudness(itemId: id) }
        music.moreLike = { [weak self] song, ids in
            guard let self, let repository = self.repository, let library = self.musicLibrary else { return [] }
            return (try? await repository.musicRadio(.item(song.id), libraryId: library.id, excluding: ids, limit: 20)) ?? []
        }
        NotificationCenter.default.addObserver(
            forName: NSApplication.willTerminateNotification, object: nil, queue: .main
        ) { [weak self] _ in
            // Only a queue there is: one not brought back yet, with the server
            // away at launch, must not be forgotten for it.
            MainActor.assumeIsolated { if self?.music.hasQueue == true { self?.keepMusicQueue() } }
        }
    }

    /// The library music is in, out of those on screen in this room.
    var musicLibrary: LibraryRecord? { visibleLibraries.first { $0.collectionType == "music" } }

    /// Plays a station, or says why it can't.
    func playRadio(_ station: MusicStation, named name: String) async {
        guard let repository, let library = musicLibrary else { return }
        do {
            var songs = try await repository.musicRadio(station, libraryId: library.id)
            // A song's own station starts with the song.
            if case .item(let id) = station, let seed = try? await repository.songs(ids: [id]).first {
                songs.insert(seed, at: 0)
            }
            guard !songs.isEmpty else { return report("Not enough music here for \(name) yet.") }
            if music.isShuffled { music.toggleShuffle() }
            music.play(songs)
        } catch {
            report(ConnectionState.message(for: error))
        }
    }

    /// Opens an album or artist from anywhere: the bar, the full player.
    func openMusic(_ place: MusicPlace) {
        guard let library = musicLibrary else { return }
        music.isFullscreen = false
        music.destination = place
        pendingRoute = .library(id: library.id, name: library.name)
    }

    func openAlbum(of song: LibraryEntry) {
        guard let id = song.item.parentId, let name = song.item.album else { return }
        openMusic(MusicPlace(id: id, name: name, kind: .musicAlbum))
    }

    func openArtist(named name: String) async {
        guard let repository, let library = musicLibrary else { return }
        do {
            guard let artist = try await repository.musicArtist(named: name, libraryId: library.id) else {
                return report("\(name) has no page of their own.")
            }
            openMusic(MusicPlace(id: artist.id, name: artist.name, kind: .musicArtist))
        } catch {
            report(ConnectionState.message(for: error))
        }
    }

    func isStarred(_ song: LibraryEntry) -> Bool {
        music.stars[song.id] ?? song.userData?.isFavorite ?? false
    }

    /// Shown at once, and put back if the server refuses.
    func toggleStar(_ song: LibraryEntry) {
        guard let repository else { return }
        let wanted = !isStarred(song)
        music.stars[song.id] = wanted
        Task {
            guard await !repository.setFavorite(itemId: song.id, favorite: wanted) else { return }
            music.stars[song.id] = !wanted
            report("The server didn't save that favourite.")
        }
    }

    /// Closes the player wherever it is showing: the song stops, the queue
    /// empties, and the next launch does not bring it back.
    func closeMusic() {
        music.isFullscreen = false
        music.clear()
        MusicMiniPlayer.shared.expand()
        UserDefaults.standard.removeObject(forKey: Self.queueKey)
    }

    /// Music started in the room ends with it, before Control Center may name
    /// things again. Told by what was queued on the way in: songs are never
    /// synced, so none of them knows its own library.
    func stopRoomMusic() {
        if hasRoomMusic { music.clear() }
    }

    /// Whether anything was queued since the way in.
    var hasRoomMusic: Bool { !Set(music.queue.map(\.id)).isSubset(of: music.beforeRoom) }

    // MARK: - The queue between launches

    /// Ids only, and never from inside the room.
    private func keepMusicQueue() {
        guard !isShowingPrivateLibraries else { return }
        guard Preference.musicRemembersQueue.value, let memory = music.memory,
              let data = try? JSONEncoder().encode(memory) else {
            return UserDefaults.standard.removeObject(forKey: Self.queueKey)
        }
        UserDefaults.standard.set(data, forKey: Self.queueKey)
    }

    func restoreMusicQueue() async {
        if let pipeline = imagePipeline {
            MusicNowPlaying.shared.attach(music, pipeline: pipeline, serverURL: serverURL)
        }
        guard Preference.musicRemembersQueue.value, !music.hasQueue, let repository,
              let data = UserDefaults.standard.data(forKey: Self.queueKey),
              let memory = try? JSONDecoder().decode(MusicQueueMemory.self, from: data),
              let songs = try? await repository.songs(ids: memory.ids),
              let kept = memory.restored(from: songs, id: \.id) else { return }
        music.restore(kept.songs, index: kept.index, position: memory.position)
    }
}
