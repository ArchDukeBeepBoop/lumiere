import Foundation
import LumiereKit

/// The compact layout's poster wall, and its paging.
///
/// Split from HomeModel.swift for the project's 300-line limit. Unlike the shelves,
/// the wall is a window onto the whole library rather than a fixed handful, so it
/// is the only part of the home screen that pages.
@MainActor
extension HomeModel {

    func loadWall(reset: Bool) async {
        // A page asked for twice is read once. A reset takes over from a page still on its
        // way, whose answer is for the wall as it was: after a room change, the other room's.
        guard reset || !isLoadingMore else { return }
        wallPass += 1
        let pass = wallPass
        isLoadingMore = true
        defer { if pass == wallPass { isLoadingMore = false } }

        // A reset reads as far as the wall already goes and swaps it in place.
        // Emptied first, the wall blinked and went back to its top after every
        // change. No answer keeps what is there.
        guard let page = try? await repository.entries(
            types: [.movie, .series],
            sort: .dateAdded,
            descending: true,
            limit: reset ? max(wallPageSize, wallEntries.count) : wallPageSize,
            offset: reset ? 0 : wallOffset
        ) else { return }
        let total = reset ? try? await repository.count(types: [.movie, .series]) : nil
        guard pass == wallPass else { return }

        if reset {
            if let total { show(\.wallTotal, total) }
            show(\.wallEntries, page)
            wallOffset = page.count
        } else {
            wallEntries.append(contentsOf: page)
            wallOffset += page.count
        }
    }

    /// Called when the last few tiles appear. Paging on appearance rather than on
    /// a scroll offset keeps the window of loaded rows bounded no matter how far
    /// down a 5,000-item library you go.
    func loadMoreIfNeeded(currentItem entry: LibraryEntry) async {
        guard wallEntries.count < wallTotal,
              let index = wallEntries.firstIndex(where: { $0.id == entry.id }),
              index >= wallEntries.count - 12 else { return }
        await loadWall(reset: false)
    }
}
