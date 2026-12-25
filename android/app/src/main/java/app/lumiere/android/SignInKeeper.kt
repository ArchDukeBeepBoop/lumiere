package app.lumiere.android

import android.content.SharedPreferences
import app.lumiere.android.api.Server
import app.lumiere.android.api.endSignIn
import app.lumiere.android.api.renewedToken
import app.lumiere.android.api.signInId
import app.lumiere.android.api.tryTo

/**
 * Swaps this device's token for a new one every thirty days, so that one which got out is of no use for long. The old one is
 * ended the next time the app opens: a download under way still goes by it.
 */
internal class SignInKeeper(private val prefs: SharedPreferences) {

    /** The new token, when there is one. It is kept before the old one is let go. */
    suspend fun freshen(server: Server, now: Long): String? {
        prefs.getString(OLD, null)?.let { old ->
            tryTo { server.endSignIn(old) }.onSuccess { prefs.edit().remove(OLD).apply() }
            return null
        }
        if (now - prefs.getLong(SINCE, 0) < MONTH_MS) return null
        val had = server.token ?: return null
        val token = tryTo { server.renewedToken() }.getOrNull()?.ifBlank { null } ?: return null
        prefs.edit().putString("token", token).putString(OLD, signInId(had)).putLong(SINCE, now).apply()
        server.token = token
        return token
    }

    /** Signed in with a password just now. */
    fun signedIn(now: Long) = prefs.edit().putLong(SINCE, now).remove(OLD).apply()

    /** Every sign-in this device has, the last one asked for included, ended on the server too. */
    suspend fun end(server: Server) {
        val old = prefs.getString(OLD, null)
        prefs.edit().remove(OLD).remove(SINCE).apply()
        for (id in listOfNotNull(old, server.token?.let(::signInId))) tryTo { server.endSignIn(id) }
    }

    private companion object {
        const val SINCE = "signInSince"
        const val OLD = "signInOld"
        const val MONTH_MS = 30 * 24 * 3_600_000L
    }
}
