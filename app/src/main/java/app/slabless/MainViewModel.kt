package app.slabless

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.theme.ThemeRepository
import app.slabless.theme.ThemeSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** Activity-level state: the current theme. Null until themes.json and settings are loaded. */
@HiltViewModel
class MainViewModel @Inject constructor(themeRepository: ThemeRepository) : ViewModel() {
    val themeSelection: StateFlow<ThemeSelection?> =
        themeRepository.selection.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
