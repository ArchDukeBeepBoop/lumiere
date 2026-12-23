package app.lumiere.android.downloads

import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.Server
import app.lumiere.android.api.sidecars
import app.lumiere.android.api.tryTo
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The subtitle files that lie beside a title on the Mac, kept in [dir] with its saved copy, which holds only those inside it. */
internal class SideFiles(private val dir: File) {
    /** The language is in the name because the Mac numbers its files anew when one is added. */
    private fun place(item: Item, stream: MediaStream) =
        File(dir, "${item.id}.${stream.index}-${stream.language.orEmpty().filter(Char::isLetterOrDigit)}.${stream.extension}")

    /** The file of [stream], if it is here. */
    fun find(item: Item, stream: MediaStream): File? = place(item, stream).takeIf { it.length() > 0 }

    /** Fetches those not here yet. One that doesn't come is asked for again the next time. */
    suspend fun fetch(server: Server, item: Item) = withContext(Dispatchers.IO) {
        for (stream in item.sidecars) if (find(item, stream) == null) tryTo {
            val part = File(dir, "${item.id}.part")
            part.writeBytes(server.bytes(server.subtitleUrl(item, stream)))
            // Whole or not at all.
            part.renameTo(place(item, stream))
        }
    }

    /** Lets them go, to be fetched as the Mac has them now. */
    fun forget(item: Item) = item.sidecars.forEach { place(item, it).delete() }
}
