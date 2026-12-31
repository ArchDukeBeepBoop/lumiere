import Foundation
import LumiereKit

extension HealthDesk {
    /// Read beside the report. Without an answer the last one stays, and the page says so.
    func loadSmaller(_ app: AppModel) async {
        if app.isDemo { smaller = .demo; return }
        guard let client = app.client else { return }
        let inRoom = app.isShowingPrivateLibraries
        do {
            let found = try await client.madeSmaller(privateRoom: inRoom)
            guard inRoom == app.isShowingPrivateLibraries else { return }
            smaller = found.naming { nameable($0, app) }
            smallerTrouble = nil
        } catch is CancellationError {
        } catch {
            smallerTrouble = "Could not read what was made smaller. " + ConnectionState.message(for: error)
        }
    }
}
