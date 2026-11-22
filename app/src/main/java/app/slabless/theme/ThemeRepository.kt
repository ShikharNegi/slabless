package app.slabless.theme

import android.content.Context
import app.slabless.data.settings.AppSettings
import app.slabless.data.settings.SettingsRepository
import app.slabless.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where the theme JSON comes from; abstracted so tests can feed in their own text. */
fun interface ThemeCatalogSource {
    suspend fun read(): String
}

class AssetThemeCatalogSource @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ThemeCatalogSource {
    override suspend fun read(): String = withContext(io) {
        context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
    }

    companion object {
        const val ASSET_PATH = "themes.json"
    }
}

/** The theme the user has selected, already validated against the catalog and entitlements. */
data class ThemeSelection(
    val theme: ThemeDefinition,
    val appearance: Appearance,
) {
    /** Final palette, given whether the system is currently in dark mode. */
    fun palette(systemInDarkTheme: Boolean): ThemePalette = theme.palette(
        dark = when (appearance) {
            Appearance.SYSTEM -> systemInDarkTheme
            Appearance.LIGHT -> false
            Appearance.DARK -> true
        },
    )
}

@Singleton
class ThemeRepository @Inject constructor(
    private val source: ThemeCatalogSource,
    private val settings: SettingsRepository,
    private val entitlements: ThemeEntitlements,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val mutex = Mutex()
    private var cached: ThemeCatalog? = null

    /** Parses the catalog once per process and caches it. */
    suspend fun catalog(): ThemeCatalog = cached ?: mutex.withLock {
        cached ?: withContext(io) { ThemeCatalogParser.parse(source.read()) }.also { cached = it }
    }

    val selection: Flow<ThemeSelection> = settings.settings.map { resolve(catalog(), it) }

    fun isUnlocked(theme: ThemeDefinition): Boolean = entitlements.isUnlocked(theme)

    /** Saves [themeId] if it exists and is unlocked; returns whether it was applied. */
    suspend fun selectTheme(themeId: String): Boolean {
        val theme = catalog().byId(themeId) ?: return false
        if (!entitlements.isUnlocked(theme)) return false
        settings.setThemeId(themeId)
        return true
    }

    suspend fun setAppearance(appearance: Appearance) = settings.setAppearance(appearance)

    /** Unknown (e.g. removed in an update) or locked themes fall back to the default theme. */
    internal fun resolve(catalog: ThemeCatalog, appSettings: AppSettings): ThemeSelection {
        val theme = catalog.byId(appSettings.themeId)
            ?.takeIf(entitlements::isUnlocked)
            ?: catalog.default
        return ThemeSelection(theme, appSettings.appearance)
    }
}
