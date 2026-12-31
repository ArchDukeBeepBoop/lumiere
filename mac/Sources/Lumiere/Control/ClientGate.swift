import SwiftUI

/// The window's content, once the client is open. See `ClientState`.
struct ClientGate<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        Group {
            if ClientState.shared.isOpen { content() } else { Color.clear.frame(minWidth: 960, minHeight: 620) }
        }
        .background { if UnseenCopy.isOn { HidesUnseenCopy() } }
        .onAppear { ClientState.shared.windowAppeared() }
    }
}

/// The icon in the menu bar. There as long as the app is, so it is what opens the window.
struct MenuIcon: View {
    let app: AppModel
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        Image(nsImage: ServerGlyph.image(running: ServerStartup.shared.server.state == .running))
            .onAppear {
                ClientState.shared.showWindow = { openWindow(id: "main") }
                DockTarget.shared.close = { Task { await ClientState.shared.close(app) } }
            }
    }
}
