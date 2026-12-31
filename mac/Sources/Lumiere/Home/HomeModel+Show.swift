import LumiereKit

/// Writing a row redraws it, the same titles or not, and a rebuild after every
/// change on the server rewrote all of Home. Only what differs is written.
extension HomeModel {
    func show<Value: Equatable>(_ row: ReferenceWritableKeyPath<HomeModel, Value>, _ fresh: Value) {
        if self[keyPath: row] != fresh { self[keyPath: row] = fresh }
    }

    /// The shelves are pairs, which Swift cannot compare by itself.
    /// A library that could not be read keeps the shelf it has.
    func showShelves(_ read: [(LibraryRecord, [LibraryEntry]?)]) {
        let fresh = read.compactMap { library, entries in
            (entries ?? libraryShelves.first { $0.library.id == library.id }?.entries).map { (library, $0) }
        }
        guard !libraryShelves.elementsEqual(fresh, by: { $0.library == $1.0 && $0.entries == $1.1 }) else { return }
        libraryShelves = fresh
    }
}
