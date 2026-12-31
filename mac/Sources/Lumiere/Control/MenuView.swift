import AppKit
import ControlCore
import LumiereKit
import SwiftUI

/// The menu behind the icon: whether the server is on, what to watch, how things are in a line
/// each, and the way out.
///
/// Nothing unfolds, and nothing is said or offered twice. What is changed once and left alone
/// is in Lumiere's Settings › Server, the only Settings there is. Guard: `testOneMenu`.
struct MenuView: View {
    let app: AppModel
    @Bindable var server: ServerProcess
    @Bindable var backups: BackupRestorer
    @Bindable var monitor: LibraryMonitor

    @Environment(\.openWindow) private var openWindow

    @AppStorage(Preference.menuShowsContinue.name) private var showsContinue = true
    @AppStorage(Preference.menuShowsWork.name) private var showsWork = true
    @AppStorage(Preference.menuShowsDisk.name) private var showsDisk = true
    @AppStorage(Preference.menuShowsSharing.name) private var showsSharing = true
    @AppStorage(Preference.menuShowsBackups.name) private var showsBackups = true

    private var client: ClientState { .shared }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            MenuHeader(server: server, monitor: monitor)
            MenuTroubleRows(server: server)
            MenuRule()
            MenuCommand(title: "Open Lumiere", key: "o") { client.show() }
            // Nothing plays from a server that is off. The room is open: no title of either room
            // is on the menu bar.
            if showsContinue, isServing, !monitor.shelf.isEmpty, !app.isShowingPrivateLibraries {
                MenuShelfRows(titles: monitor.shelf)
            }
            if hasStatus {
                MenuRule()
                status
            }
            MenuRule()
            commands
        }
        .padding(.vertical, 8)
        .frame(width: ControlMenu.width)
        .background(MenuOpenings { monitor.menu(isOpen: $0) })
        .onChange(of: monitor.isShown, initial: true) { if monitor.isShown { backups.refresh() } }
    }

    // MARK: - How things are

    private var isServing: Bool { server.state == .running }
    private var shownDisks: [MediaDisk] { monitor.disks.disks.filter { showsDisk || $0.state == .missing } }
    private var showsBackupRow: Bool { showsBackups || backupsAreLate || server.libraryMissing }
    private var backupsAreLate: Bool { backups.health.warning || monitor.stats?.backupCheckFailed == true }
    private var hasStatus: Bool {
        (showsWork && isServing && monitor.now != nil) || !shownDisks.isEmpty || (showsSharing && isServing) || showsBackupRow
    }

    @ViewBuilder private var status: some View {
        if showsWork, isServing, let now = monitor.now { MenuWorkRow(now: now, monitor: monitor) }
        ForEach(shownDisks) { disk in
            MenuRow(symbol: disk.state == .missing ? "externaldrive.badge.xmark" : "externaldrive.fill",
                    title: disk.name, detail: disk.word, isWarning: disk.state == .missing) { settings(.page(.macServer)) }
        }
        if showsSharing, isServing { MenuAddressRow(monitor: monitor) { settings(.page(.schedule)) } }
        if showsBackupRow {
            MenuRow(symbol: "clock.arrow.circlepath", title: "Backups",
                    detail: monitor.stats?.backupCheckFailed == true ? "Check failed" : backups.health.brief,
                    isWarning: backupsAreLate) { openWindow(id: BackupBrowser.windowID) }
        }
    }

    // MARK: - Commands

    @ViewBuilder private var commands: some View {
        MenuCommand(title: "Settings…", key: ",") { settings(.pane(.server)) }
        if client.isOpen {
            MenuCommand(title: client.isClosing ? "Closing Lumiere…" : "Close Lumiere", note: "Keeps this menu", key: "w",
                        isEnabled: !client.isClosing) { Task { await client.close(app) } }
        }
        // The server is launchd's and goes on without this icon; only a child process, the
        // fallback when macOS would not load the agent, stops with the app.
        MenuCommand(title: "Quit", note: !isServing ? nil : server.mode == .agent ? "Server stays on" : "Server stops too",
                    key: "q") { NSApplication.shared.terminate(nil) }
    }

    private func settings(_ place: SettingsPlace) { client.openSettings(app, at: place) }
}
