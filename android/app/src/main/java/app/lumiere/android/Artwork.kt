package app.lumiere.android

import android.content.Context
import app.lumiere.android.api.Server
import app.lumiere.android.downloads.Downloads
import app.lumiere.android.local.PhonePicture
import app.lumiere.android.ui.FocusSize
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache

/** The picture loader, signed in as the app is, since pictures are behind sign-in too. One for both of the Quest's windows. */
object Artwork {
    private var signedInAs = ""
    private var loader: ImageLoader? = null

    fun loader(context: Context, server: Server, tv: Boolean): ImageLoader {
        val who = "${server.baseUrl}|${server.token}"
        loader?.takeIf { who == signedInAs }?.let { return it }
        val app = context.applicationContext
        return ImageLoader.Builder(app).okHttpClient(server.http.newBuilder().addInterceptor(Downloads.of(app).pictures).build())
            // On a 2 GB TV a fade per picture made rows stutter while scrolling.
            .crossfade(!tv)
            // A fixed budget where memory is short, rather than a share of a heap that is small to begin with.
            .memoryCache {
                MemoryCache.Builder(app).apply {
                    if (Device.lowMemory) maxSizeBytes(64 * 1024 * 1024) else maxSizePercent(if (tv) 0.15 else 0.25)
                }.build()
            }
            .diskCache { DiskCache.Builder().directory(app.cacheDir.resolve("images")).maxSizeBytes(250L shl 20).build() }
            .components {
                add(PhonePicture.keyer, PhonePicture::class.java)
                add(PhonePicture.fetcher, PhonePicture::class.java)
                if (tv) add(FocusSize)
            }
            .build()
            .also {
                signedInAs = who
                loader = it
                Diagnostics.imageCacheMb = { (it.memoryCache?.size ?: 0) / 1_048_576L }
                // Whatever asks Coil for a picture without naming a loader signs in too.
                Coil.setImageLoader(it)
            }
    }
}
