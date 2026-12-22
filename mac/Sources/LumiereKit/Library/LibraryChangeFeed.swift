import Foundation

/// What changed. With an id, a page re-reads one row and keeps its place; with
/// none, it has to reload.
public struct LibraryChange: Sendable, Equatable {
    public let reason: String
    public let itemId: String?
    /// Which library changed, where the change is about a whole library rather
    /// than one row — a sync pass that wrote something.
    ///
    /// Carried for the same reason the id is: a page showing one library can
    /// ignore a pass over a different one, and reloading a grid costs the reader
    /// their place. With both nil the change is library-wide and a listener has
    /// to decide for itself.
    public let libraryId: String?

    public init(reason: String, itemId: String?, libraryId: String? = nil) {
        self.reason = reason
        self.itemId = itemId
        self.libraryId = libraryId
    }
}

/// Announces that something in the cache changed.
///
/// Posted by `LibraryRepository`'s own writes, not by callers: thirty places
/// write watch state, and Home went stale four times because one forgot. An
/// actor with an `AsyncStream`, since the writes happen on an actor and the
/// listeners on the main one.
public actor LibraryChangeFeed {

    /// One feed. The repository is constructed in several places — the app, the
    /// previews, the tests — and a per-repository feed would mean handing every
    /// caller a subscription it does not want.
    public static let shared = LibraryChangeFeed()

    private var continuations: [UUID: AsyncStream<LibraryChange>.Continuation] = [:]

    /// Everything that changes from now on. Ends when the caller stops iterating.
    public func events() -> AsyncStream<LibraryChange> {
        // `makeStream` rather than the closure initialiser: that closure is
        // `@escaping` and non-isolated, so it cannot touch the dictionary above.
        let (stream, continuation) = AsyncStream<LibraryChange>.makeStream(
            // Newest wins, and one is enough. Marking forty episodes watched posts
            // forty times; a listener that is mid-refresh needs to know there is
            // more to do, not to replay each write in turn.
            bufferingPolicy: .bufferingNewest(1)
        )
        let id = UUID()
        continuations[id] = continuation
        continuation.onTermination = { [weak self] _ in
            Task { await self?.forget(id) }
        }
        return stream
    }

    private func forget(_ id: UUID) {
        continuations[id] = nil
    }

    /// Says what changed, for the log at the other end.
    public func post(_ change: LibraryChange) {
        for continuation in continuations.values {
            continuation.yield(change)
        }
    }

    /// The same, for a caller that cannot await — a repository method already deep
    /// in its own actor, which must not block its write on a listener.
    public nonisolated func note(
        _ reason: String, itemId: String? = nil, libraryId: String? = nil
    ) {
        Task { await post(LibraryChange(reason: reason, itemId: itemId, libraryId: libraryId)) }
    }
}
