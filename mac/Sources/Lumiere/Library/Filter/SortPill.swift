import SwiftUI
import LumiereKit

/// What order the wall is in, first of the pills: what is trending, what was
/// popular over a month, a year or ever, what is rated best, and the plain
/// orders under them.
struct SortPill: View {
    @Binding var sort: LibraryRepository.Sort
    @Binding var descending: Bool?
    /// Whether the server has said how titles are doing. Without it those
    /// orders would all be the alphabet under another name.
    let knowsStandings: Bool

    static let standings: [LibraryRepository.Sort] = [.trending, .popularMonth, .popularYear, .popular, .best]
    static let plain: [LibraryRepository.Sort] = [.title, .dateAdded, .releaseDate, .rating, .runtime, .watched]

    var body: some View {
        Menu {
            if knowsStandings {
                Picker("Out in the world", selection: choice) {
                    ForEach(Self.standings, id: \.self) { Text(FilterSort.label($0)).tag($0) }
                }
                .pickerStyle(.inline)
            }
            Picker("In your library", selection: choice) {
                ForEach(Self.plain, id: \.self) { Text(FilterSort.label($0)).tag($0) }
            }
            .pickerStyle(.inline)
            Divider()
            Toggle("Reverse the Order", isOn: Binding(
                get: { (descending ?? sort.defaultDescending) != sort.defaultDescending },
                set: { descending = $0 ? !sort.defaultDescending : nil }))
        } label: {
            FilterPillLabel(title: FilterSort.label(sort), icon: reversed ? "arrow.up.arrow.down" : nil)
        }
        .menuStyle(.button)
        .menuIndicator(.hidden)
        .buttonStyle(.plain)
        .fixedSize()
        .accessibilityLabel("Sorted by \(FilterSort.label(sort))\(reversed ? ", reversed" : "")")
    }

    private var reversed: Bool { (descending ?? sort.defaultDescending) != sort.defaultDescending }

    private var choice: Binding<LibraryRepository.Sort> {
        Binding(get: { sort }, set: { sort = $0; descending = nil })
    }
}
