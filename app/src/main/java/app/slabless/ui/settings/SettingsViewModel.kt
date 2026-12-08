package app.slabless.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.RememberedSpotsRepository
import app.slabless.data.settings.SettingsRepository
import app.slabless.theme.Appearance
import app.slabless.theme.ThemeDefinition
import app.slabless.theme.ThemeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ThemeOption(val theme: ThemeDefinition, val unlocked: Boolean)

data class SettingsUiState(
    val themes: List<ThemeOption>,
    val selectedThemeId: String,
    val appearance: Appearance,
    val vibration: Boolean = true,
    /** Debug builds: the recording experiment's switch ([app.slabless.data.settings.AppSettings.analysisVideo]). */
    val analysisVideo: Boolean = true,
    /** Card-back spots remembered as Not a flaw (Settings → Your data). */
    val rememberedSpots: Int = 0,
) {
    val selectedTheme: ThemeDefinition? get() = themes.firstOrNull { it.theme.id == selectedThemeId }?.theme
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val themeRepository: ThemeRepository,
    private val settings: SettingsRepository,
    spots: RememberedSpotsRepository,
) : ViewModel() {

    val state: StateFlow<SettingsUiState?> = combine(
        flow { emit(themeRepository.catalog()) },
        themeRepository.selection,
        settings.settings,
        spots.spots,
    ) { catalog, selection, app, remembered ->
        SettingsUiState(
            themes = catalog.themes.map { ThemeOption(it, themeRepository.isUnlocked(it)) },
            selectedThemeId = selection.theme.id,
            appearance = selection.appearance,
            vibration = app.vibration,
            analysisVideo = app.analysisVideo,
            rememberedSpots = remembered.size,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun selectTheme(id: String) {
        viewModelScope.launch { themeRepository.selectTheme(id) }
    }

    fun setVibration(on: Boolean) {
        viewModelScope.launch { settings.setVibration(on) }
    }

    fun setAnalysisVideo(on: Boolean) {
        viewModelScope.launch { settings.setAnalysisVideo(on) }
    }

    fun setAppearance(appearance: Appearance) {
        viewModelScope.launch { themeRepository.setAppearance(appearance) }
    }
}
