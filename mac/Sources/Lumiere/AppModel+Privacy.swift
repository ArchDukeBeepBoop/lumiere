import Foundation
import LumiereKit

/// Which libraries stay out of sight, and whether they are showing right now.
///
/// Two separate things, deliberately. *Which* libraries are private is a settled
/// preference and persists; *whether* they are on screen is a decision about this
/// moment and does not. So the app opens with them hidden every single time, and
/// revealing them is a thing you do rather than a thing you forget you did.
///
/// What this is, said plainly: it stops your library appearing behind your
/// shoulder — on the home screen, in Continue Watching, in a search for an
/// unrelated word, in the spotlight. It is not a security boundary. There is no
/// password on it, the files are exactly where they were, and anyone with access
/// to this Mac can read them. Claiming otherwise would be the more harmful lie.
@MainActor
extension AppModel {

    static let privateLibrariesKey = "privateLibraryIds"
    static let privateLibrariesServerKey = "privateLibrariesServer"
    /// The server that last said it has no private libraries. It is still asked at every
    /// launch, but while it is away the library shows.
    static let nothingPrivateServerKey = "nothingPrivateServer"

    /// Keeps the private libraries' names out of the app's log. See `Diagnostics.hide`.
    func hidePrivateNamesInLog() {
        let ids = privateLibraryIds
        Diagnostics.hide(names: libraries.filter { isPrivateListUnknown || ids.contains($0.id) }.map(\.name))
    }

    var privateLibraryIds: Set<String> {
        get {
            Set((UserDefaults.standard.string(forKey: Self.privateLibrariesKey) ?? "")
                .split(separator: ",").map(String.init))
        }
        set {
            keepPrivateLibraries(newValue)
            Task { await applyPrivacy() }
        }
    }

    private func keepPrivateLibraries(_ ids: Set<String>) {
        UserDefaults.standard.set(ids.sorted().joined(separator: ","), forKey: Self.privateLibrariesKey)
        UserDefaults.standard.set(client?.session.serverId, forKey: Self.privateLibrariesServerKey)
        hidePrivateNamesInLog()
    }

    /// Whether the list here was made for this server. One from before the server was
    /// noted with it is this one's.
    private var hasPrivateList: Bool {
        PrivateList.isOurs(list: UserDefaults.standard.string(forKey: Self.privateLibrariesKey),
                           madeFor: UserDefaults.standard.string(forKey: Self.privateLibrariesServerKey),
                           server: client?.session.serverId)
    }

    /// A Mac that was never told what is private, a new one or one whose settings were
    /// lost, takes the server's list. It sent its own empty one instead, which would have
    /// put the private libraries on every phone, TV and headset. Not waited for long: the
    /// server may be off. Then nothing is sent, nothing is shown, and it is asked again.
    private func adoptPrivateList() async {
        guard !isDemo, !hasPrivateList, let client else { return isPrivateListUnknown = false }
        let answer = Task { await client.privateLibraries() }
        let limit = Task { try await Task.sleep(for: .seconds(4)); answer.cancel() }
        let ids = await answer.value
        limit.cancel()
        guard let ids else {
            let saidNone = UserDefaults.standard.string(forKey: Self.nothingPrivateServerKey) == client.session.serverId
            if !hasPrivateList, !saidNone, !isPrivateListUnknown { waitForPrivateList() }
            return
        }
        isPrivateListUnknown = false
        UserDefaults.standard.set(ids.isEmpty ? client.session.serverId : nil, forKey: Self.nothingPrivateServerKey)
        guard !ids.isEmpty, !hasPrivateList else { return }
        keepPrivateLibraries(ids)
        Diagnostics.log("[room] the private libraries are the server's list, \(ids.count) of them")
    }

    private func waitForPrivateList() {
        isPrivateListUnknown = true
        hidePrivateNamesInLog()
        Diagnostics.log("[room] the server has not said what is private, so nothing is shown yet")
        report("Your libraries appear once the server says which of them are private.", actionTitle: "")
        let asked = client?.session.serverId
        Task {
            while isPrivateListUnknown, client?.session.serverId == asked {
                try? await Task.sleep(for: .seconds(5))
                guard client?.session.serverId == asked else { return }
                await applyPrivacy()
            }
            homeReloadToken &+= 1
        }
    }

    /// Libraries to draw in the sidebar and on the home screen.
    ///
    /// The list itself, not only its contents: a row reading "Private" is the thing
    /// being hidden as much as anything inside it.
    var visibleLibraries: [LibraryRecord] {
        let hidden = privateLibraryIds
        // Files opened from Finder are rows under a library of their own, which
        // is bookkeeping, not something to browse. See `LocalLibrary.openedLibraryId`.
        let libraries = self.libraries.filter { !LocalLibrary.isOpenedFiles($0.id) }
        // In the room, only its own libraries; outside, everything else.
        guard !isShowingPrivateLibraries else { return libraries.filter { hidden.contains($0.id) } }
        return isPrivateListUnknown ? [] : libraries.filter { !hidden.contains($0.id) }
    }

