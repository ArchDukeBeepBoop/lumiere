package app.lumiere.android.api

import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.json.JSONException

/** The server answered, and refused: [code] is its HTTP status. Any other IOException is no answer at all. */
class ServerError(message: String, val code: Int = 0) : IOException(message)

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
