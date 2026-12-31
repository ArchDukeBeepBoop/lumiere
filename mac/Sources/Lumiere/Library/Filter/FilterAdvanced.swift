import SwiftUI
import LumiereKit

/// The Advanced pill: the narrower questions, on one sheet of switches.
struct FilterAdvanced: View {
    let choices: [TitleFilter.Field: [GenreTally]]
    @Binding var filter: TitleFilter
    @State private var isOpen = false

    static let fields: [TitleFilter.Field] = [.audio, .subtitles, .quality, .country]

    var body: some View {
        Button { isOpen.toggle() } label: {
            FilterPillLabel(title: "Advanced", icon: "slider.horizontal.3", count: count)
        }
        .buttonStyle(.plain)
        .popover(isPresented: $isOpen, arrowEdge: .bottom) { panel }
    }

    private var count: Int {
        Self.fields.reduce(0) { $0 + filter[$1].count }
            + [filter.minimumRating != nil, filter.watch != nil, filter.length != nil, filter.favouritesOnly, filter.incompleteOnly]
                .filter { $0 }.count
    }

    private var panel: some View {
        Form {
            Picker("Watched", selection: $filter.watch) {
                Text("Any").tag(TitleFilter.Watch?.none)
                ForEach(TitleFilter.Watch.allCases, id: \.self) { Text($0.title).tag(Optional($0)) }
            }
            Picker("Rated at least", selection: $filter.minimumRating) {
                Text("Any").tag(Double?.none)
                ForEach([5.0, 6, 7, 7.5, 8, 8.5, 9], id: \.self) { Text($0.formatted()).tag(Optional($0)) }
            }
            Picker("Length", selection: $filter.length) {
                Text("Any").tag(TitleFilter.Length?.none)
                ForEach(TitleFilter.Length.allCases, id: \.self) { Text($0.title).tag(Optional($0)) }
            }
            ForEach(Self.fields) { field in
                if let held = choices[field], !held.isEmpty {
                    LabeledContent(field.title) { menu(field, held) }
                }
            }
            Toggle("Favourites only", isOn: $filter.favouritesOnly)
            Toggle("Not all there", isOn: $filter.incompleteOnly)
                .help("Videos with part of the file missing, and shows that hold one.")
        }
        .formStyle(.grouped)
        .frame(width: 360)
        .fixedSize(horizontal: false, vertical: true)
    }

    private func menu(_ field: TitleFilter.Field, _ held: [GenreTally]) -> some View {
        let chosen = filter[field].map { TitleFilter.label($0, in: field) }.sorted()
        return Menu(chosen.isEmpty ? "Any" : chosen.joined(separator: field.needsAll ? " and " : " or ")) {
            ForEach(held.prefix(40), id: \.name) { choice in
                Toggle("\(TitleFilter.label(choice.name, in: field)) (\(choice.count))", isOn: Binding(
                    get: { filter[field].contains(choice.name) },
                    set: { _ in filter.toggle(choice.name, in: field) }))
            }
        }
        .fixedSize()
    }
}
