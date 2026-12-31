import AVFoundation

public extension AVPlayer {
    /// Called as it plays, with where it was and where it is. Once it moves, data that runs out
    /// is waited for and it goes on by itself. With that off it stopped for good, while the
    /// controls said it played. Off until then: on from the start, everything begins late.
    func waitForData(movedFrom last: Double?, to now: Double) {
        guard !automaticallyWaitsToMinimizeStalling, let last, now > last, now - last < 2 else { return }
        automaticallyWaitsToMinimizeStalling = true
    }
}
