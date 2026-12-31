package app.lumiere.android.health

import app.lumiere.android.api.Server
import app.lumiere.android.api.incompleteWords
import org.json.JSONArray
import org.json.JSONObject

/** One thing Library Health looks for, in the Mac's words (HealthKind.swift). [mend]: what one press does for all of it. */
internal data class HealthKind(val id: String, val title: String, val group: Group, val meaning: String, val mend: Mend? = null,
                               /** What can be done about it only there, where the files are. */
                               val onMac: String? = null) {
    enum class Group(val title: String) { First("Look at these first"), Mends("Lumiere can mend these"), Yours("Yours to decide"), Missing("Not here yet") }

    companion object {
        /** A kind from a newer Mac is still shown. */
        fun named(id: String): HealthKind = KINDS.firstOrNull { it.id == id }
            ?: HealthKind(id, id.replace(Regex("(?<=.)([A-Z])")) { " " + it.value.lowercase() }, Group.Yours, "This Lumiere does not know this one yet. Update it to see more.")
    }
}

/** A repair that takes no choice from anyone: nothing is deleted. In the order they are run. */
internal enum class Mend(val job: String, val says: String) {
    MoveToSeasons("Move episodes to their seasons", "Moves each file, and its subtitles, into the season its name gives. Can be undone."),
    FileTitles("Name episodes from their filenames", "Names each episode from its own file. Can be undone."),
    FillCollections("Fill empty collections", "Adds the films the movie database lists. Nothing is taken out."),
    TakeFrames("Take a frame where there is no picture", "Uses a picture from the video itself. A real poster replaces it when one is found."),
    ReadFolders("Read the folders again", "Looks through your folders and tidies what no longer matches them. Files are left alone.");
}

private const val COPIES = "Compare the copies in Library Health on the Mac."
private const val FILES = "The Mac's Library Health can show the file in Finder or move it to the Trash."
private const val ORDER = "Use the other order from Library Health on the Mac."
private const val MERGE = "Merge them from Library Health on the Mac."

private typealias Group = HealthKind.Group

internal val KINDS = listOf(
    HealthKind("BackupUnusable", "Newest backup can’t be restored", Group.First, "Once a week Lumiere tries its newest backup, and this one did not open. The next backup is tried again."),
    HealthKind("LibraryShrank", "Library shrank overnight", Group.First, "Much less is in the library, or marked watched, than the night before. If that was not you, restore a backup."),
    HealthKind("PrivateNames", "Names from private libraries found outside them", Group.First, "Lumiere looks once a day, and says how many and where, never which. Those in a log are written over."),
    HealthKind("Unreadable", "Files that could not be read", Group.First, "Nothing in these can be played, so they have to be downloaded again. Hidden, they stay off your shelves until then.", onMac = FILES),
    HealthKind("Incomplete", "Videos that are not all there", Group.First, "Part of the file was never written, usually a download that stopped. It may play, but it stops or skips.", onMac = FILES),
    HealthKind("MisfiledEpisodes", "Episodes in the wrong season folder", Group.Mends, "The file’s name gives one season and its folder another.", Mend.MoveToSeasons),
    HealthKind("UnnamedEpisodes", "Episodes named after their file", Group.Mends, "No listing was found for these, so they show a filename.", Mend.FileTitles),
    HealthKind("MissingArtwork", "Files with no picture", Group.Mends, "These are drawn as an empty card.", Mend.TakeFrames),
    HealthKind("EmptyCollections", "Collections with nothing in them", Group.Mends, "A collection whose films were never found. If the movie database has no match, choose its series yourself.", Mend.FillCollections),
    HealthKind("EmptySeries", "Shows with no episodes", Group.Mends, "A poster that opens on nothing. Reading the folders again removes it, or finds its episodes.", Mend.ReadFolders),
    HealthKind("UnlistedEpisodes", "Episodes no page would list", Group.Mends, "These are in no season, so no show lists them.", Mend.ReadFolders),
    HealthKind("MismatchedShows", "Shows matched to the wrong entry", Group.Yours, "Most of the episode names in these files belong to another show. Identify gives it the right one."),
    HealthKind("OrderSuggestions", "Shows that fit another episode order", Group.Yours, "Your folders follow a different order from the usual one. Using it renames the episodes to match.", onMac = ORDER),
    HealthKind("DuplicateFilms", "Films in more than one file", Group.Yours, "Two versions, or one that never replaced the other. Hiding one deletes nothing.", onMac = COPIES),
    HealthKind("DuplicateEpisodes", "Episodes in more than one release", Group.Yours, "One episode in two different files. Compare them, and a whole season can be settled at once.", onMac = COPIES),
    HealthKind("DuplicateCopies", "Videos stored twice", Group.Yours, "The same size to the byte and the same length. Either can go to the Trash, and the other stays.", onMac = COPIES),
    HealthKind("DuplicateCollections", "Collections that repeat another", Group.Yours, "All of its titles are in a larger one, or the two share a name. Merging keeps every title.", onMac = MERGE),
    HealthKind("CollectionsWithGoneTitles", "Collections holding titles that are gone", Group.Yours, "A title was removed since. It goes back in its place by itself if the file returns."),
    HealthKind("UnplacedFiles", "Files in a TV library under no show", Group.Yours, "No show could be read from the folder’s name. Renaming the folder after its show is usually enough."),
    HealthKind("UnplacedExtras", "Extras no title can claim", Group.Yours, "These sit outside every show’s folder, so no page lists them. Move them beside their show or film."),
    HealthKind("MissingEpisodes", "Episodes missing from a season", Group.Missing, "Gaps in the numbers you have, and episodes that have aired since the last one here."),
)

