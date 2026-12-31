import SwiftUI
import LumiereKit

/// Moving files and folders, and opening a file's page, from the folder view.
///
/// The server moves each file with its sidecars (subtitles, artwork beside it),
/// all or nothing, and one Undo puts the whole batch back. The cache is told at
/// once (`noteMoved`); a scan follows so every item keeps its history. See `FolderMove` for what may go where.
extension FolderBrowserView {

    func beginMove(_ chosen: [LibraryEntry]) {
        let movable = chosen.filter { FolderMove.canMove($0.item) }
        guard !movable.isEmpty else {
            app?.report("These can't be moved from here: they are merged into another title or have no file of their own.")
            return
        }
        moving = movable
    }

    var chosen: [LibraryEntry] { visibleEntries.filter { selection.contains($0.id) } }

    func beginBatchMove() {
        beginMove(chosen)
    }

    func showDetails(_ entry: LibraryEntry) {
        guard let id = FolderMove.detailTarget(entry.item) else { return }
        NotificationCenter.default.post(name: .openDetail, object: id)
    }

    func move(_ items: [LibraryEntry], into folder: String, named name: String) async {
        moving = []
        guard let app, let client = app.client else { return }
        guard !app.isOffline else { return app.refuseOffline("Moving files") }
        do {
            let done = try await client.moveItems(items.map(\.id), intoFolder: folder)
            guard done.Moved > 0 else { return app.report("Nothing to move: already in \(name).") }
            let moves = done.Moves ?? []
            let parents = (try? await repository.noteMoved(moves, into: done.Into)) ?? [:]
            let what = done.Moved == 1 && items.count == 1 ? items[0].item.name : "\(done.Moved) items"
            app.report("Moved \(what) into \(name).") {
                do {
                    try await client.undoMisfiledMove()
                } catch {
                    return app.report("Not moved back: \(ConnectionState.message(for: error))")
                }
                _ = try? await repository.noteMoved(moves.map { .init(From: $0.To, To: $0.From) }, into: nil, parents: parents)
                await showMoved()
                try? await client.refreshServerLibrary()
            }
            selection.end()
            await showMoved()
            await rememberFolder(folder)
            // Reads every library's folders, so only where the server could not follow the move itself.
            if done.Settled != true { try? await client.refreshServerLibrary() }
        } catch {
            QuickMove.recent.forget(folder, in: libraryId)
            app.report("Nothing moved: \(ConnectionState.message(for: error))")
        }
    }

    /// Both folders as they are now, in every layout and in what a search found.
    private func showMoved() async {
        await load()
        await refreshColumns()
        if deepResults != nil { await searchBelow() }
    }

    func withMoveSheet(_ content: some View) -> some View {
        content.sheet(isPresented: Binding(get: { !moving.isEmpty }, set: { if !$0 { moving = [] } })) {
            FolderMoveSheet(libraryId: libraryId, libraryTitle: title, repository: repository,
                            moving: moving, startPath: path,
                            onMove: { id, name in Task { await move(moving, into: id, named: name) } },
                            onCancel: { moving = [] })
        }
    }
}
