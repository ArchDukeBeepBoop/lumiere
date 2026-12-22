package app.lumiere.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.api.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * Software Update, as tvOS has it: a newer Lumiere, from the Mac. The Mac's
 * build is placed beside the server (Scripts/publish.sh); the app asks for its
 * version and, when newer, fetches it with the signed-in client and hands it
 * to Android's installer, which asks before installing. The projector has no
 * other way to be updated.
 *
 * One [status] for the whole app, so the menu bar, Settings and the recovery
 * screen all say the same thing: checking, up to date, the Mac out of reach,
 * a version ready, how far its download has come, or why it stopped.
 */
object Updater {
    data class Available(val code: Int, val name: String, val sha256: String = "")

    sealed interface Status {
        /** Not asked yet this run. */
        data object Idle : Status
        data object Checking : Status
        /** [at] is when the Mac last said so, for "Checked 5 minutes ago". */
        data class Current(val at: Long) : Status
        /** The Mac could not be asked: [why] is said as it is. */
        data class Unreachable(val why: String) : Status
        data class Ready(val update: Available) : Status
        /** [fraction] is null until the size is known. */
        data class Fetching(val update: Available, val fraction: Float?) : Status
        /** Handed to Android: its own confirmation is on screen. */
        data class Confirming(val update: Available) : Status
        data class Failed(val update: Available?, val why: String) : Status
    }

    var status by mutableStateOf<Status>(Status.Idle)
        private set

    /** The version a check found, for the menu bar's pill and the notice. */
    val ready: Available?
        get() = when (val s = status) {
            is Status.Ready -> s.update
            is Status.Fetching -> s.update
            is Status.Confirming -> s.update
            is Status.Failed -> s.update
            else -> null
        }

    val busy: Boolean get() = status is Status.Fetching || status is Status.Checking

    /**
     * Each app fetches only its own build: the TV's where the Mac has always
     * kept it, the phone's and the Quest's under their own names — so a phone
     * is never offered the TV's app.
     */
    private val channel = if (Flavor.tv) "" else "${BuildConfig.DEVICE}/"

    /**
     * Asks the Mac. Never interrupts a download under way. The Mac having no
     * copy at all (404) is "up to date"; a refused or unanswered connection is
     * "out of reach", never mistaken for it.
     */
    suspend fun check(server: Server): Available? {
        if (status is Status.Fetching || status is Status.Confirming) return ready
        status = Status.Checking
        val result = withContext(Dispatchers.IO) {
            runCatching {
                server.http.newCall(Request.Builder().url(server.url("Lumiere/Android/${channel}Latest")).build()).execute().use { r ->
                    when {
                        r.code == 404 -> Status.Current(System.currentTimeMillis())
                        r.code == 401 -> Status.Unreachable("Signed out of the Mac. Sign in again to update.")
                        !r.isSuccessful -> Status.Unreachable("The Mac answered ${r.code}.")
                        else -> decide(JSONObject(r.body?.string().orEmpty()), BuildConfig.VERSION_CODE, System.currentTimeMillis())
                    }
                }
            }.getOrElse { Status.Unreachable(unreachable(it)) }
        }
        status = result
        return (result as? Status.Ready)?.update
    }

    /** The Mac's answer against this build. Pure, so it is tested. */
    internal fun decide(o: JSONObject, installed: Int, now: Long): Status {
        val code = o.optInt("VersionCode")
        return if (code > installed) Status.Ready(Available(code, o.optString("VersionName"), o.optString("Sha256")))
        else Status.Current(now)
    }

    /** Why the Mac could not be asked, in words. */
    internal fun unreachable(e: Throwable): String = when (e) {
        is java.net.ConnectException, is java.net.NoRouteToHostException ->
            "Lumiere on the Mac isn't answering. Is it open, with Local Network allowed in the Mac's Privacy & Security?"
        is java.net.SocketTimeoutException, is java.net.UnknownHostException ->
            "The Mac didn't answer. Is it awake and on this network?"
        else -> e.message ?: "The Mac couldn't be asked."
    }

