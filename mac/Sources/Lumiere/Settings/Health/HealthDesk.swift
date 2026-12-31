import SwiftUI
import LumiereKit

/// What Library Health knows and is doing. Kept while the page is closed, so what was mended
/// can still be undone; emptied when the room changes, as it names titles.
@MainActor
@Observable
final class HealthDesk {
    static let shared = HealthDesk()

    enum Place: Hashable { case kind(String), ignored, smaller }

    /// Which of the page's own pages is open. Nil is the front.
    var place: Place?
    private(set) var issues: [LibraryHealthIssue]?
    /// Everything found of a kind, once its page has been opened.
    private(set) var whole: [String: [LibraryHealthIssue.Sample]] = [:]
    private(set) var ignored: [IgnoredFinding] = []
    private(set) var checkedAt: Date?
    /// What smaller copies have freed. See `HealthDesk+Smaller`.
    var smaller: MadeSmaller?
    var smallerTrouble: String?
    /// What just happened, or why it did not.
    var note: String?
    /// The finding whose copies are side by side.
    var comparing: LibraryHealthIssue.Sample?
    /// What "Mend What Lumiere Can" would do is on the page, to be chosen from.
    var isPlanning = false
    private(set) var isWorking = false
    /// The server is reading folders or looking names up, and the page follows it.
    private(set) var isFollowing = false
    private(set) var progress: String?
    private(set) var mended: [Mended] = []

    struct Mended: Identifiable {
        let id = UUID()
        let text: String
        let at = Date()
        let mend: HealthMend
        var undo: (@MainActor (JellyfinClient) async throws -> Void)?
    }

    func clearForRoomChange() {
        (place, issues, whole, ignored, checkedAt) = (nil, nil, [:], [], nil)
        comparing = nil
        (smaller, smallerTrouble) = (nil, nil)
        (note, progress, isFollowing, isPlanning, mended) = (nil, nil, false, false, [])
    }

    // MARK: Reading

    /// Checked at most once a minute by opening the page. The buttons ask every time.
    func loadIfOld(_ app: AppModel) async {
        if let checkedAt, issues != nil, Date().timeIntervalSince(checkedAt) < 60 {
            if case .kind(let kind) = place, whole[kind] == nil { await loadWhole(kind, app) }
        } else {
            await load(app)
        }
    }

    func load(_ app: AppModel) async {
        async let space: Void = loadSmaller(app)
        await loadReport(app)
        await space
    }

    /// An answer that does not come leaves the last one on the page, and says so.
    private func loadReport(_ app: AppModel) async {
        // The demo library has no server; its report is a fixture. See `LibraryHealthIssue.demo`.
        if app.isDemo {
            (issues, checkedAt) = (LibraryHealthIssue.demo, Date())
            for issue in LibraryHealthIssue.demo { whole[issue.kind] = issue.samples }
            return
        }
        guard let client = app.client else { return }
        let inRoom = app.isShowingPrivateLibraries
        do {
            async let report = client.libraryHealth(inRoom: inRoom)
            async let alone = client.ignoredHealth(inRoom: inRoom)
            let (found, left) = try await (report, alone)
            guard inRoom == app.isShowingPrivateLibraries else { return }
            take(found, app)
            LibraryHealthWatch.shared.acknowledge(found, inRoom: inRoom)
            ignored = left.filter { nameable($0.library, app) || $0.isWholeKind }
            // Lists read before may have changed. The open one is read again, in place.
            if case .kind(let kind) = place {
                whole = whole.filter { $0.key == kind }
                await loadWhole(kind, app)
            } else {
                whole = [:]
            }
        } catch is CancellationError {
        } catch {
            note = "Could not check. " + ConnectionState.message(for: error)
        }
    }

    func take(_ found: [LibraryHealthIssue], _ app: AppModel) {
        issues = scoped(found, app)
        checkedAt = Date()
    }

