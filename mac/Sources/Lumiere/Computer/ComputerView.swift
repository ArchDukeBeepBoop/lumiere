import SwiftUI
import LumiereKit

/// On This Computer: a file browser made for playing things, with or without
/// the server. Places on the left, the folder in the middle, and on the right
/// what is inside the file you picked, before you open it.
///
/// Arrows move, Return plays, Space shows or hides the pane, ⌘↑ goes up, and
/// typing a name jumps to it. The search looks in every folder below this one.
struct ComputerView: View {
    let repository: LibraryRepository
    let app: AppModel
    let onOpenFolder: (LibraryRecord) -> Void

    @State private var model = ComputerModel.shared
    @State private var added: [LibraryRecord] = []
    @State private var askingAddress = false
    @State private var isAddingFolder = false
    @AppStorage(Preference.computerShowsPreview.name) private var showsPreview = Preference.computerShowsPreview.defaultValue

    /// What the page is reading, so any change of it reads again.
    private struct Asked: Equatable { let place: ComputerModel.Place; let search: String }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            header
            pathBar
            GeometryReader { space in
                HStack(alignment: .top, spacing: Theme.Space.lg) {
                    ComputerPlaces(model: model, added: added, isAdding: isAddingFolder,
                                   openAdded: onOpenFolder, addFolder: addFolder)
                    listing.frame(maxWidth: .infinity, maxHeight: .infinity)
                    if showsPreview, space.size.width > 860 {
                        ComputerPreview(model: model, app: app, play: { play($0, $1) })
                    }
                }
            }
        }
        .padding(.horizontal, Theme.Space.xxl)
        .padding(.vertical, Theme.Space.xl)
        .stepsBack(while: model.canGoBack) { model.goBack() }
        .task(id: Asked(place: model.place, search: model.search)) {
            if model.isSearching { try? await Task.sleep(for: .milliseconds(300)) }
            guard !Task.isCancelled else { return }
            await model.read(app: app, repository: repository)
        }
        .task { await loadAdded() }
        .onDisappear { model.stopLooking() }
        .onLibraryChange { _ in
            await model.readPlaces(repository)
            await loadAdded()
        }
        .onReceive(NotificationCenter.default.publisher(for: .openRecentsChanged)) { _ in
            if model.place == .recent { Task { await model.read(app: app, repository: repository) } }
        }
        // Files come and go while another app is in front.
        .onReceive(NotificationCenter.default.publisher(for: NSApplication.didBecomeActiveNotification)) { _ in
            Task { await model.read(app: app, repository: repository) }
        }
        .onReceive(NotificationCenter.default.publisher(for: .askOpenAddress)) { _ in askingAddress = true }
        .sheet(isPresented: $askingAddress) { OpenAddressSheet { app.open([$0]) } }
    }

    private var header: some View {
        HStack(spacing: Theme.Space.sm) {
            Text("On This Computer")
                .font(Theme.Font.title)
                .foregroundStyle(Theme.Palette.textPrimary)
            Spacer()
            Button("Open File…") { app.chooseFilesToOpen() }
            Button("Open Address…") { askingAddress = true }
            Button { showsPreview.toggle() } label: { Image(systemName: "sidebar.right") }
                .labelledHelp(showsPreview ? "Hide what is inside the file" : "Show what is inside the file")
        }
        .buttonStyle(.bordered)
    }

    private var pathBar: some View {
        HStack(spacing: Theme.Space.sm) {
            ComputerPath(model: model)
            Spacer(minLength: Theme.Space.md)
            if let offer = model.offer { offerButton(offer) }
            if let folder = model.folder, model.items.contains(where: { !$0.isFolder }) {
                Button("Play All") { play([folder]) }.buttonStyle(.bordered)
            }
            FilterSearchPill(text: $model.search, title: model.folder?.lastPathComponent ?? "Recent")
        }
    }

    private func offerButton(_ offer: FolderListing.Offer) -> some View {
        let (word, url): (String, URL) = switch offer {
        case .resume(let url): ("Resume", url)
        case .next(let url): ("Next", url)
        }
        return Button { play([url]) } label: {
            Label("\(word): \(ComputerNames.title(for: url))", systemImage: "play.fill")
                .lineLimit(1).truncationMode(.middle).frame(maxWidth: 260)
        }
        .buttonStyle(.borderedProminent)
        .tint(Theme.Palette.accent)
    }

    @ViewBuilder
    private var listing: some View {
        if let problem = model.problem {
            note(problem)
        } else if model.items.isEmpty, !model.isReading {
            note(emptyText)
        } else {
            ComputerTable(model: model, open: open, play: { play($0) }, forget: forget, showsPreview: $showsPreview)
        }
    }

    private func note(_ text: String) -> some View {
        Text(text)
            .font(Theme.Font.body)
            .foregroundStyle(Theme.Palette.textSecondary)
            .frame(maxWidth: 420, alignment: .leading)
            .padding(Theme.Space.lg)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var emptyText: String {
        if model.isSearching { return "Nothing named that here or in any folder below." }
        if model.folder != nil { return "Nothing to play in this folder." }
        return Preference.remembersRecentFiles.value
            ? "Files and streams you open appear here. Pick a folder on the left, or drop a file on the window."
            : "Recent files are off in Settings › Library."
    }

    /// One folder is gone into; anything else plays, in the order shown.
    private func open(_ urls: [URL]) {
        if urls.count == 1, let url = urls.first, model.items.first(where: { $0.url == url })?.isFolder == true {
            model.go(to: .folder(url))
        } else {
            play(urls)
        }
    }

    private func play(_ urls: [URL], _ seconds: Double? = nil) { app.open(urls, from: seconds) }

    /// Forgets where these files were left: their place, not the files.
    private func forget(_ items: [BrowseItem]) {
        let ids = items.compactMap { model.reached[$0.url]?.itemId }
        Task {
            for id in ids { _ = await app.clearWatchHistory(itemId: id) }
            await model.readPlaces(repository)
        }
    }

    private func loadAdded() async {
        // Files deleted from the Mac leave the library before it is read.
        if let gone = try? await repository.pruneMissingLocalFiles(), gone > 0 {
            Diagnostics.log("[local] forgot \(gone) deleted files")
        }
        if let fresh = try? await repository.localLibraries() {
            added = fresh.filter { !LocalLibrary.isOpenedFiles($0.id) }
        }
    }

    private func addFolder() {
        let panel = NSOpenPanel()
        panel.canChooseDirectories = true
        panel.canChooseFiles = false
        panel.directoryURL = model.folder
        panel.message = "Choose a folder to keep as a library. Lumiere reads it; nothing in it is changed."
        guard panel.runModal() == .OK, let url = panel.url else { return }
        isAddingFolder = true
        Task {
            defer { isAddingFolder = false }
            do {
                let summary = try await repository.scanLocalFolder(at: url)
                await app.loadCachedLibraries()
                await loadAdded()
                app.report("Added \(summary.name), \(summary.fileCount) files.", actionTitle: "")
            } catch {
                app.report("Couldn’t read \(url.lastPathComponent): \(ConnectionState.message(for: error))", actionTitle: "")
            }
        }
    }
}

