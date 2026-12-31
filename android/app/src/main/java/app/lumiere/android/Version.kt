package app.lumiere.android

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A version as a person is told it: "1.7.0, built 29 December 2026", as on the Mac. */
object Version {
    /** Builds are numbered by the minute since 2026 (app/build.gradle.kts). */
    private const val FIRST = 1_767_225_600L

    val installed: String get() = words(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)

    /** With the time as well when [besides], another build named with it, is of the same day. */
    fun words(name: String, build: Int, besides: Int? = null, zone: ZoneId = ZoneId.systemDefault()): String {
        fun at(n: Int) = Instant.ofEpochSecond(FIRST + n * 60L).atZone(zone)
        val made = at(build)
        val sameDay = besides != null && at(besides).toLocalDate() == made.toLocalDate()
        return name + ", built " + DateTimeFormatter.ofPattern(if (sameDay) "d MMMM yyyy 'at' HH:mm" else "d MMMM yyyy", Locale.ENGLISH).format(made)
    }

    /** What the Mac says a device runs: its version, the day it was built, or both. "" when it knows neither. */
    fun said(version: String, built: String?, zone: ZoneId = ZoneId.systemDefault()): String {
        val day = built?.let { runCatching { DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).format(Instant.parse(it).atZone(zone)) }.getOrNull() }
        return when {
            version.isBlank() -> day?.let { "Built $it" }.orEmpty()
            else -> "Lumiere $version" + day?.let { ", built $it" }.orEmpty()
        }
    }
}
