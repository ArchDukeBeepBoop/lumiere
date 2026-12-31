import AppKit
import ControlCore
import ServiceManagement
import SwiftUI

/// The server's name, how it is, and its switch.
struct MenuHeader: View {
    @Bindable var server: ServerProcess
    let monitor: LibraryMonitor

    private var isServing: Bool { server.state == .running }

    var body: some View {
        HStack(spacing: 10) {
            Image(nsImage: ServerIcon.image(lit: isServing, size: 34))
            VStack(alignment: .leading, spacing: 1) {
                Text("Lumiere Server").font(ControlMenu.title)
                status.font(ControlMenu.caption).foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
            Toggle("Lumiere Server", isOn: Binding(get: { isServing || server.state == .starting }, set: { turn($0) }))
                .labelsHidden().toggleStyle(.switch).controlSize(.small)
                // It would only refuse again.
                .disabled(server.libraryMissing)
        }
        .padding(.horizontal, ControlMenu.gutter + 2)
        .padding(.top, 4)
    }

    private func turn(_ on: Bool) {
        if on { server.start() } else if ServerStartup.shared.mayStopServer("Stop the Server") { server.stop() }
    }

    @ViewBuilder private var status: some View {
        switch server.state {
        case .running:
            if let who = monitor.now?.whoWatches {
                Text(who).foregroundStyle(ControlMenu.accent)
            } else {
                TimelineView(.periodic(from: .now, by: 30)) { Text(uptime(at: $0.date)) }
            }
        case .starting: Text("Starting…")
        case .stopped: Text("Off. No device can watch.")
        case .failed where server.libraryMissing: Text("Its library is missing").foregroundStyle(.red)
        case .failed(let why): Text(why).foregroundStyle(.red)
        }
    }

    private func uptime(at now: Date) -> String {
        guard let since = server.startedAt else { return "On" }
        let f = DateComponentsFormatter()
        f.unitsStyle = .abbreviated
        f.maximumUnitCount = 2
        f.allowedUnits = [.day, .hour, .minute]
        return "On for \(f.string(from: max(60, now.timeIntervalSince(since))) ?? "")"
    }
}

/// Only there when the server needs a person.
struct MenuTroubleRows: View {
    let server: ServerProcess

    var body: some View {
        if server.libraryMissing {
            MissingLibraryRows(server: server)
        } else if case .failed = server.state {
            MenuCommand(title: "Show Server Log") { ServerLog.show() }
        }
        if let problem = server.agentProblem {
            MenuNote(text: problem, tint: .red)
            MenuCommand(title: "Open Login Items…") { SMAppService.openSystemSettingsLoginItems() }
        }
    }
}

/// Where a phone or TV finds the server. A click copies it, or opens the setting that shares it.
struct MenuAddressRow: View {
    let monitor: LibraryMonitor
    let openSharing: () -> Void
    @State private var isCopied = false

    private var address: String? {
        monitor.stats?.listensOnNetwork == true ? monitor.lanAddress.map { $0 + ":8098" } : nil
    }

    var body: some View {
        MenuRow(symbol: address == nil ? "wifi.slash" : "wifi", title: "Phone and TV",
                detail: isCopied ? "Copied" : address ?? (monitor.stats?.listensOnNetwork == true ? "No network" : "Not shared")) {
            guard let address else { return openSharing() }
            NSPasteboard.general.clearContents()
            NSPasteboard.general.setString("http://" + address, forType: .string)
            isCopied = true
            Task {
                try? await Task.sleep(for: .seconds(1.6))
                isCopied = false
            }
        }
        .help(address == nil ? "Open the setting for sharing on your home network" : "Copy the address")
    }
}
