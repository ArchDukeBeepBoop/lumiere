import AppKit
import ControlCore
import Darwin
import LumiereKit
import SwiftUI

/// Whether the client, everything but the menu icon, is loaded.
///
/// A launch to the menu bar builds none of it: `LumiereApp` draws the window's content only
/// once it is open. Before 2026-12-28 such a launch signed in, synced and held a connection
/// behind no window at all, and the server never found that it was not in use.
@MainActor
@Observable
final class ClientState {
    static let shared = ClientState()

    private(set) var isOpen = false
    /// Closing, until the app ends.
    private(set) var isClosing = false
    /// What to go to once the window is there: a title's id, "play:" before it to play it.
    @ObservationIgnored private var pending: String?
    /// Where in Settings to go, likewise.
    @ObservationIgnored private var pendingSettings: (@MainActor () -> Void)?
    /// From the menu icon, which is there from the first moment to the last.
    @ObservationIgnored var showWindow: (() -> Void)?
    /// A window SwiftUI opens by itself at a launch to the menu bar, before it is closed again.
    @ObservationIgnored private var ignoresWindow = false
    @ObservationIgnored private var isShellShown = false

    /// A title asked for from outside belongs to the room it was asked in.
    func clearForRoomChange() { (pending, pendingSettings) = (nil, nil) }

    // MARK: Opening

    func launched(windowless: Bool) {
        ignoresWindow = windowless
        if !windowless { opened() }
    }

    /// The window of a launch to the menu bar has been closed: the next one is meant.
    func launchWindowClosed() { ignoresWindow = false }

    func windowAppeared() {
        if !ignoresWindow { opened() }
    }

    private func opened() {
        guard !isOpen else { return }
        isOpen = true
        // Closed, Lumiere has no Dock icon; it is back with the window.
        let policy = DockPresence.policy(showInDock: DockPresence.showInDock)
        if NSApp.activationPolicy() != policy, !UnseenCopy.isOn {
            NSApp.setActivationPolicy(policy)
            NSApp.activate(ignoringOtherApps: true)
        }
        Diagnostics.log("[client] open")
    }

    func show() {
        opened()
        NSApp.activate(ignoringOtherApps: true)
        showWindow?()
    }

    /// Opens the window at a title, or plays it.
    func go(to id: String, playing: Bool) {
        let place = (playing ? "play:" : "") + id
        if isShellShown {
            show()
            NotificationCenter.default.post(name: .openDetail, object: place)
        } else {
            pending = place
            show()
        }
    }

    /// Opens the window at a place in Settings. Closed, its pages are not there yet to be told.
    func openSettings(_ app: AppModel, at place: SettingsPlace) {
        if !isShellShown { pendingSettings = { app.openSettings(at: place) } }
        show()
        if isShellShown { app.openSettings(at: place) }
    }

    /// The pages are there, or gone.
    func shell(isShown: Bool) {
        isShellShown = isShown
        guard isShown else { return }
        if let open = pendingSettings {
            pendingSettings = nil
            Task { open() }
        }
        guard let place = pending else { return }
        pending = nil
        // After this pass, when the pages have begun to listen.
        DispatchQueue.main.async { NotificationCenter.default.post(name: .openDetail, object: place) }
    }

    // MARK: Closing

    /// Ends the client and leaves the menu icon and the server. See `ClientRelaunch`.
    func close(_ app: AppModel) async {
        guard isOpen, !isClosing, await mayInterrupt(app) else { return }
        isClosing = true
        // The film, then the room, then the pages: the order leaving the room has.
        app.closeFilm()
        app.music.pause()
        await app.leaveRoom()
        // Where the film was is saved after its page has gone.
        try? await Task.sleep(for: .milliseconds(200))
        for _ in 0..<40 where PlayerSaves.waiting > 0 { try? await Task.sleep(for: .milliseconds(100)) }
        for window in NSApp.windows where window.styleMask.contains(.titled) { window.close() }
        guard ServerStartup.shared.server.mode == .agent else {
            // The server is this app's own child and would end with it. The window is gone;
            // the rest has to stay.
            isClosing = false
            NSApp.setActivationPolicy(.accessory)
            return
        }
        do {
            try ClientRelaunch.process(waitingFor: getpid(), app: Bundle.main.bundleURL).run()
        } catch {
            isClosing = false
            Diagnostics.log("[client] could not close: \(error.localizedDescription)")
            app.report("Lumiere could not close and keep its menu icon.", actionTitle: "")
            return show()
        }
        Diagnostics.log("[client] closed; the server goes on")
        NSApp.terminate(nil)
    }

    private func mayInterrupt(_ app: AppModel) async -> Bool {
        guard await app.downloads?.active != nil else { return true }
        return MenuAsk.confirm("Close Lumiere during a download?",
                               "The download starts again when you next open Lumiere.", "Close Lumiere")
    }

    /// What this app holds in memory, as Activity Monitor counts it.
    static func memory() -> Int64? {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let result = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        return result == KERN_SUCCESS ? Int64(info.phys_footprint) : nil
    }
}

/// Films whose place is still being saved, their player already gone.
@MainActor
enum PlayerSaves {
    private(set) static var waiting = 0

    static func save(_ work: @escaping @MainActor () async -> Void) {
        waiting += 1
        Task {
            await work()
            waiting -= 1
        }
    }
}

@MainActor
enum MenuAsk {
    static func confirm(_ question: String, _ consequence: String, _ yes: String) -> Bool {
        let alert = NSAlert()
        alert.messageText = question
        alert.informativeText = consequence
        alert.addButton(withTitle: yes)
        alert.addButton(withTitle: "Cancel")
        NSApp.activate(ignoringOtherApps: true)
        return alert.runModal() == .alertFirstButtonReturn
    }
}
