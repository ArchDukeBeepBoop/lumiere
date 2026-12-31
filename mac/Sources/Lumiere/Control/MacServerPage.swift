import AppKit
import LumiereKit
import ServiceManagement
import SwiftUI

/// Settings › Server › Server on This Mac: what is chosen once for the server behind the menu
/// icon. It works while the server is off.
struct MacServerPage: View {
    @Bindable var loginItem: LoginItem
    let server: ServerProcess
    let backups: BackupRestorer
    let monitor: LibraryMonitor

    @AppStorage(BackupRestorer.mirrorKey) private var mirror = ""
    @AppStorage(PictureFolder.key) private var pictures = ""
    @Environment(\.openWindow) private var openWindow
    @State private var version = AppVersion.text
    @State private var isOlder = false

    init(parts: ServerStartup) {
        (loginItem, server, backups, monitor) = (parts.loginItem, parts.server, parts.backups, parts.monitor)
    }

    var body: some View {
        SettingsCard(title: "Running", icon: "power") {
            Toggle("Open Lumiere at login, in the menu bar only", isOn: Binding(get: { loginItem.isEnabled }, set: { loginItem.set($0) }))
            if let problem = loginItem.problem ?? server.agentProblem { warning(problem) }
            SettingsNote(server.mode == .agent ? "The server starts at login either way, and goes on when Lumiere is quit."
                         : "macOS is not keeping the server on, so it stops when Lumiere is quit.")
            HStack {
                Button("Restart Server") { restart("Restart") {} }.disabled(server.state != .running)
                Button("Show Log") { ServerLog.show() }
            }
        }
        SettingsCard(title: "Backups", icon: "clock.arrow.circlepath") {
            Text(backups.health.text).foregroundStyle(backups.health.warning ? Theme.Palette.danger : Theme.Palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            HStack {
                Button("See Every Backup…") { openWindow(id: BackupBrowser.windowID) }
                Button("Show in Finder") { reveal(BackupRestorer.backupDir) }
            }
            folder("Second copy", mirror, none: "None", clear: "Remove", message: "Choose a folder for a second copy of each daily backup.") { path in
                restart("Restart") { mirror = path }
            }
            SettingsNote("On another disk, it survives anything that empties this Mac. Changing it restarts the server.")
        }
        SettingsCard(title: "Storage", icon: "internaldrive") {
            folder("Pictures", pictures, none: "This Mac", clear: "Use This Mac", message: "Choose where the server keeps its pictures.") { path in
                restart("Restart") { pictures = path }
            }
            SettingsNote("The server moves them over in the background. Changing it restarts the server.")
            LabeledContent("Library") { Button("Show in Finder") { reveal(LibraryMonitor.database) } }
            ForEach(monitor.disks.disks) { disk in
                LabeledContent(disk.name) {
                    VStack(alignment: .trailing, spacing: 2) {
                        Text(disk.word)
                        ForEach(monitor.disks.logs[disk.name]?.lines(now: Date()) ?? [], id: \.self) {
                            Text($0).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                        }
                    }
                }
            }
        }
        SettingsCard(title: "Version", icon: "info.circle") {
            Text(version).textSelection(.enabled)
            if isOlder { warning("The server still running is from an older build. Restart it to finish the update.") }
        }
        .task(id: server.state) { isOlder = await AppVersion.serverIsOlder() }
        .onAppear {
            loginItem.refresh()
            backups.refresh()
            Task { await monitor.disks.look() }
        }
    }

    private func warning(_ text: String) -> some View {
        Text(text).font(Theme.Font.caption).foregroundStyle(Theme.Palette.danger).fixedSize(horizontal: false, vertical: true)
    }

    private func reveal(_ file: URL) { NSWorkspace.shared.activateFileViewerSelecting([file]) }

    private func folder(_ title: String, _ path: String, none: String, clear: String, message: String,
                        set: @escaping (String) -> Void) -> some View {
        LabeledContent(title) {
            HStack {
                Text(path.isEmpty ? none : (path as NSString).lastPathComponent)
                    .foregroundStyle(Theme.Palette.textSecondary).lineLimit(1).truncationMode(.middle).help(path)
                if !path.isEmpty { Button(clear) { set("") } }
                Button("Choose Folder…") {
                    let panel = NSOpenPanel()
                    (panel.canChooseDirectories, panel.canChooseFiles, panel.canCreateDirectories) = (true, false, true)
                    (panel.prompt, panel.message) = ("Use This Folder", message)
                    if panel.runModal() == .OK, let url = panel.url { set(url.path) }
                }
            }
        }
    }

    /// The folders are read by the server at its start. Whoever is watching is asked about first,
    /// and nothing is changed on a no.
    private func restart(_ yes: String, after change: () -> Void) {
        guard server.state == .running else { return change() }
        guard ServerStartup.shared.mayStopServer(yes) else { return }
        change()
        server.note("restarted from Settings")
        Task { await server.restart() }
    }
}
