package app.lumiere.android.cache

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.lumiere.android.OnePerApp
import app.lumiere.android.api.Item
import app.lumiere.android.api.LibraryOrder
import app.lumiere.android.api.LibraryQuery
import app.lumiere.android.api.Seen
import app.lumiere.android.api.isWatched
import app.lumiere.android.api.parseItem
import org.json.JSONObject

/**
 * The device's own copy of the video libraries: every item as the server sent it, and the columns the grid sorts and
 * filters on. [CacheSync] keeps it current. Grids open from it at once, and everything browses with no server in reach.
 */
class LibraryCache(context: Context) : SQLiteOpenHelper(context, "library-cache.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE item (id TEXT PRIMARY KEY, library_id TEXT, type TEXT, name TEXT,
            sort_name TEXT, date_created TEXT, year INTEGER, last_played TEXT, played INTEGER,
            favorite INTEGER, position INTEGER, extra INTEGER, genres TEXT, series_id TEXT, parent_id TEXT,
            season INTEGER, episode INTEGER, json TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX item_library ON item(library_id, sort_name)")
        db.execSQL("CREATE INDEX item_series ON item(series_id, season, episode)")
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    fun meta(key: String): String? = readableDatabase.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key))
        .use { if (it.moveToFirst()) it.getString(0) else null }

    fun setMeta(key: String, value: String?) {
        if (value == null) writableDatabase.delete("meta", "key = ?", arrayOf(key))
        else writableDatabase.insertWithOnConflict("meta", null,
            ContentValues().apply { put("key", key); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Writes items as the server sent them, filed under [libraryId] (or their own TopParentId). */
    fun upsert(items: List<JSONObject>, libraryId: String? = null) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (o in items) {
                val user = o.optJSONObject("UserData")
                val genres = o.optJSONArray("Genres")?.let { a -> (0 until a.length()).joinToString("|") { a.optString(it) } }
                db.insertWithOnConflict("item", null, ContentValues().apply {
                    put("id", o.optString("Id"))
                    put("library_id", libraryId ?: o.optString("TopParentId").ifEmpty { null })
                    put("type", o.optString("Type"))
                    put("name", o.optString("Name"))
                    put("sort_name", o.optString("SortName").ifEmpty { o.optString("Name") }.lowercase())
                    put("date_created", o.optString("DateCreated"))
                    put("year", if (o.has("ProductionYear") && !o.isNull("ProductionYear")) o.optInt("ProductionYear") else null)
                    put("last_played", user?.optString("LastPlayedDate")?.ifEmpty { null })
                    put("played", if (isWatched(o)) 1 else 0)
                    put("favorite", if (user?.optBoolean("IsFavorite") == true) 1 else 0)
                    put("position", user?.optLong("PlaybackPositionTicks") ?: 0L)
                    put("extra", if (o.has("ExtraType") && !o.isNull("ExtraType")) 1 else 0)
                    put("genres", genres?.let { "|$it|" })
                    put("series_id", o.optString("SeriesId").ifEmpty { null })
                    put("parent_id", o.optString("ParentId").ifEmpty { null })
                    put("season", if (o.has("ParentIndexNumber") && !o.isNull("ParentIndexNumber")) o.optInt("ParentIndexNumber") else null)
                    put("episode", if (o.has("IndexNumber") && !o.isNull("IndexNumber")) o.optInt("IndexNumber") else null)
                    put("json", o.toString())
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun remove(ids: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { db.delete("item", "id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearLibrary(libraryId: String) = writableDatabase.delete("item", "library_id = ?", arrayOf(libraryId))

    fun get(id: String): Item? = readableDatabase.rawQuery("SELECT json FROM item WHERE id = ?", arrayOf(id))
        .use { if (it.moveToFirst()) parseItem(JSONObject(it.getString(0))) else null }

    /** A page of a library's grid, as the Mac would answer [q]; nothing for what this copy doesn't know. */
    fun page(libraryId: String, start: Int, count: Int, q: LibraryQuery): List<Item> {
        val (where, args) = conditions(libraryId, q)
        val order = column(q.sorted)?.takeIf { q.simple } ?: return emptyList()
        return rows("SELECT json FROM item WHERE $where ORDER BY $order ${if (q.sorted.descending) "DESC" else "ASC"}, sort_name, id " +
            "LIMIT $count OFFSET $start", *args.toTypedArray())
    }

    /** A show's seasons, in order. */
    fun seasons(seriesId: String): List<Item> = rows(
        "SELECT json FROM item WHERE series_id = ? AND type = 'Season' ORDER BY episode, sort_name", seriesId)

    /** A show's episodes in order, all of them or one season's. */
    fun episodes(seriesId: String, seasonId: String?): List<Item> =
        if (seasonId == null) rows("SELECT json FROM item WHERE series_id = ? AND type = 'Episode' AND extra = 0 " +
            "ORDER BY season, episode, sort_name", seriesId)
        else rows("SELECT json FROM item WHERE parent_id = ? AND type = 'Episode' AND extra = 0 " +
            "ORDER BY episode, sort_name", seasonId)

    /** What is inside a folder or collection. */
    fun children(parentId: String): List<Item> = rows(
        "SELECT json FROM item WHERE parent_id = ? ORDER BY sort_name", parentId)

    private fun rows(sql: String, vararg args: String): List<Item> = readableDatabase.rawQuery(sql, args)
        .use { c -> buildList { while (c.moveToNext()) add(parseItem(JSONObject(c.getString(0)))) } }

    /** Everything out of it: signed out, or another server. */
    fun clear() {
        writableDatabase.delete("item", null, null)
        writableDatabase.delete("meta", null, null)
    }

    companion object : OnePerApp<LibraryCache>({ LibraryCache(it) }) {
        /** The column an order is kept in. The copy has no ratings. */
        internal fun column(order: LibraryOrder): String? = when (order) {
            LibraryOrder.Title -> "sort_name"
            LibraryOrder.Added -> "date_created"
            LibraryOrder.Released -> "year"
            LibraryOrder.Watched -> "last_played"
            else -> null
        }

        internal fun conditions(libraryId: String, q: LibraryQuery): Pair<String, List<String>> {
            val where = mutableListOf("extra = 0", "type IN ('Movie', 'Series', 'Video', 'BoxSet')", "library_id = ?")
            val args = mutableListOf(libraryId)
            q.genre?.let { where += "genres LIKE ?"; args += "%|$it|%" }
            if (q.seen == Seen.Unwatched) where += "played = 0"
            if (q.starred) where += "favorite = 1"
            q.from?.let { where += "sort_name >= ?"; args += it.lowercase() }
            if (q.named.isNotBlank()) { where += "name LIKE ?"; args += "%${q.named}%" }
            return where.joinToString(" AND ") to args
        }
    }
}
