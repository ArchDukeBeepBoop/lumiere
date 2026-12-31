package app.lumiere.android.ui

import app.lumiere.android.api.Item
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * One short, true sentence about your own library, or nothing, as on the Mac. Each is a claim about someone's evening, so one
 * the data can't prove isn't said. None is asked for in the private room: they name titles.
 */
internal object CuratorNote {
    private const val LONGEST = 80

    /** Where you left the one touched last: "You left Tides with ten minutes to go, on Tuesday." */
    fun resume(items: List<Item>, today: LocalDate): String? {
        val (last, day) = items.mapNotNull { item -> day(item.lastPlayed)?.let { item to it } }.maxByOrNull { it.first.lastPlayed.orEmpty() } ?: return null
        val left = ((last.runtimeTicks ?: 0) - last.positionTicks) / 600_000_000
        if (last.progress == null || left < 1) return null
        return sentence("You left ${last.heading} with ${if (left >= 90) "over an hour" else counted(left.toInt(), "minute", "minutes")} to go, ${whenWas(day, today)}")
    }

    fun nextUp(items: List<Item>, new: Set<String>): String? =
        items.count { it.id in new }.takeIf { it >= 2 }?.let { sentence("${counted(it, "", "of these")} arrived since you last watched") }

    /** How many came this week, or the decade most of them share. */
    fun arrivals(items: List<Item>, today: LocalDate): String? {
        if (items.size < 4) return null
        val lately = items.count { item -> day(item.dateCreated)?.let { ChronoUnit.DAYS.between(it, today) < 7 } == true }
        if (lately >= 3) return sentence(counted(lately, "", "arrived this week"))
        val (decade, many) = items.mapNotNull { it.year }.groupingBy { it / 10 * 10 }.eachCount().maxByOrNull { it.value } ?: return null
        return if (many >= items.size * 0.6 && decade != today.year / 10 * 10) sentence("Mostly from the ${decade}s") else null
    }

    private fun day(iso: String?): LocalDate? = iso?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }.getOrNull() }

    private val words = listOf("no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
    private fun counted(n: Int, one: String, more: String) = "${words.getOrNull(n) ?: n} ${if (n == 1) one else more}"

    internal fun whenWas(day: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(day, today)) {
        in Long.MIN_VALUE..0 -> "today"
        1L -> "yesterday"
        in 2..6 -> "on " + day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
        in 7..13 -> "last week"
        else -> "in " + day.month.getDisplayName(TextStyle.FULL, Locale.US) + if (day.year == today.year) "" else " ${day.year}"
    }

    private fun sentence(words: String): String? = (words.replaceFirstChar { it.uppercase() } + ".").takeIf { it.length <= LONGEST }
}
