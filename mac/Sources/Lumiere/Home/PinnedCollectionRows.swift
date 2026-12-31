import Foundation
import Observation
import LumiereKit

/// Collections pinned to Home with "Show on Home", each drawn as its own row.
///
/// Its own store rather than more state on `HomeModel`, which is at the
/// project's line limit; Home reads `rows` and the collection page toggles a
/// pin. Which collections are pinned is each room's own preference.
@MainActor
@Observable
final class PinnedCollectionRows {
    static let shared = PinnedCollectionRows()

    struct Row: Identifiable, Equatable {
        let id: String
        let name: String
        let entries: [LibraryEntry]
    }

    private(set) var rows: [Row] = []
    private var room = 0

    static let storageKey = "homePinnedCollections"

    /// Pinned ids, in the order they were pinned, with their names.
    static var pinned: [(id: String, name: String)] {
        (UserDefaults.standard.array(forKey: storageKey) as? [[String]] ?? [])
            .compactMap { $0.count == 2 ? ($0[0], $0[1]) : nil }
    }

    static func isPinned(_ id: String) -> Bool { pinned.contains { $0.id == id } }

    static func toggle(_ id: String, name: String) {
        var list = pinned
        if list.contains(where: { $0.id == id }) {
            list.removeAll { $0.id == id }
        } else {
            list.append((id, name))
        }
        UserDefaults.standard.set(list.map { [$0.id, $0.name] }, forKey: storageKey)
    }

    /// Reads each pinned collection's titles, in the collection's own order.
    func load(repository: LibraryRepository) async {
        let asked = room
        let pins = Self.pinned
        let answers: [[LibraryEntry]?] = await pins.map(\.id).sideBySide { id in
            guard let all = try? await repository.collectionItems(collectionId: id) else { return nil }
            // Pins made before each room kept its own can name the other's.
            return Array(await repository.visible(all).prefix(40))
        }
        guard asked == room else { return }
        let built: [Row] = zip(pins, answers).compactMap { pin, entries in
            // A failed read keeps that row as it was rather than dropping it.
            guard let entries else { return rows.first { $0.id == pin.id } }
            return entries.isEmpty ? nil : Row(id: pin.id, name: pin.name, entries: entries)
        }
        if built != rows { rows = built }
    }

    func clearForRoomChange() {
        room += 1
        rows = []
    }
}
