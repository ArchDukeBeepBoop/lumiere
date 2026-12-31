import Foundation
import GRDB

/// Downloads items for offline playback, one at a time.
///
/// Sequential on purpose. Several concurrent multi-gigabyte transfers saturate the
/// link, make the server thrash, and ruin playback of whatever the user is actually
/// watching — the same thermal-and-politeness reasoning as everywhere else here.
///
/// Files land in Application Support, not Caches: the system may evict Caches under
/// disk pressure, and a download the user explicitly asked for disappearing on its
/// own is data loss from their point of view.
public actor DownloadManager {

    private let database: LibraryDatabase
    private let client: JellyfinClient
    private let directory: URL
    /// What is done with a file no longer wanted: the Trash, never deleted outright.
    private let discard: @Sendable (URL) -> Void
    private var worker: Task<Void, Never>?
    /// Which worker owns the slot. See `clearWorker(generation:)`.
    private var workerGeneration = 0

    /// Nil when idle. Read by the UI for the progress row.
    public private(set) var active: DownloadRecord?

    public init(
        database: LibraryDatabase, client: JellyfinClient, directory: URL? = nil,
        discard: @escaping @Sendable (URL) -> Void = { try? FileManager.default.trashItem(at: $0, resultingItemURL: nil) }
    ) throws {
        self.database = database
        self.client = client
        self.discard = discard
        self.directory = try directory ?? Self.defaultDirectory()
    }

    /// Re-queues anything that was mid-flight when the app last stopped.
    ///
    /// A `.downloading` row means "a worker owns this", and at launch no worker
    /// does — quitting mid-download, or signing out, left the row saying otherwise
    /// forever. The list then showed a download in progress that nothing was
    /// progressing, and there was no control that fixed it: cancelling threw the
    /// partial file away, and asking for it again was the only route back.
    ///
    /// The partial file is left alone. `enqueue` already resets the byte count, and
    /// the transfer replaces the file outright rather than writing over it.
    public func requeueInterrupted() async throws {
        try await database.writer.write { db in
            try db.execute(
                sql: "UPDATE download SET state = ? WHERE state = ?",
                arguments: [
                    DownloadRecord.State.queued.rawValue,
                    DownloadRecord.State.downloading.rawValue
                ]
            )
        }
        startWorker()
    }

    // MARK: - Queue

    /// Queues an item, then starts the worker if it is not already running.
    public func enqueue(itemId: String) async throws {
        let serverId = client.session.serverId
        try await database.writer.write { db in
            // An upsert rather than an insert: re-requesting a failed download
            // should retry it, not throw a primary-key conflict at the user.
            var record = try DownloadRecord.fetchOne(db, key: itemId)
                ?? DownloadRecord(itemId: itemId, serverId: serverId, requestedAt: Date())
            if record.state != .complete {
                record.state = .queued
                record.errorMessage = nil
                record.receivedBytes = 0
                record.requestedAt = Date()
            }
            try record.save(db)
        }
        startWorker()
    }

    public func cancel(itemId: String) async throws {
        let (directory, discard) = (self.directory, self.discard)
        try await database.writer.write { db in
            if let record = try DownloadRecord.fetchOne(db, key: itemId) {
                if let path = record.localPath { discard(URL(fileURLWithPath: path, isDirectory: false)) }
                try? FileManager.default.removeItem(at: Self.resumeFile(itemId, in: directory))
                try record.delete(db)
            }
        }
        if active?.itemId == itemId {
            worker?.cancel()
            workerGeneration += 1
            worker = nil
            active = nil
            startWorker()
        }
    }

    public func records() async throws -> [DownloadRecord] {
        try await database.writer.read { db in
            try DownloadRecord.order(Column("requestedAt").desc).fetchAll(db)
        }
        // With the live progress laid over: the table holds the state, and the
        // bytes so far live only in `active` (see `report`). Read from the table
        // alone, a download sat at "Downloading" with no percentage until done.
        .map { $0.itemId == active?.itemId ? (active ?? $0) : $0 }
    }

    public func record(for itemId: String) async throws -> DownloadRecord? {
        try await database.writer.read { db in try DownloadRecord.fetchOne(db, key: itemId) }
    }

    /// Stops everything and moves the files to the Trash. For signing out: a download still
    /// running would write with the old account's token, and once the rows are wiped nothing
    /// in the app can find or remove a finished file.
    public func endAll() async {
        worker?.cancel()
        // Bumped so the dying worker's own cleanup cannot clear a later one.
        workerGeneration += 1
        worker = nil
        active = nil
        let (directory, discard) = (self.directory, self.discard)
        // Only what this library lists: another copy of Lumiere, on a library of its own, shares the folder.
        let own = (try? await records()) ?? []
        await DiskQueue.read {
            for record in own {
                if let path = record.localPath, FileManager.default.fileExists(atPath: path) {
                    discard(URL(fileURLWithPath: path, isDirectory: false))
                }
                try? FileManager.default.removeItem(at: Self.resumeFile(record.itemId, in: directory))
            }
        }
    }

    private func startWorker() {
        guard worker == nil else { return }
        workerGeneration += 1
        let generation = workerGeneration
        worker = Task { [weak self] in
            while let self, await self.drainOne(generation: generation) {
                if Task.isCancelled { break }
            }
            await self?.clearWorker(generation: generation)
        }
    }

    /// Clears the slot only if this worker still owns it. A cancelled worker unwinds after
    /// its replacement has started: clearing then would freeze the new one's progress, and
    /// let the next enqueue start a third beside it.
    private func clearWorker(generation: Int) {
        guard generation == workerGeneration else { return }
        worker = nil
        active = nil
    }

    /// Takes the next queued item and downloads it. Returns false when the queue is
    /// empty, which ends the worker.
    private func drainOne(generation: Int) async -> Bool {
        let next: DownloadRecord?
        do {
            next = try await database.writer.read { db in
                try DownloadRecord
                    .filter(Column("state") == DownloadRecord.State.queued.rawValue)
                    .order(Column("requestedAt"))
                    .fetchOne(db)
            }
        } catch {
            Diagnostics.log("[download] queue read failed: \(error)")
            return false
        }
        // Replaced while it read the queue: the next item is the new worker's.
        guard var record = next, generation == workerGeneration else { return false }

        record.state = .downloading
        active = record
        _ = try? await save(record)

        do {
            let url = client.downloadURL(itemId: record.itemId)
            // Sanitised, because this name comes off the wire.
            //
            // `itemId` is decoded straight from server JSON and nothing validates its
            // shape. `appendingPathComponent` does not normalise, so an id containing
            // `../` resolved at the filesystem — and this app is not sandboxed, so a
            // hostile or compromised server could have chosen both the path and the
            // bytes written to it. `ImageDiskCache` already hashes its keys for
            // exactly this reason; this is the same defence, and the containment
            // check below is the belt to that braces.
            let safeName = record.itemId.filter { $0.isLetter || $0.isNumber || $0 == "-" }
            guard !safeName.isEmpty, safeName == record.itemId else {
                throw DownloadError.unusableItemId(record.itemId)
            }
            let destination = directory.appendingPathComponent(safeName + ".media")
            guard destination.deletingLastPathComponent().standardizedFileURL
                    == directory.standardizedFileURL else {
                throw DownloadError.unusableItemId(record.itemId)
            }
            let itemId = record.itemId
            let resumeFile = Self.resumeFile(itemId, in: directory)
            let bytes = try await download(from: url, to: destination, resumeFile: resumeFile, generation: generation) { received, total in
                Task { [weak self] in await self?.report(itemId, received, total) }
            }

            record.state = .complete
            record.localPath = destination.path
            record.receivedBytes = bytes
            record.totalBytes = bytes
            record.completedAt = Date()
            record.errorMessage = nil
            Diagnostics.log("[download] \(record.itemId) complete, \(bytes / 1_000_000) MB")
        } catch is CancellationError {
            return false
        } catch {
            // A download that was removed did not fail, and its row must not come back.
            guard generation == workerGeneration else { return false }
            record.state = .failed
            record.errorMessage = ConnectionState.message(for: error)
            Diagnostics.log("[download] \(record.itemId) failed: \(error)")
        }

        // Removed as it finished, or signed out: nothing would list the file.
        var isListed = generation == workerGeneration
        if isListed { isListed = (try? await save(record)) != false }
        if !isListed, let path = record.localPath { discard(URL(fileURLWithPath: path, isDirectory: false)) }
        guard generation == workerGeneration else { return false }
        active = nil
        return true
    }

    private func report(_ itemId: String, _ received: Int64, _ total: Int64?) async {
        guard var record = active, record.itemId == itemId else { return }
        record.receivedBytes = received
        record.totalBytes = total
        active = record
        // Deliberately not written to the database on every chunk — that would be
        // thousands of writes per file for a number only the current window shows.
    }

    /// False when the row is gone: one removed meanwhile stays removed.
    private func save(_ record: DownloadRecord) async throws -> Bool {
        try await database.writer.write { db in
            guard try record.exists(db) else { return false }
            try record.update(db)
            return true
        }
    }

    /// Hands the transfer to the system rather than counting bytes in Swift.
    ///
    /// See `DownloadTransfer` for why: the loop this replaces consumed
    /// `URLSession.bytes`, an `AsyncSequence` of `UInt8`, one await per byte. It
    /// measured 0.8 MB/s against 213 MB/s here — CPU-bound, so no amount of network
    /// or disk made it faster, and a 2 GB episode took forty-three minutes.
    /// One transfer, carrying on from `resumeFile` when an earlier one stopped
    /// part-way, and leaving its place there if this one stops too.
    private func download(
        from url: URL,
        to destination: URL,
        resumeFile: URL,
        generation: Int,
        onProgress: @escaping @Sendable (Int64, Int64?) -> Void
    ) async throws -> Int64 {
        var request = URLRequest(url: url)
        for (key, value) in await client.streamingHeaders {
            request.setValue(value, forHTTPHeaderField: key)
        }
        let directory = self.directory
        let transfer = DownloadTransfer()
        let previous = try? Data(contentsOf: resumeFile)
        do {
            let bytes = try await transfer.run(
                request: request, resumingFrom: previous, to: destination,
                fits: { remaining in
                    DownloadSpace.freeBytes(at: directory)
                        .map { DownloadSpace.allows(freeBytes: $0, remainingBytes: remaining) } ?? true
                },
                onProgress: onProgress
            )
            try? FileManager.default.removeItem(at: resumeFile)
            return bytes
        } catch {
            guard generation == workerGeneration else { throw error }
            if let data = transfer.resumeData {
                try? data.write(to: resumeFile, options: .atomic)
            } else if previous != nil {
                // The old place was refused (the file changed on the server):
                // the next attempt starts clean rather than failing the same way.
                try? FileManager.default.removeItem(at: resumeFile)
            }
            throw error
        }
    }
}
