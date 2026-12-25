import LumiereKit

/// Which shape each shelf takes: tickets outside, contact sheets and frames in the
/// private room. Both layouts ask here. See `HomeShelfShapes`.
extension HomeModel {
    func shelfShape(for section: HomeSection, in sections: [HomeSection], varied: Bool) -> ShelfShape {
        guard inRoom else { return HomeShelfShapes.shape(for: section, in: sections, varied: varied) }
        return HomeShelfShapes.roomShape(for: section, in: sections, varied: varied) {
            ContactSheet.isMostlyVideos(titles(on: $0))
        }
    }

    private func titles(on section: HomeSection) -> [LibraryEntry] {
        switch section {
        case .finishSeason: finishSeason
        case .forgotten: forgotten
        case .continueSeries: continueSeries
        case .becauseYouWatched: becauseYouWatched?.entries ?? []
        case .recentlyAdded: recentlyAddedShown
        case .pinnedCollections: PinnedCollectionRows.shared.rows.flatMap(\.entries)
        case .latest(let libraryId): libraryShelves.first { $0.library.id == libraryId }?.entries ?? []
        default: []
        }
    }
}
