import AppKit
import SwiftUI
import LumiereKit

/// One finding: what it is, its likeliest way out as a button, and the rest in its menu.
struct HealthFindingRow: View {
    let sample: LibraryHealthIssue.Sample
    let kind: HealthKind
    let app: AppModel
    let desk: HealthDesk
    let identify: (String) -> Void
    let trash: (LibraryHealthIssue.Part, Bool) -> Void

    private var parts: [LibraryHealthIssue.Part] { sample.parts ?? [] }
    private var title: String { sample.lines(as: kind.id).title }
    /// What can be done about each of its parts, where the choice is between them.
    private var choice: HealthKind.Offer? { kind.offers.first { [.hideCopy, .trashCopy, .merge].contains($0) } }

    /// What is offered for this one: nothing about a file where there is none.
    private var offers: [HealthKind.Offer] {
        kind.offers.filter { offer in
            switch offer {
            case .finder: !sample.path.isEmpty
            case .hideCopy, .trashCopy, .merge: false // on the copies' own lines
            case .compare: parts.count > 1 && parts.allSatisfy { $0.file != nil }
            case .ignoreSeason: parts.count > 1
            default: true
            }
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.xs) {
            HStack(spacing: Theme.Space.sm) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                        .lineLimit(1).truncationMode(.middle)
                    if let detail = sample.lines(as: kind.id).detail {
                        Text(detail).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                            .lineLimit(2).fixedSize(horizontal: false, vertical: true)
                    }
                }
                .help(sample.path.isEmpty || kind.id == "OrderSuggestions" ? sample.name : sample.path)
                Spacer(minLength: Theme.Space.sm)
                if let first = offers.first, first == .compare || choice == nil, first != .ignoreSeason { button(first) }
                Menu {
                    menu
                } label: {
                    Image(systemName: "ellipsis").font(Theme.Glyph.md(.semibold))
                }
                .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                .accessibilityLabel("More for \(title)")
            }
            ForEach(parts) { part in line(part) }
        }
        .disabled(desk.isWorking)
        .padding(.horizontal, Theme.Space.md)
        .padding(.vertical, Theme.Space.sm)
        .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
        .contextMenu { menu }
    }

    @ViewBuilder
    private var menu: some View {
        ForEach(offers, id: \.self) { offer in
            if offer == .ignoreSeason {
                ForEach(parts) { season in
                    Button("Ignore \(season.name.components(separatedBy: ":").first ?? "Season")") { Task { await desk.ignoreSeason(season, app) } }
                }
            } else if offer != .findSeries { // a button of its own, with a search in it
                button(offer)
            }
        }
        Divider()
        Button("Ignore") { Task { await desk.ignore([sample], of: kind, app) } }
    }

    @ViewBuilder
    private func button(_ offer: HealthKind.Offer) -> some View {
        switch offer {
        case .findSeries:
            if let client = app.client {
                SeriesFinder(client: client, collectionId: sample.id, name: sample.name) { note in
                    Task { await desk.load(app); desk.note = note }
                }
            }
        case .compare: Button(offer.rawValue) { desk.comparing = sample }
        case .finder:
            Button(offer.rawValue) {
                NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: sample.path, isDirectory: false)])
            }
        case .trash: Button(offer.rawValue) { trash(.init(id: sample.id, name: title), false) }
        case .hide: Button(offer.rawValue) { Task { await desk.hide(sample.id, named: title, app) } }
        case .identify: Button(offer.rawValue) { identify(sample.id) }
        case .useOrder: Button(offer.rawValue) { Task { await desk.useOrder(sample, app) } }
        case .moveToSeason: Button(offer.rawValue) { Task { await desk.moveToSeason(sample, app) } }
        case .hideCopy, .trashCopy, .merge, .ignoreSeason: EmptyView()
        }
    }

    /// A copy, or a collection this one repeats, with what can be done about that one.
    @ViewBuilder
    private func line(_ part: LibraryHealthIssue.Part) -> some View {
        if choice != nil || part.file != nil {
            HStack(spacing: Theme.Space.sm) {
                Text(part.name).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary)
                    .lineLimit(1).truncationMode(.middle).help(part.name)
                Spacer(minLength: Theme.Space.sm)
                switch choice {
                case .merge: Button("Merge into This") { Task { await desk.merge(sample, into: part, app) } }
                case .trashCopy: Button("Move to Trash…") { trash(part, true) }
                case .hideCopy: Button("Hide This Copy") { Task { await desk.hide(part.id, named: "That copy", app) } }
                default: EmptyView()
                }
            }
            .controlSize(.small)
            .padding(.leading, Theme.Space.md)
        }
    }
}
