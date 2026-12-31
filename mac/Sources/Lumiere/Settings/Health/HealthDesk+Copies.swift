import LumiereKit

extension HealthDesk {
    /// Which copies are watched, from this Mac's own cache. One not read yet is not in the answer.
    func watched(_ sample: LibraryHealthIssue.Sample, _ app: AppModel) async -> [String: Bool] {
        var seen: [String: Bool] = [:]
        for part in sample.parts ?? [] {
            if let entry = try? await app.repository?.entry(id: part.id) { seen[part.id] = entry.isPlayed }
        }
        return seen
    }

    /// The copies not kept go to the Trash, all of them or none, with one Undo.
    func keep(_ choices: [CopyComparison.Choice], _ app: AppModel) async {
        let gone = choices.flatMap(\.gone)
        await act(app, orSay: "Nothing was moved.") { _ in
            guard let repository = app.repository else { return }
            // Read before the rows are gone.
            var watched: [String] = []
            for choice in choices {
                guard let kept = try await repository.entry(id: choice.kept.id), !kept.isPlayed else { continue }
                for part in choice.gone where try await repository.entry(id: part.id)?.isPlayed == true {
                    watched.append(choice.kept.id)
                    break
                }
            }
            try await repository.deleteToTrash(itemIds: gone.map(\.id))
            app.reportTrashed(gone.count == 1 ? (gone[0].file?.file ?? "That copy") : "\(gone.count) files")
            for id in watched { await repository.setPlayed(itemId: id, played: true) }
        }
    }

    /// Off the shelves of this Mac, with the files left alone. The finding is settled by it, so
    /// it is ignored as well.
    func hide(_ choices: [CopyComparison.Choice], of kind: HealthKind, _ app: AppModel) async {
        let gone = choices.flatMap(\.gone).map(\.id), findings = choices.map(\.finding)
        await act(app, orSay: "Not hidden.") { client in
            for id in gone { try await app.repository?.hideFromShelves(itemId: id) }
            try await client.dismissHealth(kind: kind.id, keys: findings)
            app.report(gone.count == 1 ? "That copy is hidden from shelves." : "\(gone.count) copies are hidden from shelves.") {
                await self.act(app, orSay: "Still hidden.") { client in
                    for id in gone { try await app.repository?.unhideFromShelves(itemId: id) }
                    try await client.restoreHealth(kind: kind.id, keys: findings)
                }
            }
        }
    }
}
