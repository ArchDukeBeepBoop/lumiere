import Foundation

/// Rules about the list of private libraries itself.
public enum PrivateList {
    /// Whether the list kept on this Mac was made for this server. Nothing kept is not a
    /// list with nothing in it: the server's own is then the one to follow. A list from
    /// before its server was noted with it is this one's.
    public static func isOurs(list: String?, madeFor: String?, server: String?) -> Bool {
        guard list != nil else { return false }
        return madeFor == nil || madeFor == server
    }

    /// A library's name for a line that has only the name to go by.
    public static func shownName(_ name: String, hidden: [String]) -> String {
        hidden.contains(name) ? "A private library" : name
    }
}
