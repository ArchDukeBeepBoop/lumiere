import Foundation

/// Which libraries a people list may draw on. People are not items, so neither
/// `privacyFilter()` nor `visible(_:)` reaches them: searching names in the
/// room offered the rest of the library's actors, and outside it offered people
/// credited only on private titles, with Favourites' starred people the same.
/// The server counts and filters by the libraries named here (level 13).
public enum PeopleScope {
    public static func query(room: Set<String>, privateIds: Set<String>) -> [URLQueryItem] {
        if !room.isEmpty {
            return [URLQueryItem(name: "LibraryIds", value: room.sorted().joined(separator: ","))]
        }
        if !privateIds.isEmpty {
            return [URLQueryItem(name: "ExcludeLibraryIds", value: privateIds.sorted().joined(separator: ","))]
        }
        return []
    }
}
