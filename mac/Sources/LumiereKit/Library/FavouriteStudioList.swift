import Foundation

/// The rules for a list of starred studios, kept by name: a studio's wall opens
/// by name, and the same studio arrives as "MAPPA" from one show and "Mappa"
/// from another, so names match regardless of case.
public enum FavouriteStudioList {
    public static func contains(_ name: String, in list: [String]) -> Bool {
        list.contains { $0.caseInsensitiveCompare(name) == .orderedSame }
    }

    /// Starred if it was not, unstarred if it was. New stars go last, so the
    /// Favourites row reads in the order they were chosen.
    public static func toggled(_ name: String, in list: [String]) -> [String] {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return list }
        if contains(trimmed, in: list) {
            return list.filter { $0.caseInsensitiveCompare(trimmed) != .orderedSame }
        }
        return list + [trimmed]
    }
}