/// Where the list is, each folder above it a click away.
struct ComputerPath: View {
    let model: ComputerModel

    var body: some View {
        HStack(spacing: Theme.Space.xs) {
            if model.folder == nil {
                Text("Recent").fontWeight(.semibold).foregroundStyle(Theme.Palette.textPrimary)
            }
            ForEach(Array(steps.enumerated()), id: \.element) { index, step in
                if index > 0 { Image(systemName: "chevron.right").font(Theme.Glyph.xs()).foregroundStyle(Theme.Palette.textMuted) }
                Button(model.name(of: step)) { model.go(to: .folder(step)) }
                    .buttonStyle(.plain)
                    .fontWeight(step == model.folder ? .semibold : .regular)
                    .foregroundStyle(step == model.folder ? Theme.Palette.textPrimary : Theme.Palette.textSecondary)
                    .lineLimit(1)
            }
        }
        .font(Theme.Font.body)
        .task(id: model.folder) { await model.readNames(steps) }
    }

    /// From the home folder or the drive down, not from the root of the disk;
    /// the last four where it is deep.
    private var steps: [URL] {
        guard var step = model.folder else { return [] }
        let home = FileManager.default.homeDirectoryForCurrentUser.path
        var out = [step]
        while step.path != "/", step.path != home, step.deletingLastPathComponent().path != "/Volumes" {
            step = step.deletingLastPathComponent()
            out.insert(step, at: 0)
        }
        return Array(out.suffix(4))
    }
}