    /**
     * Fetches and installs the update. The download is checked against the
     * SHA-256 the Mac published with it before Android is handed anything: a
     * cut-off or altered file is refused here, not half-installed. Returns
     * why it stopped, or null once Android's own confirmation is on screen.
     */
    suspend fun install(context: Context, server: Server): String? {
        if (status is Status.Fetching) return null
        val update = ready ?: check(server) ?: return when (val s = status) {
            is Status.Unreachable -> s.why
            else -> "Lumiere ${BuildConfig.VERSION_NAME} is the newest on the Mac."
        }
        status = Status.Fetching(update, null)
        val why = withContext(Dispatchers.IO) {
            runCatching {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    server.http.newCall(Request.Builder().url(server.url("Lumiere/Android/${channel}lumiere.apk")).build())
                        .execute().use { r ->
                            if (!r.isSuccessful) error("the Mac answered ${r.code}")
                            val body = r.body!!
                            val total = body.contentLength()
                            val digest = java.security.MessageDigest.getInstance("SHA-256")
                            session.openWrite("lumiere.apk", 0, if (total > 0) total else -1).use { out ->
                                val input = java.security.DigestInputStream(body.byteStream(), digest)
                                val buf = ByteArray(64 * 1024)
                                var done = 0L
                                var shown = -1
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    done += n
                                    // A step per percent: the bar moves, recomposition stays rare.
                                    if (total > 0) {
                                        val pct = (done * 100 / total).toInt()
                                        if (pct != shown) { shown = pct; status = Status.Fetching(update, pct / 100f) }
                                    }
                                }
                                session.fsync(out)
                            }
                            val got = digest.digest().joinToString("") { "%02x".format(it) }
                            val expected = update.sha256.lowercase()
                            if (expected.isNotEmpty() && got != expected) {
                                session.abandon()
                                error("the download did not match the Mac's copy; nothing was installed")
                            }
                        }
                    val done = PendingIntent.getBroadcast(context, 0, Intent(context, InstallResult::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                    session.commit(done.intentSender)
                }
                null
            }.getOrElse { it.message ?: "couldn't fetch the update" }
        }
        status = if (why == null) Status.Confirming(update) else Status.Failed(update, why)
        return why
    }

    /** Android's answer, from [InstallResult]. */
    internal fun answered(succeeded: Boolean, why: String?) {
        val update = ready
        status = when {
            succeeded -> Status.Current(System.currentTimeMillis())
            // Declined at Android's prompt: still there to install.
            update != null && why == null -> Status.Ready(update)
            else -> Status.Failed(update, why ?: "Android didn't install it.")
        }
    }

    /** What Settings and the recovery screen say, as a title and a line under it. Pure, so it is tested. */
    internal fun describe(s: Status, installed: String, now: Long): Pair<String, String> = when (s) {
        Status.Idle -> "Check for Update" to "Lumiere $installed is installed. New versions come from the Mac."
        Status.Checking -> "Checking…" to "Asking the Mac for a newer Lumiere."
        is Status.Current -> "Check for Update" to "Lumiere $installed is up to date. Checked ${ago(now - s.at)}."
        is Status.Unreachable -> "Check Again" to s.why
        is Status.Ready -> "Update to ${s.update.name}" to "Lumiere ${s.update.name} is on the Mac. You have $installed."
        is Status.Fetching -> (s.fraction?.let { "Downloading… ${(it * 100).toInt()}%" } ?: "Downloading…") to
            "Lumiere ${s.update.name}, from the Mac. Keep using the app; Android asks before it installs."
        is Status.Confirming -> "Install ${s.update.name}" to "Confirm on screen. If the prompt closed, press to show it again."
        is Status.Failed -> (s.update?.let { "Try ${it.name} Again" } ?: "Check Again") to s.why
    }

    private fun ago(ms: Long): String {
        val min = ms / 60_000
        return when {
            min < 1 -> "just now"
            min == 1L -> "a minute ago"
            min < 60 -> "$min minutes ago"
            min < 120 -> "an hour ago"
            else -> "${min / 60} hours ago"
        }
    }
}

/** Android's answer: usually "ask the person", which opens its confirmation. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> { Diagnostics.note("update installed"); Updater.answered(true, null) }
            PackageInstaller.STATUS_FAILURE_ABORTED -> { Diagnostics.note("update declined"); Updater.answered(false, null) }
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Diagnostics.note("update failed: $why")
                Updater.answered(false, why?.let { "Android didn't install it: $it" })
            }
        }
    }
}
