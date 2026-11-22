package app.slabless.ui.home

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A ViewModel survives screen rotation and holds UI state as a StateFlow the screen observes.
 * Phase 1 serves placeholder data; later it will combine CollectionRepository flows.
 */
@HiltViewModel
class HomeViewModel @Inject constructor() : ViewModel() {
    private val _state = MutableStateFlow(PlaceholderHomeData.state)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
}
