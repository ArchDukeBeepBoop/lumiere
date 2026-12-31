import CoreServices
import Foundation

/// Hears from macOS what is renamed or moved under some folders, as it happens. Reads nothing: a
/// sleeping disk is not woken.
@MainActor
public final class FolderEvents {
    private var stream: FSEventStreamRef?
    public private(set) var roots: [String] = []

    public init() {}

    /// Starts over with these folders. `renamed` gets both ends of a move, in one call or two.
    public func watch(_ folders: [String], renamed: @escaping @Sendable ([String]) -> Void) {
        stop()
        guard !folders.isEmpty else { return }
        stream = Self.open(folders, Listener(renamed))
        if stream != nil { roots = folders }
    }

    public func stop() {
        if let stream {
            FSEventStreamStop(stream)
            FSEventStreamInvalidate(stream)
            FSEventStreamRelease(stream)
        }
        stream = nil
        roots = []
    }

    private final class Listener: Sendable {
        let renamed: @Sendable ([String]) -> Void
        init(_ renamed: @escaping @Sendable ([String]) -> Void) { self.renamed = renamed }
    }

    /// Not on the main actor: macOS calls the closure on the queue below, and one written inside a
    /// main-actor function traps there.
    private nonisolated static func open(_ folders: [String], _ listener: Listener) -> FSEventStreamRef? {
        var context = FSEventStreamContext(
            version: 0, info: Unmanaged.passUnretained(listener).toOpaque(),
            retain: { info in info.map { UnsafeRawPointer(Unmanaged<Listener>.fromOpaque($0).retain().toOpaque()) } },
            release: { info in info.map { Unmanaged<Listener>.fromOpaque($0).release() } },
            copyDescription: nil)
        let stream = FSEventStreamCreate(nil, { _, info, count, paths, flags, _ in
            guard let info, let all = unsafeBitCast(paths, to: CFArray.self) as? [String] else { return }
            let renamed = (0..<min(count, all.count)).filter { flags[$0] & UInt32(kFSEventStreamEventFlagItemRenamed) != 0 }.map { all[$0] }
            if !renamed.isEmpty { Unmanaged<Listener>.fromOpaque(info).takeUnretainedValue().renamed(renamed) }
        }, &context, folders as CFArray, FSEventStreamEventId(kFSEventStreamEventIdSinceNow), 0.4,
            FSEventStreamCreateFlags(kFSEventStreamCreateFlagFileEvents | kFSEventStreamCreateFlagUseCFTypes))
        guard let stream else { return nil }
        FSEventStreamSetDispatchQueue(stream, DispatchQueue(label: "lumiere.folder-events", qos: .utility))
        guard FSEventStreamStart(stream) else {
            FSEventStreamInvalidate(stream)
            FSEventStreamRelease(stream)
            return nil
        }
        return stream
    }
}

public extension MovedItems {
    /// What went where, from the paths macOS named: one that is gone and one that is there, of the same
    /// name. Two of either is no answer, and neither is a new name: those are left for the server's scan.
    static func pairs(_ paths: [String], isThere: (String) -> Bool) -> [Move] {
        var gone: [String: [String]] = [:], there: [String: [String]] = [:]
        for path in Set(paths) {
            let name = (path as NSString).lastPathComponent
            guard !name.hasPrefix(".") else { continue }
            if isThere(path) {
                there[name, default: []].append(path)
            } else if isThere((path as NSString).deletingLastPathComponent) {
                // The folder it was in is there, so it is the file that went, not the disk.
                gone[name, default: []].append(path)
            }
        }
        return gone.compactMap { name, from in
            guard from.count == 1, let to = there[name], to.count == 1 else { return nil }
            return Move(From: from[0], To: to[0])
        }.sorted { $0.From < $1.From }
    }
}
