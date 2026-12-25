import Foundation
import LumiereKit

extension Notification.Name {
    static let titleFactsChanged = Notification.Name("titleFactsChanged")
}

/// The filter bar's data — what is trending, tags, languages — asked for at
/// launch and every half hour. The server answers "same as yours" to nearly
/// all of them; the figures themselves are read once a day.
extension AppModel {
    static let factsEvery: Duration = .seconds(30 * 60)
    /// After no answer: at launch the server is often still starting.
    static let factsRetry: Duration = .seconds(20)

    func keepFactsFresh() async {
        while !Task.isCancelled {
            _ = await PlayerFirst.holdWhilePlaying({ isPresentingMedia })
            var wait = Self.factsRetry
            if let repository {
                do {
                    let isNew = try await repository.refreshFacts()
                    wait = Self.factsEvery
                    if isNew {
                        Diagnostics.log("[facts] a new version saved")
                        NotificationCenter.default.post(name: .titleFactsChanged, object: nil)
                    }
                } catch {
                    // Quiet: the bar keeps what it has, and this asks again.
                    Diagnostics.log("[facts] not refreshed: \(ConnectionState.message(for: error))")
                }
            }
            try? await Task.sleep(for: wait)
        }
    }
}
