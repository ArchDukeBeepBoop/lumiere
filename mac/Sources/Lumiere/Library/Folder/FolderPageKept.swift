import Foundation
import LumiereKit

/// What a folder's page works out from its listing, each kept until the listing or the choice behind it changes.
@MainActor
final class FolderPageKept {
    struct Order: Equatable { let entries: [LibraryEntry], contents: [String: FolderContents], arrangement: FolderArrangement }
    struct Found: Equatable { let entries: [LibraryEntry], deep: [LibraryEntry]?, needle: String }
    struct Rail: Equatable { let entries: [LibraryEntry], shared: SharedName, isSearch: Bool }
    /// `day`: "This week" is another week tomorrow.
    struct Parts: Equatable { let entries: [LibraryEntry], contents: [String: FolderContents], arrangement: FolderArrangement, day: Date }

    struct Folders: Equatable { let entries: [LibraryEntry], beside: [LibraryEntry] }

    let folders = Remembered<Folders, [ItemRecord]>()
    let order = Remembered<Order, [LibraryEntry]>()
    let found = Remembered<Found, [LibraryEntry]>()
    let rail = Remembered<Rail, [String: String]>()
    let sections = Remembered<Parts, [FolderArrangement.Section]>()
}
