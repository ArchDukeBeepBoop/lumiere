import Foundation
import GRDB

/// The public way into a library sync. Split from LibraryRepository+Sync.swift
/// for the 300-line rule; the pass itself is `performLibrarySync` there.
extension LibraryRepository {

    /// Pulls every item in a library, writing each page as it arrives so a large
    /// library is never all in memory. `onProgress` reports (synced, total).
    ///
    /// Wraps the pass so `refreshContentDates` runs however it ends, including by
    /// throwing. Each page resets the series dates the Latest shelves rank by, and
    /// three of the pass's four exits return early. A `defer` can't await.
    @discardableResult
    public func syncLibrary(
        id libraryId: String,
        mode: SyncMode = .full,
        pageSize: Int = 200,
        onProgress: (@Sendable (Int, Int) -> Void)? = nil
    ) async throws -> SyncReport {
        do {
            let report = try await performLibrarySync(
                id: libraryId, mode: mode, pageSize: pageSize, onProgress: onProgress
            )
            try await refreshContentDates(libraryId: libraryId)
            return report
        } catch {
            try? await refreshContentDates(libraryId: libraryId)
            throw error
        }
    }
}
