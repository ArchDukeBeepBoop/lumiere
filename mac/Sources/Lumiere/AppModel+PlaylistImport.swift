import AppKit
import UniformTypeIdentifiers
import LumiereKit

/// VLC playlists in: File › Import VLC Playlist…, the Playlists page's
/// Import button, and a dropped .xspf/.m3u/.pls (which asks first, since
/// dropping one used to just play it). See `VLCPlaylist`.
extension AppModel {

    /// Imports into the room that is open: inside the private room the playlist
    /// takes only its titles and is kept there; outside, only the rest.
    func importPlaylist(from url: URL) async {
        guard let client else { return report("Connect to the server to import a playlist.", actionTitle: "") }
        let parsed: VLCPlaylist.Parsed
        do {
            parsed = try await DiskQueue.read { VLCPlaylist.parse(try Data(contentsOf: url), fileURL: url) }
        } catch {
            return report("Couldn’t read \(url.lastPathComponent): \(error.localizedDescription)", actionTitle: "")
        }
        let name = parsed.title ?? url.deletingPathExtension().lastPathComponent
        guard !parsed.files.isEmpty else {
            return report("“\(name)” lists no files on this Mac to import.", actionTitle: "")
        }
        do {
            let result = try await client.importPlaylist(name: name, files: parsed.files, room: isShowingPrivateLibraries)
            report(result.summary(name: name), actionTitle: "")
            if result.id != nil { NotificationCenter.default.post(name: .playlistsChanged, object: nil) }
        } catch {
            report("Couldn’t import “\(name)”: \(ConnectionState.message(for: error))", actionTitle: "")
        }
    }

    func choosePlaylistToImport() {
        let panel = NSOpenPanel()
        panel.title = "Import VLC Playlist"
        panel.prompt = "Import"
        panel.allowsMultipleSelection = false
        panel.allowedContentTypes = VLCPlaylist.extensions.compactMap { UTType(filenameExtension: $0) }
        guard panel.runModal() == .OK, let url = panel.url else { return }
        Task { await importPlaylist(from: url) }
    }
}

/// A dropped or opened playlist file, waiting for Import or Play.
@MainActor @Observable
final class PlaylistImportPrompt {
    static let shared = PlaylistImportPrompt()
    var url: URL?
}

extension Notification.Name {
    static let playlistsChanged = Notification.Name("lumiere.playlistsChanged")
}
