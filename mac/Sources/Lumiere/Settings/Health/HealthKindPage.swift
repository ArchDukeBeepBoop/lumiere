import SwiftUI
import LumiereKit

/// Everything found of one kind: what it means, what mends all of it, and each finding with
/// its own way out.
struct HealthKindPage: View {
    let kind: HealthKind
    let app: AppModel
    let desk: HealthDesk
    let identify: (String) -> Void
    let trash: (LibraryHealthIssue.Part, Bool) -> Void

    @State private var query = ""
    @State private var gaps = HealthPlan.Gaps.all
    @State private var isConfirmingIgnore = false

    private var issue: LibraryHealthIssue? { desk.issues?.first { $0.kind == kind.id } }
    /// The few the report came with, until all of them are here.
    private var all: [LibraryHealthIssue.Sample] { desk.whole[kind.id] ?? issue?.samples ?? [] }

    var body: some View {
        let shown = HealthPlan.matching(all, query, gaps: gaps)
        HealthPageHeading(desk: desk, icon: kind.icon, title: kind.title, count: issue?.shown, meaning: kind.meaning)
        if let mend = kind.mend, issue?.shown ?? 0 > 0 {
            HStack(alignment: .firstTextBaseline, spacing: Theme.Space.md) {
                Button(mend.title) { Task { await desk.mend([mend], app) } }
                    .buttonStyle(.borderedProminent)
                    .disabled(desk.isWorking || desk.isFollowing)
                Text(mend.says).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        HealthNote(desk: desk)
        if all.count > 8 { narrowing }
        if shown.isEmpty {
            SettingsNote(all.isEmpty ? (desk.issues == nil ? "Checking…" : "Nothing here now.") : "None of them matches.")
        }
        LazyVStack(alignment: .leading, spacing: Theme.Space.xs) {
            ForEach(shown) { HealthFindingRow(sample: $0, kind: kind, app: app, desk: desk, identify: identify, trash: trash) }
        }
        footer(shown)
    }

    private var narrowing: some View {
        HStack(spacing: Theme.Space.md) {
            TextField("Find one of these", text: $query).textFieldStyle(.roundedBorder).frame(maxWidth: 260)
            if kind.id == "MissingEpisodes" {
                Picker("Show", selection: $gaps) {
                    ForEach(HealthPlan.Gaps.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .fixedSize()
            }
            Spacer(minLength: 0)
        }
    }

    private func footer(_ shown: [LibraryHealthIssue.Sample]) -> some View {
        SettingsSection(title: "") {
            VStack(alignment: .leading, spacing: Theme.Space.sm) {
                if shown.count > 1, desk.whole[kind.id] != nil {
                    Button("Ignore \(shown.count == all.count ? "All" : "These") \(shown.count.formatted())…") { isConfirmingIgnore = true }
                        .settingsLink()
                        .confirmationDialog("Ignore \(shown.count.formatted()) findings?", isPresented: $isConfirmingIgnore, titleVisibility: .visible) {
                            Button("Ignore Them") { Task { await desk.ignore(shown, of: kind, app) } }
                            Button("Cancel", role: .cancel) {}
                        } message: {
                            Text("They stop counting. Each can be brought back from the ignored list. New ones are still told.")
                        }
                }
                Button("Stop Looking for This") { Task { await desk.stopLooking(for: kind, app) } }.settingsLink()
                SettingsNote("It is then listed as ignored, and can be brought back there.")
            }
            .disabled(desk.isWorking)
            .padding(.horizontal, Theme.Space.sm)
        }
    }
}

/// The head of a page inside Library Health, with the way back.
struct HealthPageHeading: View {
    let desk: HealthDesk
    let icon: String
    let title: String
    var count: Int?
    let meaning: String

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            SettingsBackLink("Library Health") { desk.place = nil }.padding(.bottom, Theme.Space.md)
            HStack(alignment: .top, spacing: Theme.Space.md) {
                SettingsIconChip(icon, size: 40, isProminent: true)
                (Text(title).foregroundStyle(Theme.Palette.textPrimary)
                    + Text(count.map { "  " + $0.formatted() } ?? "").foregroundStyle(Theme.Palette.textMuted))
                    .font(Theme.Font.hero).fixedSize(horizontal: false, vertical: true)
            }
            Text(meaning).font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// What is ignored, each to be brought back alone.
struct HealthIgnoredPage: View {
    let app: AppModel
    let desk: HealthDesk

    var body: some View {
        HealthPageHeading(desk: desk, icon: "bell.slash", title: "Ignored", count: desk.ignored.count,
                          meaning: "These are left alone and count for nothing until you bring them back.")
        HealthNote(desk: desk)
        let kinds = Dictionary(grouping: desk.ignored, by: \.healthKind)
        ForEach(kinds.keys.sorted { HealthKind.named($0).title < HealthKind.named($1).title }, id: \.self) { kind in
            let findings = kinds[kind] ?? []
            SettingsSection(title: HealthKind.named(kind).title) {
                ForEach(findings) { finding in
                    HStack(spacing: Theme.Space.md) {
                        Text(finding.isWholeKind ? "No longer looked for" : finding.name).lineLimit(1).truncationMode(.middle)
                            .font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                        Spacer(minLength: 0)
                        Button("Bring Back") { Task { await desk.bringBack([finding], app) } }
                            .accessibilityLabel("Bring back \(finding.isWholeKind ? HealthKind.named(kind).title : finding.name)")
                    }
                    .padding(.vertical, Theme.Space.xs)
                    .padding(.horizontal, Theme.Space.sm)
                }
                if findings.count > 1 {
                    Button("Bring Back All \(findings.count)") { Task { await desk.bringBack(findings, app) } }
                        .settingsLink().padding(.horizontal, Theme.Space.sm)
                }
            }
        }
        .disabled(desk.isWorking)
    }
}
