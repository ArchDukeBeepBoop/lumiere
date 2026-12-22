import Foundation

/// When to stop waiting for a file's tracks. See `PlayerModel.waitForTracks`.
///
/// It stopped once the position passed one second, to let a silent file go. A
/// resumed film starts far past one second — at 877 s — so the wait ended at
/// once, and while the track list was read in the same moment that never
/// mattered. Read off the main thread since 2026-12-01, it arrives a moment
/// later, and the menus showed no audio and no subtitles (2026-12-04). Now a
/// file counts as silent only after playing this long with no audio track.
public enum TrackWait {
    public static let silentAfter: Double = 2

    /// - Parameter playingFor: seconds since the file was first seen playing,
    ///   nil while it is not yet.
    public static func shouldStop(hasAudio: Bool, playingFor: Double?) -> Bool {
        if hasAudio { return true }
        guard let playingFor else { return false }
        return playingFor >= silentAfter
    }
}
