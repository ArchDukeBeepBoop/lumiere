import SwiftUI
import LumiereKit

/// The grid's empty states.
///
/// Split from LibraryGridView.swift to keep it under the project's 300-line limit;
/// the related-collections scan was what pushed it over. Nothing private here —
/// Swift's `private` is file-scoped, so the halves have to see each other.
extension LibraryGridView {

    @ViewBuilder
    var emptyState: some View {
        // A first load can take seconds on a big library; a blank grid with no
        // count read as an empty or broken one.
        if isLoading && entries.isEmpty {
            ProgressView()
                .controlSize(.large)
        } else if !isLoading && entries.isEmpty {
            VStack(spacing: Theme.Space.sm) {
                Image(systemName: filter.watch == .unwatched ? "checkmark.circle" : "film.stack")
                    .font(Theme.Glyph.hero())
                    .foregroundStyle(Theme.Palette.textDisabled)
                Text(emptyTitle)
                    .font(Theme.Font.sectionHeader)
                    .foregroundStyle(Theme.Palette.textPrimary)
                if isFiltered {
                    Button("Clear Filters", action: clearFilters)
                    .buttonStyle(.plain)
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.accent)
                }
            }
        }
    }

    var searchTerm: String { shelfFilter.trimmingCharacters(in: .whitespaces) }

    /// Says what emptied the view, rather than implying the library is. The
    /// chips above name the filters; the search term has no chip, so it is
    /// named here.
    var emptyTitle: String {
        if !searchTerm.isEmpty { return "No matches for \u{201C}\(searchTerm)\u{201D}" }
        var others = filter
        others.watch = nil
        if filter.watch == .unwatched, others.isEmpty { return "You've watched everything here" }
        return filter.isEmpty ? "This library is empty" : "Nothing here is all of these"
    }
}

/// The filter and the jump rail.
///
/// Both act on what is already loaded rather than asking the server again. The grid
/// pages as you scroll, so a server-side filter would fight the paging — and the
/// rail can only point at rows that exist, which is why it appears on the title
/// sort alone: jumping to "S" in date-added order would land somewhere arbitrary.
extension LibraryGridView {
    /// The query already applied the filter, so this is simply what was loaded.
    ///
    /// It used to filter the loaded rows here — sixty out of twenty-four thousand
    /// — which is why typing part of a title so often found nothing: the match was
    /// real, it was just three hundred pages further down.
    var visibleEntries: [LibraryEntry] { entries }

    /// Hidden in any sort but title, where a letter would land somewhere arbitrary,
    /// and on a library short enough to scroll.
    var showsRail: Bool {
        sort == .title && (anchors.count > 3 || visibleEntries.count > 30)
    }

    /// Library-wide while unfiltered; local once a filter narrows things.
    ///
    /// The filter is applied to loaded rows only, so the anchors — which describe
    /// the whole library — would point at titles the filter has removed. Falling
    /// back to what is on screen is the honest answer there.
    var railDestinations: [String: String] {
        guard shelfFilter.trimmingCharacters(in: .whitespaces).isEmpty, !anchors.isEmpty else {
            return AlphabetIndex.firstIds(
                in: visibleEntries,
                id: { $0.id },
                sortKey: { $0.item.sortName },
                name: { $0.item.name }
            )
        }
        return Dictionary(uniqueKeysWithValues: anchors.map { ($0.letter, $0.id) })
    }

    /// Loads pages until the row a letter points at actually exists.
    ///
    /// The fix for the jump that only worked after scrolling to the bottom: the
    /// grid holds a window, `scrollTo` can only reach rows in it, and every letter
    /// past the first page pointed at a row that had never been rendered. Scrolling
    /// to Z loaded everything on the way, which is why it looked as though the rail
    /// woke up once you got there.
    func loadThrough(letter: String) async {
        guard let anchor = anchors.first(where: { $0.letter == letter }) else { return }
        // One row past the anchor, so the target is inside the window rather than
        // exactly on its edge.
        while entries.count <= anchor.offset, entries.count < total {
            let before = entries.count
            await loadPage()
            // A page that returns nothing would otherwise spin here forever.
            if entries.count == before { break }
        }
    }
}

/// The tile-size slider.
///
/// Moved here purely for the 300-line limit; the filter field and jump rail pushed
/// the main file over. Not private, since the toolbar that draws it lives next door.
extension LibraryGridView {
    /// Smaller tiles fit more per row; larger ones read better from a couch. Range
    /// runs 100–220pt, wide enough to roughly double or halve how many columns fit
    /// without either extreme going illegible or absurdly oversized.
    var tileSizeControl: some View {
        HStack(spacing: Theme.Space.xs) {
            Image(systemName: "square.grid.4x3.fill")
                .font(Theme.Glyph.sm())
                .foregroundStyle(Theme.Palette.textMuted)
            // Committed on release, not continuously. The width feeds the image
            // request key, so dragging 100→220 re-requested and re-decoded every
            // visible poster at each of the twelve steps on the way.
            Slider(
                // Up to 260 now, not 220. The review asked for a genuinely
                // large mode for *browsing* rather than finding, and 220 is
                // still a thumbnail.
                value: $draftTileWidth, in: 100...260, step: 10,
                onEditingChanged: { editing in
                    if !editing { tileWidth = draftTileWidth }
                }
            )
            .frame(width: 90)
            .onAppear { draftTileWidth = tileWidth }
            Image(systemName: "square.grid.2x2.fill")
                .font(Theme.Glyph.md())
                .foregroundStyle(Theme.Palette.textMuted)
        }
        .labelledHelp("Tile size")
    }
}
