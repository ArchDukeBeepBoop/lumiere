package app.lumiere.android.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A title the Mac chose for a trip, and the size of its file. */
data class Packed(val item: Item, val bytes: Long)

/**
 * What to take for [minutes] in [bytes] of room, out of [from]. [skip]: the video this device can't decode. [except]: shows and
 * films not wanted. [have]: what is here already. A server from before it answers 404.
 */
suspend fun Server.pack(minutes: Long, bytes: Long, from: Collection<String>, skip: List<String>, except: Collection<String>, have: Collection<String>, private: Boolean): List<Packed> =
    withContext(Dispatchers.IO) {
        val ask = JSONObject().put("Minutes", minutes).put("Bytes", bytes).put("From", JSONArray(from)).put("Skip", JSONArray(skip))
            .put("Except", JSONArray(except)).put("Have", JSONArray(have))
        val all = JSONObject(post("Lumiere/Pack", ask, if (private) mapOf("Room" to "private") else emptyMap())).getJSONArray("Items")
        List(all.length()) { all.getJSONObject(it) }.map { Packed(parseItem(it), it.optLong("LumiereSize")) }
    }
