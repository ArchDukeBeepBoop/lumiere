package app.lumiere.android.api

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * A device signed in to this account. [current]: this one. [version] and [built] are what it runs, as far as the Mac knows;
 * [updateWaits]: a newer copy of its app is on the Mac; [newest]: none is. Neither when it can't be told.
 */
data class SignIn(
    val id: String, val device: String, val client: String, val lastSeen: String?, val current: Boolean,
    val version: String = "", val built: String? = null, val updateWaits: Boolean = false, val newest: Boolean = false,
)

suspend fun Server.signIns(): List<SignIn> {
    val list = json("Lumiere/Devices").optJSONArray("Devices") ?: JSONArray()
    return List(list.length()) { i ->
        list.getJSONObject(i).let { SignIn(it.getString("Id"), it.optString("Device"), it.optString("Client"), it.optString("LastSeen").ifEmpty { null }, it.optBoolean("Current"),
            it.optString("Version"), it.optString("Built").ifEmpty { null }, it.optString("Update") == "waiting", it.optString("Update") == "none") }
    }
}

/** Ends one at once. One already ended is as good. */
suspend fun Server.endSignIn(id: String) { ifThere { delete("Lumiere/Devices/$id") } }

/** A new token for this device; null from a server too old to give one. The old one works until it is ended. */
suspend fun Server.renewedToken(): String? = ifThere { JSONObject(post("Lumiere/Devices/Renew")).getString("AccessToken") }

/** What the server calls the sign-in with this [token]: the start of its SHA-256, which is all it keeps of one. */
internal fun signInId(token: String): String =
    MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
