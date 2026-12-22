import SwiftUI
import LumiereKit

/// Which site's poster wins for a title matched on both TMDB and AniList.
///
/// Held by the server, which applies it: the posters change there in the
/// background, and every app sees the same choice. Read when shown, so the
/// picker never claims a choice the server does not hold.
struct PosterPreferenceRow: View {
    let app: AppModel
    @State private var site: PosterSource.Site?
    @State private var message: String?

    var body: some View {
        Picker("Poster for titles on both TMDB and AniList", selection: Binding(
            get: { site ?? .tmdb },
            set: { new in Task { await choose(new) } }
        )) {
            Text("TMDB").tag(PosterSource.Site.tmdb)
            Text("AniList").tag(PosterSource.Site.aniList)
        }
        .disabled(site == nil)
        .task { site = try? await app.client?.posterPreference() }
        SettingsNote(message ?? "A title found on only one keeps that site's poster. "
                   + "Posters you chose in Identify or by hand are never replaced. "
                   + "Each cover's menu says where its poster came from.")
    }

    private func choose(_ new: PosterSource.Site) async {
        guard new != site, let client = app.client else { return }
        do {
            try await client.setPosterPreference(new)
            site = new
            // The posters change on the server over the next minutes; the feed
            // brings each one here as it does.
            message = "Changing posters to \(new.rawValue)'s on the server. They update as each one arrives."
        } catch {
            message = ConnectionState.message(for: error)
        }
    }
}
