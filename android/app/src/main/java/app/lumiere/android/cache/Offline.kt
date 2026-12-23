package app.lumiere.android.cache

import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.ServerError
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The server's answer, or the device's copy when none comes: a title page, a show's seasons and episodes, a folder's
 * contents. "Not found" and "signed out" are answers, and are not covered over with the copy.
 */
private suspend fun <T> orSaved(fromServer: suspend () -> T, saved: () -> T?): T =
    try {
        fromServer()
    } catch (e: IOException) {
        if (e is ServerError && e.code in 400..499) throw e
        withContext(Dispatchers.IO) { saved() } ?: throw e
    }

suspend fun AppState.itemOrSaved(id: String): Item = orSaved(
    { ledger.apply(server!!.item(session!!.userId, id)) },
    { (cache.get(id) ?: downloads.find(id)?.item)?.let { ledger.apply(it, trustServer = false) } },
)

suspend fun AppState.seasonsOrSaved(seriesId: String): List<Item> = orSaved(
    { server!!.seasons(session!!.userId, seriesId) }, { cache.seasons(seriesId).ifEmpty { null } })

suspend fun AppState.episodesOrSaved(seriesId: String, seasonId: String?): List<Item> = orSaved(
    { ledger.apply(server!!.episodes(session!!.userId, seriesId, seasonId)) },
    { ledger.apply(cache.episodes(seriesId, seasonId), trustServer = false).ifEmpty { null } })

suspend fun AppState.childrenOrSaved(parentId: String): List<Item> = orSaved(
    { server!!.children(session!!.userId, parentId) }, { cache.children(parentId).ifEmpty { null } })
