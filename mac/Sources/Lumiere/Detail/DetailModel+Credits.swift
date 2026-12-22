import Foundation
import LumiereKit

/// Who is credited, in the order a credits row should read.
///
/// Split from DetailModel.swift for the project's 300-line rule.
extension DetailModel {

    /// One row of cast and crew: the title's people, and on a show's page the
    /// episode on screen's own as well — its guest stars, its director, its
    /// writers. Ordered and de-duplicated by the shared rule; see `CastAndCrew`,
    /// whose tests keep the "never blank" fallback this used to do by hand.
    var credits: [Person] {
        CastAndCrew.row(show: detail?.people ?? [],
                        episode: isSeries ? (heroDetail?.people ?? []) : [])
    }

    /// The payload the page is currently describing.
    ///
    /// On a series page that is the episode in the hero, not the show — the same
    /// rule the credits row follows, and for the same reason: everything below the
    /// hero is describing whatever the hero is showing. `displayedSource` and
    /// `displayedChapters` in DetailView already worked this way; the About block's
    /// own facts did not, so it reported the series' première date, the series'
    /// certificate and the series' runtime beside an episode's video and audio.
    ///
    /// Falls back to the title's own payload, which is what a film always uses.
    var displayedDetail: JellyfinItem? {
        if isSeries, let episode = heroDetail { return episode }
        return detail
    }

    /// The episode the credits belong to, when they are not the series'.
    ///
    /// Shown under "Cast & Crew". The row changes as you move along the strip, and a
    /// row of faces that quietly swaps itself with nothing saying why is a worse
    /// answer than the stale one it replaced.
    var creditsSubtitle: String? {
        guard isSeries, let people = heroDetail?.people, !people.isEmpty,
              let episode = heroEntry else { return nil }
        if let code = episode.item.episodeCode(compact: true) {
            return "\(code) · \(episode.item.name)"
        }
        return episode.item.name
    }

    /// Who directed it, for the metadata line.
    ///
    /// Only for a film. A series has a different director most weeks, so naming
    /// one on the show's page is a fact about one episode presented as a fact
    /// about the programme.
    var directorName: String? {
        guard entry?.item.itemType == .movie else { return nil }
        return detail?.people?.first { ($0.type ?? "") == "Director" }?.name
    }
}
