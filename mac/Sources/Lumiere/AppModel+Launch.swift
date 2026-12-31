import Foundation
import LumiereKit

/// When the app stops looking like it is starting up.
///
/// Split from AppModel.swift for the project's 300-line rule.
extension AppModel {

    /// Starts the app up, once however often the window opens.
    ///
    /// SwiftUI runs a window's task again each time the window comes back, and cancels
    /// it when the window closes. Started to the menu bar, the app then built a second
    /// repository when its window was opened: Home read the first, the private room was
    /// told to the second, and the room came up empty (2026-12-26). So the work is the
    /// app's own, and a window only waits for it.
    func launchOnce() async {
        openedAt = Date()
        if launch == nil {
            launch = Task {
                await restoreSession()
                // Not awaited: the first libmpv start in a process costs 0.57s, and
                // nothing on the way to Home reads the answer.
                mpvProbe = Task { await probeMPV() }
                // LUMIERE_DEMO=1 seeds a synthetic library, for work without a server.
                if DemoFixtures.isEnabled { await enterDemoMode() } else { await start() }
            }
        }
        await launch?.value
    }

    /// Logs how long the launch screen was up, from the window opening: counted
    /// from the app's own start, a night in the menu bar read as a slow launch.
    /// Called when the home screen reports its first load.
    func noteReady() {
        guard !didNoteReady else { return }
        didNoteReady = true
        let seconds = Date().timeIntervalSince(openedAt)
        Diagnostics.log(String(format: "[launch] ready in %.2fs", seconds))
        DiskKeeper.shared.start(self)
        Task { await fillPosterSourcesOnce() }
        Task { await keepFactsFresh() }
    }

    /// Whether the app is finished starting up and worth showing.
    ///
    /// Deliberately not "the sync has finished": a full pass over 45,000 items is
    /// minutes, and a splash that sits there for minutes is a hang. This is the
    /// point where every service is up and the first screen is drawn — the sync
    /// carries on behind it with its own progress in the sidebar.
    ///
    /// The empty-library clause is for a first-ever launch, where there is no cache
    /// to read and the only thing that can fill the home screen is the sync. Held
    /// there rather than revealing an empty app that looks like it found nothing.
    /// Runs one step of `start()`, logging it if it held the launch up. See `LaunchSteps`.
    func launchStep(_ name: String, _ body: () async -> Void) async {
        let began = Date()
        await body()
        if let line = LaunchSteps.line(name, seconds: Date().timeIntervalSince(began)) { Diagnostics.log(line) }
    }

    var isReady: Bool { repository != nil && !libraries.isEmpty && homeDidLoad }
}
