import SwiftUI
import LumiereKit

/// Picks the folder to move into, by walking this library's folders.
struct FolderMoveSheet: View {
    let libraryId: String
    let libraryTitle: String
    let repository: LibraryRepository
    let moving: [LibraryEntry]
    /// Where the folder view is, so the picker opens beside the files.
    let startPath: [(id: String, name: String)]
    /// The folder's id and name. The library's own id is its top.
    let onMove: (String, String) -> Void
    let onCancel: () -> Void

    @State private var trail: [LibraryEntry] = []
    @State private var folders: [LibraryEntry] = []
    /// nil while reading; a failed read is said, never shown as "no folders".
    @State private var failed: Bool?
    @State private var started = false
    /// What is at the top of the library already.
    @State private var atTop: Set<String> = []

    private var here: LibraryEntry? { trail.last }
    private var canMoveHere: Bool {
        guard failed == false else { return false }
        guard let here else { return !moving.allSatisfy { atTop.contains($0.id) } }
        return FolderMove.canReceive(here.item, moving: moving.map(\.item))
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
                Button("Move Here") { onMove(here?.id ?? libraryId, here?.item.name ?? libraryTitle) }
                    .keyboardShortcut(.defaultAction)
                    .disabled(!canMoveHere)
            }
        }
        .padding(Theme.Space.xl)
        .frame(width: 460)
        .task(id: here?.id ?? "") { await load() }
    }

    private var hint: String {
        if canMoveHere {
            return "Into \(here?.item.name ?? "the top of \(libraryTitle)"), with subtitles and other files beside each video."
        }
        return moving.count == 1 ? "It is here now. Pick another folder." : "They are here now. Pick another folder."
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
                    HStack {
                        Label(folder.item.name, systemImage: "folder").foregroundStyle(Theme.Palette.textPrimary)
                        Spacer(minLength: Theme.Space.sm)
                        Image(systemName: "chevron.right").font(Theme.Glyph.xs(.semibold))
                            .foregroundStyle(Theme.Palette.textMuted)
                    }
                    // The whole row, not only its words.
                    .contentShape(Rectangle())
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
                atTop = Set(all.map(\.id))
            }
            guard !Task.isCancelled else { return }
            let inside = all.filter(\.item.isFolder)
            // Never the one being moved: it cannot go into itself.
            folders = inside.filter { folder in !moving.contains { $0.id == folder.id } }
            if walksOn(among: inside) { return }
            failed = false
        } catch {
            if !Task.isCancelled { failed = true }
        }
    }

    /// Once, on opening: down to the folder the view is showing, then up one if there is
    /// nowhere to go from it. It used to stop there, on an empty list and a button that was off.
    private func walksOn(among inside: [LibraryEntry]) -> Bool {
        guard !started else { return false }
        if trail.count < startPath.count, let next = inside.first(where: { $0.id == startPath[trail.count].id }) {
            trail.append(next)
            return true
        }
        started = true
        guard folders.isEmpty, let here, !FolderMove.canReceive(here.item, moving: moving.map(\.item)) else { return false }
        trail.removeLast()
        return true
    }
}
