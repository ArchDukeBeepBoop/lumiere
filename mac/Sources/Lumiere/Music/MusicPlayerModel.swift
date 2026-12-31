import Foundation
import Observation
import AVFoundation
import Combine
import LumiereKit

/// The music player: a queue that outlives whatever screen you are on.
///
/// Deliberately not the video engine. `PlayerEngine` exists to answer questions
/// music never asks — which container, whether to burn in subtitles, whether the
/// GPU can take this HDR profile — and it owns the whole window while it plays.
/// Music is the opposite: one stream, no chrome, and it has to keep going while you
/// browse somewhere else entirely.
///
/// `AVQueuePlayer` holding every remaining track is what makes it gapless. Feeding
/// items one at a time on `didPlayToEndTime` cannot be: the next file only starts
/// buffering once the previous one has already stopped, which is audible between
/// tracks of a continuous album. The cost is that any jump, shuffle or reorder
/// rebuilds the queue, which is cheap and happens while nothing is playing anyway.
@MainActor
@Observable
final class MusicPlayerModel {

    enum RepeatMode: String, CaseIterable {
        case off, all, one

        var icon: String {
            switch self {
            case .off, .all: return "repeat"
            case .one: return "repeat.1"
            }
        }
    }

    // Written only here and in MusicPlayerModel+Queue.swift.
    var queue: [LibraryEntry] = []
    var currentIndex: Int = 0
    private(set) var isPlaying = false {
        didSet {
            guard oldValue != isPlaying else { return }
            watchForSilence()
            // The same focus the video player takes. See AppModel+Playback.swift.
            onPlaybackStateChange?()
            onChange?()
        }
    }

    /// Set by `AppModel` so music can join the app's playback focus. A closure
    /// rather than a back-reference, because this model is built before the
    /// AppModel that owns it and must not retain it.
    var onPlaybackStateChange: (() -> Void)?
    // Closures for the same reason as the one above.
    /// A song heard enough to count as played. See `MusicPlayRule`.
    var onSongHeard: ((LibraryEntry) -> Void)?
    /// The song, the queue or whether it plays changed.
    var onChange: (() -> Void)?
    /// Something would not play, in words for the screen.
    var onTrouble: ((String) -> Void)?
    var loudnessOf: ((String) async -> Double?)?
    /// Songs that go with this one, leaving out these ids.
    var moreLike: ((LibraryEntry, [String]) async -> [LibraryEntry])?

    // See MusicPlayerModel+Listening.swift.
    var heard = 0.0
    var hasCounted = false
    var lastTick: Double?
    var silenceWatch: Task<Void, Never>?
    var gains: [String: Float] = [:]
    var trackGain: Float = 1 { didSet { player?.volume = effectiveGain } }
    var fade: Float = 1 { didSet { player?.volume = effectiveGain } }
    var sleep: Sleep?
    var isExtending = false
    /// Stars set here, ahead of the queue's own copies. See `AppModel.isStarred`.
    var stars: [String: Bool] = [:]
    /// Where a name beside a song leads. See `AppModel+Music`.
    var destination: MusicPlace?
    /// What was queued when the room opened. See `AppModel.stopRoomMusic`.
    var beforeRoom: Set<String> = []
    /// Songs the queue added by itself, so the list can say so.
    var similarIds: Set<String> = []
    /// Where a queue brought back from the last launch picks up.
    var resumesAt: Double?

    var position: Double = 0
    var duration: Double = 0
    /// The window-filling player. A third size rather than a second: the mini bar
    /// is for music you have stopped thinking about, the panel is for reaching the
    /// queue, and this is for when the music is what you are doing.
    var isFullscreen = false

    var repeatMode: RepeatMode = .off
    private(set) var isShuffled = false

    /// The order tracks were handed to us, so turning shuffle off restores it rather
    /// than leaving the shuffled order as the new truth.
    var originalQueue: [LibraryEntry] = []

    /// 0…1, applied to the player and kept across track changes.
    ///
    /// Remembered across launches, as video's is, and applied on mpv's curve
    /// through `effectiveGain` — the one place the player's volume is decided.
    /// It used to set the raw level and ignore mute, so moving the slider while
    /// muted made sound with the button still saying muted.
    var volume: Double = PlayerVolume.remembered(key: PlayerVolume.musicStorageKey) {
        didSet {
            PlayerVolume.remember(volume, key: PlayerVolume.musicStorageKey)
            player?.volume = effectiveGain
        }
    }
    var isMuted = false {
        didSet { player?.volume = effectiveGain }
    }

    /// What the player is told: silent when muted, the curved level otherwise,
    /// less what evens this song out and the sleep timer's fade.
    var effectiveGain: Float { isMuted ? 0 : PlayerVolume.gain(forSlider: volume) * trackGain * fade }

