package app.lumiere.android.downloads

import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.Segment
import app.lumiere.android.api.Server
import app.lumiere.android.api.parseSegments
import app.lumiere.android.api.sidecars
import app.lumiere.android.api.tryTo
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a title has besides its video, kept in [dir] with its saved copy: its subtitle files, its pictures, and where its intro and credits are. */
internal class SideFiles(private val dir: File) {
    val pictures = KeptPictures(dir)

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

    private fun marksOf(id: String) = File(dir, "$id.marks")

    /** All of it, and only what isn't here yet. */
    suspend fun fetchAll(server: Server, item: Item) = withContext(Dispatchers.IO) {
        fetch(server, item)
        pictures.fetch(server, item)
        val marks = marksOf(item.id)
        if (!marks.exists()) tryTo { server.segmentsJson(item.id) }.onSuccess { marks.writeText(it) }
    }

    /** Where the intro and the credits of a saved title are, as the Mac last said. */
    suspend fun marks(id: String): List<Segment> = withContext(Dispatchers.IO) { runCatching { parseSegments(marksOf(id).readText()) }.getOrDefault(emptyList()) }

    /** Lets them go, to be fetched as the Mac has them now. */
    fun forget(item: Item) = item.sidecars.forEach { place(item, it).delete() }
}
