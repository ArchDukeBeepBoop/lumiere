package app.lumiere.android.api

import android.os.Build
import app.lumiere.android.BuildConfig
import app.lumiere.android.Device
import app.lumiere.android.Flavor
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONObject

/** [s] with only what an HTTP header can carry: OkHttp throws on anything else, and a device can be named anything. */
internal fun headerSafe(s: String): String = s.filter { it in ' '..'~' && it != '"' }.trim().ifEmpty { "Android" }

/**
 * The Lumiere server, spoken to the way the Mac app speaks to it: Jellyfin's routes and its `MediaBrowser` authorization header.
 */
class Server(val baseUrl: String, private val deviceId: String, var token: String? = null) {

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            chain.proceed(if (isOurs(request.url)) request.newBuilder().header("Authorization", authorization()).build() else request)
        }
        .build()

    /** Whether [url] is this server's. Pictures offered by a movie database are fetched with this client too, and must not be handed the token. */
    internal fun isOurs(url: HttpUrl): Boolean = baseUrl.toHttpUrlOrNull()?.let { it.host == url.host && it.port == url.port } == true

    /** The header every request to the server carries, the token included once signed in. */
    fun authorization(): String {
        val pairs = mutableListOf(
            "Client=\"Lumiere Android\"", "Device=\"${headerSafe(Build.MODEL.orEmpty())}\"",
            "DeviceId=\"$deviceId\"", "Version=\"${BuildConfig.VERSION_NAME}\"",
        )
        token?.let { pairs += "Token=\"$it\"" }
        return "MediaBrowser " + pairs.joinToString(", ")
    }

    fun url(path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val builder = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
        path.trim('/').split('/').forEach { builder.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) builder.addQueryParameter(k, v) }
        return builder.build()
    }

    suspend fun get(path: String, query: Map<String, String?> = emptyMap()): String = withContext(Dispatchers.IO) {
        val u = url(path, query)
        val key = SnapshotCache.key(u.toString())
        // From the saved copy only, when asked: Home drawn instantly on open.
        if (coroutineContext[CacheOnly.Key] != null) SnapshotCache.read(key) ?: throw ServerError("not saved")
        else call(Request.Builder().url(u).build()).also { if (SnapshotCache.keeps(path, query)) SnapshotCache.write(key, it) }
    }

    /** An answer read off the main thread as well as fetched there: a page of a library is hundreds of kilobytes. */
    suspend fun json(path: String, query: Map<String, String?> = emptyMap()): JSONObject = withContext(Dispatchers.IO) { JSONObject(get(path, query)) }
    suspend fun items(path: String, query: Map<String, String?> = emptyMap()): List<Item> = withContext(Dispatchers.IO) { parseItems(get(path, query)) }

    suspend fun post(path: String, body: JSONObject? = null, query: Map<String, String?> = emptyMap()): String {
        val content = (body?.toString() ?: "").toRequestBody("application/json".toMediaType())
        return call(Request.Builder().url(url(path, query)).post(content).build())
    }

    suspend fun delete(path: String): String = call(Request.Builder().url(url(path)).delete().build())

    suspend fun postText(path: String, text: String): String =
        call(Request.Builder().url(url(path)).post(text.toRequestBody("text/plain".toMediaType())).build())

    internal suspend fun call(request: Request, client: OkHttpClient = http): String = send(request, client) { it.string() }

    /** A small file as it is: a subtitle need not be written in UTF-8. */
    suspend fun bytes(url: String): ByteArray = send(Request.Builder().url(url).build(), http) { it.bytes() }

    /** A read stops when what asked for it goes away; a change once asked for is always sent. */
    private suspend fun <T> send(request: Request, client: OkHttpClient, read: (ResponseBody) -> T): T =
        if (request.method != "GET") withContext(NonCancellable + Dispatchers.IO) { answer(client.newCall(request), read) }
        else withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { waiting ->
                val call = client.newCall(request)
                waiting.invokeOnCancellation { call.cancel() }
                waiting.resumeWith(runCatching { answer(call, read) })
            }
        }

    private fun <T> answer(call: Call, read: (ResponseBody) -> T): T = call.execute().use { response ->
        if (!response.isSuccessful) throw ServerError(when (response.code) {
            401 -> "Wrong user name or password, or signed out."
            403 -> "The server refused this device. Is it on the same home network?"
            else -> "The server answered ${response.code}."
        }, response.code)
        read(response.body!!)
    }

    // MARK: sign-in

    suspend fun publicInfo(): JSONObject = json("System/Info/Public")

    suspend fun signIn(user: String, password: String): Session {
        val reply = JSONObject(post("Users/AuthenticateByName", JSONObject().put("Username", user).put("Pw", password)))
        val token = reply.getString("AccessToken")
        val u = reply.getJSONObject("User")
        this.token = token
        val name = runCatching { publicInfo().optString("ServerName") }.getOrDefault("Lumiere")
        return Session(baseUrl, u.getString("Id"), u.optString("Name"), token, name)
    }

    // MARK: browsing

    suspend fun views(userId: String) = items("UserViews", mapOf("userId" to userId))

    suspend fun resume(userId: String, limit: Int = 24) =
        items("UserItems/Resume", mapOf("userId" to userId, "MediaTypes" to "Video", "Limit" to "$limit", "Fields" to FIELDS))

    /** The next episode of every show under way, or of [seriesId] alone. */
    suspend fun nextUp(userId: String, seriesId: String? = null, limit: Int = 24) =
        items("Shows/NextUp", mapOf("userId" to userId, "SeriesId" to seriesId, "Limit" to "$limit", "Fields" to FIELDS))

    suspend fun latest(userId: String, parentId: String) =
        items("Items/Latest", mapOf("userId" to userId, "ParentId" to parentId, "Limit" to "24", "Fields" to FIELDS))

    suspend fun search(userId: String, term: String, limit: Int) = items("Items", mapOf(
        "userId" to userId, "Recursive" to "true", "SearchTerm" to term, "Limit" to "$limit",
        "IncludeItemTypes" to "Movie,Series,Episode,Video,MusicAlbum,Audio", "Fields" to FIELDS,
    ))

    suspend fun item(userId: String, id: String) = parseItem(json("Users/$userId/Items/$id"))

    suspend fun seasons(userId: String, seriesId: String) =
        items("Shows/$seriesId/Seasons", mapOf("userId" to userId))

    suspend fun episodes(userId: String, seriesId: String, seasonId: String?) = items("Shows/$seriesId/Episodes", mapOf("userId" to userId, "SeasonId" to seasonId, "Fields" to FIELDS))

    suspend fun children(userId: String, parentId: String) = items("Items", mapOf("userId" to userId, "ParentId" to parentId, "SortBy" to "SortName", "Fields" to FIELDS))

    suspend fun segments(itemId: String): List<Segment> = parseSegments(get("MediaSegments/$itemId"))

    suspend fun setPlayed(itemId: String, played: Boolean) {
        val request = Request.Builder().url(url("UserPlayedItems/$itemId"))
        if (played) request.post("".toRequestBody()) else request.delete()
        call(request.build())
    }

    // MARK: playback

    fun streamUrl(itemId: String, mediaSourceId: String?): String =
        url("Videos/$itemId/stream", mapOf("static" to "true", "MediaSourceId" to (mediaSourceId ?: itemId))).toString()

    fun subtitleUrl(item: Item, stream: MediaStream): String =
        url("Videos/${item.id}/${item.mediaSourceId ?: item.id}/Subtitles/${stream.index}/Stream.${stream.extension}").toString()

    /** Where a title was left, outside any playback session: the ledger catching up. */
    suspend fun reportStopped(itemId: String, positionTicks: Long): Boolean =
        report("Sessions/Playing/Stopped", itemId, positionTicks, UUID.randomUUID().toString().replace("-", ""), false)

    /** Tells the server where a title is. Throws when it was not taken. */
    suspend fun tell(path: String, itemId: String, positionTicks: Long, sessionId: String, paused: Boolean) {
        post(path, JSONObject()
            .put("ItemId", itemId).put("MediaSourceId", itemId)
            .put("PositionTicks", positionTicks).put("PlaySessionId", sessionId)
            .put("IsPaused", paused).put("CanSeek", true))
    }

    /** [tell], true when the server took it. */
    suspend fun report(path: String, itemId: String, positionTicks: Long, sessionId: String, paused: Boolean): Boolean =
        tryTo { tell(path, itemId, positionTicks, sessionId, paused) }.isSuccess

    /** An image URL; images need the token too, which the image loader adds. */
    fun imageUrl(itemId: String, kind: String, tag: String?, maxWidth: Int): String =
        url("Items/$itemId/Images/$kind", mapOf("tag" to tag, "maxWidth" to "${Device.artWidth(maxWidth)}",
            // The TV is looked at closely on a big picture: 90, where compression stops showing.
            "quality" to when { Flavor.tv -> "90"; Device.lowMemory -> "80"; else -> "85" })).toString()

    companion object {
        const val FIELDS = "Overview,Genres,MediaSources,MediaStreams,Chapters,ParentId,DateCreated"
    }
}

