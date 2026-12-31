import SwiftUI
import LumiereKit
import AppKit

@main
struct LumiereApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @AppStorage("appearance") private var appearance: AppearanceSetting = .auto

    @State private var app = AppModel()
    /// Carries commands down to the player, and the state the playback menus read
    /// back up. The AppKit menu controller pulls from it at the moment a menu
    /// opens, so it needs no observation — which is exactly why it replaced the
    /// scene `@State` a SwiftUI menu bar quietly ignored.
    @State private var bridge = PlayerBridge()

    init() {
        // `--smoke-test`: the release gate's proof that the bundle launches.
        // See Scripts/verify-bundle.sh.
        SmokeTest.runIfAsked()
        QuietSession.forgetOldCache()
        // Quit from inside the private room, its settings are still in place.
        // See `RoomPreferences`.
        RoomPreferences.recoverAtLaunch()
    }

    var body: some Scene {
        Window("Lumiere", id: "main") {
            // Built once the window is meant to be there. See `ClientState`.
            ClientGate { RootView(app: app, bridge: bridge)
                // Also in the environment, not only down the initialiser chain.
                //
                // Most views take it as a property, which is fine where the parent
                // is building them anyway. It does not reach the screens the shell
                // pushes onto a `NavigationStack` from a route — genre browse, the
                // Latest grid, a person's filmography — which are constructed from
                // the route value and have no parent holding a reference. Those read
                // `@Environment(AppModel.self)`, and without this it is nil: their
                // right-click menus were built, compiled, and silently absent.
                .environment(app)
                // Which libraries are plain folders, for the cards that need to know
                // what a `Primary` image is. See `FolderLibraries`.
                .folderLibraries(app.libraries)
                .frame(minWidth: 960, minHeight: 620)
                // Applied to NSApp rather than as a SwiftUI colorScheme so that
                // menus, panels and AppKit-hosted video chrome agree with it.
                .onAppear {
                    appearance.apply()
                    // After `recoverAtLaunch`, so what it put back is not taken for a choice.
                    SettingsJournal.shared.start()
                    // Installed here rather than in applicationDidFinishLaunching:
                    // SwiftUI builds the main menu after launch, so inserting any
                    // earlier means the menus are replaced out from under us.
                    appDelegate.installPlaybackMenus(bridge: bridge)
                }
                .onChange(of: appearance) { appearance.apply() }
            }
        }
        .defaultSize(width: 1280, height: 800)
        // No title bar: the traffic lights float over the page. See `WindowChrome`.
        .windowStyle(.hiddenTitleBar)
        .commands {
            AppCommands(app: app)
            LibraryCommands(app: app)
        }

        // Lumiere Server's switch, folded in from LumiereControl. The icon stays
        // whether or not a window is open; see `DockPresence`.
        MenuBarExtra(isInserted: .constant(!UnseenCopy.isOn)) {
            let server = ServerStartup.shared
            MenuView(app: app, server: server.server, backups: server.backups, monitor: server.monitor)
        } label: {
            MenuIcon(app: app)
        }
        .menuBarExtraStyle(.window)

        Window("Backups", id: BackupBrowser.windowID) {
            BackupBrowser(backups: ServerStartup.shared.backups, server: ServerStartup.shared.server)
        }
        .windowResizability(.contentMinSize)
        .defaultLaunchBehavior(.suppressed)
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    /// Held for the app's lifetime. NSMenu does not retain an item's target, so
    /// letting this go would leave every playback menu item firing into nothing.
    @MainActor private var playbackMenus: PlaybackMenuController?

    func applicationWillFinishLaunching(_ notification: Notification) {
        MainActor.assumeIsolated { if UnseenCopy.isOn { NSApp.setActivationPolicy(.prohibited) } }
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        // Running from a .app bundle, SwiftPM binaries still launch as a
        // background-only process unless the activation policy is set.
        MainActor.assumeIsolated {
            StallWatch.start()
            // Finder › Services › Play in Lumiere. See `FinderService`.
            NSApp.servicesProvider = finderService
            NSUpdateDynamicServices()
            let windowless = DockPresence.opensWindowless(
                arguments: CommandLine.arguments, launchedAsLoginItem: DockPresence.launchedAsLoginItem)
            // To the menu bar only: no Dock icon either, until the window opens.
            if !UnseenCopy.isOn {
                NSApp.setActivationPolicy(windowless ? .accessory : DockPresence.policy(showInDock: DockPresence.showInDock))
            }
            ClientState.shared.launched(windowless: windowless)
            if windowless {
                // SwiftUI opens the main window at launch; at login only the
                // menu icon should appear.
                // The window may not exist yet this early, so after it does.
                DispatchQueue.main.async {
                    for window in NSApp.windows where window.identifier?.rawValue.hasPrefix("main") == true {
                        window.close()
                    }
                    ClientState.shared.launchWindowClosed()
                }
            } else if !UnseenCopy.isOn {
                NSApp.activate(ignoringOtherApps: true)
            }
            ServerStartup.shared.start()
        }
    }

    /// Quitting leaves a launchd server serving; see `ServerStartup.stop`.
    func applicationWillTerminate(_ notification: Notification) {
        MainActor.assumeIsolated { ServerStartup.shared.stop() }
    }

    let finderService = FinderService()

    @MainActor
    func installPlaybackMenus(bridge: PlayerBridge) {
        guard playbackMenus == nil, let mainMenu = NSApp.mainMenu else { return }
        let controller = PlaybackMenuController(bridge: bridge)
        controller.install(into: mainMenu)
        playbackMenus = controller
    }

    /// Finder's Open With, a double-click once Lumiere is the default player,
    /// and a drop on the Dock icon.
    func application(_ application: NSApplication, open urls: [URL]) {
        MainActor.assumeIsolated {
            OpenInbox.shared.receive(urls)
            if !ClientState.shared.isOpen { ClientState.shared.show() }
        }
    }

    @MainActor
    func applicationDockMenu(_ sender: NSApplication) -> NSMenu? { DockMenu.menu() }

    /// Never: the menu icon keeps Lumiere — and its watch over the server —
    /// running with every window closed.
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        DockPresence.quitsWithLastWindow
    }
}
