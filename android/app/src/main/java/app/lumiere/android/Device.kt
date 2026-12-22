package app.lumiere.android

import android.app.ActivityManager
import android.content.Context
import kotlin.math.roundToInt

/**
 * What this device can afford. A projector with 2 GB gets smaller artwork,
 * a smaller picture cache, a shorter read-ahead and calmer animation —
 * Apple's way of keeping the Apple TV app smooth on its oldest boxes.
 */
object Device {
    /** Less than 3 GB of memory, or Android's own low-memory flag. */
    var lowMemory = false
        private set
    var totalMb = 0L
        private set
    /** The screen's pixels per dp, and its longer side in pixels: what a picture must fill to be sharp. */
    var density = 2f
        private set
    var screenPx = 1920
        private set

    private var app: Context? = null

    /** How much larger a chosen card is drawn on the TV (focusCard's lift). */
    const val focusLift = 1.1f

    fun detect(context: Context) {
        app = context.applicationContext
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        totalMb = info.totalMem / 1_048_576
        lowMemory = am.isLowRamDevice || totalMb < 3_000
        val metrics = context.resources.displayMetrics
        density = metrics.density
        screenPx = maxOf(metrics.widthPixels, metrics.heightPixels)
    }

    /**
     * Artwork width to ask the server for. Callers give the width a picture fills on a
     * 1080p TV (two pixels per dp); on the TV that becomes exactly the pixels it fills on
     * this screen, never wider than the screen. Three fifths of it, as before, left every
     * picture on the projector stretched and soft — and the projector has the memory.
     * And at [focusLift]: a chosen card is drawn a tenth larger, and should not be
     * enlarged pixels the moment it is looked at.
     */
    fun artWidth(width: Int): Int = when {
        Flavor.tv -> (width * density / 2f * focusLift).roundToInt().coerceIn(120, screenPx.coerceAtLeast(120))
        lowMemory -> (width * 3 / 5).coerceAtLeast(120)
        else -> width
    }

    /** Connected by cable rather than Wi-Fi, checked when asked. */
    val wired: Boolean get() = runCatching {
        val cm = app?.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        cm?.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }.getOrDefault(false)
}

/** Reduce Motion as it stands, for code with no settings to hand. Set by the activity. */
object Motion {
    private val state = androidx.compose.runtime.mutableStateOf(false)
    var reduced: Boolean get() = state.value
        set(v) { state.value = v }
    /** An animation's length, or none when motion is reduced. */
    fun ms(normal: Int) = if (reduced) 0 else normal
}