    /// Once: covers kept from the room before 2026-12-24 cannot be told from the rest,
    /// their names being hashes, so the artwork cache starts again.
    func forgetOldRoomPictures(_ pipeline: ImagePipeline) async {
        let done = "artworkClearedOfRoom"
        guard hasPrivateLibraries, Preference.roomLeavesNoPictures.value,
              !UserDefaults.standard.bool(forKey: done) else { return }
        await pipeline.clearAll()
        UserDefaults.standard.set(true, forKey: done)
    }

    var hasPrivateLibraries: Bool { !privateLibraryIds.isEmpty }

    /// Whether the screen may name this library now. Settings and the sync panel draw
    /// every library, not the ones in the sidebar, and named the private ones.
    func mayName(libraryId: String) -> Bool {
        isShowingPrivateLibraries || (!isPrivateListUnknown && !privateLibraryIds.contains(libraryId))
    }

    /// Every library Settings may list now.
    var nameableLibraries: [LibraryRecord] {
        libraries.filter { mayName(libraryId: $0.id) && !LocalLibrary.isOpenedFiles($0.id) }
    }

    /// A library's name as a progress line may show it: these know the name, not the id.
    func shownLibraryName(_ name: String) -> String {
        PrivateList.shownName(name, hidden: libraries.filter { !mayName(libraryId: $0.id) }.map(\.name))
    }

    /// Why the server could not read a library. Its reason has the folder in it, so it is
    /// shown whole only for a library that may be named.
    func shownScanError(_ error: String) -> String {
        guard !isShowingPrivateLibraries, hasPrivateLibraries,
              !nameableLibraries.contains(where: { error.hasPrefix($0.name + ":") }) else { return error }
        return "A private library could not be read. Open the Private Room and look here again for the reason."
    }

    /// Pushes the current state down to the repository, which is where every
    /// cross-library query applies it.
    ///
    /// Revealing empties the set rather than setting a flag the queries would each
    /// have to check — one mechanism, and no second place for it to be forgotten.
    func applyPrivacy() async {
        hidePrivateNamesInLog()
        await adoptPrivateList()
        // One step, never two: see `LibraryRepository.setScope`.
        await repository?.setScope(privateIds: isShowingPrivateLibraries ? [] : privateLibraryIds,
                                   roomIds: isShowingPrivateLibraries ? privateLibraryIds : [],
                                   isKnown: !isPrivateListUnknown)
        await sortOpenedFiles()
        // The full set, not the currently-hidden one. The Top 10 rows exclude a
        // private library whether or not it is on screen: revealing one means "let
        // me browse it", never "rank it on my home screen". Pushed here as well as
        // at attach, because ticking a library in Settings changes this mid-session
        // and nothing else would tell the shelves.
        homeModel?.privateLibraryIds = privateLibraryIds
        tellServerWhatIsPrivate()
        await homeModel?.refresh("after privacy change")
    }

    /// Not waited for. With the server off these posts hang until they time out, and awaiting
    /// them held up the whole launch: the libraries never loaded, and a file opened from
    /// Finder played inside a half-started app. A newer list replaces one still on its way.
    func tellServerWhatIsPrivate() {
        privateListTask?.cancel()
        guard !isDemo, hasPrivateList, let client else { return privateListTask = nil }
        let ids = privateLibraryIds
        let skipped = Preference.looksUpPrivateLibraries.value ? [] : ids
        let widget = Preference.widgetShowsResume
        let mayAsk = UserDefaults.standard.object(forKey: widget.name) == nil ? nil : widget.value
        let isHere = client.session.serverURL.host == "127.0.0.1"
        privateListTask = Task {
            await client.keepTelling(privateLibraries: ids, lookupSkipped: skipped, widget: mayAsk) {
                Connection.retryDelay(attempt: $0, serverOnThisMac: isHere)
            }
        }
    }

    /// Files opened from this Mac follow the library they turn out to be in. See `PrivateFiles`.
    func sortOpenedFiles() async {
        guard let repository else { return }
        do {
            let moved = try await repository.sortOpenedFiles()
            if moved > 0 { Diagnostics.log("[room] \(moved) opened files moved in or out of the room") }
        } catch {
            Diagnostics.log("[room] opened files not sorted: \(error.localizedDescription)")
        }
        await OpenRecents.forgetPrivate(repository)
    }

    func setShowingPrivateLibraries(_ showing: Bool) async {
        // The database first, then the screens. Flipping the flag first let a
        // screen see the new room's libraries and start reading while the
        // database still answered for the old one: the room's Home showed the
        // regular Continue Watching and Next Up (2026-12-07). See `RoomScope`.
        await repository?.setScope(privateIds: showing ? [] : privateLibraryIds,
                                   roomIds: showing ? privateLibraryIds : [])
        await imagePipeline?.setKeepsPictures(!(showing && Preference.roomLeavesNoPictures.value))
        isShowingPrivateLibraries = showing
        // With the flag, not after the rebuild below: the page on screen is the other
        // room's until it goes, and so is a message that names a title.
        pendingRoute = .home
        transientMessage = nil
        transientUndo = nil
        homeModel?.clearForRoomChange(inRoom: showing)
        RoomShared.clear()
        await applyPrivacy()
        // The home screen is built from queries that have just changed their
        // answers, and nothing else would tell it.
        await loadCachedLibraries()
        homeReloadToken &+= 1
    }
}
