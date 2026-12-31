import Foundation
import LumiereKit

/// Changing what plays next. None of it interrupts the song playing: only what
/// is stocked behind it is dealt again.
extension MusicPlayerModel {

    /// Drops a track from the queue without disturbing what is playing.
    ///
    /// Removing something *after* the current track only needs the lookahead window
    /// rebuilt; removing something before it just shifts the index. Neither should
    /// interrupt audio, which is why this does not simply call `rebuildPlayer` in
    /// every case — doing so would restart the current song.
    func remove(at index: Int) {
        guard queue.indices.contains(index) else { return }
        let removedId = queue[index].id
        originalQueue.removeAll { $0.id == removedId }

        if index == currentIndex {
            queue.remove(at: index)
            if queue.isEmpty { return clear() }
            currentIndex = min(currentIndex, queue.count - 1)
            rebuildPlayer(startingAt: currentIndex)
            resume()
            return
        }

        queue.remove(at: index)
        // Both count from the start of the queue: with only one moved, a song was left out.
        if index < currentIndex { currentIndex -= 1; loadedThrough -= 1 }
        // Anything already handed to the player has to be rebuilt, but only from the
        // *next* track — the current one keeps playing untouched.
        if index > currentIndex, index <= loadedThrough {
            restockAfterCurrent()
        }
    }

    /// Queues songs to play straight after the current one.
    func playNext(_ entries: [LibraryEntry]) {
        guard let current else { return play(entries) }
        let fresh = moved(entries)
        queue.insert(contentsOf: fresh, at: currentIndex + 1)
        let at = originalQueue.firstIndex { $0.id == current.id } ?? originalQueue.count - 1
        originalQueue.insert(contentsOf: fresh, at: at + 1)
        restockAfterCurrent()
    }

    /// Queues songs after everything chosen, and before what was added by itself.
    func playLast(_ entries: [LibraryEntry]) {
        guard hasQueue else { return play(entries) }
        let fresh = moved(entries)
        let end = queue.indices.first { $0 > currentIndex && similarIds.contains(queue[$0].id) } ?? queue.count
        queue.insert(contentsOf: fresh, at: end)
        originalQueue.append(contentsOf: fresh)
        restockAfterCurrent()
    }

    /// Takes these out of wherever they wait, so a song is in the queue once:
    /// the list tells its rows apart by song. The one playing stays put.
    private func moved(_ entries: [LibraryEntry]) -> [LibraryEntry] {
        let playing = current?.id
        let ids = Set(entries.map(\.id)).subtracting([playing ?? ""])
        queue.removeAll { ids.contains($0.id) }
        originalQueue.removeAll { ids.contains($0.id) }
        similarIds.subtract(ids)
        currentIndex = queue.firstIndex { $0.id == playing } ?? 0
        return entries.filter { ids.contains($0.id) }
    }

    func append(_ entries: [LibraryEntry], similar: Bool) {
        let held = Set(queue.map(\.id))
        let fresh = entries.filter { !held.contains($0.id) }
        queue += fresh
        originalQueue += fresh
        if similar { similarIds.formUnion(fresh.map(\.id)) }
        refillLookahead()
        onChange?()
    }

    /// Puts a waiting song somewhere else in the queue. `to` counts as a list's
    /// drop does: the row it lands before.
    func move(from: Int, to: Int) {
        guard queue.indices.contains(from), from > currentIndex, to > currentIndex, to <= queue.count else { return }
        let song = queue.remove(at: from)
        queue.insert(song, at: to > from ? to - 1 : to)
        similarIds.remove(song.id)
        if !isShuffled { originalQueue = queue }
        restockAfterCurrent()
    }

    /// Everything after the song playing goes.
    func clearUpNext() {
        guard let current else { return }
        queue = Array(queue[...currentIndex])
        originalQueue = isShuffled ? originalQueue.filter { song in queue.contains { $0.id == song.id } } : queue
        currentIndex = queue.firstIndex { $0.id == current.id } ?? 0
        restockAfterCurrent()
    }

    /// The last launch's queue, paused where it stopped.
    func restore(_ entries: [LibraryEntry], index: Int, position seconds: Double) {
        guard !hasQueue, entries.indices.contains(index) else { return }
        queue = entries
        originalQueue = entries
        currentIndex = index
        position = seconds
        duration = entries[index].item.runtimeSeconds ?? 0
        resumesAt = seconds
    }
}
