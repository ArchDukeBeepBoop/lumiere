package app.lumiere.android.ui

import app.lumiere.android.api.Item
import app.lumiere.android.api.lastPlayedOn
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Which of the history is shown. */
internal enum class HistoryKind(val label: String, val keeps: (Item) -> Boolean) {
    All("All", { true }), Films("Films", { it.type == "Movie" }), Episodes("Episodes", { it.isEpisode }),
    Unfinished("Unfinished", { !it.played }), Finished("Finished", { it.played }),
}

/** History the way it is remembered: today, yesterday, this week's days by name, then months. */
internal object HistoryDays {
    /** [items], newest first, under the names of their days. One without a date was never watched. */
    fun of(items: List<Item>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, List<Item>>> =
        items.mapNotNull { item -> item.lastPlayedOn(zone)?.let { name(it, today) to item } }.groupBy({ it.first }, { it.second }).toList()

    /** Every one of [words] is in its name or its show's. */
    fun finds(item: Item, words: String): Boolean {
        val said = "${item.name} ${item.seriesName.orEmpty()} ${item.originalTitle.orEmpty()}"
        return words.split(' ').filter { it.isNotBlank() }.all { said.contains(it, ignoreCase = true) }
    }

    private fun name(day: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(day, today)) {
        in Long.MIN_VALUE..0 -> "Today"
        1L -> "Yesterday"
        in 2..6 -> day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
        else -> day.month.getDisplayName(TextStyle.FULL, Locale.US) + if (day.year == today.year) "" else " ${day.year}"
    }
}
