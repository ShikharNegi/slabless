package app.slabless.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.slabless.data.collection.CollectionSort
import app.slabless.data.trade.TradeLook
import app.slabless.data.trade.TradeSize
import app.slabless.data.trade.TradeStyle
import app.slabless.theme.Appearance
import app.slabless.theme.ThemeCatalog
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class AppSettings(
    val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    val appearance: Appearance = Appearance.SYSTEM,
    val collectionSort: CollectionSort = CollectionSort.RECENT,
    /** List or grid on the Collection tab (the last one chosen). */
    /** Short vibrations when a card is recognised and while recording a pre-grade. */
    val vibration: Boolean = true,
    /** "How to scan" opens by itself on the first pre-grade only. */
    val preGradeTutorialSeen: Boolean = false,
    /** Asked once (the first detailed check) whether to notify when a background analysis finishes. */
    val notificationsAsked: Boolean = false,
    /**
     * Debug builds: record pre-grade videos with the phone's video stabilisation off and a higher bitrate
     * (an experiment: stabilisation warps each frame a little, compression smooths fine surface detail).
     */
    val analysisVideo: Boolean = true,
)

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<AppSettings> = dataStore.data
        // A corrupt or unreadable file falls back to defaults instead of crashing the app.
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            AppSettings(
                themeId = prefs[THEME_ID] ?: ThemeCatalog.DEFAULT_THEME_ID,
                appearance = prefs[APPEARANCE]
                    ?.let { stored -> Appearance.entries.firstOrNull { it.name == stored } }
                    ?: Appearance.SYSTEM,
                collectionSort = prefs[COLLECTION_SORT]
                    ?.let { stored -> CollectionSort.entries.firstOrNull { it.name == stored } }
                    ?: CollectionSort.RECENT,
                vibration = prefs[VIBRATION] ?: true,
                analysisVideo = prefs[ANALYSIS_VIDEO] ?: true,
                preGradeTutorialSeen = prefs[PREGRADE_TUTORIAL_SEEN] ?: false,
                notificationsAsked = prefs[NOTIFICATIONS_ASKED] ?: false,
            )
        }
        .distinctUntilChanged()

    /** The trade sheet's title, note and picture options (its own flow, so typing a title doesn't touch the theme). */
    val tradeLook: Flow<TradeLook> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            TradeLook(
                title = prefs[TRADE_TITLE] ?: TradeLook.DEFAULT_TITLE,
                note = prefs[TRADE_NOTE] ?: "",
                style = prefs[TRADE_STYLE]?.let { s -> TradeStyle.entries.firstOrNull { it.name == s } } ?: TradeStyle.SUNSET,
                size = prefs[TRADE_SIZE]?.let { s -> TradeSize.entries.firstOrNull { it.name == s } } ?: TradeSize.STORY,
                pictures = prefs[TRADE_PICTURES] ?: true,
                prices = prefs[TRADE_PRICES] ?: false,
            )
        }
        .distinctUntilChanged()

    /** The newest version code whose "What's new" was shown; null before the first time. */
    val whatsNewSeen: Flow<Int?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[WHATS_NEW_SEEN] }
        .distinctUntilChanged()

    suspend fun setWhatsNewSeen(versionCode: Int) {
        dataStore.edit { it[WHATS_NEW_SEEN] = versionCode }
    }

    suspend fun setTradeLook(look: TradeLook) {
        dataStore.edit {
            it[TRADE_TITLE] = look.title
            it[TRADE_NOTE] = look.note
            it[TRADE_STYLE] = look.style.name
            it[TRADE_SIZE] = look.size.name
            it[TRADE_PICTURES] = look.pictures
            it[TRADE_PRICES] = look.prices
        }
    }

    suspend fun setThemeId(themeId: String) {
        dataStore.edit { it[THEME_ID] = themeId }
    }

    suspend fun setAppearance(appearance: Appearance) {
        dataStore.edit { it[APPEARANCE] = appearance.name }
    }

    suspend fun setCollectionSort(sort: CollectionSort) {
        dataStore.edit { it[COLLECTION_SORT] = sort.name }
    }

    suspend fun setVibration(on: Boolean) {
        dataStore.edit { it[VIBRATION] = on }
    }

    suspend fun setAnalysisVideo(on: Boolean) {
        dataStore.edit { it[ANALYSIS_VIDEO] = on }
    }

    suspend fun setPreGradeTutorialSeen() {
        dataStore.edit { it[PREGRADE_TUTORIAL_SEEN] = true }
    }

    suspend fun setNotificationsAsked() {
        dataStore.edit { it[NOTIFICATIONS_ASKED] = true }
    }

    private companion object {
        val THEME_ID = stringPreferencesKey("theme_id")
        val APPEARANCE = stringPreferencesKey("appearance")
        val COLLECTION_SORT = stringPreferencesKey("collection_sort")
        val VIBRATION = booleanPreferencesKey("vibration")
        val PREGRADE_TUTORIAL_SEEN = booleanPreferencesKey("pregrade_tutorial_seen")
        val NOTIFICATIONS_ASKED = booleanPreferencesKey("notifications_asked")
        val ANALYSIS_VIDEO = booleanPreferencesKey("debug_analysis_video")
        val WHATS_NEW_SEEN = intPreferencesKey("whats_new_seen")
        val TRADE_TITLE = stringPreferencesKey("trade_title")
        val TRADE_NOTE = stringPreferencesKey("trade_note")
        val TRADE_STYLE = stringPreferencesKey("trade_style")
        val TRADE_SIZE = stringPreferencesKey("trade_size")
        val TRADE_PICTURES = booleanPreferencesKey("trade_pictures")
        val TRADE_PRICES = booleanPreferencesKey("trade_prices")
    }
}
