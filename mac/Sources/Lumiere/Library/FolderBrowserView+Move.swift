import SwiftUI
import LumiereKit

/// Moving files and folders, and opening a file's page, from the folder view.
///
/// The server moves each file with its sidecars (subtitles, artwork beside it),
/// all or nothing, and one Undo puts the whole batch back; a scan follows so
/// every item keeps its history. See `FolderMove` for what may go where.
extension FolderBrowserView {

    func beginMove(_ chosen: [LibraryEntry]) {
        let movable = chosen.filter { FolderMove.canMove($0.item) }
        guard !movable.isEmpty else {
            app?.report("These can't be moved from here: they are merged into another title or have no file of their own.")
            return
        }
        moving = movable
    }

    func beginBatchMove() {
        beginMove(visibleEntries.filter { selection.contains($0.id) })
    }

    func showDetails(_ entry: LibraryEntry) {
        guard let id = FolderMove.detailTarget(entry.item) else { return }
        NotificationCenter.default.post(name: .openDetail, object: id)
    }

    func move(_ items: [LibraryEntry], into folder: LibraryEntry) async {
        moving = []
        guard let app, let client = app.client else { return }
        guard !app.isOffline else { return app.refuseOffline("Moving files") }
        do {
            let count = try await client.moveItems(items.map(\.id), intoFolder: folder.id)
            try? await client.refreshServerLibrary()
            let what = count == 1 ? items.first?.item.name ?? "1 item" : "\(count) items"
            app.report("Moved \(what) into \(folder.item.name). The folder updates when the server's scan finishes.") {
                try? await client.undoMisfiledMove()
                try? await client.refreshServerLibrary()
            }
            selection.end()
            await load()
        } catch {
            app.report("Nothing moved: \(ConnectionState.message(for: error))")
        }
    }

    func withMoveSheet(_ content: some View) -> some View {
        content.sheet(isPresented: Binding(get: { !moving.isEmpty }, set: { if !$0 { moving = [] } })) {
            FolderMoveSheet(libraryId: libraryId, libraryTitle: title, repository: repository,
                            moving: moving, startPath: path,
                            onMove: { folder in Task { await move(moving, into: folder) } },
                            onCancel: { moving = [] })
        }
    }
}

/// Picks the folder to move into, by walking this library's folders.
struct FolderMoveSheet: View {
    let libraryId: String
    let libraryTitle: String
    let repository: LibraryRepository
    let moving: [LibraryEntry]
    /// Where the folder view is, so the picker opens beside the files.
    let startPath: [(id: String, name: String)]
    let onMove: (LibraryEntry) -> Void
    let onCancel: () -> Void

    @State private var trail: [LibraryEntry] = []
    @State private var folders: [LibraryEntry] = []
    /// nil while reading; a failed read is said, never shown as "no folders".
    @State private var failed: Bool?
    @State private var started = false

    private var here: LibraryEntry? { trail.last }
    private var canMoveHere: Bool {
        here.map { FolderMove.canReceive($0.item, moving: moving.map(\.item)) } ?? false
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            Text(moving.count == 1 ? "Move \u{201C}\(moving[0].item.name)\u{201D}" : "Move \(moving.count) items")
                .font(Theme.Font.sectionHeader)
                .foregroundStyle(Theme.Palette.textPrimary)
                .lineLimit(2)
            crumbs
            list.frame(minHeight: 260)
            Text(hint).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
            HStack {
                Spacer()
                Button("Cancel", action: onCancel).keyboardShortcut(.cancelAction)
                Button("Move Here") { if let here { onMove(here) } }
                    .keyboardShortcut(.defaultAction)
                    .disabled(!canMoveHere)
            }
        }
        .padding(Theme.Space.xl)
        .frame(width: 460)
        .task(id: here?.id ?? "") { await load() }
    }

    private var hint: String {
        guard let here else { return "Pick a folder inside \(libraryTitle)." }
        if canMoveHere { return "Into \(here.item.name), with subtitles and other files beside each video." }
        return here.item.id.hasPrefix("/")
            ? "The server has no record of this folder, so nothing can be moved into it."
            : "Already here, or a folder being moved. Pick another."
    }

    private var crumbs: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Theme.Space.xs) {
                Button(libraryTitle) { trail = [] }.buttonStyle(.link)
                ForEach(Array(trail.enumerated()), id: \.offset) { index, level in
                    Image(systemName: "chevron.right").foregroundStyle(Theme.Palette.textMuted)
                    Button(level.item.name) { trail = Array(trail.prefix(index + 1)) }.buttonStyle(.link)
                }
            }
            .font(Theme.Font.caption)
        }
    }

    @ViewBuilder
    private var list: some View {
        switch failed {
        case .none:
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
        case .some(true):
            Text("Couldn't read the folders here.").foregroundStyle(Theme.Palette.textMuted)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .some(false):
            List(folders) { folder in
                Button { trail.append(folder) } label: {
                    Label(folder.item.name, systemImage: "folder").foregroundStyle(Theme.Palette.textPrimary)
                }
                .buttonStyle(.plain)
            }
            .overlay { if folders.isEmpty { Text("No folders inside.").foregroundStyle(Theme.Palette.textMuted) } }
        }
    }

    private func load() async {
        failed = nil
        do {
            let all: [LibraryEntry]
            if let here {
                all = try await repository.folderChildren(parentId: here.id)
            } else {
                all = try await repository.libraryRootChildren(libraryId: libraryId)
            }
            folders = all.filter(\.item.isFolder)
            failed = false
            await openWhereTheViewIs(among: folders)
        } catch {
            failed = true
        }
    }

    /// Once, on opening: walk down to the folder the view is showing.
    private func openWhereTheViewIs(among folders: [LibraryEntry]) async {
        guard !started else { return }
        let depth = trail.count
        guard depth < startPath.count, let next = folders.first(where: { $0.id == startPath[depth].id }) else {
            started = true
            return
        }
        trail.append(next)
    }
}
