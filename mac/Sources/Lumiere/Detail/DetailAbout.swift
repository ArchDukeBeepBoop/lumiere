import SwiftUI
import LumiereKit

/// The facts block at the foot of a title's page: year, rating, runtime,
/// studios, languages. No genres, which the header already shows. `TechnicalPanel`
/// sits under it with the per-track detail.
struct DetailAbout: View {
    let model: DetailModel
    let source: MediaSource?
    let capabilities: SystemCapabilities
    /// Which libraries are plain folders. See `FolderTitle`.
    ///
    /// Not read from the environment: this type's rows are built in
    /// DetailAbout+Rows.swift as strings, and an `@Environment` property there would
    /// be a second place for the same answer to come from.
    var folderLibraryIds: Set<String> = []

    var body: some View {
        // Nothing to say and nothing to expand means no section at all — an
        // "About" heading over an empty box is worse than the absence.
        if !rows.isEmpty || source != nil {
            DetailSection(title: "About") {
                VStack(alignment: .leading, spacing: Theme.Space.lg) {
                    if !rows.isEmpty { table }
                    if let source {
                        TechnicalPanel(source: source, capabilities: capabilities)
                    }
                }
                .frame(maxWidth: DetailMetrics.aboutMeasure, alignment: .leading)
            }
        }
    }

    /// Hairlines between the rows rather than around the block. A bordered card
    /// would make this read as a panel — a thing to interact with — where it is a
    /// list of facts, and the TV app's own is ruled the same way.
    private var table: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.offset) { index, row in
                if index > 0 {
                    Rectangle()
                        .fill(Theme.Palette.border)
                        .frame(height: 1)
                }
                if row.studios.isEmpty {
                    aboutRow(row.label, row.value)
                } else {
                    studioLinks(row.label, row.studios)
                }
            }
        }
    }

    /// The Studio row, each name opening that studio's page — everything here
    /// it made — as a studio found in Search does.
    private func studioLinks(_ label: String, _ studios: [String]) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.xl) {
            Text(label)
                .font(Theme.Font.body)
                .foregroundStyle(Theme.Palette.textMuted)
                .frame(width: DetailMetrics.aboutLabelWidth, alignment: .leading)
            HStack(alignment: .firstTextBaseline, spacing: 0) {
                ForEach(Array(studios.enumerated()), id: \.offset) { index, studio in
                    NavigationLink(value: GenreRoute(name: studio, isStudio: true)) {
                        Text(studio).foregroundStyle(Theme.Palette.accent)
                    }
                    .buttonStyle(.plain)
                    .labelledHelp("Everything by \(studio)")
                    if index < studios.count - 1 {
                        Text(", ").foregroundStyle(Theme.Palette.textPrimary)
                    }
                }
            }
            .font(Theme.Font.body)
            Spacer(minLength: 0)
        }
        .padding(.vertical, Theme.Space.md)
    }

    private func aboutRow(_ label: String, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.xl) {
            Text(label)
                .font(Theme.Font.body)
                .foregroundStyle(Theme.Palette.textMuted)
                .frame(width: DetailMetrics.aboutLabelWidth, alignment: .leading)
            Text(value)
                .font(Theme.Font.body)
                .foregroundStyle(Theme.Palette.textPrimary)
                // Wraps rather than truncates. A cast of studios or a dozen
                // subtitle languages is long, and a truncated fact is not a fact.
                .fixedSize(horizontal: false, vertical: true)
                .textSelection(.enabled)
            Spacer(minLength: 0)
        }
        .padding(.vertical, Theme.Space.md)
    }
}
