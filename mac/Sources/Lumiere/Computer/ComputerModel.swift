import AppKit
import SwiftUI
import LumiereKit

/// What On This Computer is showing: a place, what is in it, and what is
/// picked. Shared so leaving the page and coming back finds it as it was;
/// emptied on a room change, each room having its own place. See `RoomShared`.
@MainActor
@Observable
final class ComputerModel {
    static let shared = ComputerModel()

    enum Place: Hashable { case recent, folder(URL) }

    private(set) var place: Place = .recent
    private(set) var items: [BrowseItem] = []
    private(set) var reached: [URL: FilePlace] = [:]
    private(set) var looks: [URL: FileLook] = [:]
    private(set) var problem: String?
    private(set) var drives: [URL] = []
    /// What macOS calls each folder and drive, in the Mac's own language.
    private var names: [URL: String] = [:]
    private(set) var isReading = false
    var selection: Set<URL> = []
    var search = ""
    var sort: [KeyPathComparator<BrowseItem>] = [KeyPathComparator(\.name, comparator: .localizedStandard)]
    private var trail: [Place] = []
    private var pass = 0
    private var restored = false
    private var looking: Task<Void, Never>?

    static let placeKey = "computerPlace"

    var folder: URL? { if case .folder(let url) = place { return url } else { return nil } }
    var canGoBack: Bool { !trail.isEmpty }
    var isSearching: Bool { !search.trimmingCharacters(in: .whitespaces).isEmpty }

    var shown: [BrowseItem] {
        // Recent is in the order opened until a column is clicked.
        let sorted = items.sorted(using: sort)
        return folder == nil ? sorted : FolderListing.foldersFirst(sorted)
    }

    /// What this folder offers to play next. See `FolderListing.offer`.
    var offer: FolderListing.Offer? {
        folder == nil || isSearching ? nil : FolderListing.offer(in: items, places: reached)
    }

    var picked: [BrowseItem] { shown.filter { selection.contains($0.url) } }

    // MARK: - Going places

    func go(to next: Place, selecting: URL? = nil, remembering: Bool = true) {
        if remembering, next != place { trail.append(place) }
        if (next == .recent) != (place == .recent) {
            sort = next == .recent
                ? [KeyPathComparator(\.date, order: .reverse)]
                : [KeyPathComparator(\.name, comparator: .localizedStandard)]
        }
        place = next
        items = []
        search = ""
        selection = selecting.map { [$0] } ?? []
        // A folder of the room's is kept in memory only.
        if !RoomChrome.isOpen { UserDefaults.standard.set(folder?.path ?? "", forKey: Self.placeKey) }
    }

    /// Back selects the folder come from, as Finder does.
    func goBack() {
        guard let last = trail.popLast() else { return }
        go(to: last, selecting: folder, remembering: false)
    }

    func goUp() {
        guard let folder, folder.path != "/" else { return }
        go(to: .folder(folder.deletingLastPathComponent()), selecting: folder)
    }

    // MARK: - Reading

    func name(of url: URL) -> String { names[url] ?? url.lastPathComponent }

    func readNames(_ urls: [URL]) async {
        let unnamed = urls.filter { names[$0] == nil }
        guard !unnamed.isEmpty else { return }
        let fresh = await DiskQueue.read { unnamed.map { FileManager.default.displayName(atPath: $0.path) } }
        for (url, name) in zip(unnamed, fresh) { names[url] = name }
    }

    /// The drives connected now.
    func readDrives() async {
        let fresh = await DiskQueue.read {
            (FileManager.default.mountedVolumeURLs(includingResourceValuesForKeys: nil, options: [.skipHiddenVolumes]) ?? [])
                .filter { $0.path.hasPrefix("/Volumes/") }
                .sorted { $0.path.localizedStandardCompare($1.path) == .orderedAscending }
        }
        await readNames(fresh)
        if drives != fresh { drives = fresh }
    }

    func read(app: AppModel, repository: LibraryRepository) async {
        if !restored {
            restored = true
            sort = [KeyPathComparator(\.date, order: .reverse)]
            let path = UserDefaults.standard.string(forKey: Self.placeKey) ?? ""
            // Unless a place was chosen while the disk was answering.
            if !path.isEmpty, await DiskQueue.exists(path), place == .recent, trail.isEmpty {
                go(to: .folder(URL(fileURLWithPath: path, isDirectory: true)), remembering: false)
            }
        }
        pass += 1
        let asked = pass
        isReading = true
        defer { if asked == pass { isReading = false } }
        do {
            let fresh = try await rows(repository)
            guard asked == pass else { return }
            problem = nil
            items = fresh.map(withLook)
        } catch {
            guard asked == pass else { return }
            items = []
            problem = Self.problem(error, at: folder)
        }
        await readPlaces(repository)
        guard asked == pass else { return }
        lookInside(app: app, pass: asked)
    }

