import Foundation
import AVFoundation
import Combine
import LumiereKit

/// The AVFoundation half of the music player: building the queue, observing it, and
/// advancing at the end of a track.
///
/// Split from MusicPlayerModel.swift so the transport logic above stays readable as
/// transport logic, and to keep both files under the project's 300-line limit.
extension MusicPlayerModel {

    /// How far ahead the queue is stocked.
    ///
    /// Gapless needs the *next* item prepared while the current one plays; it does
    /// not need the whole album. Loading everything was what made pressing play on a
    /// track feel slow — a 500-song Tracks view built 500 `AVPlayerItem`s up front,
    /// each starting its own asset load, before a note came out. Four is enough to
    /// stay seamless across a track change with a slow refill.
    private static var lookahead: Int { 4 }

    /// Rebuilds the underlying player from `index`.
    ///
    /// `AVQueuePlayer` with a small window is what keeps playback gapless: it
    /// prepares the next item while the current one is still going. Handing it one
    /// item at a time and appending on `didPlayToEndTime` cannot be gapless by
    /// construction — the next file only begins buffering after the previous has
    /// ended, and on a continuous album that gap is audible.
    func rebuildPlayer(startingAt index: Int) {
        teardown()

        guard let items = makeItems(from: index, count: Self.lookahead), !items.isEmpty else {
            return
        }
        loadedThrough = index + items.count - 1

        let player = AVQueuePlayer(items: items)
        player.volume = effectiveGain
        // Start now rather than buffering ahead first. The default waits until it
        // believes it can play through without stalling, which on a LAN server adds
        // a beat of silence to every single track for a stall that was never going
        // to happen.
        player.automaticallyWaitsToMinimizeStalling = false
        self.player = player
        unheardFrom = index

        observe(player)
        position = 0
        duration = 0
        songChanged()
    }

    /// Builds up to `count` player items starting at `index`.
    func makeItems(from index: Int, count: Int) -> [AVPlayerItem]? {
        guard let serverURL, let deviceId, let token else { return nil }
        guard queue.indices.contains(index) else { return [] }

        let upper = min(index + count, queue.count)
        let items: [AVPlayerItem] = queue[index..<upper].compactMap { entry in
            guard let url = StreamBuilder.audioStreamURL(
                serverURL: serverURL, itemId: entry.id, deviceId: deviceId
            ) else { return nil }
            // Header, not query string — the same way the video engine authenticates.
            // See `StreamBuilder.audioStreamURL`.
            let asset = AVURLAsset(
                url: url,
                options: ["AVURLAssetHTTPHeaderFieldsKey": ["X-Emby-Token": token]]
            )
            let item = AVPlayerItem(asset: asset)
            itemSongs[ObjectIdentifier(item)] = entry.id
            return item
        }
        return items
    }

    /// Tops the window back up as playback moves through it, so the queue never runs
    /// dry mid-album without ever holding the whole thing.
    func refillLookahead() {
        guard let player, loadedThrough < queue.count - 1 else { return }
        let next = loadedThrough + 1
        guard let items = makeItems(from: next, count: Self.lookahead - player.items().count),
              !items.isEmpty
        else { return }

        for item in items where player.canInsert(item, after: player.items().last) {
            player.insert(item, after: player.items().last)
        }
        loadedThrough = next + items.count - 1
    }

