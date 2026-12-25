import SwiftUI
import LumiereKit

/// The filter bar's one control: a rounded label with a chevron. Solid, and
/// inverted while it narrows something, as the library's tabs are.
struct FilterPillLabel: View {
    let title: String
    var icon: String?
    var count = 0
    var isOn: Bool { count > 0 }

    static let height: CGFloat = 34

    var body: some View {
        HStack(spacing: Theme.Space.sm) {
            if let icon { Image(systemName: icon).font(Theme.Glyph.sm(.semibold)) }
            Text(count > 1 ? "\(title) · \(count)" : title)
                .font(Theme.Font.pill(current: true))
                .lineLimit(1)
            Image(systemName: "chevron.down")
                .font(Theme.Glyph.xs(.bold))
                .opacity(0.6)
        }
        .foregroundStyle(isOn ? Theme.Palette.canvas : Theme.Palette.textPrimary)
        .padding(.horizontal, Theme.Space.lg)
        .frame(height: Self.height)
        .background(isOn ? Theme.Palette.textPrimary : Theme.Palette.surface, in: Capsule())
        .contentShape(Capsule())
    }
}

/// A pill that opens a list of what the library holds, each with how many
/// titles it has. Stays open while you pick, since a filter is often two.
struct FilterPill: View {
    let field: TitleFilter.Field
    let choices: [GenreTally]
    @Binding var filter: TitleFilter
    @State private var isOpen = false

    var body: some View {
        Button { isOpen.toggle() } label: {
            FilterPillLabel(title: title, count: filter[field].count)
        }
        .buttonStyle(.plain)
        .popover(isPresented: $isOpen, arrowEdge: .bottom) {
            FilterChoices(field: field, choices: choices, filter: $filter)
                .frame(width: 280, height: min(420, CGFloat(choices.count) * FilterChoices.rowHeight + 96))
        }
        .accessibilityLabel(filter[field].isEmpty ? field.title : "\(field.title), \(filter[field].count) chosen")
    }

    /// One choice is named on the pill itself: "Winter", not "Season · 1".
    private var title: String {
        guard filter[field].count == 1, let only = filter[field].first else { return field.title }
        return TitleFilter.label(only, in: field)
    }
}

struct FilterChoices: View {
    let field: TitleFilter.Field
    let choices: [GenreTally]
    @Binding var filter: TitleFilter
    @State private var search = ""

    static let rowHeight: CGFloat = 28

    var body: some View {
        VStack(spacing: 0) {
            if choices.count > 14 {
                TextField("Search \(field.title.lowercased())", text: $search)
                    .textFieldStyle(.roundedBorder)
                    .padding(Theme.Space.md)
            }
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(shown, id: \.name) { choice in row(choice) }
                }
                .padding(.vertical, Theme.Space.sm)
            }
            if !filter[field].isEmpty {
                Divider()
                Button("Clear") { filter[field] = [] }
                    .buttonStyle(.plain)
                    .foregroundStyle(Theme.Palette.accent)
                    .padding(Theme.Space.md)
            }
        }
        .font(Theme.Font.body)
    }

    private var shown: [GenreTally] {
        let term = search.trimmingCharacters(in: .whitespaces)
        let matching = term.isEmpty ? choices : choices.filter {
            TitleFilter.label($0.name, in: field).localizedCaseInsensitiveContains(term)
        }
        // What is picked stays at the top, where it can be found to unpick.
        return matching.filter { filter[field].contains($0.name) } + matching.filter { !filter[field].contains($0.name) }
    }

    private func row(_ choice: GenreTally) -> some View {
        let on = filter[field].contains(choice.name)
        return Button { filter.toggle(choice.name, in: field) } label: {
            HStack(spacing: Theme.Space.sm) {
                Image(systemName: on ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(on ? Theme.Palette.accent : Theme.Palette.textDisabled)
                Text(TitleFilter.label(choice.name, in: field)).lineLimit(1)
                    .foregroundStyle(Theme.Palette.textPrimary)
                Spacer(minLength: Theme.Space.sm)
                Text("\(choice.count)").monospacedDigit()
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.textMuted)
            }
            .padding(.horizontal, Theme.Space.md)
            .frame(height: Self.rowHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}
