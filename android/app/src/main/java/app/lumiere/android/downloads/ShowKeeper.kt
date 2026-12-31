package app.lumiere.android.downloads

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import app.lumiere.android.OnePerApp
import app.lumiere.android.Prefs
import app.lumiere.android.SavedSession
import app.lumiere.android.api.Item
import app.lumiere.android.api.privateLibraries
import app.lumiere.android.api.tryTo
import app.lumiere.android.appScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What is to be fetched of a show and what has had its turn, for the next [KeptShows] episodes to be here. */
internal class KeepPlan(val fetch: List<Item>, val drop: List<Download>)

/** The [count] episodes to watch next: from the one part way through, or else from after the last one watched. Never a special. */
internal fun upcoming(episodes: List<Item>, count: Int): List<Item> {
    val run = episodes.filter { it.parentIndexNumber != 0 }
    val under = run.filter { it.positionTicks > 0 && !it.played }.maxByOrNull { it.lastPlayed.orEmpty() }
    val from = if (under != null) run.indexOf(under) else run.indexOfLast { it.played } + 1
    return run.drop(from).filter { !it.played }.take(count)
}

/** Only what was saved by itself goes by itself, and only once the Mac says it was watched since. */
internal fun keeping(episodes: List<Item>, count: Int, here: List<Download>): KeepPlan {
    val next = upcoming(episodes, count)
    val now = episodes.associateBy { it.id }
    return KeepPlan(next.filter { one -> here.none { it.id == one.id } },
        here.filter { it.kept && next.none { one -> one.id == it.id } && now[it.id]?.let(it::watchedSince) == true })
}

/** A show whose next [count] episodes are kept on this device. [library] says which room may name it. */
internal data class KeptShow(val id: String, val name: String, val library: String?, val count: Int)

/** The shows kept, by their ids. */
internal class KeptShows(private val store: SharedPreferences) {
    private val all = mutableStateMapOf<String, KeptShow>()
    val shows: List<KeptShow> get() = all.values.sortedBy { it.name.lowercase() }

    init {
        for ((id, value) in store.all) {
            val (count, library, name) = (value as? String)?.split('\n', limit = 3)?.takeIf { it.size == 3 } ?: continue
            all[id] = KeptShow(id, name, library.ifEmpty { null }, count.toIntOrNull() ?: continue)
        }
    }

    fun count(id: String): Int = all[id]?.count ?: 0

    fun keep(show: KeptShow) {
        if (show.count <= 0) { all.remove(show.id); store.edit().remove(show.id).apply(); return }
        all[show.id] = show
        store.edit().putString(show.id, listOf(show.count, show.library.orEmpty(), show.name).joinToString("\n")).apply()
    }

    fun forgetAll() { all.clear(); store.edit().clear().apply() }

    companion object : OnePerApp<KeptShows>({ KeptShows(it.getSharedPreferences("keptShows", Context.MODE_PRIVATE)) }) {
        /** 0 keeps none. */
        val COUNTS = listOf(0, 2, 3, 5, 10)
    }
}

/** Brings every kept show up to its next episodes. */
internal object ShowKeeper {
    private val one = Mutex()

    suspend fun topUp(saver: Saver, shows: List<KeptShow>) = one.withLock {
        for (show in shows) {
            val episodes = tryTo { saver.server.episodes(saver.userId, show.id, null) }.getOrNull() ?: continue
            val came = tryTo { topUp(saver, episodes, show.count) }.getOrNull() ?: return@withLock
            // One that can't be played here holds up none of the others.
            if (came.any { it is Saving.NoRoom }) return@withLock
        }
    }

    /** What came of each episode that was missing. Throws when the Mac can't be reached. */
    private suspend fun topUp(saver: Saver, episodes: List<Item>, count: Int): List<Saving> {
        val plan = keeping(episodes, count, saver.downloads.all.toList())
        plan.drop.forEach { saver.downloads.remove(it.id) }
        return saver.saveAll(plan.fetch.map { it.id }, kept = true)
    }

    /** One show, just chosen by hand. */
    suspend fun begin(saver: Saver, show: KeptShow): List<Saving> = one.withLock { topUp(saver, saver.server.episodes(saver.userId, show.id, null), show.count) }

    /** Sees to it every few hours, also while Lumiere is closed. */
    fun schedule(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (KeptShows.of(context).shows.isEmpty()) return jobs.cancel(JOB)
        val network = if (Prefs.of(context).downloadsWifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
        // Set anew, its hours would start again.
        @Suppress("DEPRECATION")
        if (jobs.getPendingJob(JOB)?.networkType == network) return
        jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, KeepJob::class.java)).setPeriodic(6 * 3600_000L).setRequiredNetworkType(network)
            .setRequiresBatteryNotLow(true).build())
    }

    private const val JOB = 41
}

/** [ShowKeeper], started by the system with the app closed. */
class KeepJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = appScope.launch {
            try { tryTo { run() } } finally { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }

    private suspend fun run() {
        val saved = SavedSession(this)
        val session = saved.load() ?: return
        val server = saved.server(session)
        val prefs = Prefs.of(this)
        // Not known is private: then the system's notifications name nothing.
        val private = if (prefs.privateFollowsMac) tryTo { server.privateLibraries() }.getOrNull() else prefs.privateLibraries
        val saver = Saver(Downloads.of(this), server, session.userId, prefs) { private == null || it in private }
        ShowKeeper.topUp(saver, KeptShows.of(this).shows)
    }
}
