package app.lumiere.android

import android.content.Context
import android.content.SharedPreferences
import app.lumiere.android.api.Server
import app.lumiere.android.api.Session
import java.util.UUID

/** Who is signed in, and this install's id, as the device keeps them: for a window, and for what runs without one. */
class SavedSession(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("lumiere", Context.MODE_PRIVATE))

    /** Stable per install, as the server keys sessions on it. */
    val deviceId: String = prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("deviceId", it).apply()
    }

    fun load(): Session? {
        val url = prefs.getString("server", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        return Session(url, prefs.getString("userId", "")!!, prefs.getString("userName", "")!!, token, prefs.getString("serverName", "Lumiere")!!)
    }

    fun server(session: Session) = Server(session.serverUrl, deviceId, session.token)
}
