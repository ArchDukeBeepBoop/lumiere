import Foundation

/// Where a file may go in one click: the folders last moved into, then those on the page. The
/// window that walks the whole library is for the rest.
public struct FolderChoices: Equatable {
    public let recent: [ItemRecord], near: [ItemRecord]
    public static let mostRecent = 6, mostNear = 24

    public var isEmpty: Bool { recent.isEmpty && near.isEmpty }

    /// `near`: the folders inside the open one, then those beside it.
    public init(recent: [ItemRecord], near: [ItemRecord], moving: [ItemRecord]) {
        var seen: Set<String> = []
        func fit(_ folders: [ItemRecord], _ most: Int) -> [ItemRecord] {
            var fitting: [ItemRecord] = []
            for folder in folders where fitting.count < most && FolderMove.canReceive(folder, moving: moving) {
                if seen.insert(folder.path ?? folder.id).inserted { fitting.append(folder) }
            }
            return fitting
        }
        self.recent = fit(recent, Self.mostRecent)
        self.near = fit(near, Self.mostNear)
    }
}

/// The folders last moved into, each library its own. In memory only: a private folder's name is not
/// written down.
public struct RecentFolders {
    private var kept: [String: [ItemRecord]] = [:]

    public init() {}
    public func folders(in library: String) -> [ItemRecord] { kept[library] ?? [] }

    public mutating func used(_ folder: ItemRecord, in library: String) {
        forget(folder.id, in: library)
        kept[library, default: []].insert(folder, at: 0)
        kept[library] = Array(kept[library, default: []].prefix(FolderChoices.mostRecent * 2))
    }

    /// One that could not be moved into: it may have been moved or renamed itself.
    public mutating func forget(_ id: String, in library: String) { kept[library]?.removeAll { $0.id == id } }
    public mutating func clear() { kept = [:] }
}
