package app.lumiere.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.lumiere.android.MainActivity
import app.lumiere.android.Prefs
import app.lumiere.android.R
import app.lumiere.android.SavedSession
import app.lumiere.android.api.Item
import app.lumiere.android.api.privateLibraries
import app.lumiere.android.api.tryTo
import app.lumiere.android.appScope
import app.lumiere.android.enoughOf
import app.lumiere.android.forOutside
import kotlinx.coroutines.launch

/** Three titles to go on with, on the home screen, each a tap away. Never one from a private library: anyone can see this. */
class ResumeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        appScope.launch { try { refresh(context, manager, ids) } finally { pending.finish() } }
    }

    companion object {
        /** Asked for whenever Home reloads, so that the widget keeps up. */
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ResumeWidget::class.java))
            if (ids.isNotEmpty()) appScope.launch { refresh(context, manager, ids) }
        }

        private suspend fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val saved = SavedSession(context)
            val session = saved.load()
            val titles = if (session == null) emptyList() else tryTo {
                val server = saved.server(session)
                val prefs = Prefs.of(context)
                val private = if (prefs.privateFollowsMac) server.privateLibraries() else prefs.privateLibraries
                enoughOf(3, { it.forOutside(private) }) { server.resume(session.userId, it) }
            }.getOrElse { return } // No answer is not an empty list: what it says stands.
            val views = RemoteViews(context.packageName, R.layout.widget_resume)
            listOf(R.id.widget_row1, R.id.widget_row2, R.id.widget_row3).forEachIndexed { i, row ->
                val title = titles.getOrNull(i)
                val words = title?.let(::label) ?: when {
                    i > 0 -> null
                    session == null -> "Sign in to Lumiere"
                    else -> "Nothing in progress"
                }
                views.setViewVisibility(row, if (words == null) View.GONE else View.VISIBLE)
                views.setTextViewText(row, words.orEmpty())
                views.setOnClickPendingIntent(row, open(context, title?.id, i))
            }
            manager.updateAppWidget(ids, views)
        }

        internal fun label(title: Item): String = listOfNotNull(title.heading, title.episodeLabel, title.timeLeft).joinToString(" · ")

        private fun open(context: Context, title: String?, slot: Int): PendingIntent = PendingIntent.getActivity(context, slot,
            MainActivity.opening(context, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
