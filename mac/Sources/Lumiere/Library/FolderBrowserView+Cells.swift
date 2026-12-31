import SwiftUI
import LumiereKit

/// The tiles a folder library draws, in both shapes and both modes.
///
/// Split from FolderBrowserView.swift for the project's 300-line limit. The
/// selecting and navigating variants are deliberately separate functions rather
/// than one with a flag: they differ in what a click *does*, which is the whole
/// distinction, and a grid that both selects and navigates on one click is one
/// where every mis-aim costs a screen change.
extension FolderBrowserView {

    @ViewBuilder
    func cell(_ entry: LibraryEntry, height: CGFloat) -> some View {
        if selection.isActive {
            // Folders too: marking a season's worth watched means picking the folder.
            Button { selection.toggle(entry.id) } label: {
                selectableCell(entry, height: height)
                    .overlay { SelectionOverlay(isSelected: selection.contains(entry.id)) }
            }
            .buttonStyle(.plain)
        } else {
            navigableCell(entry, height: height)
        }
    }

    @ViewBuilder
    func selectableCell(_ entry: LibraryEntry, height: CGFloat) -> some View {
        if entry.item.isFolder {
            folderCell(entry, height: height)
        } else {
            fileCell(entry, height: height)
        }
    }

    @ViewBuilder
    func navigableCell(_ entry: LibraryEntry, height: CGFloat) -> some View {
        if entry.item.isFolder {
            Button { open(entry) } label: {
                folderCell(entry, height: height)
            }
            .buttonStyle(.plain)
            .modifier(MetadataContextMenu(actions: actions(for: entry)))
        } else {
            // Straight to playback. A loose file has no metadata worth a detail page,
            // and going through one would add a click to reach the only useful action.
            Button { play(entry) } label: {
                fileCell(entry, height: height)
            }
            .buttonStyle(.plain)
            // Its page and Move live here: a click goes straight to the player.
            .modifier(MetadataContextMenu(actions: actions(for: entry)))
        }
    }

    /// Opens a file, naming its source where it has no item of its own.
    ///
    /// A merged file's `id` is the *source* id — see `ItemRecord.mergedFile` — so
    /// playing it means handing back the id of the item it was folded into together
    /// with which of that item's files to open. Everything else plays as itself.
    func play(_ entry: LibraryEntry) {
        if let owner = entry.item.mergedOwnerId {
            onPlay(owner, entry.item.id)
        } else {
            onPlay(entry.item.id, nil)
        }
    }

    func open(_ folder: LibraryEntry) {
        path.append((id: folder.item.id, name: folder.item.name))
    }

    /// A video: its own still, 16:9, whatever the folders above it look like. The card carries its own menu.
    @ViewBuilder
    func fileCell(_ entry: LibraryEntry, height: CGFloat) -> some View {
        WideCard(
            entry: entry, serverURL: serverURL, pipeline: pipeline,
            width: height * Theme.Art.thumbAspect,
            titleOverride: shownName(entry),
            metadata: actions(for: entry)
        )
        .help(fileTitle(entry))
    }

    /// A loose video's name here: the filename without its extension, whatever
    /// the title setting says. Nothing matches these files, and the server's
    /// cleaned-up name can stop at the first separator, giving many files the
    /// same one. Folders keep their own name.
    func fileTitle(_ entry: LibraryEntry) -> String {
        let name = TitleFormatter.title(for: entry.item, style: .originalFilename)
        return (name as NSString).deletingPathExtension
    }

    /// The title a tile actually draws: a folder's name, a file's filename.
    ///
    /// The filter field and the A–Z rail both go through this rather than reading
    /// the item's name, so that typing what is on a tile finds it and jumping to a
    /// letter lands where the letters on screen say it should. A view whose search
    /// box and whose labels disagree is worse than one with no search box.
    func displayName(_ entry: LibraryEntry) -> String {
        entry.item.isFolder ? entry.item.name : fileTitle(entry)
    }

