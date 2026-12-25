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

    /// Keeps the private libraries' names out of the app's log. See `Diagnostics.hide`.
    func hidePrivateNamesInLog() {
        let ids = privateLibraryIds
        Diagnostics.hide(names: libraries.filter { ids.contains($0.id) }.map(\.name))
    }

    var privateLibraryIds: Set<String> {
        get {
            Set((UserDefaults.standard.string(forKey: Self.privateLibrariesKey) ?? "")
                .split(separator: ",").map(String.init))
        }
        set {
            UserDefaults.standard.set(
                newValue.sorted().joined(separator: ","), forKey: Self.privateLibrariesKey
            )
            Task { await applyPrivacy() }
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
        let libraries = self.libraries.filter { $0.id != LocalLibrary.openedLibraryId }
        // In the room, only its own libraries; outside, everything else.
        guard !isShowingPrivateLibraries else { return libraries.filter { hidden.contains($0.id) } }
        return libraries.filter { !hidden.contains($0.id) }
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

    /// Pushes the current state down to the repository, which is where every
    /// cross-library query applies it.
    ///
    /// Revealing empties the set rather than setting a flag the queries would each
    /// have to check — one mechanism, and no second place for it to be forgotten.
    func applyPrivacy() async {
        hidePrivateNamesInLog()
        // One step, never two: see `LibraryRepository.setScope`.
        await repository?.setScope(privateIds: isShowingPrivateLibraries ? [] : privateLibraryIds,
                                   roomIds: isShowingPrivateLibraries ? privateLibraryIds : [])
        // The full set, not the currently-hidden one. The Top 10 rows exclude a
        // private library whether or not it is on screen: revealing one means "let
        // me browse it", never "rank it on my home screen". Pushed here as well as
        // at attach, because ticking a library in Settings changes this mid-session
        // and nothing else would tell the shelves.
        homeModel?.privateLibraryIds = privateLibraryIds
        // Told to the server without waiting for it. With the server off these
        // posts hang until they time out, and awaiting them held up the whole
        // launch: the libraries never loaded, and a file opened from Finder
        // played inside a half-started app.
        let ids = privateLibraryIds
        let skipped = Preference.looksUpPrivateLibraries.value ? [] : ids
        Task { [client] in
            await client?.setPrivateLibraries(ids)
            await client?.setLookupSkipped(skipped)
        }
        await homeModel?.refresh("after privacy change")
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
        homeModel?.clearForRoomChange(inRoom: showing)
        RoomShared.clear()
        await applyPrivacy()
        // The home screen is built from queries that have just changed their
        // answers, and nothing else would tell it.
        await loadCachedLibraries()
        homeReloadToken &+= 1
    }
}
