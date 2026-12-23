package app.lumiere.android

import app.lumiere.android.api.Server
import app.lumiere.android.api.clientSettings
import app.lumiere.android.api.saveClientSettings
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The preferences that follow a person, kept in step with the Mac's copy for as long as this runs. */
suspend fun Prefs.followMac(server: Server) = follow(server::clientSettings, server::saveClientSettings)

/** [load] is null, and [save] false, when the Mac does not answer. A change it has not heard is sent before its older copy is taken. */
internal suspend fun Prefs.follow(load: suspend () -> JSONObject?, save: suspend (JSONObject) -> Boolean, settle: Long = 1_500, retry: Long = 60_000) = coroutineScope {
    if (!sharedUnsent) load()?.let { importShared(it) }
    val changed = Channel<Unit>(Channel.CONFLATED)
    val stop = watchShared { sharedUnsent = true; changed.trySend(Unit) }
    try {
        if (sharedUnsent) changed.trySend(Unit)
        for (change in changed) {
            delay(settle)
            sharedUnsent = false
            if (save(exportShared())) continue
            sharedUnsent = true
            launch { delay(retry); changed.trySend(Unit) }
        }
    } finally {
        stop()
    }
}
