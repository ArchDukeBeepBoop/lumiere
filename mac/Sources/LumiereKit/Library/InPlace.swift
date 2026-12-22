import Foundation

/// A changed title, put back where it stood.
///
/// What every list does after Identify, Edit or Refresh Metadata: re-read the
/// one title and swap it into its own slot. Re-running the whole query instead
/// moved it — Search re-ranked on the new name and the title jumped or dropped
/// out of the results the moment its poster changed (2026-12-06). Anything that
/// really moves it between shelves follows from the server's change feed.
public enum InPlace {
    /// Replaces the entry with `fresh`'s id where it stands. False when the list
    /// does not hold it, or holds it unchanged.
    @discardableResult
    public static func swap(_ fresh: LibraryEntry, in list: inout [LibraryEntry]) -> Bool {
        guard let index = list.firstIndex(where: { $0.id == fresh.id }), list[index] != fresh else { return false }
        list[index] = fresh
        return true
    }
}