    private func rows(_ repository: LibraryRepository) async throws -> [BrowseItem] {
        let words = search
        guard let folder else {
            let all = try await repository.withoutPrivateFiles(
                Self.recentRows(OpenRecents.all, dates: OpenRecents.dates))
            return isSearching ? all.filter { $0.name.localizedStandardContains(words) } : all
        }
        if isSearching {
            let work = Task.detached(priority: .userInitiated) { FolderListing.search(words, under: folder) }
            let found = await withTaskCancellationHandler { await work.value } onCancel: { work.cancel() }
            return try await repository.withoutPrivateFiles(found)
        }
        // The room's own folder, come to from outside it: what is new in it has no row yet.
        guard try await repository.withoutPrivateFiles([BrowseItem(url: folder, name: "", isFolder: true)]).count == 1
        else { throw PrivateFolder() }
        let all = try await DiskQueue.read { try FolderListing.list(folder) }
        let hidden = try await repository.privateNames(in: folder)
        return all.filter { !hidden.contains($0.name) }
    }

    /// Watched and left-off marks. A failed read keeps the ones shown.
    func readPlaces(_ repository: LibraryRepository) async {
        if let fresh = try? await repository.filePlaces(for: items.filter { !$0.isFolder }.map(\.url)) { reached = fresh }
    }

    nonisolated private static func recentRows(_ urls: [URL], dates: [String: Date]) async -> [BrowseItem] {
        await DiskQueue.read {
            urls.map { url in
                let opened = dates[url.absoluteString] ?? .distantPast
                guard url.isFileURL else {
                    return BrowseItem(url: url, name: url.host ?? url.absoluteString, isFolder: false, date: opened)
                }
                var row = FolderListing.item(url) ?? BrowseItem(url: url, name: url.lastPathComponent, isFolder: false)
                row.isMissing = !FileManager.default.fileExists(atPath: url.path)
                row.date = opened
                return row
            }
        }
    }

    /// Reads each file's length and quality, in the order shown, while the
    /// page stays on this place. Never while something plays.
    private func lookInside(app: AppModel, pass asked: Int) {
        looking?.cancel()
        let files = shown.filter { !$0.isFolder && !$0.isMissing && $0.url.isFileURL && looks[$0.url] == nil }.prefix(600)
        looking = Task {
            for start in stride(from: 0, to: files.count, by: 8) {
                _ = await PlayerFirst.holdWhilePlaying({ app.isPresentingMedia })
                guard !Task.isCancelled, asked == pass else { return }
                await withTaskGroup(of: (URL, FileLook?).self) { group in
                    for file in files.dropFirst(start).prefix(8) {
                        group.addTask { (file.url, await FileLooks.shared.look(at: file)) }
                    }
                    for await (url, look) in group { if let look { looks[url] = look } }
                }
                guard !Task.isCancelled, asked == pass else { return }
                items = items.map(withLook)
            }
        }
    }

    func stopLooking() { looking?.cancel() }

    private func withLook(_ item: BrowseItem) -> BrowseItem {
        guard let look = looks[item.url] else { return item }
        var item = item
        item.length = look.seconds
        item.height = look.height
        return item
    }

    private struct PrivateFolder: Error {}

    private static func problem(_ error: Error, at folder: URL?) -> String {
        if error is PrivateFolder { return "This folder belongs to the private room. Open the room to see it." }
        let name = folder?.lastPathComponent ?? "This place"
        switch (error as? CocoaError)?.code {
        case .fileReadNoPermission?:
            return "macOS has not let Lumiere read \(name). Allow it in System Settings › Privacy & Security › Files and Folders."
        case .fileReadNoSuchFile?, .fileNoSuchFile?:
            return "\(name) is not there. Is its drive connected?"
        default:
            return "Couldn’t read \(name). \(error.localizedDescription)"
        }
    }

    func clearForRoomChange() {
        pass += 1
        looking?.cancel()
        place = .recent
        items = []
        reached = [:]
        looks = [:]
        selection = []
        search = ""
        trail = []
        names = [:]
        problem = nil
        restored = false
    }
}
