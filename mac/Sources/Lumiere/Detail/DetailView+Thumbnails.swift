import SwiftUI
import LumiereKit

extension DetailView {
    /// Replaces one episode's thumbnail with a frame out of its own file.
    ///
    /// Reported rather than silent: "nothing happened" is the worst possible way
    /// to say a frame could not be taken.
    func generateThumbnail(for episodeId: String, model: DetailModel) async {
        guard let client = app?.client else { return }
        do {
            try await GeneratedThumbnail.apply(itemId: episodeId, client: client)
            try? await repository.refreshItem(itemId: episodeId)
            await model.load()
        } catch {
            Diagnostics.log("[thumbnail] \(episodeId): \(error)")
            app?.report(error.localizedDescription)
        }
    }

}