    /// The name without what every file here shares. Not in search results, which come from many folders.
    func shownName(_ entry: LibraryEntry) -> String {
        let name = displayName(entry)
        return entry.item.isFolder || deepResults != nil ? name : shared.short(name)
    }

    @ViewBuilder
    func folderCell(_ entry: LibraryEntry, height: CGFloat) -> some View {
        if cover == .prints {
            FolderPlate(entry: entry, held: contents[entry.id] ?? .init(), height: height, serverURL: serverURL, pipeline: pipeline,
                        name: fileTitle, onPlay: selection.isActive ? nil : { play($0) })
        } else {
            plainFolder(entry, width: height * tileAspect)
        }
    }

    private func plainFolder(_ entry: LibraryEntry, width: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            RoundedRectangle(cornerRadius: Theme.Radius.poster)
                .fill(Theme.Palette.surface)
                .aspectRatio(tileAspect, contentMode: .fit)
                .overlay {
                    Image(systemName: "folder")
                        .font(.system(size: width * 0.42, weight: .light))
                        .foregroundStyle(Theme.Palette.accent)
                }

            Text(entry.item.name)
                .font(Theme.Font.cardTitle)
                .foregroundStyle(Theme.Palette.textPrimary)
                // Reserved, like the file tiles beside it — a folder with a one-word
                // name must not make its row shorter than its neighbours'.
                .lineLimit(2, reservesSpace: true)
                .truncationMode(.middle)
        }
        .frame(width: width)
    }

    /// What right-clicking a file or folder here offers.
    ///
    /// Deliberately smaller than the library grid's menu, and honestly so: the shell
    /// builds this view with a repository and no `AppModel`, so there is no client to
    /// re-scrape with and no host for the identify, edit or artwork sheets. Every
    /// command listed is one the repository can actually carry out — which is why
    /// `MetadataActions.refresh` is optional rather than a closure that shrugs.
    ///
    /// Watch state is the point of it. These libraries are exactly where "I have seen
    /// this one" cannot be recorded any other way: a loose file opens straight into
    /// the player, so there is no detail page with a tick on it.
    var entryContext: EntryActionContext {
        EntryActionContext(
            app: app,
            repository: repository,
            // The changed title in its own place: reloading the folder re-sorted
            // it by its new name. See `InPlace`.
            refreshRow: { id in
                guard let fresh = try? await repository.entry(id: id) else { return }
                InPlace.swap(fresh, in: &entries)
            }
        )
    }

    func actions(for entry: LibraryEntry) -> MetadataActions? {
        entryState.actions(
            for: entry,
            in: entryContext,
            extras: EntryActionExtras(
                beginSelection: { selection.begin(with: $0) },
                // Only for a file, and only with a client to ask. A folder has
                // no frames to take one from.
                generateThumbnail: app?.client == nil || entry.item.isFolder
                    ? nil
                    : { _ in Task { await generateThumbnail(for: entry) } },
                // These libraries deliberately have no provider behind them —
                // 3D and My Videos are files on a disk, not titles a scraper
                // knows — so Refresh, Identify and Collections are not commands
                // that could work here. Absent rather than present and shrugging.
                allowsMetadata: false,
                showDetails: FolderMove.detailTarget(entry.item) == nil ? nil : { showDetails($0) },
                moveTo: app?.client == nil || !FolderMove.canMove(entry.item) ? nil : { beginMove([$0]) }, quickMove: quickMove([entry]),
                showsFolder: deepResults != nil
            )
        )
    }

    /// Takes a frame out of the file and makes it the tile's picture.
    ///
    /// The same call the detail page's episodes use, so a thumbnail generated here
    /// and one generated there are the same act — including the freeze that stops
    /// the next scrape replacing it.
    func generateThumbnail(for entry: LibraryEntry) async {
        guard let app, let client = app.client else { return }
        do {
            try await GeneratedThumbnail.apply(itemId: entry.id, client: client)
            try? await repository.refreshItem(itemId: entry.id)
            await load()
        } catch {
            app.report(error.localizedDescription)
        }
    }
}