    private func observe(_ player: AVQueuePlayer) {
        // Four times a second: enough for a scrubber to look continuous, few enough
        // that it is not redrawing the whole bar on every frame.
        timeObserver = player.addPeriodicTimeObserver(
            forInterval: CMTime(seconds: 0.25, preferredTimescale: 600),
            queue: .main
        ) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self else { return }
                self.position = time.seconds
                if time.seconds > 0, self.unheardFrom != nil || self.skipped != nil { self.soundHeard() }
                self.tick(at: time.seconds)
                if let item = player.currentItem {
                    let length = item.duration.seconds
                    if length.isFinite, length > 0 { self.duration = length }
                }
            }
        }

        // Scoped to our own items rather than to every AVPlayerItem in the process:
        // the video player posts this same notification, and without the filter
        // finishing a film would skip the music queue forward.
        //
        // Checked against a property rather than a captured snapshot, because the
        // lookahead window keeps inserting new items after this observer is
        // installed — a set captured here would stop recognising them by the second
        // track. The identifier is extracted outside the isolation block because a
        // Notification is not Sendable and Swift 6 will not let one cross into the
        // actor at all.
        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            let finished = (notification.object as? AVPlayerItem).map(ObjectIdentifier.init)
            guard let finished else { return }
            MainActor.assumeIsolated {
                // The song the queue is at, or `followPlayer` has already moved it on.
                guard let self, let song = self.itemSongs[finished], song == self.current?.id else { return }
                if self.sleep == .endOfSong {
                    self.fallAsleep()
                    // The next song is ready but not started: Play goes on to it.
                    if self.currentIndex < self.queue.count - 1 {
                        self.currentIndex += 1
                        self.rebuildPlayer(startingAt: self.currentIndex)
                    } else {
                        self.rest()
                    }
                    return
                }
                self.advance(automatic: true)
            }
        }

        // On the main queue, so after the end of the song before it was announced.
        itemWatch = player.publisher(for: \.currentItem)
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in MainActor.assumeIsolated { self?.followPlayer() } }
    }

    /// The player goes past a song that will not load, and nothing announces it. So the
    /// queue asks which song the player has.
    private func followPlayer() {
        guard let player else { return }
        guard let item = player.currentItem else { return ranDry() }
        guard item.status != .failed, let song = itemSongs[ObjectIdentifier(item)],
              let index = QueuePlace.moved(to: song, in: queue.map(\.id), from: currentIndex) else { return }
        // A song that was heard is not one that would not load.
        if unheardFrom != nil || position == 0 { skipped = current?.item.name }
        currentIndex = index
        position = 0
        duration = 0
        refillLookahead()
        songChanged()
    }

    /// Nothing is left in the player and no song ended, so the last ones would not load.
    /// Goes on past them once. When nothing has been heard since, the server is likely away,
    /// and asking for the rest of the queue in turn would help nobody.
    private func ranDry() {
        let next = max(loadedThrough, currentIndex) + 1
        if unheardFrom == nil, next < queue.count || repeatMode == .all {
            let name = current?.item.name
            currentIndex = next < queue.count ? next : 0
            rebuildPlayer(startingAt: currentIndex)
            skipped = name
            return resume()
        }
        let nothingPlayed = unheardFrom != nil
        currentIndex = min(unheardFrom ?? currentIndex, max(queue.count - 1, 0))
        rest()
        onTrouble?(nothingPlayed ? "The music would not load, so it was stopped." : "The last song would not load.")
    }

    /// Said once the next song is heard: when none is, the music stops and that is said.
    private func soundHeard() {
        unheardFrom = nil
        guard let name = skipped else { return }
        skipped = nil
        onTrouble?("\(name) would not load, so it was skipped.")
    }

    /// Moves to the next track.
    ///
    /// `automatic` separates "the track ended" from "the user pressed next", which is
    /// the only place repeat-one is allowed to act — otherwise pressing next on a
    /// repeating track would refuse to go anywhere, which reads as a broken button.
    func advance(automatic: Bool) {
        if automatic, repeatMode == .one {
            // Rebuilt, not seeked. AVQueuePlayer dequeues the finished item and
            // advances `currentItem` before the end notification is delivered, so
            // seeking to zero rewound the *next* track — which then played from the
            // start while the mini bar still showed the previous title, and the
            // track that was supposed to repeat was already gone from the queue.
            rebuildPlayer(startingAt: currentIndex)
            resume()
            return
        }

        guard currentIndex < queue.count - 1 else {
            if repeatMode == .all, !queue.isEmpty {
                currentIndex = 0
                rebuildPlayer(startingAt: 0)
                resume()
            } else {
                rest()
            }
            return
        }

        currentIndex += 1
        if automatic {
            // The queue player has already moved itself along, so nothing needs
            // rebuilding — that is the point of keeping a window stocked ahead of it.
            position = 0
            duration = 0
            refillLookahead()
            songChanged()
        } else {
            rebuildPlayer(startingAt: currentIndex)
            resume()
        }
    }

    /// The end of the queue. The finished song has left the player, so it is let
    /// go: Play builds a new one, where it used to press play on nothing.
    func rest() {
        pause()
        teardown()
        seek(to: 0)
    }

    /// Drops everything queued behind the current track and re-stocks the window.
    ///
    /// The point is that the *current* item is left alone: `AVQueuePlayer` lets its
    /// tail be removed without touching what is playing, so reordering the queue
    /// never interrupts audio.
    func restockAfterCurrent() {
        defer { onChange?() }
        guard let player else { return }
        for item in player.items().dropFirst() { player.remove(item) }
        loadedThrough = currentIndex
        refillLookahead()
    }

    func teardown() {
        // Dropped with the player that owned them. An ObjectIdentifier is the
        // object's address and the allocator reuses addresses, so a list that only
        // ever grew would eventually match an AVPlayerItem belonging to the *video*
        // player at a recycled address — and finishing a film would skip the music
        // queue forward, which is the exact cross-contamination this list exists to
        // prevent. Cleared here rather than while restocking, because a track that
        // is finishing right now is already out of `player.items()` and pruning
        // against that would discard the id the end observer is about to look up.
        itemSongs.removeAll()
        itemWatch = nil
        unheardFrom = nil
        skipped = nil
        if let timeObserver { player?.removeTimeObserver(timeObserver) }
        timeObserver = nil
        if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
        endObserver = nil
        player?.pause()
        player = nil
    }
}
