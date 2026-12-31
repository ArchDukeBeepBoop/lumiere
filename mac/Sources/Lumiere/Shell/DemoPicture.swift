import AppKit
import LumiereKit
import SwiftUI

/// LUMIERE_PICTURE=/path.png: the demo library's window, drawn by the app itself to a
/// file, for looking at a page where macOS lets nothing photograph the screen. Demo
/// mode only, so that no real title can end up in such a file.
@MainActor
enum DemoPicture {
    static func takeIfAsked(_ app: AppModel) async {
        guard DemoFixtures.isEnabled, let path = ProcessInfo.processInfo.environment["LUMIERE_PICTURE"] else { return }
        let menu = ProcessInfo.processInfo.environment["LUMIERE_MENU"]
        guard menu == nil || menu == "close" else { return }
        // The demo library draws its own artwork first, which takes most of a minute.
        while app.repository == nil || app.imagePipeline == nil || app.nameableLibraries.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
        try? await Task.sleep(for: .seconds(6))
        // For trying the real thing: the demo closes, and this copy comes back as the menu alone.
        if menu == "close" { return await ClientState.shared.close(app) }
        let window = NSApp.windows.filter { $0.frame.height > 300 }.max { $0.frame.width < $1.frame.width }
        guard let view = (window?.attachedSheet ?? window)?.contentView else { return }
        draw(view, to: path)
    }

    /// LUMIERE_ROUTE=downloaded: some titles as if saved, since the demo has no server to save from. Any file that
    /// is there stands for theirs; one has none, as after a clear-out.
    /// LUMIERE_SHEET=trip|room opens one of that page's sheets.
    static var sheetAsked: String? { ProcessInfo.processInfo.environment["LUMIERE_SHEET"] }

    static func pretendDownloads(_ app: AppModel) {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-demo.db", isDirectory: false).path
        let ids = (0..<8).map { "episode-\($0)" } + [1, 4, 9].map { "movie-\($0)" }
        app.downloadRecords = ids.map {
            DownloadRecord(itemId: $0, serverId: DemoFixtures.serverId, state: .complete, localPath: file, totalBytes: 640_000_000, requestedAt: Date())
        } + [DownloadRecord(itemId: "movie-12", serverId: DemoFixtures.serverId, state: .complete, localPath: "/nowhere", requestedAt: Date())]
    }

    /// At once: the menu needs no library.
    static func menuIfAsked(_ app: AppModel) async {
        guard DemoFixtures.isEnabled, let path = ProcessInfo.processInfo.environment["LUMIERE_PICTURE"],
              let menu = ProcessInfo.processInfo.environment["LUMIERE_MENU"], menu != "close" else { return }
        await drawMenu(app, to: path)
    }

    /// LUMIERE_MENU=1: the menu behind the icon, which has no window until clicked.
    private static func drawMenu(_ app: AppModel, to path: String) async {
        let parts = ServerStartup.shared
        parts.monitor.readNow()
        let menu = MenuView(app: app, server: parts.server, backups: parts.backups, monitor: parts.monitor)
        let view = NSHostingView(rootView: menu.background(Color(nsColor: .windowBackgroundColor)))
        let window = NSWindow(contentRect: NSRect(origin: .zero, size: view.fittingSize), styleMask: .borderless, backing: .buffered, defer: false)
        window.contentView = view
        UnseenCopy.hide(window)
        window.orderBack(nil)
        // Each in turn beside the first: on, off, stopped by itself, no library, no disk.
        let states: [(String, () -> Void)] = [
            ("", { parts.server.state = .running }),
            ("-off", { parts.server.state = .stopped }),
            ("-failed", { parts.server.state = .failed("The server did not answer within ninety seconds.") }),
            ("-missing", { (parts.server.libraryMissing, parts.server.state) = (true, .failed("")); parts.monitor.disks.showDemo(isMissing: true) }),
        ]
        for (name, set) in states.reversed() {
            set()
            try? await Task.sleep(for: .milliseconds(700))
            // The real server answers this copy too, and would be drawn in its place.
            set()
            window.setContentSize(view.fittingSize)
            try? await Task.sleep(for: .milliseconds(300))
            draw(view, to: path.replacingOccurrences(of: ".png", with: name + ".png"))
            parts.server.libraryMissing = false
            parts.monitor.disks.showDemo()
        }
    }

    private static func draw(_ view: NSView, to path: String) {
        guard let picture = view.bitmapImageRepForCachingDisplay(in: view.bounds) else { return }
        view.cacheDisplay(in: view.bounds, to: picture)
        try? picture.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: path, isDirectory: false))
    }
}
