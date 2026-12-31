import SwiftUI
import LumiereKit

/// Library Health: a verdict, what Lumiere can mend by itself, and what is left to decide.
/// Each finding opens a page with all of it. Drawn from `HealthKind.all`.
struct LibraryHealthPage: View {
    let app: AppModel
    var desk = HealthDesk.shared

    /// The file waiting for the Move to Trash confirmation, with the kind it was found as.
    @State var trashing: LibraryHealthIssue.Part?
    /// Its path and size, read before the question appears. See `askToTrash`.
    @State var trashingNote = ""
    @State private var identifying: LibraryEntry?

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.xl) {
            switch desk.place {
            case nil: HealthFront(app: app, desk: desk)
            case .ignored: HealthIgnoredPage(app: app, desk: desk)
            case .smaller: HealthSmallerPage(app: app, desk: desk)
            case .kind(let kind):
                HealthKindPage(kind: HealthKind.named(kind), app: app, desk: desk, identify: identify, trash: askToTrash).id(kind)
                    .sheet(item: Bindable(desk).comparing) { CopyCompareSheet(sample: $0, kind: HealthKind.named(kind), app: app, desk: desk) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .task(id: desk.place) { await desk.loadIfOld(app) }
        .task(id: desk.isFollowing) { await desk.watch(app) }
        .stepsBack(while: desk.place != nil) { desk.place = nil }
        .homeIdentifySheet(entry: $identifying, app: app) { await desk.load(app) }
        .confirmationDialog(
            "Move \(trashing?.name ?? "this file") to the Trash?",
            isPresented: Binding(get: { trashing != nil }, set: { if !$0 { trashing = nil } })
        ) {
            Button("Move to Trash", role: .destructive) {
                guard let file = trashing else { return }
                Task {
                    await desk.act(app, orSay: "Not moved.") { _ in
                        try await app.repository?.deleteToTrash(itemId: file.id)
                        app.reportTrashed(file.name)
                    }
                }
            }
        } message: {
            Text(trashingNote)
        }
    }

    private func identify(_ id: String) {
        Task {
            identifying = try? await app.repository?.entry(id: id)
            if identifying == nil { desk.note = "This Mac has not read that show yet. Try again after the next sync." }
        }
    }

    /// Finds the file's path and size, then asks.
    private func askToTrash(_ file: LibraryHealthIssue.Part, isCopy: Bool) {
        Task {
            let path = (try? await app.repository?.entry(id: file.id))?.item.path
            let bytes = await DiskQueue.read {
                path.flatMap { try? FileManager.default.attributesOfItem(atPath: $0)[.size] as? Int64 }
            }
            let size = bytes.map { ByteCountFormatter.string(fromByteCount: $0, countStyle: .file) }
            let after = isCopy ? "The other copy stays." : "It can be put back from the Trash."
            trashingNote = [path, size, after].compactMap(\.self).joined(separator: "\n")
            trashing = file
        }
    }
}

/// The front of the page.
private struct HealthFront: View {
    let app: AppModel
    @Bindable var desk: HealthDesk
    @State private var showsWell = false

    var body: some View {
        if let issues = desk.issues {
            verdict(issues)
            if desk.isPlanning { HealthPlanCard(steps: HealthPlan.steps(issues), app: app, desk: desk) { desk.isPlanning = false } }
            if !desk.mended.isEmpty { mended }
            ForEach(HealthKind.Group.allCases, id: \.self) { group in
                let found = HealthPlan.found(issues, in: group)
                if !found.isEmpty {
                    SettingsSection(title: group.rawValue) {
                        VStack(spacing: Theme.Space.xs) {
                            ForEach(found) { issue in HealthRow(issue: issue) { desk.place = .kind(issue.kind) } }
                        }
                    }
                }
                if group == .first, let smaller = desk.smaller, smaller.videos > 0 { space(smaller) }
            }
            quiet(issues)
            passes
        } else {
            SettingsNote(desk.note ?? "Checking…")
            if desk.note != nil { Button("Try Again") { Task { await desk.load(app) } } }
        }
    }

    private func verdict(_ issues: [LibraryHealthIssue]) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            Text(HealthPlan.verdict(issues))
                .font(Theme.Font.title).foregroundStyle(Theme.Palette.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
            if let checked = desk.checkedAt {
                Text("Checked \(checked.formatted(date: .omitted, time: .shortened))")
                    .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
            }
            HStack(spacing: Theme.Space.sm) {
                if !HealthPlan.steps(issues).isEmpty {
                    Button("Mend What Lumiere Can…") { desk.isPlanning.toggle() }.buttonStyle(.borderedProminent)
                }
                Button("Check Again") { Task { await desk.load(app) } }
            }
            .disabled(desk.isWorking)
            HealthNote(desk: desk)
        }
    }

    private var mended: some View {
        SettingsSection(title: "Mended since Lumiere opened") {
            ForEach(desk.mended) { entry in
                HStack(spacing: Theme.Space.sm) {
                    Text(entry.text).font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                    Text(entry.at.formatted(date: .omitted, time: .shortened))
                        .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                    Spacer(minLength: 0)
                    if entry.undo != nil {
                        Button("Undo") { Task { await desk.undo(entry, app) } }
                            .disabled(desk.isWorking)
                            .accessibilityLabel("Undo: \(entry.text)")
                    }
                }
                .padding(.vertical, Theme.Space.xs)
                .padding(.horizontal, Theme.Space.sm)
            }
        }
    }

    private func space(_ smaller: MadeSmaller) -> some View {
        let more = smaller.stillToFree
        return SettingsSection(title: "Space") {
            HealthLine(icon: "arrow.down.right.and.arrow.up.left", title: "Freed by smaller copies",
                       caption: "\(smaller.videos.formatted()) \(smaller.videos == 1 ? "video" : "videos")"
                           + (more > 0 ? ". About \(HealthSmallerPage.size(more)) more could be freed." : ""),
                       figure: HealthSmallerPage.size(smaller.freed)) { desk.place = .smaller }
        }
    }

    /// What was looked for and not found, and what is left alone.
    private func quiet(_ issues: [LibraryHealthIssue]) -> some View {
        let well = HealthPlan.well(issues)
        return SettingsSection(title: "") {
            VStack(alignment: .leading, spacing: Theme.Space.sm) {
                if !well.isEmpty {
                    HStack(spacing: Theme.Space.sm) {
                        Image(systemName: "checkmark.circle").foregroundStyle(Theme.Palette.success)
                        Text("\(well.count) other \(well.count == 1 ? "check" : "checks") found nothing").font(Theme.Font.body)
                        Button(showsWell ? "Hide" : "Show") { showsWell.toggle() }.settingsLink()
                    }
                    if showsWell {
                        ForEach(well) { issue in
                            Text(HealthKind.named(issue.kind).title)
                                .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                                .padding(.leading, Theme.Space.xl)
                        }
                    }
                }
                HStack(spacing: Theme.Space.sm) {
                    Image(systemName: "bell.slash").foregroundStyle(Theme.Palette.textMuted)
                    Text(desk.ignored.isEmpty ? "Nothing is ignored" : "\(desk.ignored.count) ignored").font(Theme.Font.body)
                    if !desk.ignored.isEmpty { Button("Show") { desk.place = .ignored }.settingsLink() }
                }
            }
            .padding(.horizontal, Theme.Space.sm)
        }
    }

    /// The two passes the server also runs by itself, whenever someone wants them now.
    private var passes: some View {
        SettingsSection(title: "Run now") {
            VStack(alignment: .leading, spacing: Theme.Space.md) {
                pass("Read the Folders", "Finds what was added or moved, and tidies what no longer matches your folders.") {
                    await desk.mend([.readFolders], app)
                }
                pass("Look Up Names and Cast", "Asks the movie databases about whatever has no name, description or cast.") {
                    await desk.lookUpNames(app)
                }
            }
            .padding(.horizontal, Theme.Space.sm)
        }
    }

    private func pass(_ title: String, _ says: String, _ run: @escaping () async -> Void) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.md) {
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                Text(says).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted).fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
            Button("Run") { Task { await run() } }
                .disabled(desk.isWorking || desk.isFollowing)
                .accessibilityLabel("Run: \(title)")
        }
    }
}

/// What just happened, or how far the server is.
struct HealthNote: View {
    let desk: HealthDesk

    var body: some View {
        if let progress = desk.progress {
            HStack(spacing: Theme.Space.sm) {
                ProgressView().controlSize(.small)
                Text(progress).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary).monospacedDigit()
            }
        }
        if let note = desk.note {
            Text(note).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// One kind of finding, and the way into it.
private struct HealthRow: View {
    let issue: LibraryHealthIssue
    let open: () -> Void

    var body: some View {
        let kind = HealthKind.named(issue.kind)
        HealthLine(icon: kind.icon, isProminent: kind.group == .first, title: kind.title,
                   caption: issue.changeSinceYesterday ?? SettingsExplanation.split(kind.meaning).0,
                   isNews: issue.changeSinceYesterday != nil, figure: issue.shown.formatted(), open: open)
    }
}
