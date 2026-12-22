import SwiftUI
import LumiereKit

/// The sort on a filter page — a genre, a studio, a person: what to order by,
/// and which way. The library grid's pair of controls, so the two read alike.
///
/// Stored as `FilterSort.storage` under the page kind's key, which is in
/// `RoomPreferences.keys`: each room remembers its own.
struct FilterSortControl: View {
    @Binding var stored: String
    let fallback: FilterSort
    /// Told the new order once, after it is stored.
    let onChange: (FilterSort) -> Void

    private var current: FilterSort { FilterSort(storage: stored, fallback: fallback) }

    var body: some View {
        HStack(spacing: 2) {
            Picker("Sort", selection: Binding(
                get: { current.sort },
                // A new column starts in its natural direction: A–Z ascending,
                // dates and ratings newest and highest first.
                set: { choose(FilterSort($0)) }
            )) {
                ForEach(FilterSort.choices, id: \.self) { option in
                    Text(FilterSort.label(option)).tag(option)
                }
            }
            .pickerStyle(.menu)
            .labelsHidden()
            .frame(width: 132)

            Button {
                choose(FilterSort(current.sort, descending: !current.descending))
            } label: {
                Image(systemName: current.descending ? "arrow.down" : "arrow.up")
                    .font(Theme.Glyph.sm(.semibold))
            }
            .buttonStyle(.plain)
            .foregroundStyle(Theme.Palette.textSecondary)
            .labelledHelp("Reverse the sort order")
        }
    }

    private func choose(_ sort: FilterSort) {
        guard sort != current else { return }
        stored = sort.storage
        onChange(sort)
    }
}
