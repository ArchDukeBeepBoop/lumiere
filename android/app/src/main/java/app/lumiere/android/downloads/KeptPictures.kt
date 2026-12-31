package app.lumiere.android.downloads

import app.lumiere.android.Device
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.imageFor
import java.io.File
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.source

/**
 * The poster and the still of every saved title, kept in [dir] beside it and handed to whatever asks the Mac for them. The
 * same picture is taken from here at once; another one of the same thing only when the Mac doesn't answer.
 */
internal class KeptPictures(private val dir: File) : Interceptor {
    @Volatile private var here: List<String>? = null

    private fun names(): List<String> = here ?: dir.list().orEmpty().filter { MARK in it }.also { here = it }
    fun changed() { here = null }

    suspend fun fetch(server: Server, item: Item) {
        for (shape in listOf(CardShape.Poster, CardShape.Wide)) {
            val address = imageFor(item, server, shape, WIDTH) ?: continue
            val name = "${item.id}$MARK${called(address.toHttpUrl()) ?: continue}"
            if (name in names()) continue
            tryTo {
                val part = File(dir, "${item.id}.part")
                part.writeBytes(server.bytes(address))
                part.renameTo(File(dir, name))
                changed()
            }
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val name = called(request.url) ?: return chain.proceed(request)
        val wide = request.url.queryParameter("maxWidth")?.toIntOrNull() ?: Int.MAX_VALUE
        if (wide <= Device.artWidth(WIDTH)) names().firstOrNull { it.endsWith("$MARK$name") }?.let { file -> from(file, chain)?.let { return it } }
        return try { chain.proceed(request) } catch (gone: IOException) {
            if (chain.call().isCanceled()) throw gone
            // Its tag comes last: a picture changed on the Mac since is better than none.
            names().firstOrNull { "$MARK${name.substringBeforeLast('.')}." in it }?.let { from(it, chain) } ?: throw gone
        }
    }

    private fun from(name: String, chain: Interceptor.Chain): Response? {
        val file = File(dir, name).takeIf { it.length() > 0 } ?: return null.also { changed() }
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Kept here")
            .body(file.source().buffer().asResponseBody(null, file.length())).build()
    }

    companion object {
        private const val MARK = ".picture."
        const val WIDTH = 600

        /** "show.Primary.tag" for the address of a picture; null for any other. */
        internal fun called(url: HttpUrl): String? {
            val path = url.pathSegments
            val at = path.indexOf("Images").takeIf { it >= 2 && it == path.size - 2 && path[it - 2] == "Items" } ?: return null
            return listOf(path[at - 1], path[at + 1], url.queryParameter("tag").orEmpty()).joinToString(".") { it.filter { c -> c.isLetterOrDigit() || c == '-' } }
        }
    }
}
