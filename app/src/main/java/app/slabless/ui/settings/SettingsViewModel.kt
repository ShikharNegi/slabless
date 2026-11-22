package app.slabless.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
) {
    val selectedTheme: ThemeDefinition? get() = themes.firstOrNull { it.theme.id == selectedThemeId }?.theme
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val themeRepository: ThemeRepository,
) : ViewModel() {

    val state: StateFlow<SettingsUiState?> = combine(
        flow { emit(themeRepository.catalog()) },
        themeRepository.selection,
    ) { catalog, selection ->
        SettingsUiState(
            themes = catalog.themes.map { ThemeOption(it, themeRepository.isUnlocked(it)) },
            selectedThemeId = selection.theme.id,
            appearance = selection.appearance,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun selectTheme(id: String) {
        viewModelScope.launch { themeRepository.selectTheme(id) }
    }

    fun setAppearance(appearance: Appearance) {
        viewModelScope.launch { themeRepository.setAppearance(appearance) }
    }
}
