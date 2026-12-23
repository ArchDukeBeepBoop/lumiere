package app.lumiere.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.lumiere.android.MainActivity
import app.lumiere.android.R
import app.lumiere.android.music.Music

/** The song that is on, on the home screen, with play or pause and next. A private one is only "Lumiere": anyone can see this. */
class NowPlayingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            TOGGLE -> Music.toggle()
            NEXT -> Music.next()
        }
    }

    companion object {
        private const val TOGGLE = "app.lumiere.android.widget.TOGGLE"
        private const val NEXT = "app.lumiere.android.widget.NEXT"

        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            val song = Music.current
            val named = song?.takeIf { !Music.isPrivate }
            val views = RemoteViews(context.packageName, R.layout.widget_now_playing)
            views.setTextViewText(R.id.np_title, named?.name ?: if (song != null) "Lumiere" else "Nothing playing")
            views.setTextViewText(R.id.np_artist, named?.artistLine.orEmpty())
            views.setImageViewResource(R.id.np_toggle,
                if (Music.offersPlay) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause)
            views.setOnClickPendingIntent(R.id.np_toggle, action(context, TOGGLE, 1))
            views.setOnClickPendingIntent(R.id.np_next, action(context, NEXT, 2))
            views.setOnClickPendingIntent(R.id.np_root, PendingIntent.getActivity(context, 3,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(ids, views)
        }

        private fun action(context: Context, name: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(context, code, Intent(context, NowPlayingWidget::class.java).setAction(name),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
