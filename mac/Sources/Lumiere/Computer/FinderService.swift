import AppKit
import LumiereKit

/// Finder's right-click › Quick Actions / Services › Play in Lumiere, for
/// folders and for several files at once — a double-click opens one file, but
/// a folder has no "open with a player" (2026-12-21). What is chosen plays in
/// order; a folder plays from its first file, its siblings as Next.
///
/// The pasteboard method is `nonisolated`: AppKit calls services on the main
/// thread today, but a closure-style entry inheriting the main actor is the
/// crash class CLAUDE.md records, so the hop is explicit.
final class FinderService: NSObject {
    @objc nonisolated func playInLumiere(
        _ pasteboard: NSPasteboard, userData: String?, error: AutoreleasingUnsafeMutablePointer<NSString?>?
    ) {
        let urls = (pasteboard.readObjects(forClasses: [NSURL.self],
                                           options: [.urlReadingFileURLsOnly: true]) as? [URL]) ?? []
        guard !urls.isEmpty else { return }
        DispatchQueue.main.async {
            MainActor.assumeIsolated { OpenInbox.shared.receive(FinderService.ordered(urls)) }
        }
    }

    /// Finder's own order: names compared as Finder does, 10 after 9.
    nonisolated static func ordered(_ urls: [URL]) -> [URL] {
        urls.sorted { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending }
    }
}
