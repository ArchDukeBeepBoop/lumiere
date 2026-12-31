import Foundation

/// Reads that take as long as a disk takes, on threads of their own.
///
/// The media drive stops after ten idle minutes, and the read that wakes it can
/// hold for 45 seconds. On the main thread that freezes the window; inside the
/// library's actor it holds up every page. Guards: `DiskWaitTests`.
public enum DiskQueue {
    private static let queue = DispatchQueue(label: "lumiere.disk", qos: .userInitiated, attributes: .concurrent)

    public static func read<T: Sendable, E: Error>(_ work: @escaping @Sendable () throws(E) -> T) async throws(E) -> T {
        let result: Result<T, E> = await withCheckedContinuation { done in
            queue.async { done.resume(returning: Result(catching: work)) }
        }
        return try result.get()
    }

    /// Whether there is anything at `path` now.
    public static func exists(_ path: String) async -> Bool {
        await read { FileManager.default.fileExists(atPath: path) }
    }
}
