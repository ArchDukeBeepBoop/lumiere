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
}
