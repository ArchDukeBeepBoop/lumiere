import ControlCore
import Foundation

func testMenuBarPresence() {
    print("Lumiere lives in the menu bar")
    // regression: closing the last window quit the app, taking the server's
    // menu icon and its watchdog with it — the icon is what keeps it open.
    expect(!MenuBarPresence.quitsWithLastWindow, "regression: closing the last window does not quit")
    expect(MenuBarPresence.showsInDockByDefault, "the Dock icon is on until turned off")
    expect(MenuBarPresence.opensWindowless(arguments: ["Lumiere"], launchedAsLoginItem: true),
           "a login launch opens to the menu bar only")
    expect(MenuBarPresence.opensWindowless(arguments: ["Lumiere", "--background"], launchedAsLoginItem: false),
           "--background opens to the menu bar only")
    expect(!MenuBarPresence.opensWindowless(arguments: ["Lumiere"], launchedAsLoginItem: false),
           "opened by hand, the window comes up")
    // regression: the server was LumiereControl's to bundle; merged, the app
    // that carries the menu icon must carry the server too.
    let bundle = (try? String(contentsOfFile: "Scripts/bundle.sh", encoding: .utf8)) ?? ""
    expect(bundle.contains("Contents/Resources/lumiered"), "regression: the bundle carries the server")
    let app = (try? String(contentsOfFile: "Sources/Lumiere/LumiereApp.swift", encoding: .utf8)) ?? ""
    expect(app.contains("MenuBarExtra") && app.contains("ServerStartup.shared.start()"),
           "regression: the app starts the server and shows its menu icon")

    // regression: the merge would have read LumiereControl's backup mirror as
    // empty and written it to the server so, ending the mirror copies.
    let carried = ControlSettingsMigration.carried(
        old: ["backupMirrorPath": "/Volumes/M/Backups", "cachePath": "/old", "other": 1],
        current: ["cachePath": "/kept"])
    expect(carried["backupMirrorPath"] as? String == "/Volumes/M/Backups", "regression: the mirror path is carried")
    expect(carried["cachePath"] == nil, "a value already set here wins")
    expect(carried["other"] == nil, "only the controller's own settings")

    // regression: the whole library was counted every 15 seconds all day, and the
    // server asked twice every five seconds whether it was there (2026-12-27).
    func control(_ name: String) -> String {
        (try? String(contentsOfFile: "Sources/Lumiere/Control/\(name).swift", encoding: .utf8)) ?? ""
    }
    let beat = control("ServerStartup"), menu = control("MenuView")
    expect(beat.contains("monitor.isShown { await monitor.refresh() }")
           && beat.components(separatedBy: "monitor.refresh()").count == 2,
           "regression: the library is counted for an open menu only")
    expect(beat.contains("if !answered { answered = await server.isLive() }"),
           "regression: a server that answered is not asked again in the same beat")
    expect(app.contains("ClientGate { RootView("),
           "regression: a launch to the menu bar loads no client, so the server can rest")
    expect(menu.contains("MenuOpenings { monitor.menu(isOpen: $0) }"), "the menu says when it opens and closes")
}
