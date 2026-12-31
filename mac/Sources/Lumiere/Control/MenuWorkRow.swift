import ControlCore
import SwiftUI

/// What the server is doing on its own, and a way to have it wait.
struct MenuWorkRow: View {
    let now: ServerNow
    let monitor: LibraryMonitor
    @State private var isHovering = false

    private var isPaused: Bool { monitor.pausedUntil != nil }

    var body: some View {
        SwiftUI.Menu {
            if isPaused {
                Button("Go On Now") { monitor.pause(until: nil) }
            } else {
                Section("Backups are still made, and nothing playing is touched.") {
                    Button("Pause for an Hour") { monitor.pause(until: Date().addingTimeInterval(3600)) }
                    Button("Pause until Tomorrow Morning") { monitor.pause(until: ServerFiles.tomorrowMorning()) }
                }
            }
        } label: {
            HStack(spacing: 10) {
                IconCircle(symbol: isPaused ? "pause.fill" : "gearshape.2.fill", active: isPaused)
                Text(isPaused || !now.working.isEmpty ? now.work(pausedUntil: monitor.pausedUntil) : "Background Work")
                    .font(ControlMenu.body).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 8)
                Text(isPaused ? "Go On" : "Pause").font(ControlMenu.caption).foregroundStyle(.secondary)
            }
            .padding(.horizontal, 8)
            .frame(minHeight: ControlMenu.rowHeight)
            .background(Hover(isOn: isHovering))
            .contentShape(Rectangle())
        }
        .menuStyle(.button)
        .buttonStyle(.plain)
        .menuIndicator(.hidden)
        .onHover { isHovering = $0 }
        .padding(.horizontal, ControlMenu.gutter - 6)
    }
}
