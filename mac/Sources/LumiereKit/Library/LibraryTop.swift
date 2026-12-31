import Foundation

/// A library's own folder has a row like any other, and was drawn as a folder inside itself:
/// what the server filed under it was a click away, and what came from Jellyfin was beside it.
public enum LibraryTop {

    /// The folder that holds everything else at the top, or nil where a library has several.
    public static func ownFolder(among items: [ItemRecord]) -> ItemRecord? {
        let folder = items.filter { $0.itemType == .folder && !($0.path ?? "").isEmpty }
            .min { $0.path!.utf8.count < $1.path!.utf8.count }
        guard let folder, let path = folder.path else { return nil }
        let below = path.hasSuffix("/") ? path : path + "/"
        let holdsAll = items.allSatisfy { item in
            guard item.id != folder.id, let path = item.path, !path.isEmpty else { return true }
            return path.hasPrefix(below)
        }
        return holdsAll ? folder : nil
    }
}
