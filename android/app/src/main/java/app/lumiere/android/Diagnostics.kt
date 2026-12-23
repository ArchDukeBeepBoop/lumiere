package app.lumiere.android

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Debug
import android.os.Process
import android.view.Display
import app.lumiere.android.api.Server
import app.lumiere.android.api.tryTo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the app has been doing, sent to the Mac's log when asked: nobody can look inside a projector otherwise. It holds
 * the app's own notes and Android's log of it, never another app's, and names no private title.
 */
object Diagnostics {
    private val notes = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)

    @Synchronized
    fun note(message: String) {
        notes.addLast("${clock.format(Date())} $message")
        while (notes.size > 200) notes.removeFirst()
    }

    @Synchronized
    private fun noted(): List<String> = notes.toList()

    /** How the private room stands: counts only, never names. Set by the activity. */
    var privacy: () -> String = { "privacy unknown" }

    private var app: Context? = null

    fun watch(context: Context) { app = context.applicationContext }

    /** How this screen draws: at the display's own resolution, or smaller and stretched to it. */
    private fun screen(): String {
        val app = app ?: return "screen unknown"
        val m = app.resources.displayMetrics
        val display = (app.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        fun Display.Mode.words() = "${physicalWidth}x$physicalHeight@${refreshRate.toInt()}"
        return "screen ${m.widthPixels}x${m.heightPixels} px at ${m.density}x (${m.densityDpi} dpi), display mode " +
            "${display?.mode?.words()}, offers ${display?.supportedModes?.joinToString { it.words() } ?: "?"}"
    }

    fun report(): String {
        val head = listOf(
            "device ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "app ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "memory ${Runtime.getRuntime().maxMemory() / 1_048_576} MB heap allowed, " +
                "${(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1_048_576} MB in use, " +
                "${Debug.getNativeHeapAllocatedSize() / 1_048_576} MB native (pictures and video), " +
                "device ${Device.totalMb} MB${if (Device.lowMemory) ", low-memory mode" else ""}",
            "pictures cached ${imageCacheMb()} MB, reduce motion ${Motion.reduced}",
            screen(),
            privacy(),
        )
        val log = runCatching {
            ProcessBuilder("logcat", "-d", "-t", "300", "--pid=${Process.myPid()}", "*:W")
                .redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        }.getOrDefault("(no system log)")
        return (head + listOf("-- notes --") + noted() + listOf("-- log --") + log.lines().takeLast(300))
            .joinToString("\n")
    }

    /** Set by the activity: the picture cache's size now, for the report. */
    var imageCacheMb: () -> Long = { 0 }

    suspend fun send(server: Server): Boolean = tryTo { server.postText("Lumiere/Diagnostics", report()) }.isSuccess
}
