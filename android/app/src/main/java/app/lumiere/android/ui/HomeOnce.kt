package app.lumiere.android.ui

import app.lumiere.android.api.Item

/**
 * Each title on Home once, as the Mac's Home keeps it: Next Up leaves out what Continue
 * Watching already shows (a show half-way through an episode was on both), and Recently
 * Added leaves out what the spotlight is showing above it. Pure, so it's tested.
 */
object HomeOnce {
    fun nextUp(next: List<Item>, resume: List<Item>): List<Item> {
        val resumed = resume.flatMap { listOfNotNull(it.id, it.seriesId) }.toSet()
        return next.filter { it.id !in resumed && it.seriesId !in resumed }
    }

    fun recent(items: List<Item>, spotlight: List<Item>): List<Item> {
        val featured = spotlight.map { it.id }.toSet()
        return items.filter { it.id !in featured }
    }
}

/**
 * One sentence of news under the spotlight, or null when there is none — the Mac's line:
 * new episodes of what you are following, and the next title of a franchise under way.
 * Said only when true; most days nothing is drawn. Pure, so it's tested.
 */
object HomeNews {
    /** Next Up's episodes that are also among the newly added: new episodes of shows you are watching. */
    fun newEpisodes(nextUp: List<Item>, recentlyAdded: List<Item>): Int {
        val fresh = recentlyAdded.filter { it.isEpisode }.map { it.id }.toSet()
        return nextUp.count { it.id in fresh }
    }

    fun line(newEpisodes: Int, nextInFranchise: String?): String? {
        val parts = listOfNotNull(
            if (newEpisodes > 0) "$newEpisodes new episode${if (newEpisodes == 1) "" else "s"} of shows you are watching" else null,
            nextInFranchise?.let { "next in its series: $it" },
        )
        return parts.joinToString(" · ").ifEmpty { null }?.replaceFirstChar { it.uppercase() }
    }
}
