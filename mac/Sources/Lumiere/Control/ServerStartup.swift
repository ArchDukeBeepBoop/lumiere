import AppKit
import ControlCore
import SwiftUI

/// Everything that must happen at launch, whether or not anyone opens the menu.
///
/// An app delegate rather than a `.task` on the menu's content view, and the
/// difference is not stylistic: `MenuBarExtra(.window)` does not build its
/// content until the icon is clicked, so startup work attached there simply does
/// not run. The app sat in the menu bar with the server stopped until you opened
/// the menu — which is the one moment you least need it to start.
@MainActor
final class ServerStartup {
    static let shared = ServerStartup()

    let server = ServerProcess()
    let loginItem = LoginItem()
    let backups = BackupRestorer()
    let monitor = LibraryMonitor()
    let notifier = Notifier()

    private var watcher: Task<Void, Never>?

    /// Called by `AppDelegate` at launch.
    func start() {
        // Before anything reads them: the server's settings file is written
        // from these. See `ControlSettingsMigration`.
        ControlSettingsMigration.run()
        loginItem.enableOnFirstRun()
        watcher = Task { [weak self] in await self?.run() }
    }

    /// Quitting leaves a launchd server serving — that is the point of it.
    /// Only a child process, the fallback, is stopped: an orphan would hold
    /// port 8098 against the next launch with nothing left to stop it.
    func stop() {
        watcher?.cancel()
        if server.mode == .child { server.stop() }
    }

    /// Someone in another room would only see their film end.
    func mayStopServer(_ yes: String) -> Bool {
        monitor.readNow()
        guard let who = monitor.now?.whoWatches else { return true }
        return MenuAsk.confirm("\(who). Stop anyway?", "What is playing from the server ends. Its place is kept.", yes)
    }

    /// Set when the watchdog stopped trying, so a server it gave up on stays
    /// down until someone starts it from the menu.
    private var gaveUp = false

    /// Restarts, or gives up and says so. A server this app did not start is
    /// only reported: signalling a process found already running is not this
    /// app's to do.
    private func act(_ action: Watchdog.Action, why: String) async {
        switch action {
        case .none:
            break
        case .restart(let pause):
            guard server.ownsProcess || server.state != .running else {
                notifier.serverStopped("A server started elsewhere is not answering.")
                return
            }
            server.note("restarting the server: \(why)")
            await server.stopAndWait()
            try? await Task.sleep(for: pause)
            server.start()
        case .giveUp:
            gaveUp = true
            let reason = "Stopped after five restarts in ten minutes. Show Server Log says why."
            server.note("gave up: \(why), five restarts in ten minutes")
            server.giveUp(reason)
            notifier.serverStopped(reason)
        }
    }

    private func run() async {
        // Adopt before starting, always. A server left running from a terminal
        // or a previous launch would otherwise be met with a second one, and
        // the port clash reported as a failure — exactly the confusion this app
        // exists to remove.
        await server.setUp()
        if server.mode == .agent {
            await server.sync()
        } else {
            await server.adoptIfAlreadyRunning()
        }
        if server.state == .stopped {
            server.start()
        }
        // A slow poll: the interesting transitions are ones this app caused and
        // already knows about. This catches only the others — a server that
        // died.
        var beat = 0
        var dog = Watchdog()
        var toldMissing = false
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(5))
            var answered = await server.sync()
            switch server.state {
            case .running:
                // Asked again before a silence counts: a busy Mac can miss one.
                if !answered { answered = await server.isLive() }
                let action = dog.probed(answered: answered, now: Date())
                await act(action, why: "it stopped answering for 15 seconds")
            case .failed(let why) where server.mode == .child && !server.libraryMissing && !gaveUp:
                // A stop nobody asked for: `.failed` is only ever set by the
                // process exiting on its own, never by Stop in the menu. An
                // agent's crashes are launchd's to restart; hangs are above.
                await act(dog.crashed(now: Date()), why: "it stopped by itself (\(why))")
            default:
                break
            }
            // One notification for a missing library — the one stop that needs
            // a person — and it is withdrawn once the server is back.
            if server.libraryMissing, !toldMissing {
                notifier.serverStopped("The library is missing. Open the menu to restore a backup.")
                toldMissing = true
            }
            if server.state == .running {
                if gaveUp || toldMissing { notifier.serverBack() }
                gaveUp = false
                toldMissing = false
            }
            if monitor.isShown { monitor.readNow() }
            // Library numbers every 15 s, for an open menu only.
            beat += 1
            if beat % 3 == 0, monitor.isShown { await monitor.refresh() }
            // Every minute, so a dropped connection is known by its time.
            if beat % 12 == 0 { await monitor.disks.look() }
        }
    }
}
