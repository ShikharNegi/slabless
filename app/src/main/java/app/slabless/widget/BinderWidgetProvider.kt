package app.slabless.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.widget.RemoteViews
import androidx.core.net.toUri
import app.slabless.MainActivity
import app.slabless.R

/**
 * A home-screen widget showing a binder's cards, one at a time (mockup approved Dec 2026). Small: picture, name and
 * value; wide ([BinderWidgetWideProvider]): binder, set and number too. The cards come from [BinderWidgetService];
 * fast intervals are flipped by the home screen itself ([android.widget.AdapterViewFlipper]), so the app isn't woken.
 */
open class BinderWidgetProvider : AppWidgetProvider() {
    protected open val wide = false

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val store = BinderWidgetStore(context)
        ids.forEach { id -> manager.updateAppWidget(id, views(context, id, store.get(id) ?: BinderWidgetConfig(), wide)) }
        // a new random batch (or the next card, for the slow intervals)
        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_flipper)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val store = BinderWidgetStore(context)
        ids.forEach(store::remove)
    }

    companion object {
        fun views(context: Context, id: Int, config: BinderWidgetConfig, wide: Boolean): RemoteViews {
            // the flip interval can only be set in the layout (it isn't settable through RemoteViews), so one per speed
            val layout = when (config.interval) {
                WidgetInterval.SECONDS_30 -> R.layout.widget_binder_30s
                WidgetInterval.MINUTE -> R.layout.widget_binder
                else -> R.layout.widget_binder_slow
            }
            val views = RemoteViews(context.packageName, layout)
            val service = Intent(context, BinderWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(BinderWidgetService.EXTRA_WIDE, wide)
            // the data makes each widget's intent distinct, so Android doesn't hand two widgets the same adapter
            service.data = service.toUri(Intent.URI_INTENT_SCHEME).toUri()
            @Suppress("DEPRECATION") // the replacement (RemoteCollectionItems) can't flip by itself
            views.setRemoteAdapter(R.id.widget_flipper, service)
            views.setEmptyView(R.id.widget_flipper, R.id.widget_empty)
            val open = Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_CARD)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            views.setPendingIntentTemplate(
                R.id.widget_flipper,
                PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE),
            )
            BinderWidgetService.palette(context)?.let { p ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    views.setColorStateList(R.id.widget_root, "setBackgroundTintList", ColorStateList.valueOf(BinderWidgetService.opaque(p.surface)))
                    views.setTextColor(R.id.widget_empty, BinderWidgetService.opaque(p.mutedText))
                }
            }
            return views
        }

        /** Redraws one widget after its settings changed. */
        fun refresh(context: Context, id: Int) {
            val manager = AppWidgetManager.getInstance(context)
            val provider = manager.getAppWidgetInfo(id)?.provider ?: return
            context.sendBroadcast(
                Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(id)),
            )
        }

        /** Redraws every binder widget (the collection or the theme changed). */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            listOf(BinderWidgetProvider::class.java, BinderWidgetWideProvider::class.java).forEach { cls ->
                val ids = manager.getAppWidgetIds(ComponentName(context, cls))
                if (ids.isNotEmpty()) {
                    context.sendBroadcast(Intent(context, cls).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
                }
            }
        }

        const val ACTION_OPEN_CARD = "app.slabless.OPEN_CARD"
        const val EXTRA_CARD_ID = "card_id"
    }
}

class BinderWidgetWideProvider : BinderWidgetProvider() {
    override val wide = true
}
