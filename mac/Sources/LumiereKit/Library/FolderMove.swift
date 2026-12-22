import Foundation

/// What the folder view may move, where to, and what a right-click opens.
///
/// Pure, so the rules are tested without a server. The server refuses the
/// same things (`Lumiere/Items/Move`); deciding here first keeps a menu from
/// offering a move that can only fail.
public enum FolderMove {

    /// A real server item with a file or folder behind it. A folder the server
    /// never reported is stood in by its path (`syntheticFolder`) and has no
    /// item to name; a file merged into a neighbour is a source, not an item.
    public static func canMove(_ item: ItemRecord) -> Bool {
        !isStandIn(item) && item.mergedOwnerId == nil && !(item.path ?? "").isEmpty
    }

    /// A folder the server knows, and that is not one of the things moving or
    /// inside one of them, nor where every one of them already is.
    public static func canReceive(_ folder: ItemRecord, moving: [ItemRecord]) -> Bool {
        guard folder.isFolder, !isStandIn(folder), let into = folder.path?.trimmedSlash, !into.isEmpty,
              !moving.isEmpty else { return false }
        let alreadyThere = moving.allSatisfy { ($0.path.map { ($0 as NSString).deletingLastPathComponent }) == into }
        let intoItself = moving.contains { item in
            guard item.isFolder, let from = item.path?.trimmedSlash else { return false }
            return into == from || into.hasPrefix(from + "/")
        }
        return !alreadyThere && !intoItself
    }

    /// The id whose page "Show Details" opens, or nil where there is no page:
    /// a plain folder has none. A merged file opens the item it plays through.
    public static func detailTarget(_ item: ItemRecord) -> String? {
        if let owner = item.mergedOwnerId { return owner }
        if isStandIn(item) { return nil }
        switch item.itemType {
        case .episode, .movie, .video, .series, .season: return item.id
        default: return nil
        }
    }

    private static func isStandIn(_ item: ItemRecord) -> Bool { item.id.hasPrefix("/") }
}

private extension String {
    var trimmedSlash: String { count > 1 && hasSuffix("/") ? String(dropLast()) : self }
}
