import Foundation
import GRDB

/// Taking back a watch-state change to a whole season or show.
///
/// Marking a season is one click and twenty-five episodes; ticking the wrong
/// season, or unticking one you were halfway through, was twenty-five clicks
/// to put right — and a resume position, once cleared, was gone. A snapshot
/// taken before the change is what makes it reversible.
public struct WatchSnapshot: Sendable {
    public struct State: Sendable, Equatable {
        public let played: Bool
        public let positionTicks: Int64
    }
    public let rootId: String
    public let states: [String: State]
}

public extension LibraryRepository {

    /// The watch state of an item and everything playable under it.
    func watchSnapshot(of rootId: String) async throws -> WatchSnapshot {
        try await database.writer.read { db in
            var states: [String: WatchSnapshot.State] = [:]
            for child in try Self.descendants(of: rootId, in: db)
            where UnplayedCount.counts(type: child.itemType, extraType: child.extraType) {
                let data = try UserDataRecord.fetchOne(db, key: child.id)
                states[child.id] = .init(
                    played: data?.played ?? false,
                    positionTicks: data?.playbackPositionTicks ?? 0
                )
            }
            return WatchSnapshot(rootId: rootId, states: states)
        }
    }

    /// Puts every item back as the snapshot found it, here and on the server.
    /// Only items that differ are sent, so undoing a season where two episodes
    /// were already watched costs the twenty-three that changed.
    @discardableResult
    func restore(_ snapshot: WatchSnapshot) async -> Bool {
        let now = try? await watchSnapshot(of: snapshot.rootId)
        // A tick still waiting never reached the server, and replaced older ones for the
        // same episodes. So it is dropped, and everything watched is told again.
        let tellsAll = await hasWaitingTick(itemId: snapshot.rootId)
        if tellsAll { await settleWrite(itemId: snapshot.rootId, kind: .played, by: Date()) }
        var ok = true
        var isAway = false
        for (id, was) in snapshot.states {
            let seconds = Double(was.positionTicks) / 10_000_000
            let differs = now?.states[id] != was
            if differs {
                try? await applyLocalProgress(itemId: id, positionSeconds: seconds, played: was.played, announce: false)
            }
            guard differs || (tellsAll && was != .init(played: false, positionTicks: 0)) else { continue }
            if !isAway {
                do {
                    try await sendRestored(id, played: was.played, seconds: seconds)
                    continue
                } catch {
                    guard ConnectionState.mayNotHaveArrived(error) else { ok = false; continue }
                    // The rest would each wait out the same silence.
                    isAway = true
                }
            }
            await enqueueWrite(itemId: id, kind: .played, value: was.played)
            if !was.played, seconds > 0 {
                try? await enqueuePlayback(itemId: id, positionSeconds: seconds, played: false, mediaSourceId: id)
            }
        }
        try? await database.writer.write { db in
            var containers = [snapshot.rootId]
            containers += try Self.ancestors(of: snapshot.rootId, in: db)
            containers += try String.fetchAll(db, sql: """
                SELECT id FROM item WHERE (seriesId = ?1 OR parentId = ?1) AND isFolder = 1
                """, arguments: [snapshot.rootId])
            for id in Set(containers) { try Self.recountUnplayed(id, in: db) }
        }
        await adoptServerWatchState(around: snapshot.rootId)
        LibraryChangeFeed.shared.note("watch state restored", itemId: snapshot.rootId)
        return ok
    }

    /// A resume position only reaches the server as a playback report, the same way
    /// clearing one does.
    private func sendRestored(_ id: String, played: Bool, seconds: Double) async throws {
        try await client.markPlayed(itemId: id, played: played)
        guard !played, seconds > 0 else { return }
        try await client.reportPlaybackStopped(itemId: id, mediaSourceId: id, playSessionId: nil, positionSeconds: seconds)
    }
}