/** Run Home's loads against the saved copies, not the network. See SnapshotCache. */
// Its key is a separate object: an object is still null inside its own constructor, which failed Home on first load.
object CacheOnly : AbstractCoroutineContextElement(CacheOnly.Key) {
    object Key : CoroutineContext.Key<CacheOnly>
}

/**
 * The last answers Home was built from, kept in the app's private storage so the next open draws Home at once and
 * then refreshes it. Only Home's own questions.
 */
object SnapshotCache {
    var dir: File? = null
    private val kept = listOf("UserViews", "UserItems/Resume", "Shows/NextUp", "Items/Latest", "Lumiere/Private")

    /** Not one show's next episode: a show's page asks for that, and each would be a file of its own. */
    fun keeps(path: String, query: Map<String, String?>) = path in kept && query["SeriesId"] == null

    fun key(url: String) = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    fun read(key: String): String? = dir?.resolve(key)?.takeIf { it.exists() }?.readText()

    /** Put in place whole: an answer cut short by the app closing would fail Home's first draw. */
    fun write(key: String, body: String) {
        if (body.length > 400_000) return
        runCatching {
            val to = dir?.also { it.mkdirs() } ?: return
            val part = File.createTempFile(key, ".part", to)
            part.writeText(body)
            if (!part.renameTo(to.resolve(key))) part.delete()
        }
    }

    fun clear() { dir?.deleteRecursively() }
}