    func loadWhole(_ kind: String, _ app: AppModel) async {
        if app.isDemo { return }
        guard let client = app.client else { return }
        let inRoom = app.isShowingPrivateLibraries
        do {
            let found = try await client.libraryHealth(kind: kind, inRoom: inRoom)
            guard inRoom == app.isShowingPrivateLibraries else { return }
            whole[kind] = scoped(found, app).first?.samples ?? []
        } catch is CancellationError {
        } catch {
            note = "Could not read them all. " + ConnectionState.message(for: error)
        }
    }

    /// The server answers for the room it is asked about. The app's own list is applied as well,
    /// and until that is known nothing is named.
    private func scoped(_ found: [LibraryHealthIssue], _ app: AppModel) -> [LibraryHealthIssue] {
        var kept = [found].map {
            LibraryHealthIssue.scoped($0, privateIds: app.privateLibraryIds, inRoom: app.isShowingPrivateLibraries)
        }[0]
        if app.isPrivateListUnknown { for at in kept.indices { kept[at].samples = [] } }
        return kept
    }

    func nameable(_ library: String?, _ app: AppModel) -> Bool {
        let isPrivate = library.map(app.privateLibraryIds.contains) ?? false
        return !app.isPrivateListUnknown && isPrivate == app.isShowingPrivateLibraries
    }

    // MARK: Doing

    /// Every change goes through here: one at a time, read again after, and a failure is told.
    func act(_ app: AppModel, orSay failed: String, _ work: (JellyfinClient) async throws -> Void) async {
        guard !app.isDemo else { note = "This is the demo library, so nothing was changed."; return }
        guard let client = app.client, !isWorking else { return }
        isWorking = true
        note = nil
        do { try await work(client) } catch { note = "\(failed) \(ConnectionState.message(for: error))" }
        isWorking = false
        await load(app)
    }

    /// Kept with its Undo until Lumiere closes or the room changes.
    func record(_ text: String, _ mend: HealthMend, undo: (@MainActor (JellyfinClient) async throws -> Void)? = nil) {
        mended.insert(Mended(text: text, mend: mend, undo: undo), at: 0)
    }

    func undo(_ entry: Mended, _ app: AppModel) async {
        guard let undo = entry.undo else { return }
        await act(app, orSay: "Not undone.") { client in
            do { try await undo(client) } catch JellyfinError.httpError(status: 410, _) {
                self.forgetUndo(entry)
                throw HealthTrouble("Something else was moved since, so this can no longer be undone here.")
            }
            self.mended.removeAll { $0.id == entry.id }
            self.note = "Undone."
        }
    }

    private func forgetUndo(_ entry: Mended) {
        if let at = mended.firstIndex(where: { $0.id == entry.id }) { mended[at].undo = nil }
    }

    // MARK: Following the server

    func follow() { isFollowing = true }

    /// Runs only while the page is open: asks how far the server is, and reads again at the end.
    func watch(_ app: AppModel) async {
        while isFollowing {
            do { try await Task.sleep(for: .seconds(2)) } catch { return }
            guard let client = app.client else { break }
            let scan = try? await client.serverScanStatus()
            let naming = try? await client.serverMetadataStatus()
            if Task.isCancelled { return }
            progress = Self.line(scan, naming, app)
            if progress == nil { break }
        }
        progress = nil
        if isFollowing {
            await load(app)
            isFollowing = false
        }
    }

    private static func line(_ scan: ServerScanStatus?, _ naming: ServerMetadataStatus?, _ app: AppModel) -> String? {
        if let scan, scan.Running {
            let of = scan.Index.flatMap { index in scan.Total.map { " (\(index) of \($0))" } } ?? ""
            return "Reading \(scan.Library.map(app.shownLibraryName) ?? "your folders")\(of)…"
        }
        if let naming, naming.Running { return "Looking titles up. \(naming.Pending.formatted()) to go." }
        return nil
    }
}

/// A sentence of our own, told as it is.
struct HealthTrouble: LocalizedError {
    let errorDescription: String?
    init(_ text: String) { errorDescription = text }
}
