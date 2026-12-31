package app.lumiere.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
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

/** How the widget is laid out at a size in dp: frames side by side, or a list where it is tall. */
internal data class WidgetShape(val isList: Boolean, val count: Int) {
    companion object {
        const val MOST = 5
        fun of(width: Float, height: Float): WidgetShape =
            if (height >= 240) WidgetShape(true, ((height - 50) / 76).toInt().coerceIn(2, MOST)) else WidgetShape(false, ((width - 24) / 140).toInt().coerceIn(1, 3))
    }
}

/**
 * What to go on with, on the home screen, as frames of film: a tap on the picture plays it, and one on its name opens its page.
 * Never one from a private library: anyone can see this.
 */
class ResumeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        appScope.launch { try { refresh(context, manager, ids) } finally { pending.finish() } }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = onUpdate(context, manager, intArrayOf(id))

    companion object {
        /** Asked for whenever Home reloads, so that the widget keeps up. */
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ResumeWidget::class.java))
            if (ids.isNotEmpty()) appScope.launch { refresh(context, manager, ids) }
        }

        private suspend fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = context.getSharedPreferences("lumiere", Context.MODE_PRIVATE)
            val saved = SavedSession(context)
            val session = saved.load()
            val titles: List<Pair<Item, Bitmap>> = if (session == null) emptyList() else tryTo {
                val server = saved.server(session)
                val prefs = Prefs.of(context)
                val private = if (prefs.privateFollowsMac) server.privateLibraries() else prefs.privateLibraries
                enoughOf(WidgetShape.MOST, { it.forOutside(private) }) { server.resume(session.userId, it) }.map { it to FilmStill.of(context, server, it) }
            }.getOrElse {
                // No answer is not an empty list: what is there stands, unless it is known to be private by now.
                if (standsWithoutAnswer(store, Prefs.of(context))) return
                emptyList()
            }
            store.edit().putStringSet(SHOWN, titles.mapNotNull { it.first.libraryId }.toSet()).apply()
            for (id in ids) manager.updateAppWidget(id, views(context, manager.getAppWidgetOptions(id), titles))
        }

        /** The libraries of what the widget shows, for when the Mac can't be asked. */
        private const val SHOWN = "widgetLibraries"

        internal fun standsWithoutAnswer(store: SharedPreferences, prefs: Prefs): Boolean {
            val private = if (prefs.privateFollowsMac) store.getStringSet("macPrivate", null) ?: return false else prefs.privateLibraries
            return store.getStringSet(SHOWN, null).orEmpty().none { it in private }
        }

        /** One for each size it may be drawn at, where Android picks among them, and else for the size it has upright. */
        private fun views(context: Context, options: Bundle, titles: List<Pair<Item, Bitmap>>): RemoteViews {
            fun at(size: SizeF) = views(context, WidgetShape.of(size.width, size.height), titles)
            @Suppress("DEPRECATION")
            val sizes = if (Build.VERSION.SDK_INT >= 31) options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty() else emptyList()
            if (sizes.isNotEmpty() && Build.VERSION.SDK_INT >= 31) return RemoteViews(sizes.associateWith(::at))
            return at(SizeF(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250).toFloat(), options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110).toFloat()))
        }

        private fun views(context: Context, shape: WidgetShape, titles: List<Pair<Item, Bitmap>>) = RemoteViews(context.packageName, R.layout.widget_resume).apply {
            val (into, other) = if (shape.isList) R.id.widget_down to R.id.widget_across else R.id.widget_across to R.id.widget_down
            removeAllViews(into)
            setViewVisibility(into, if (titles.isEmpty()) View.GONE else View.VISIBLE)
            setViewVisibility(other, View.GONE)
            setViewVisibility(R.id.widget_nothing, if (titles.isEmpty()) View.VISIBLE else View.GONE)
            setOnClickPendingIntent(R.id.widget_root, open(context, null, false))
            titles.take(shape.count).forEach { (title, picture) ->
                addView(into, RemoteViews(context.packageName, if (shape.isList) R.layout.widget_line else R.layout.widget_frame).apply {
                    setImageViewBitmap(R.id.widget_picture, picture)
                    setContentDescription(R.id.widget_picture, "Play ${title.heading}")
                    setTextViewText(R.id.widget_name, title.heading)
                    setTextViewText(R.id.widget_line, line(title))
                    setOnClickPendingIntent(R.id.widget_picture, open(context, title.id, true))
                    setOnClickPendingIntent(R.id.widget_words, open(context, title.id, false))
                })
            }
        }

        internal fun line(title: Item): String = listOfNotNull(title.episodeLabel, title.timeLeft).joinToString(" · ")

        /** Each its own: Android takes two for the same title and the same use as one. */
        private fun open(context: Context, title: String?, plays: Boolean): PendingIntent = PendingIntent.getActivity(context, "$title $plays".hashCode(),
            MainActivity.opening(context, title, plays).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
