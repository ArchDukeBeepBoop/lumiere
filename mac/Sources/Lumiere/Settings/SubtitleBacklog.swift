import SwiftUI
import LumiereKit

/// Every episode with no subtitles, queued or taken back out.
struct SubtitleBacklog: View {
    let app: AppModel
    let queue: SubtitleQueueStatus
    let dailyLimit: Int
    let hasKey: Bool
    let language: String
    @Binding var message: String?
    let reload: () async -> Void

    @State private var isWorking = false

    var body: some View {
        if let bulk = queue.bulk {
            if bulk > 0 {
                LabeledContent("From every show", value: "\(bulk) waiting, about \(SubtitleQueueStatus.howLong(queue.waiting, perDay: dailyLimit))")
                Button("Take Them Out of the Queue") {
                    run { try await $0.unqueueMissingSubtitles(); return "Taken out. Subtitles already fetched stay." }
                }
                .font(Theme.Font.caption)
                .disabled(isWorking)
            } else {
                Button("Queue Every Episode Without Subtitles") {
                    run { client in
                        let first = language.split(separator: ",").first.map { $0.trimmingCharacters(in: .whitespaces) } ?? "en"
                        let added = try await client.queueMissingSubtitles(language: first.isEmpty ? "en" : first)
                        return added == 0 ? "Every episode has a subtitle." : "\(added) episodes queued."
                    }
                }
                .font(Theme.Font.caption)
                .disabled(isWorking || !hasKey)
                Text("The shows you watched last come first. Private libraries are left out." + (hasKey ? "" : " Needs the key above."))
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.textMuted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func run(_ work: @escaping (JellyfinClient) async throws -> String) {
        guard let client = app.client else { return }
        isWorking = true
        Task {
            do { message = try await work(client) } catch { message = "The queue did not change. \(ConnectionState.message(for: error))" }
            await reload()
            isWorking = false
        }
    }
}
