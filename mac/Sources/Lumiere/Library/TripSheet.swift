import SwiftUI
import LumiereKit

/// Enough to watch for the time you'll be away, chosen by the server and corrected by you.
struct TripSheet: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    let app: AppModel
    /// What is here already and still to be watched.
    let here: [LibraryEntry]
    let room: Int64
    let close: () -> Void

    @State private var hours = 4
    @State private var from = Set(TripSource.allCases)
    @State private var trip: DownloadTrip?
    @State private var problem: String?

    private struct Ask: Equatable { let hours: Int; let from: Set<TripSource> }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            DownloadSheetHeader(title: "Pack for a Trip", line: "Enough to watch while the server is out of reach.", close: close)
            Picker("How much", selection: $hours) {
                ForEach(DownloadTrip.hours, id: \.self) { Text("\($0) hours").tag($0) }
            }
            .pickerStyle(.segmented)
            HStack(spacing: Theme.Space.lg) {
                Text("From").font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
                ForEach(TripSource.allCases) { source in
                    Toggle(source.title, isOn: Binding(get: { from.contains(source) }, set: { on in
                        // Never the last one: there would be nothing to choose from.
                        if on { from.insert(source) } else if from.count > 1 { from.remove(source) }
                    }))
                }
            }
            chosen
            footer
        }
        .padding(Theme.Space.lg)
        .frame(width: 560, height: 600)
        .glassSheet()
        .task(id: Ask(hours: hours, from: from)) { await ask() }
    }

    @ViewBuilder
    private var chosen: some View {
        if let trip, !trip.titles.isEmpty {
            ScrollView {
                VStack(spacing: Theme.Space.xs) {
                    ForEach(trip.batches) { batch in
                        DownloadBatchRow(batch: batch, isTaken: !trip.left.contains(batch.id), serverURL: serverURL, pipeline: pipeline) {
                            self.trip?.left.formSymmetricDifference([batch.id])
                        }
                    }
                }
            }
        } else {
            Text(said).font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private var said: String {
        if let problem { return problem }
        guard let trip else { return "Choosing…" }
        return trip.short == 0 ? "There's enough on this Mac for that already."
            : "Nothing was found that fits. Make some room, or choose from more."
    }

    private var footer: some View {
        HStack(spacing: Theme.Space.md) {
            if let trip, !trip.titles.isEmpty {
                Text(about(trip)).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary).monospacedDigit()
                Spacer()
                // Only once something was taken out: until then the server has given what there is.
                if !trip.left.isEmpty, trip.short > 0 {
                    Button("Fill \(MetadataLine.runtimeText(Double(trip.short) * 60) ?? "")") { Task { await fill() } }
                }
                let ids = trip.going.flatMap { $0.entries.map(\.id) }
                Button("Download \(ids.count == 1 ? "1 Title" : "\(ids.count) Titles")") {
                    close()
                    Task { for id in ids { await app.download(itemId: id) } }
                }
                .buttonStyle(.borderedProminent)
                .keyboardShortcut(.defaultAction)
                .disabled(ids.isEmpty)
            }
        }
    }

    private func about(_ trip: DownloadTrip) -> String {
        var parts = [MetadataLine.runtimeText(Double(trip.packed) * 60) ?? "",
                     ByteCountFormatter.string(fromByteCount: trip.bytes, countStyle: .file)]
        if let had = MetadataLine.runtimeText(Double(trip.here) * 60) { parts.append("\(had) here already") }
        return parts.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    private func ask() async {
        trip = nil
        problem = nil
        let wanted = DownloadTrip(minutes: hours * 60, here: here.minutesLeft)
        guard wanted.short > 0 else { trip = wanted; return }
        do {
            let titles = try await choose(wanted)
            guard !Task.isCancelled else { return }
            trip = DownloadTrip(minutes: wanted.minutes, here: wanted.here, titles: titles)
        } catch {
            if !Task.isCancelled { problem = ConnectionState.message(for: error) }
        }
    }

    private func fill() async {
        guard let trip else { return }
        do {
            let more = try await choose(trip)
            self.trip?.add(more)
            if more.isEmpty { app.report("There's nothing more that fits.", actionTitle: "") }
        } catch { app.report(ConnectionState.message(for: error), actionTitle: "") }
    }

    private func choose(_ trip: DownloadTrip) async throws -> [PackedTitle] {
        let left = room - trip.bytes
        guard left > 0 else { return [] }
        return try await repository.pack(minutes: trip.short, bytes: left, from: TripSource.allCases.filter(from.contains), except: trip.left,
                                         have: Set(app.downloadRecords.map(\.itemId)).union(trip.titles.map(\.entry.id)),
                                         room: app.isShowingPrivateLibraries)
    }
}
