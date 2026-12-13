package app.slabless.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import app.slabless.R
import app.slabless.data.cards.OwnCardPictures
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.BinderColors
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.OwnPictureRef
import app.slabless.theme.ThemePalette
import app.slabless.theme.ThemeRepository
import app.slabless.ui.binders.UNSORTED_LABEL
import app.slabless.ui.components.formatMoney
import app.slabless.data.cards.CollectorNumberFormat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.ErrorResult
import android.util.Log
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Hands the home screen a binder widget's cards, one view each. */
class BinderWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0), intent.getBooleanExtra(EXTRA_WIDE, false))

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun db(): SlablessDatabase
        fun themes(): ThemeRepository
    }

    private class Card(val card: CardEntity, val binder: String, val binderColor: Int)

    /** Runs on a background thread of the app's, which may block (reading the database, loading pictures). */
    private class Factory(private val context: Context, private val id: Int, private val wide: Boolean) : RemoteViewsFactory {
        private var cards: List<Card> = emptyList()
        private var config = BinderWidgetConfig()
        private var palette: ThemePalette? = null

        override fun onCreate() = Unit
        override fun onDestroy() = Unit
        override fun getCount() = cards.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = cards[position].card.id.hashCode().toLong()
        override fun hasStableIds() = true

        override fun onDataSetChanged() = runBlocking {
            config = BinderWidgetStore(context).get(id) ?: return@runBlocking
            palette = palette(context)
            val db = deps(context).db()
            val binders = db.binderDao().getAll().associateBy { it.id }
            val owned = db.collectionDao().widgetCards(config.wholeCollection, config.binderId)
            val byId = owned.associateBy { it.card.id }
            cards = BinderWidgetConfig.pick(byId.keys.toList(), config.interval, System.currentTimeMillis(), id).map { cardId ->
                val row = byId.getValue(cardId)
                val binder = row.binderId?.let(binders::get)
                Card(row.card, binder?.name ?: UNSORTED_LABEL, binder?.let { BinderColors.rgb(it.color) or 0xFF000000.toInt() } ?: 0xFF8B8D98.toInt())
            }
        }

        override fun getViewAt(position: Int): RemoteViews {
            val item = cards.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_card_small)
            val c = item.card
            val views = RemoteViews(context.packageName, if (wide) R.layout.widget_card_wide else R.layout.widget_card_small)
            views.setTextViewText(R.id.widget_name, c.displayName)
            val price = c.latestPriceCents?.takeIf { config.showPrices }?.let { formatMoney(it, c.latestPriceCurrency ?: "EUR") }
            views.setTextViewText(R.id.widget_price, price.orEmpty())
            views.setViewVisibility(R.id.widget_price, if (price == null) android.view.View.GONE else android.view.View.VISIBLE)
            if (wide) {
                views.setTextViewText(R.id.widget_binder, item.binder)
                views.setInt(R.id.widget_binder_dot, "setColorFilter", item.binderColor)
                views.setTextViewText(R.id.widget_set, listOf(c.setName, CollectorNumberFormat.display(c.number, c.setPrintedTotal)).joinToString(" · "))
            }
            palette?.let { p ->
                listOf(R.id.widget_name, R.id.widget_price).forEach { views.setTextColor(it, opaque(p.text)) }
                if (wide) listOf(R.id.widget_binder, R.id.widget_set).forEach { views.setTextColor(it, opaque(p.mutedText)) }
            }
            val bitmap = picture(c)
            if (bitmap != null) views.setImageViewBitmap(R.id.widget_picture, bitmap)
            else views.setImageViewResource(R.id.widget_picture, R.drawable.widget_no_picture)
            views.setContentDescription(R.id.widget_picture, c.displayName)
            views.setOnClickFillInIntent(R.id.widget_card, Intent().putExtra(BinderWidgetProvider.EXTRA_CARD_ID, c.id))
            return views
        }

        /** The card's picture, small enough for the home screen (each view is sent to it whole). */
        private fun picture(card: CardEntity): Bitmap? = runBlocking {
            val address = card.smallPicture ?: return@runBlocking null
            val model: Any = OwnPictureRef.fileName(address)?.let { File(File(context.filesDir, OwnCardPictures.DIR), it) } ?: address
            val request = ImageRequest.Builder(context).data(model).size(Size(PICTURE_PX * 63 / 88, PICTURE_PX)).allowHardware(false).build()
            when (val result = SingletonImageLoader.get(context).execute(request)) {
                is SuccessResult -> result.image.toBitmap()
                is ErrorResult -> null.also { Log.w("BinderWidget", "no picture for ${card.id} ($address)", result.throwable) }
            }
        }
    }

    companion object {
        const val EXTRA_WIDE = "wide"
        private const val PICTURE_PX = 420

        private fun deps(context: Context) = EntryPointAccessors.fromApplication(context, Deps::class.java)

        /** The app's chosen theme, light or dark as the phone is now. */
        fun palette(context: Context): ThemePalette? = runCatching {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            runBlocking { deps(context).themes().selection.first().palette(night) }
        }.getOrNull()

        /** Theme colours are stored as plain RGB; Android views need the alpha too (0 = invisible). */
        fun opaque(rgb: Int): Int = rgb or 0xFF000000.toInt()
    }
}
