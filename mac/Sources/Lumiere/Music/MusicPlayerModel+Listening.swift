import Foundation
import LumiereKit

/// What happens around a song: its level, whether it counted as played, what
/// follows the last one, and when to stop for the night.
extension MusicPlayerModel {

    enum Sleep: Equatable {
        case at(Date)
        case endOfSong
    }

    /// Everything that starts over with a new song. Both ways into one, a
    /// rebuilt player and the queue moving itself along, come through here.
    func songChanged() {
        heard = 0
        hasCounted = false
        lastTick = nil
        matchLevel()
        extendIfEnding()
        onChange?()
    }

    /// The song playing is turned down to the level of the rest, and the next
    /// one measured meanwhile, so its level is known before it starts.
    private func matchLevel() {
        guard Preference.musicEvensVolume.value, let current, let loudnessOf else { trackGain = 1; return }
        let next = queue.indices.contains(currentIndex + 1) ? queue[currentIndex + 1].id : nil
        trackGain = gains[current.id] ?? 1
        Task { [weak self] in
            for id in [current.id, next].compactMap({ $0 }) where self?.gains[id] == nil {
                guard let lufs = await loudnessOf(id) else { continue }
                let gain = Loudness.gain(lufs: lufs)
                self?.gains[id] = gain
                // Only in a song's first moments: a level that moves halfway
                // through is worse than a loud song.
                if let self, self.current?.id == id, self.position < 5 { self.trackGain = gain }
            }
        }
    }

    /// Asks for songs that go with this one when it is the last but one.
    private func extendIfEnding() {
        guard Preference.musicKeepsPlaying.value, repeatMode == .off, sleep != .endOfSong,
              !isExtending, let current, let moreLike,
              currentIndex >= queue.count - 2 else { return }
        isExtending = true
        let ids = queue.map(\.id)
        Task { [weak self] in
            let more = await moreLike(current, ids)
            guard let self else { return }
            self.isExtending = false
            // The queue may have been replaced while the server thought.
            guard self.queue.map(\.id) == ids, !more.isEmpty else { return }
            self.append(more, similar: true)
        }
    }

    /// Four times a second while playing.
    func tick(at seconds: Double) {
        // Only time heard: a jump along the scrubber is not listening.
        if let lastTick, seconds > lastTick, seconds - lastTick < 1 { heard += seconds - lastTick }
        lastTick = seconds
        if !hasCounted, MusicPlayRule.counts(heard: heard, duration: duration), let current {
            hasCounted = true
            onSongHeard?(current)
        }
        if case .at(let date) = sleep {
            let left = date.timeIntervalSinceNow
            if left <= 0 { fallAsleep() } else if left < 10 { fade = Float(left / 10) }
        }
    }

    func fallAsleep() {
        sleep = nil
        pause()
        fade = 1
    }

    func setSleep(_ choice: Sleep?) {
        sleep = choice
        fade = 1
    }

    /// What to keep of the queue, or nil when there is none.
    var memory: MusicQueueMemory? {
        MusicQueueMemory(ids: queue.map(\.id), index: currentIndex, position: position)
    }
}
