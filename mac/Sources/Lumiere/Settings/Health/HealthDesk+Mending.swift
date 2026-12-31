import SwiftUI
import LumiereKit

extension HealthDesk {
    /// Runs the repairs chosen, one after another. One that fails does not stop the next.
    func mend(_ mends: [HealthMend], _ app: AppModel) async {
        var failed: [String] = []
        await act(app, orSay: "") { client in
            for mend in HealthMend.allCases where mends.contains(mend) {
                do { try await self.run(mend, client, app) } catch {
                    failed.append("\(mend.job): \(ConnectionState.message(for: error))")
                }
            }
        }
        if !failed.isEmpty { note = failed.joined(separator: "\n") }
    }

    private func run(_ mend: HealthMend, _ client: JellyfinClient, _ app: AppModel) async throws {
        switch mend {
        case .moveToSeasons:
            let strays = try await client.libraryHealth(kind: "MisfiledEpisodes", inRoom: app.isShowingPrivateLibraries).first?.samples ?? []
            guard !strays.isEmpty else { return }
            try await move(strays.map(\.id), client)
        case .fileTitles:
            let renamed = try await client.useFileTitles()
            guard renamed > 0 else { note = "None of these filenames holds a title."; return }
            record("\(renamed) \(renamed == 1 ? "episode uses" : "episodes use") the title in the filename", .fileTitles) { client in
                try await client.undoFileTitles()
                self.readRenamed(app)
            }
            readRenamed(app)
        case .fillCollections:
            try await client.fillCollections()
            record("Filled the collections the movie database knows", .fillCollections)
        case .takeFrames:
            try await client.takeMissingFrames()
            record("Started taking a frame from each file with no picture", .takeFrames)
            follow()
        case .readFolders:
            try await client.refreshServerLibrary()
            record("Read the folders again", .readFolders)
            follow()
        }
    }

    /// The server goes back one move, so only the last can be undone; it refuses any other.
    func move(_ ids: [String], _ client: JellyfinClient) async throws {
        let moved = try await client.moveMisfiled(itemIds: ids)
        guard moved.Move > 0 else { return note = "They were already where they belong." }
        record("Moved \(moved.Episodes) \(moved.Episodes == 1 ? "episode" : "episodes") into the right season", .moveToSeasons) { client in
            try await client.undoMisfiledMove(moved.Move)
            try await client.refreshServerLibrary()
            self.follow()
        }
        try await client.refreshServerLibrary()
        follow()
    }

    /// The change feed brings renamed titles by itself. A full read on top of it
    /// went through every library again, two gigabytes of writes (2026-12-27).
    private func readRenamed(_ app: AppModel) {
        if !app.hasChangeFeed { app.startSync(full: true, userInitiated: false) }
    }

    /// Names, descriptions and cast for whatever has none. Not in the plan: it runs by itself
    /// every night, and takes a while.
    func lookUpNames(_ app: AppModel) async {
        await act(app, orSay: "Not started.") { client in
            try await client.runServerMetadata()
            self.follow()
        }
    }

    // MARK: One finding

    func moveToSeason(_ sample: LibraryHealthIssue.Sample, _ app: AppModel) async {
        await act(app, orSay: "Not moved.") { try await self.move([sample.id], $0) }
    }

    func useOrder(_ sample: LibraryHealthIssue.Sample, _ app: AppModel) async {
        await act(app, orSay: "Not changed.") { client in
            try await app.repository?.setEpisodeGroup(seriesId: sample.id, groupId: sample.path)
            self.note = "Renaming \(sample.lines(as: "OrderSuggestions").title) in that order."
        }
    }

    func merge(_ sample: LibraryHealthIssue.Sample, into other: LibraryHealthIssue.Part, _ app: AppModel) async {
        await act(app, orSay: "Not merged.") { client in
            _ = try await client.mergeCollection(sample.id, into: other.id)
            try await app.repository?.forgetCollection(id: sample.id)
            self.note = "\(sample.name) is now part of \(other.name)."
        }
    }

    func hide(_ id: String, named name: String, _ app: AppModel) async {
        await act(app, orSay: "Not hidden.") { _ in
            try await app.repository?.hideFromShelves(itemId: id)
            app.report("\(name) is hidden from shelves.") {
                await self.act(app, orSay: "Still hidden.") { _ in try await app.repository?.unhideFromShelves(itemId: id) }
            }
        }
    }

    // MARK: Leaving things alone

    func ignore(_ samples: [LibraryHealthIssue.Sample], of kind: HealthKind, _ app: AppModel) async {
        let name = samples.count == 1 ? samples[0].lines(as: kind.id).title : "\(samples.count.formatted()) findings"
        await ignore(kind: kind.id, keys: samples.map(\.id), "\(name) ignored.", app)
    }

    func ignoreSeason(_ season: LibraryHealthIssue.Part, _ app: AppModel) async {
        await ignore(kind: "MissingEpisodesSeason", keys: [season.id], "That season is ignored.", app)
    }

    func stopLooking(for kind: HealthKind, _ app: AppModel) async {
        await ignore(kind: kind.id, keys: [IgnoredFinding.wholeKind], "No longer looked for.", app)
        if note == nil { place = nil }
    }

    private func ignore(kind: String, keys: [String], _ said: String, _ app: AppModel) async {
        await act(app, orSay: "Not ignored.") { client in
            try await client.dismissHealth(kind: kind, keys: keys)
            app.report(said) {
                await self.act(app, orSay: "Still ignored.") { try await $0.restoreHealth(kind: kind, keys: keys) }
            }
        }
    }

    func bringBack(_ findings: [IgnoredFinding], _ app: AppModel) async {
        await act(app, orSay: "Still ignored.") { client in
            for (kind, those) in Dictionary(grouping: findings, by: \.kind) {
                try await client.restoreHealth(kind: kind, keys: those.map(\.key))
            }
        }
    }
}
