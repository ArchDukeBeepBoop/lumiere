import Foundation

/// The way to a title in the folder view: the folders to open, and what to point out there.
public struct FolderJump: Equatable, Sendable {
    public let libraryId: String
    public let steps: [FolderPlaceMemory.Step]
    public let itemId: String
    /// Two jumps to one title are two jumps.
    public let made = UUID()

    public init(libraryId: String, steps: [FolderPlaceMemory.Step], itemId: String) {
        self.libraryId = libraryId
        self.steps = steps
        self.itemId = itemId
    }

    /// The folder it ends in: the library's own id is its top.
    public var folderId: String { steps.last?.id ?? libraryId }
}

public extension LibraryRepository {

    /// Walks the same listings the folder view shows, so that what it finds is there when the
    /// view opens. nil where the title is in none of them.
    func folderJump(to item: ItemRecord) async throws -> FolderJump? {
        guard let libraryId = item.libraryId, let place = try await placeOnDisk(item) else { return nil }
        var steps: [FolderPlaceMemory.Step] = []
        var listing = try await libraryRootChildren(libraryId: libraryId)
        while true {
            if let found = listing.first(where: { $0.id == item.id || $0.item.path == place }) {
                return FolderJump(libraryId: libraryId, steps: steps, itemId: found.id)
            }
            let next = listing.first { entry in
                guard entry.item.isFolder, let path = entry.item.path, !path.isEmpty else { return false }
                return place.hasPrefix(path.hasSuffix("/") ? path : path + "/") && !steps.contains { $0.id == entry.id }
            }
            guard let next else { return nil }
            steps.append(.init(id: next.id, name: next.item.name))
            listing = try await folderChildren(parentId: next.id)
        }
    }
}
