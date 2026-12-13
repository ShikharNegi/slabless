package app.slabless.widget

import android.content.Context
import kotlin.random.Random

/** How often a binder widget shows another card. */
enum class WidgetInterval(val label: String, val millis: Long) {
    SECONDS_30("30 s", 30_000),
    MINUTE("1 min", 60_000),
    MINUTES_30("30 min", 30 * 60_000L),
    DAILY("Daily", 24 * 60 * 60_000L),
    ;

    /** The phone's home screen flips through a batch by itself; slower ones are one card, changed on the widget's update. */
    val flips: Boolean get() = millis < BinderWidgetConfig.REFRESH_MS
}

/** One widget's settings: which cards ([binderId] null = Unsorted, unless [wholeCollection]), how often, prices or not. */
data class BinderWidgetConfig(
    val wholeCollection: Boolean = false,
    val binderId: Long? = null,
    val interval: WidgetInterval = WidgetInterval.MINUTE,
    val showPrices: Boolean = false,
) {
    companion object {
        /** Android refreshes widgets at most every 30 minutes (`updatePeriodMillis`); a new random batch each time. */
        const val REFRESH_MS = 30 * 60_000L

        /** Cards handed to the home screen at once: it limits how much a widget may hold. */
        const val BATCH = 24

        /**
         * The cards a widget shows now, in order. The same for the whole of a period (so an update in the middle
         * doesn't change the card early) and different per widget.
         */
        fun pick(cardIds: List<String>, interval: WidgetInterval, now: Long, widgetId: Int): List<String> {
            val period = if (interval.flips) REFRESH_MS else interval.millis
            val shuffled = cardIds.sorted().shuffled(Random(now / period * 31 + widgetId))
            return shuffled.take(if (interval.flips) BATCH else 1)
        }
    }
}

/**
 * Widget settings, kept per widget id. SharedPreferences rather than DataStore: they're read synchronously while the
 * home screen asks for the widget's views, and deleted with the widget.
 */
class BinderWidgetStore(context: Context) {
    private val prefs = context.getSharedPreferences("binder_widgets", Context.MODE_PRIVATE)

    fun get(id: Int): BinderWidgetConfig? {
        if (!prefs.contains("$id.interval")) return null
        return BinderWidgetConfig(
            wholeCollection = prefs.getBoolean("$id.all", false),
            binderId = prefs.getLong("$id.binder", -1).takeIf { it >= 0 },
            interval = WidgetInterval.entries.firstOrNull { it.name == prefs.getString("$id.interval", null) } ?: WidgetInterval.MINUTE,
            showPrices = prefs.getBoolean("$id.prices", false),
        )
    }

    fun put(id: Int, config: BinderWidgetConfig) {
        prefs.edit().putBoolean("$id.all", config.wholeCollection).putLong("$id.binder", config.binderId ?: -1)
            .putString("$id.interval", config.interval.name).putBoolean("$id.prices", config.showPrices).apply()
    }

    fun remove(id: Int) {
        prefs.edit().apply { listOf("all", "binder", "interval", "prices").forEach { remove("$id.$it") } }.apply()
    }
}
