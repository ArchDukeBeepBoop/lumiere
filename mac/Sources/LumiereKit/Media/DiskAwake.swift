import Foundation
import GRDB

public extension Preference {
    /// Keep the library's hard disk turning while Lumiere is in use.
    static let keepsDiskAwake = Key("keepsDiskAwake", default: true)
    /// And while another app is in front of its window.
    static let keepsDiskAwakeBehind = Key("keepsDiskAwakeBehind", default: true)
}

/// Keeping a hard disk from falling asleep between choosing a film and playing it.
///
/// macOS stops a disk after ten idle minutes. Browsing never touches it, as the
/// library and the artwork are elsewhere, so nearly every film began with that
/// wait (2026-12-25). The media drive here does not come back by itself: macOS
/// waits 45 seconds and resets its USB connection, 25 times in 29 hours. So it is
/// kept from stopping, rather than woken in time.
public enum DiskAwake {
    /// How often to look whether the disk is wanted: soon after someone is back.
    public static let beat: Duration = .seconds(20)
    /// Between reads. Well inside macOS's ten minutes, and the shorter timers of
    /// some enclosures, which macOS's own hold does not reach.
    public static let interval: TimeInterval = 240
    /// With nobody at the Mac this long, the disk may rest.
    public static let idleLimit: TimeInterval = 20 * 60

    /// While someone is at the Mac with Lumiere in front, or open `behind`
    /// another app; and while anything is open in the player, as a paused film
    /// sleeps the disk too.
    public static func isWanted(
        enabled: Bool, behind: Bool, isActive: Bool, hasWindow: Bool, isPlaying: Bool, idle: TimeInterval
    ) -> Bool {
        enabled && (isPlaying || (idle < idleLimit && (isActive || (behind && hasWindow))))
    }

    /// When to read: at once when the disk is wanted again, then every
    /// `interval`. Going back and forth between apps is not worth a read each time.
    public struct Rhythm: Sendable {
        private var wasWanted = false
        private var last = Date.distantPast

        public init() {}

        public mutating func reads(wanted: Bool, now: Date) -> Bool {
            defer { wasWanted = wanted }
            guard wanted, now.timeIntervalSince(last) >= (wasWanted ? interval : 60) else { return false }
            last = now
            return true
        }
    }

    /// One file for each external volume, out of `paths` in the order given.
    public static func onePerVolume(_ paths: [String]) -> [String] {
        var seen = Set<Substring>()
        return paths.filter { path in
            let parts = path.split(separator: "/", maxSplits: 2)
            return parts.count == 3 && parts[0] == "Volumes" && seen.insert(parts[1]).inserted
        }
    }

    /// Reads a little of each file past every cache, so the disk itself has to
    /// answer. The seconds it took.
    public static func touch(_ paths: [String]) async -> TimeInterval {
        await DiskQueue.read {
            let began = Date()
            for path in paths { read(path) }
            return Date().timeIntervalSince(began)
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
    /// `fileURL`, asked off the main thread: a sleeping disk answers in its own time.
    static func file(path: String?, directPlay: Bool, enabled: Bool) async -> URL? {
        await DiskQueue.read { fileURL(path: path, directPlay: directPlay, enabled: enabled) }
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
