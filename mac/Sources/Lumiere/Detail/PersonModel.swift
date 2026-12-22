import Foundation
import Observation
import LumiereKit

/// Everything in the library one person is credited on, by what they did:
/// "Appears in" — films, shows and short appearances — then Directed, Written
/// and Produced. One `PersonRoleListing` per kind; the page shows the ones that
/// have anything in them, in that order.
@MainActor
@Observable
final class PersonModel {

    let personId: String
    let listings: [PersonRoleListing]
    private(set) var isLoading = true
    private var hasLoaded = false

    init(personId: String, repository: LibraryRepository, sort: FilterSort = .personDefault) {
        self.personId = personId
        listings = PersonRole.allCases.map {
            PersonRoleListing(personId: personId, role: $0, repository: repository, sort: sort)
        }
    }

    /// Every section's titles in a new order, side by side.
    func setSort(_ sort: FilterSort) async {
        await withTaskGroup(of: Void.self) { group in
            for listing in listings {
                group.addTask { await listing.setSort(sort) }
            }
        }
    }

    /// The sections with something in them, in role order.
    var sections: [PersonRoleListing] { listings.filter { !$0.isEmpty } }

    var isEmpty: Bool { listings.allSatisfy(\.isEmpty) }

    var loadError: String? { listings.lazy.compactMap(\.loadError).first }

    /// "Appears in 74 · Directed 3": how much each section holds, titles and
    /// episodes together.
    var summary: String? {
        let parts = listings.compactMap { listing -> String? in
            let count = listing.titleTotal + listing.episodeTotal
            return count > 0 ? "\(listing.role.title) \(count)" : nil
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    /// Every section's first page, side by side. Guarded: `.task` runs again
    /// whenever the view is rebuilt.
    func load() async {
        guard !hasLoaded else { return }
        hasLoaded = true
        isLoading = true
        defer { isLoading = false }
        await withTaskGroup(of: Void.self) { group in
            for listing in listings {
                group.addTask { await listing.load() }
            }
        }
    }

    func refreshRow(id: String) async {
        for listing in listings { await listing.refreshRow(id: id) }
    }
}
