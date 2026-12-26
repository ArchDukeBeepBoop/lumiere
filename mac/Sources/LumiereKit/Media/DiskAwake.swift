import Foundation
import GRDB

public extension Preference {
    /// Keep the library's hard disk turning while Lumiere is in use.
    static let keepsDiskAwake = Key("keepsDiskAwake", default: true)
}

/// Keeping a hard disk from falling asleep between choosing a film and playing it.
///
/// macOS stops a disk after ten idle minutes, and a large one takes up to half a
/// minute to turn again. Browsing never touches it, as the library and the
/// artwork are elsewhere, so nearly every film began with that wait (2026-12-25).
public enum DiskAwake {
    /// Well inside macOS's ten minutes, and the shorter timers of some enclosures.
    public static let interval: Duration = .seconds(240)
    /// With nobody at the Mac this long, the disk may rest.
    public static let idleLimit: TimeInterval = 20 * 60

    /// Only while someone is using Lumiere, or something is open in the player:
    /// a paused film sleeps the disk too.
    public static func isWanted(enabled: Bool, isActive: Bool, isPlaying: Bool, idle: TimeInterval) -> Bool {
        enabled && (isPlaying || (isActive && idle < idleLimit))
    }

    /// One file for each external volume, out of `paths` in the order given.
    public static func onePerVolume(_ paths: [String]) -> [String] {
        var seen = Set<Substring>()
        return paths.filter { path in
            let parts = path.split(separator: "/", maxSplits: 2)
            return parts.count == 3 && parts[0] == "Volumes" && seen.insert(parts[1]).inserted
        }
    }

    /// Its own queue: a waking disk holds a thread for as long as it takes.
    private static let queue = DispatchQueue(label: "lumiere.disk-awake", qos: .userInitiated)

    /// Reads a little of each file past every cache, so the disk itself has to
    /// answer. The seconds it took.
    public static func touch(_ paths: [String]) async -> TimeInterval {
        await withCheckedContinuation { done in
            queue.async {
                let began = Date()
                for path in paths { read(path) }
                done.resume(returning: Date().timeIntervalSince(began))
            }
        }
    }

    @discardableResult
    static func read(_ path: String) -> Bool {
        let file = open(path, O_RDONLY | O_NONBLOCK)
        guard file >= 0 else { return false }
        defer { close(file) }
        _ = fcntl(file, F_NOCACHE, 1)
        let size = lseek(file, 0, SEEK_END), block = 4096
        guard size > block else { return false }
        var bytes = [UInt8](repeating: 0, count: block)
        // Somewhere new each time: the drive has a cache of its own.
        return pread(file, &bytes, block, off_t.random(in: 0..<(size / Int64(block))) * Int64(block)) > 0
    }
}

public extension DiskPlayback {
    private static let queue = DispatchQueue(label: "lumiere.disk-playback", qos: .userInitiated)

    /// `fileURL`, asked off the main thread: a sleeping disk answers in its own time.
    static func file(path: String?, directPlay: Bool, enabled: Bool) async -> URL? {
        await withCheckedContinuation { done in
            queue.async { done.resume(returning: fileURL(path: path, directPlay: directPlay, enabled: enabled)) }
        }
    }
}

public extension LibraryRepository {
    /// Files spread over the library, to touch. See `DiskAwake`.
    func filesOnExternalDisks(limit: Int = 200) async throws -> [String] {
        try await database.writer.read { db in
            try String.fetchAll(db, sql: "SELECT path FROM item WHERE path LIKE '/Volumes/%' AND type IN ('Movie', 'Episode') ORDER BY RANDOM() LIMIT ?", arguments: [limit])
        }
    }
}
