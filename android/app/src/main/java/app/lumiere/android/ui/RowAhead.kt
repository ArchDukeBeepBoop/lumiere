package app.lumiere.android.ui

import android.content.Context
import coil.ImageLoader
import coil.request.ImageRequest

/**
 * Apple TV's rows are never caught drawing: the row below is already fetched
 * when the remote reaches it. Home asks for the next row's first few pictures
 * while the row above is chosen, through the same loader and at the same
 * size the cards will ask for, so each card finds its picture already in
 * memory instead of crossing the Wi-Fi to the Mac.
 */
object RowAhead {
    /** About a screen's width of cards: what is seen on arrival. */
    const val CARDS = 6

    fun warm(context: Context, loader: ImageLoader, url: String, widthPx: Int, heightPx: Int) {
        loader.enqueue(ImageRequest.Builder(context).data(url).size(widthPx, heightPx).build())
    }
}
