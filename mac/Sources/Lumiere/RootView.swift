import SwiftUI
import LumiereKit

struct RootView: View {
    @Bindable var app: AppModel
    let bridge: PlayerBridge
    @State private var signIn = SignInModel()
    /// The window's backing. Stored rather than derived so it survives a restart,
    /// and defaulted on because it is what was asked for — the flat canvas is still
    /// one switch away in Settings for anyone reading subtitles over a busy desktop.
    @AppStorage("glassBackground") private var isGlass = true
    /// How much canvas sits over the blur. Below about a third the wallpaper starts
    /// competing with poster art, which is the failure mode of every translucent
    /// media app.
    @AppStorage("glassOpacity") private var glassOpacity = 0.62
    /// Standard or Paper. See `PaperTheme`.
    @AppStorage(PaperTheme.storageKey) private var theme = "standard"
    /// Rebuilds on a change too, for the same reason. See `AccentTheme`.
    @AppStorage(AccentTheme.storageKey) private var accent = AccentTheme.prism.rawValue

    var body: some View {
        Group {
            if app.isRestoring {
                // Not the sign-in form: the session may well be there, and showing
                // "sign in" for the moment it takes to read the stored session is
                // a lie, even a brief one.
                //
                // The same launch screen the shell shows, rather than the bare
                // spinner that used to be here. Startup is one continuous thing to
                // watch, and it was two: a naked spinner on the window's glass for
                // the first few seconds, then a completely different screen with the
                // icon and a status line once the shell appeared. Reading the
                // Keychain is also where a launch can stop dead on a password
                // prompt, which is exactly when saying what is happening earns most.
                LaunchView(status: "Unlocking your account")
            } else if app.isSignedIn {
                // Rebuilt on a theme change: the palette resolves colours when
                // drawn, and a view that is not redrawn keeps the old ones.
                ShellView(app: app, bridge: bridge).id(theme + accent)
            } else {
                SignInView(model: signIn)
            }
        }
        // The grain sits over the page colour and under everything else: this
        // background is layered above the one glassBackground adds below it.
        .background { PaperGrainLayer().ignoresSafeArea() }
        .background { DamaskLayer().environment(app).ignoresSafeArea() }
        // Paper is opaque stock: no desktop showing through it.
        // Nor Black: glass would put the desktop where the black should be.
        .glassBackground(isGlass && BlackTheme.allowsGlass(theme), opacity: glassOpacity)
        .preferredColorScheme(theme == PaperTheme.paper ? .light : theme == BlackTheme.black ? .dark : nil)
        // Files opened from Finder, the Dock or a drop. See `OpenInbox`.
        .onOpenURL { url in
            if url.isFileURL || StreamPlaylist.isStream(url) { OpenInbox.shared.receive([url]) }
        }
        .dropDestination(for: URL.self) { urls, _ in
            let playable = urls.filter {
                !$0.isFileURL || LocalLibrary.isPlayable($0) || $0.hasDirectoryPath || VLCPlaylist.isImportable($0)
            }
            guard !playable.isEmpty else { return false }
            OpenInbox.shared.receive(playable)
            return true
        }
        // A dropped or opened playlist file: saved as a playlist, or played once.
        .confirmationDialog(
            "Import “\(PlaylistImportPrompt.shared.url?.deletingPathExtension().lastPathComponent ?? "")”?",
            isPresented: Binding(get: { PlaylistImportPrompt.shared.url != nil },
                                 set: { if !$0 { PlaylistImportPrompt.shared.url = nil } })
        ) {
            if let url = PlaylistImportPrompt.shared.url {
                Button("Import as Playlist") { Task { await app.importPlaylist(from: url) } }
                Button("Play Now") { app.open([url], asking: false) }
            }
        } message: {
            Text(app.isShowingPrivateLibraries
                 ? "Its titles from the private room are saved as a playlist kept in the room."
                 : "Its titles from your library are saved as a playlist. Files not in the library are skipped.")
        }
        .task(id: app.repository == nil) {
            OpenInbox.shared.handler = { [app] in app.open($0) }
            app.openPending()
        }
        .onAppear {
            signIn.onSignedIn = { client in
                Task { await app.signedIn(client) }
            }
        }
        .task {
            await app.restoreSession()
            // Not awaited. Probing libmpv is `mpv_create` + `mpv_initialize` +
            // destroy, and the first core init in a process costs 0.57s — measured
            // against this very dylib, with the second and third probes at 0.026s,
            // so it is one-time ffmpeg and option-table setup rather than anything
            // this app controls. Awaiting it put that 0.57s between the saved
            // session and the first query, with nothing else in flight and the
            // launch screen up. Nothing on the home path reads the result: the
            // first readers are the player and the settings screen, minutes later.
            app.mpvProbe = Task { await app.probeMPV() }
            // LUMIERE_DEMO=1 seeds a synthetic library so the UI can be built and
            // measured without a server. Does nothing otherwise.
            if DemoFixtures.isEnabled {
                await app.enterDemoMode()
            } else {
                await app.start()
            }
        }
    }
}
