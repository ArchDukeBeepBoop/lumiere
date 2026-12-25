import SwiftUI
import LumiereKit

/// The choices that started life as requests. See `Preference`.
///
/// Every row here shipped first as behaviour and was asked for by one person.
/// Gathering them makes each one a decision the reader can reverse, and it
/// makes the app's opinions legible: the default is what was asked for, the
/// switch is the admission that it was a taste.
struct DetailsCard: View {
    @AppStorage(Preference.roundsRatings.name) private var roundsRatings
        = Preference.roundsRatings.defaultValue
    @AppStorage(Preference.showsOriginalTitle.name) private var showsOriginalTitle
        = Preference.showsOriginalTitle.defaultValue
    @AppStorage(Preference.leadsWithProgress.name) private var leadsWithProgress
        = Preference.leadsWithProgress.defaultValue
    @AppStorage(Preference.typeAwareCardLines.name) private var typeAwareCardLines
        = Preference.typeAwareCardLines.defaultValue
    @AppStorage(Preference.separatesExtras.name) private var separatesExtras
        = Preference.separatesExtras.defaultValue
    @AppStorage(Preference.explainsSpotlight.name) private var explainsSpotlight
        = Preference.explainsSpotlight.defaultValue
    @AppStorage(Preference.episodesFollowFilename.name) private var episodesFollowFilename
        = Preference.episodesFollowFilename.defaultValue
    @AppStorage(Preference.framesEpisodes.name) private var framesEpisodes
        = Preference.framesEpisodes.defaultValue
    @AppStorage(Preference.synopsisUnderStills.name) private var synopsisUnderStills
        = Preference.synopsisUnderStills.defaultValue

    @AppStorage(Preference.ratingsOnTiles.name) private var ratingsOnTiles
        = Preference.ratingsOnTiles.defaultValue

    var body: some View {
        SettingsCard(
            title: "Details",
            icon: "text.alignleft",
            subtitle: "What a title says about itself"
        ) {
            Toggle("Lead the page with where you are", isOn: $leadsWithProgress)
            caption("\"Episode 7 of 24\" or \"37 minutes left\" above the details, only for something you have started.")

            Divider().padding(.vertical, Theme.Space.xs)

            Toggle("Show the original title", isOn: $showsOriginalTitle)
            caption("The romaji or native name under the display name, where the "
                  + "two differ. Search has always matched it; this admits it.")

            Toggle("Studio under anime, runtime under films", isOn: $typeAwareCardLines)
            caption("The line under a tile chooses its facts by what the title is. "
                  + "Off, every tile says the year.")

            Toggle("Show ratings under posters", isOn: $ratingsOnTiles)
            caption("The star and figure at the end of the line under each title.")

            Toggle("Round ratings to one figure", isOn: $roundsRatings)
            caption("\"Rated 9\" rather than \"Rated 8.6\". A rolling average of "
                  + "strangers' votes does not carry a decimal's worth of meaning.")

            Divider().padding(.vertical, Theme.Space.xs)

            Toggle("Synopsis under each episode", isOn: $synopsisUnderStills)
            caption("Each episode's synopsis under its picture, with the show's on the backdrop. Off, the backdrop describes the selected episode.")

            Toggle("Order episodes by filename", isOn: $episodesFollowFilename)
            caption("Episodes in the order their files sort. Off, by episode number.")

            Toggle("Openings before the episodes, endings after", isOn: $framesEpisodes)
            caption("Creditless openings lead a season and endings close it, so playing through runs OP, the episodes, ED. Off, they sit together at the end.")

            Toggle("Keep Extras apart from the seasons", isOn: $separatesExtras)
            caption("OVAs, recaps and creditless openings (Season 0) go under Extras at the end of the season menu, "
                  + "not beside Season 1.")

            Toggle("Say why the hero was chosen", isOn: $explainsSpotlight)
            caption("The one-line reason under the featured title: what you "
                  + "abandoned, what is nearly finished, what is highly rated and "
                  + "unopened.")
        }
    }

    private func caption(_ text: String) -> some View {
        Text(text)
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
    }
}
