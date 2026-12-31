package app.lumiere.android.api

import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.json.JSONException
import org.json.JSONObject

/** The server answered, and refused: [code] is its HTTP status. Any other IOException is no answer at all. */
class ServerError(message: String, val code: Int = 0) : IOException(message)

/** What the Mac says about a request it did not carry out, as a sentence: its own reason, where it gave one. */
internal fun refusal(code: Int, body: String): String = when (code) {
    401 -> "Wrong user name or password, or signed out."
    403 -> "The server refused this device. Is it on the same home network?"
    else -> runCatching { JSONObject(body).optString("Message") }.getOrNull()?.ifEmpty { null }
        ?.let { it.replaceFirstChar(Char::uppercase) + if (it.last() in ".!?") "" else "." } ?: "The server answered $code."
}

/** Why something failed, in words for the screen. */
fun Throwable.inWords(): String = when (this) {
    is ServerError -> message.orEmpty()
    is IOException -> "Couldn't reach the Mac."
    is JSONException -> "The Mac's answer couldn't be read."
    else -> message ?: "That didn't work."
}

/** [runCatching] for work that can be cancelled. A page that went away has not failed, and must not go on to say so. */
inline fun <T> tryTo(work: () -> T): Result<T> = runCatching(work).onFailure { if (it is CancellationException) throw it }

/** What is there, or null when the Mac says there is none: a song without lyrics, or a route an older server does not have. */
inline fun <T> ifThere(ask: () -> T): T? = tryTo(ask).getOrElse { if ((it as? ServerError)?.code == 404) null else throw it }
