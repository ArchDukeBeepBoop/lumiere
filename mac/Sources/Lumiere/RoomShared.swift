import LumiereKit

/// Empties what the app holds in shared stores when the room changes, so one
/// room's titles, people and studios are never drawn in the other while the
/// new answers load. `SharedStoreRoomTests` holds every `static let shared` to
/// this list or to its own, with the reason.
@MainActor
enum RoomShared {
    static func clear() {
        FavouriteStudios.shared.clearForRoomChange()
        FavouritePeople.shared.clearForRoomChange()
        PinnedCollectionRows.shared.clearForRoomChange()
        ComputerModel.shared.clearForRoomChange()
        RoomCollections.shared.clearForRoomChange()
        ContinueFranchise.shared.clearForRoomChange()
        HealthDesk.shared.clearForRoomChange()
        LibraryHealthWatch.shared.clearForRoomChange()
        ClientState.shared.clearForRoomChange()
        PlayQueue.shared.clear()
        QuickMove.recent.clear()
        PencilDrawings.shared.clear()
        RemovalCenter.shared.pending = nil
    }
}
