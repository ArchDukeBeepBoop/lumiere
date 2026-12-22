import Foundation

/// Continue Watching, split by how long ago each title was last played.
///
/// The room's Continue Watching held 196 half-watched titles on 2026-12-14,
/// 132 of them untouched for over a month: the shelf was mostly leftovers, and
/// what you were really in the middle of sat among them. Recent ones stay on
/// top; older ones move below, under "Left a while ago". Nothing is dropped.
public enum StaleResume {
    /// `days` 0 keeps everything current. A title with no date of its own is
    /// current: not knowing when is not the same as long ago.
    public static func split(
        _ entries: [LibraryEntry], days: Int, now: Date = Date()
    ) -> (current: [LibraryEntry], older: [LibraryEntry]) {
        guard days > 0 else { return (entries, []) }
        let cutoff = now.addingTimeInterval(-Double(days) * 86_400)
        var current: [LibraryEntry] = []
        var older: [LibraryEntry] = []
        for entry in entries {
            if let played = entry.userData?.lastPlayedDate ?? entry.userData?.updatedAt, played < cutoff {
                older.append(entry)
            } else {
                current.append(entry)
            }
        }
        return (current, older)
    }
}
