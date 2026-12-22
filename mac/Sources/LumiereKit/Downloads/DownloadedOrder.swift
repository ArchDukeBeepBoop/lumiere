import Foundation

/// The order the Downloaded library lists its titles in.
///
/// Under way first — a download in progress is the one you are waiting on —
/// then the finished ones, newest first, so what you saved for tonight is at the
/// top rather than wherever its name falls. Failed ones last, still listed so a
/// download that broke is visible rather than silently missing. Pure, and
/// tested: this page exists to be trusted with the server away.
public enum DownloadedOrder {
    public static func ordered(_ records: [DownloadRecord]) -> [DownloadRecord] {
        func rank(_ state: DownloadRecord.State) -> Int {
            switch state {
            case .downloading: return 0
            case .queued: return 1
            case .complete: return 2
            case .failed: return 3
            }
        }
        return records.sorted { a, b in
            if rank(a.state) != rank(b.state) { return rank(a.state) < rank(b.state) }
            let da = a.completedAt ?? a.requestedAt, db = b.completedAt ?? b.requestedAt
            return da > db
        }
    }
}