    var player: AVQueuePlayer?
    var timeObserver: Any?
    var endObserver: NSObjectProtocol?
    var serverURL: URL?
    var deviceId: String?
    var token: String?
    /// The last queue index stocked into the player. The window is refilled from
    /// here rather than loading the whole queue up front.
    var loadedThrough: Int = -1
    /// Which song each of our player items is. It also tells them apart from the video
    /// player's, whose end is announced the same way.
    var itemSongs: [ObjectIdentifier: String] = [:]
    /// Watches which song the player has. See `followPlayer`.
    var itemWatch: AnyCancellable?
    /// Where this player began, until it has made a sound.
    var unheardFrom: Int?
    /// A song gone past because it would not load, until the next one is heard.
    var skipped: String?

    var current: LibraryEntry? {
        queue.indices.contains(currentIndex) ? queue[currentIndex] : nil
    }

    var hasQueue: Bool { !queue.isEmpty }

    var canGoBack: Bool { currentIndex > 0 || position > 3 }
    var canGoForward: Bool { currentIndex < queue.count - 1 || repeatMode == .all }

    // MARK: - Wiring

    func configure(serverURL: URL, deviceId: String, token: String) {
        self.serverURL = serverURL
        self.deviceId = deviceId
        self.token = token
    }

    // MARK: - Transport

    /// Starts a queue at `index`. The whole album is handed over, not one track, so
    /// "play this song" and "play this album from here" are the same call.
    func play(_ entries: [LibraryEntry], startingAt index: Int = 0) {
        guard !entries.isEmpty else { return }
        originalQueue = entries
        similarIds = []
        resumesAt = nil
        queue = isShuffled ? shuffled(entries, keepingFirst: index) : entries
        currentIndex = isShuffled ? 0 : min(index, entries.count - 1)
        rebuildPlayer(startingAt: currentIndex)
        resume()
    }

    func togglePlayPause() {
        isPlaying ? pause() : resume()
    }

    func resume() {
        // A sleep timer that ran out while paused is spent, not waiting to pause again.
        if case .at(let date) = sleep, date < Date() { setSleep(nil) }
        if player == nil, hasQueue {
            rebuildPlayer(startingAt: currentIndex)
            if let resumesAt { seek(to: resumesAt) }
            resumesAt = nil
        }
        player?.play()
        // With nothing to play this is not playing, and must not hold back the sync.
        isPlaying = player != nil
    }

    func pause() {
        player?.pause()
        isPlaying = false
    }

    /// Back within the first few seconds means "previous track"; later it means
    /// "start this one again" — the convention every music player shares, and the
    /// reason `canGoBack` is true even on the first track.
    func previous() {
        if position > 3 {
            seek(to: 0)
            return
        }
        guard currentIndex > 0 else {
            seek(to: 0)
            return
        }
        currentIndex -= 1
        rebuildPlayer(startingAt: currentIndex)
        resume()
    }

    func next() {
        advance(automatic: false)
    }

    func seek(to seconds: Double) {
        player?.seek(
            to: CMTime(seconds: seconds, preferredTimescale: 600),
            toleranceBefore: .zero, toleranceAfter: .zero
        )
        position = seconds
        if player == nil { resumesAt = seconds }
        onChange?()
    }

    func jump(to index: Int) {
        guard queue.indices.contains(index) else { return }
        currentIndex = index
        rebuildPlayer(startingAt: index)
        resume()
    }

    /// Advances off → all → one → off.
    ///
    /// Was written inline in the mini bar; two players cycling the same setting
    /// need one definition of what "next" means or they drift apart.
    func cycleRepeat() {
        repeatMode = switch repeatMode {
        case .off: .all
        case .all: .one
        case .one: .off
        }
    }

    func toggleShuffle() {
        isShuffled.toggle()
        guard hasQueue else { return }

        // The song playing carries on; only what follows it is dealt again.
        if isShuffled {
            let playing = current?.id
            queue = shuffled(originalQueue, keepingFirst: originalQueue.firstIndex { $0.id == playing } ?? 0)
            currentIndex = 0
        } else {
            // Land on wherever the currently playing track sits in the real order,
            // so unshuffling mid-album continues rather than jumping.
            let playing = current?.id
            queue = originalQueue
            currentIndex = queue.firstIndex { $0.id == playing } ?? 0
        }
        restockAfterCurrent()
    }

    func toggleMute() { isMuted.toggle() }

    func clear() {
        teardown()
        loadedThrough = -1
        queue = []
        originalQueue = []
        currentIndex = 0
        isPlaying = false
        position = 0
        duration = 0
        similarIds = []
        sleep = nil
        onChange?()
    }

    private func shuffled(_ entries: [LibraryEntry], keepingFirst index: Int) -> [LibraryEntry] {
        guard entries.indices.contains(index) else { return entries.shuffled() }
        var rest = entries
        let chosen = rest.remove(at: index)
        return [chosen] + rest.shuffled()
    }
}
