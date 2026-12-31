import SwiftUI
import LumiereKit

/// The copies of one thing side by side, and the choice between them.
struct CopyCompareSheet: View {
    let sample: LibraryHealthIssue.Sample
    let kind: HealthKind
    let app: AppModel
    let desk: HealthDesk

    @State private var watched: [String: Bool] = [:]
    @State private var keeping: LibraryHealthIssue.Part?
    @State private var takesAlike = false
    @Environment(\.dismiss) private var dismiss

    private var parts: [LibraryHealthIssue.Part] { sample.parts ?? [] }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.lg) {
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                Text(sample.lines(as: kind.id).title).font(Theme.Font.title).foregroundStyle(Theme.Palette.textPrimary)
                if let detail = sample.lines(as: kind.id).detail {
                    Text(detail).font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
                }
            }
            ScrollView([.horizontal, .vertical]) { table }
                .frame(maxHeight: 460)
            if let keeping, let choice = CopyComparison.Choice(keeping: keeping, of: sample) {
                question(choice)
            } else {
                HStack {
                    SettingsNote("What differs is in bold.")
                    Spacer()
                    Button("Close") { dismiss() }.keyboardShortcut(.cancelAction)
                }
            }
        }
        .padding(Theme.Space.xl)
        .frame(minWidth: 620, idealWidth: 760, maxWidth: 980)
        .background(Theme.Palette.canvas)
        .task { watched = await desk.watched(sample, app) }
    }

    private var table: some View {
        Grid(alignment: .topLeading, horizontalSpacing: Theme.Space.xl, verticalSpacing: Theme.Space.sm) {
            ForEach(CopyComparison.rows(parts, watched: watched)) { row in
                GridRow {
                    Text(row.title).foregroundStyle(Theme.Palette.textMuted).gridColumnAlignment(.trailing)
                    ForEach(Array(row.values.enumerated()), id: \.offset) { _, value in
                        Text(value)
                            .fontWeight(row.differs ? .semibold : .regular)
                            .foregroundStyle(row.differs ? Theme.Palette.textPrimary : Theme.Palette.textSecondary)
                            .frame(maxWidth: 280, alignment: .leading)
                            .textSelection(.enabled)
                    }
                }
                .font(Theme.Font.body)
            }
            GridRow {
                Color.clear.gridCellUnsizedAxes([.horizontal, .vertical])
                ForEach(parts) { part in
                    Button(keeping?.id == part.id ? "Keeping This One" : "Keep This One") { keeping = part; takesAlike = false }
                        .disabled(keeping?.id == part.id || desk.isWorking)
                        .accessibilityLabel("Keep \(part.file?.file ?? part.name)")
                }
            }
        }
        .padding(.vertical, Theme.Space.xs)
    }

    private func question(_ choice: CopyComparison.Choice) -> some View {
        let alike = CopyComparison.alike(choice, in: desk.whole[kind.id] ?? [])
        let all = takesAlike ? [choice] + alike : [choice]
        let files = all.reduce(0) { $0 + $1.gone.count }
        return VStack(alignment: .leading, spacing: Theme.Space.md) {
            Text("\(files == 1 ? "One file goes" : "\(files) files go") to the Trash, \(ByteCountFormatter.string(fromByteCount: CopyComparison.size(all), countStyle: .file)). What was watched is kept.")
                .font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
            if !alike.isEmpty {
                Toggle("Do the same for \(alike.count) more in these folders", isOn: $takesAlike)
            }
            HStack(spacing: Theme.Space.md) {
                Button("Move to Trash") { finish { await desk.keep(all, app) } }
                    .buttonStyle(.borderedProminent)
                Button("Hide Instead") { finish { await desk.hide(all, of: kind, app) } }
                    .help("The files stay where they are, off this Mac’s shelves.")
                Spacer()
                Button("Cancel") { keeping = nil }.keyboardShortcut(.cancelAction)
            }
            .disabled(desk.isWorking)
        }
        .padding(Theme.Space.lg)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
    }

    private func finish(_ work: @escaping () async -> Void) {
        dismiss()
        Task { await work() }
    }
}
