import AppKit
import SwiftUI
import UniformTypeIdentifiers
import LumiereKit

/// What was opened lately, newest first, for the On This Computer page.
///
/// Addresses only — files and streams — in this Mac's defaults, and only while
/// Settings › Library › Remember Recent Files is on. Turning it off
/// clears the list, so switching it off is also how to forget.
@MainActor
enum OpenRecents {
    static let key = "openRecents"
    static let limit = 300
    static let datesKey = "openRecentsDates"

    /// When each was last opened, for the list's Opened column.
    static var dates: [String: Date] {
        (UserDefaults.standard.dictionary(forKey: datesKey) as? [String: Date]) ?? [:]
    }

    static var all: [URL] {
        (UserDefaults.standard.stringArray(forKey: key) ?? []).compactMap(URL.init(string:))
    }

    static func note(_ url: URL) {
        guard Preference.remembersRecentFiles.value else { return }
        var list = all.filter { $0 != url }
        list.insert(url, at: 0)
        let kept = list.prefix(limit).map(\.absoluteString)
        UserDefaults.standard.set(kept, forKey: key)
        var when = dates.filter { kept.contains($0.key) }
        when[url.absoluteString] = Date()
        UserDefaults.standard.set(when, forKey: datesKey)
        NotificationCenter.default.post(name: .openRecentsChanged, object: nil)
    }

    static func forget(_ url: URL) { forget([url]) }

    static func forget(_ urls: Set<URL>) {
        guard !urls.isEmpty else { return }
        UserDefaults.standard.set(all.filter { !urls.contains($0) }.map(\.absoluteString), forKey: key)
        // The date names the file too.
        let gone = Set(urls.map(\.absoluteString))
        UserDefaults.standard.set(dates.filter { !gone.contains($0.key) }, forKey: datesKey)
        NotificationCenter.default.post(name: .openRecentsChanged, object: nil)
    }

    /// Files opened before their library was private, or before it was read. macOS's own
    /// list can only be emptied whole, so what stays is told to it again.
    static func forgetPrivate(_ repository: LibraryRepository) async {
        let system = NSDocumentController.shared
        let known = Set(all).union(system.recentDocumentURLs)
        guard let hidden = try? await repository.privateFiles(among: Array(known)), !hidden.isEmpty else { return }
        forget(hidden)
        let kept = system.recentDocumentURLs.filter { !hidden.contains($0) }
        system.clearRecentDocuments(nil)
        for url in kept.reversed() { system.noteNewRecentDocumentURL(url) }
    }

    static func clear() {
        UserDefaults.standard.removeObject(forKey: key)
        UserDefaults.standard.removeObject(forKey: datesKey)
        NSDocumentController.shared.clearRecentDocuments(nil)
        NotificationCenter.default.post(name: .openRecentsChanged, object: nil)
    }
}

extension Notification.Name {
    static let openRecentsChanged = Notification.Name("lumiere.openRecentsChanged")
}

/// The content types File › Open and the Finder's Open With accept.
enum OpenTypes {
    static let all: [UTType] = [.movie, .video, .audio, .audiovisualContent, .m3uPlaylist]
        + LocalLibrary.playableExtensions.compactMap { UTType(filenameExtension: $0) }
}

extension Notification.Name {
    /// File › Open Address…, answered by the On This Computer page.
    static let askOpenAddress = Notification.Name("lumiere.askOpenAddress")
}

/// File › Open Recent, from `OpenRecents` so streams are listed too.
struct OpenRecentMenu: View {
    let app: AppModel
    @State private var recents: [URL] = OpenRecents.all

    var body: some View {
        Menu("Open Recent") {
            ForEach(recents.prefix(15), id: \.self) { url in
                Button(ComputerNames.title(for: url)) { app.open([url]) }
            }
            if !recents.isEmpty { Divider() }
            Button("Clear Menu") { OpenRecents.clear() }.disabled(recents.isEmpty)
        }
        .onReceive(NotificationCenter.default.publisher(for: .openRecentsChanged)) { _ in
            recents = OpenRecents.all
        }
    }
}
