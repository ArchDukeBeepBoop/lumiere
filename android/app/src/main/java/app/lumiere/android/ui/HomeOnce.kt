package app.lumiere.android.ui

import app.lumiere.android.api.Item

/** Each title on Home once. */
object HomeOnce {
    /** Without the shows [resume] has already: one part way through an episode is in both. */
    fun nextUp(next: List<Item>, resume: List<Item>): List<Item> {
        val resumed = resume.flatMap { listOfNotNull(it.id, it.seriesId) }.toSet()
        return next.filter { it.id !in resumed && it.seriesId !in resumed }
    }

    fun recent(items: List<Item>, spotlight: List<Item>): List<Item> {
        val featured = spotlight.map { it.id }.toSet()
        return items.filter { it.id !in featured }
    }
}

/** A line of news under the spotlight. Most days there is none. */
object HomeNews {
    /** New episodes of shows being watched: those of Next Up that were just added. */
    fun newEpisodes(nextUp: List<Item>, recentlyAdded: List<Item>): Int {
        val fresh = recentlyAdded.filter { it.isEpisode }.map { it.id }.toSet()
        return nextUp.count { it.id in fresh }
    }

    fun line(newEpisodes: Int, nextInFranchise: String?): String? = listOfNotNull(
        if (newEpisodes > 0) "${counted(newEpisodes, "new episode")} of shows you are watching" else null,
        nextInFranchise?.let { "next in its series: $it" },
    ).joinToString(" · ").ifEmpty { null }?.replaceFirstChar { it.uppercase() }
}
