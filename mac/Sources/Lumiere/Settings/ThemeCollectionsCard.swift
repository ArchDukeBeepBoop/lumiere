import SwiftUI
import LumiereKit

/// Collections by theme — Immortality, Time Loops, Cop Dramas — built on the
/// server from each title's keywords. Each room keeps its own list (server
/// level 18): this card edits the list of the room that is open. Each theme is
/// a switch; your own are a name and the keywords that find them, by tag and,
/// if chosen, by title.
struct ThemeCollectionsCard: View {
    let app: AppModel
    @State private var themes: [CollectionTheme] = []
    /// Nil until a list has been read. A failed read is not an empty list: it
    /// shows nothing to edit, so it can never be saved back over the real one.
    @State private var loaded: Bool?
    @State private var matchNames = true
    @State private var newName = ""
    @State private var newKeywords = ""
    @State private var isBusy = false
    @State private var note: String?

    var body: some View {
        SettingsCard(title: "Theme Collections", icon: "rectangle.stack",
                     subtitle: "Collections by what titles are about") {
            SettingsNote(privateRoom
                ? "This room's themes, kept apart from the main room's. Matched by keyword, and by title where ticked. A theme needs three titles."
                : "Built from each title's keywords on The Movie Database, updated nightly. The private room keeps its own list. A theme needs three titles.")
            if loaded == false {
                Text("Couldn't reach the server for the themes.")
                    .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary)
            }
            ForEach($themes) { $theme in
                Toggle(isOn: $theme.enabled) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(theme.name)
                        Text("\(theme.count ?? 0) titles · "
                             + (theme.ruleSummary ?? theme.keywords.prefix(3).joined(separator: ", "))
                             + (theme.matchNames ? " · by title too" : ""))
                            .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted).lineLimit(1)
                    }
                }
                .toggleStyle(.switch)
                .contextMenu {
                    if theme.rule == nil {
                        Button(theme.matchNames ? "Stop Matching Titles" : "Also Match Titles") {
                            theme.matchNames.toggle()
                            Task { await save() }
                        }
                    }
                    if theme.custom {
                        Button("Remove Theme", role: .destructive) {
                            themes.removeAll { $0.id == theme.id }
                            Task { await save() }
                        }
                    }
                }
            }
            HStack {
                TextField("New theme, e.g. Heists in Space", text: $newName)
                TextField("Keywords, comma separated", text: $newKeywords)
                Button("Add") { add() }
                    .disabled(newName.trimmingCharacters(in: .whitespaces).isEmpty || newKeywords.isEmpty)
            }
            .textFieldStyle(.roundedBorder)
            .disabled(loaded != true)
            Toggle("Also match titles that contain a keyword", isOn: $matchNames)
                .disabled(loaded != true)
            HStack {
                Button(isBusy ? "Building…" : "Save & Build Now") { Task { await save() } }
                    .disabled(isBusy || loaded != true)
                if let note { Text(note).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary) }
            }
        }
        .task(id: privateRoom) {
            matchNames = privateRoom
            await load()
        }
    }

    private var privateRoom: Bool { app.isShowingPrivateLibraries }

    private func load() async {
        guard let client = app.client else { loaded = false; return }
        do {
            themes = try await client.collectionThemes(privateRoom: privateRoom)
            loaded = true
        } catch {
            themes = []
            loaded = false
        }
    }

    private func add() {
        let words = newKeywords.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        themes.append(CollectionTheme(name: newName.trimmingCharacters(in: .whitespaces), keywords: words,
                                      matchNames: matchNames))
        newName = ""
        newKeywords = ""
        Task { await save() }
    }

    private func save() async {
        guard let client = app.client, loaded == true else { return }
        isBusy = true
        defer { isBusy = false }
        do {
            try await client.saveCollectionThemes(themes, privateRoom: privateRoom)
            await load()
            note = "Built. Find them under Collections."
            app.startSync(userInitiated: true)
        } catch {
            note = "Couldn't save: \(error.localizedDescription)"
        }
    }
}
