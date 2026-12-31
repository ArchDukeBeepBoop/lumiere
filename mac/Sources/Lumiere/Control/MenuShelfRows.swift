import ControlCore
import SwiftUI

/// Continue Watching in the menu: a click plays the title where it was left.
struct MenuShelfRows: View {
    let titles: [MenuShelf.Title]

    var body: some View {
        MenuSection(text: "Continue Watching")
        ForEach(titles) { MenuShelfRow(title: $0) }
    }
}

private struct MenuShelfRow: View {
    let title: MenuShelf.Title
    @State private var isHovering = false

    var body: some View {
        Button { ClientState.shared.go(to: title.id, playing: true) } label: {
            HStack(spacing: 10) {
                ZStack {
                    Circle().stroke(Color.primary.opacity(0.12), lineWidth: 2)
                    Circle().trim(from: 0, to: title.progress)
                        .stroke(ControlMenu.accent, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                    Image(systemName: "play.fill").font(.system(size: 9)).foregroundStyle(.primary)
                }
                .frame(width: ControlMenu.iconCircle - 2, height: ControlMenu.iconCircle - 2)
                .padding(1)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title.name).font(ControlMenu.body).lineLimit(1)
                    if let detail = title.detail {
                        Text(detail).font(ControlMenu.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
                Spacer(minLength: 8)
                Text("\(title.minutesLeft) min left").font(ControlMenu.caption).foregroundStyle(.secondary).monospacedDigit()
            }
            .padding(.horizontal, 8)
            .frame(minHeight: ControlMenu.rowHeight + (title.detail == nil ? 0 : 6))
            .background(Hover(isOn: isHovering))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { isHovering = $0 }
        .contextMenu { Button("Open Its Page") { ClientState.shared.go(to: title.id, playing: false) } }
        .padding(.horizontal, ControlMenu.gutter - 6)
        .accessibilityLabel("Play \(title.name), \(title.minutesLeft) minutes left")
    }
}