/** What was found of a kind: how many in this room, how many the night before, and [samples] of them. */
internal data class Finding(val kind: HealthKind, val count: Int, val since: Int?, val off: Boolean, val samples: List<Sample>) {
    data class Sample(val id: String, val name: String, val library: String?, val trouble: String?, val parts: List<String>) {
        /** The Mac gives most as "the title \u2014 what is wrong with it". */
        val title: String get() = name.substringBefore(BREAK)
        val detail: String? get() = name.substringAfter(BREAK, "").ifEmpty { trouble ?: parts.joinToString(", ").ifEmpty { null } }
    }

    val change: String? get() = since?.let { count - it }?.takeIf { it != 0 }?.let { if (it > 0) "$it new since yesterday" else "${-it} fewer since yesterday" }

    private companion object { const val BREAK = " \u2014 " }
}

internal fun parseHealth(o: JSONObject): List<Finding> {
    val issues = o.optJSONArray("Issues") ?: return emptyList()
    fun JSONObject.text(key: String) = if (isNull(key)) null else optString(key).ifEmpty { null }
    fun JSONObject.list(key: String) = optJSONArray(key).let { a -> List(a?.length() ?: 0) { a!!.getJSONObject(it) } }
    return List(issues.length()) { issues.getJSONObject(it) }.map { i ->
        Finding(HealthKind.named(i.getString("Kind")), if (i.has("Here") && !i.isNull("Here")) i.getInt("Here") else i.optInt("Count"),
            if (i.has("Since") && !i.isNull("Since")) i.getInt("Since") else null, i.optBoolean("Off"),
            i.list("Samples").map { s -> Finding.Sample(s.optString("ID"), s.optString("Name"), s.text("Library"), incompleteWords(s.text("Why")), s.list("Parts").mapNotNull { it.text("Name") }) })
    }
}

/** What Library Health makes of a report. */
internal object HealthPlan {
    fun found(all: List<Finding>, group: HealthKind.Group): List<Finding> = all.filter { it.count > 0 && it.kind.group == group }.sortedByDescending { it.count }

    /** The repairs there is something for, in the order they are run, and for how many. */
    fun steps(all: List<Finding>): List<Pair<Mend, Int>> = Mend.entries.mapNotNull { mend -> all.filter { it.kind.mend == mend }.sumOf { it.count }.takeIf { it > 0 }?.let { mend to it } }

    /** What was looked for and not found. Private names are told of only where there are some. */
    fun well(all: List<Finding>): List<Finding> = all.filter { it.count == 0 && !it.off && it.kind.id != "PrivateNames" }

    fun verdict(all: List<Finding>): String {
        val counts = listOf(HealthKind.Group.First to "to look at first", HealthKind.Group.Mends to "that Lumiere can mend", HealthKind.Group.Yours to "for you to decide")
            .map { (group, words) -> found(all, group).size to words }.filter { it.first > 0 }
        val (n, words) = counts.firstOrNull() ?: return "Nothing is wrong."
        return "$n ${if (n == 1) "thing" else "things"} $words" + counts.drop(1).joinToString("") { ", ${it.first} ${it.second}" } + "."
    }
}

/** For one room: every kind with a few examples, or one [kind] with everything found. */
internal suspend fun Server.health(inRoom: Boolean, kind: String? = null): List<Finding> =
    parseHealth(json("Library/Health", mapOf("Room" to if (inRoom) "private" else "main", "Kind" to kind)))

/** Findings to be left alone from now on, or looked for again. */
internal suspend fun Server.ignoreHealth(kind: String, ids: List<String>, on: Boolean) {
    post("Library/Health/${if (on) "Dismiss" else "Restore"}", JSONObject().put("Kind", kind).put("Keys", JSONArray(ids)))
}
