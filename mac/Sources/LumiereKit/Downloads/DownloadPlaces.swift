import Foundation

/// Where downloads and their half-finished places are kept.
extension DownloadManager {
    public static func defaultDirectory() throws -> URL {
        let base = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask,
            appropriateFor: nil, create: true
        )
        .appendingPathComponent("Lumiere", isDirectory: true)
        .appendingPathComponent("Downloads", isDirectory: true)
        try FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base
    }

    /// The finished downloads whose files are gone: moved, or cleared away by something else.
    public static func missing(_ records: [DownloadRecord]) async -> Set<String> {
        await DiskQueue.read { Set(records.filter { $0.state == .complete && !$0.isPlayableOffline }.map(\.itemId)) }
    }

    /// Where a stopped transfer keeps its place. Only ever named from an id that
    /// passed the sanitising check in `drainOne`, or one being removed.
    static func resumeFile(_ itemId: String, in directory: URL) -> URL {
        directory.appendingPathComponent(itemId.filter { $0.isLetter || $0.isNumber || $0 == "-" } + ".resume")
    }
}
