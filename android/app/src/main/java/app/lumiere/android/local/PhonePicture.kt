package app.lumiere.android.local

import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.util.Size
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.size.Dimension

/** A frame of a video on this phone, or the cover inside a song, for Coil to load and keep as it does the Mac's pictures. */
data class PhonePicture(val uri: String) {
    companion object {
        val keyer = Keyer<PhonePicture> { picture, _ -> picture.uri }
        val fetcher = Fetcher.Factory<PhonePicture> { picture, options, _ ->
            Fetcher {
                if (Build.VERSION.SDK_INT < 29) return@Fetcher null
                val side = (options.size.width as? Dimension.Pixels)?.px ?: 512
                val frame = options.context.contentResolver.loadThumbnail(Uri.parse(picture.uri), Size(side, side), null)
                DrawableResult(BitmapDrawable(options.context.resources, frame), isSampled = true, dataSource = DataSource.DISK)
            }
        }
    }
}
