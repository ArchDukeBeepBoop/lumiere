package app.lumiere.android.remote

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.SecureRandom
import java.util.Locale
import org.json.JSONObject

/**
 * Which phones may hold this TV's remote. A new one sends the four digits on the TV's screen and is given a token, which
 * is enough from then on. [store] keeps the tokens, by the phone's own id.
 */
internal class Pairing(private val store: SharedPreferences) {
    /** On the TV's screen, for a phone to send. */
    var code by mutableStateOf<String?>(null)
        private set
    private var wrong = 0
    private var restsUntil = 0L
    private val random = SecureRandom()

    fun show(): String = "%04d".format(Locale.ROOT, random.nextInt(10_000)).also { code = it }

    /** Takes [shown] off the screen, unless a newer one is there. */
    fun hide(shown: String) { if (code == shown) code = null }

    /** What to say to a phone, line by line. [phone] is its name where it was let in. */
    class Answer(val phone: String?, vararg val lines: JSONObject)

    /** Answers a phone's first words. */
    @Synchronized
    fun answer(said: JSONObject, name: String, now: Long = System.currentTimeMillis()): Answer {
        // Each phone's name is kept under its id and ".name", which is no phone's id.
        val device = said.optString("device").takeUnless { '.' in it }.orEmpty()
        return when (said.optString("t")) {
            "pair" -> when {
                now < restsUntil -> refused("Too many wrong codes. Wait a minute, then try again.")
                code == null -> { show(); refused("That code has run out. The TV shows a new one.") }
                said.optString("code") != code || device.isEmpty() -> {
                    // Ten thousand codes are soon tried by a machine, so it is made to wait.
                    if (++wrong >= TRIES) { wrong = 0; code = null; restsUntil = now + REST_MS }
                    refused("That code doesn't match the one on the TV.")
                }
                else -> {
                    val token = ByteArray(24).also(random::nextBytes).joinToString("") { "%02x".format(it) }
                    store.edit().putString(device, token).putString("$device.name", said.optString("name")).apply()
                    wrong = 0
                    code = null
                    Answer(nameOf(device), JSONObject().put("t", "paired").put("token", token), welcome(name))
                }
            }
            "hello" -> if (device.isNotEmpty() && store.getString(device, null)?.let { it == said.optString("token") } == true) Answer(nameOf(device), welcome(name))
                else refused("This TV doesn't know this phone any more. Pair again.")
            else -> refused("Pair first.")
        }
    }

    private fun nameOf(device: String) = store.getString("$device.name", null)?.ifEmpty { null } ?: "A phone"
    private fun welcome(name: String) = JSONObject().put("t", "welcome").put("name", name)
    private fun refused(why: String) = Answer(null, JSONObject().put("t", "refused").put("why", why))

    /** Every phone forgotten: each has to pair again. */
    fun forget() = store.edit().clear().apply()

    companion object {
        const val TRIES = 5
        const val REST_MS = 60_000L
    }
}
