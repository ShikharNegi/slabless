package app.slabless.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.RecentlyRemoved
import app.slabless.data.collection.RemovedCopy
import app.slabless.data.settings.SettingsRepository
import app.slabless.ui.components.AppMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** App-wide UI state for the shell: the "Removed … Undo" message, other confirmations and the vibration switch. */
@HiltViewModel
class ShellViewModel @Inject constructor(
    private val recentlyRemoved: RecentlyRemoved,
    private val collection: CollectionRepository,
    settings: SettingsRepository,
    appMessages: AppMessages,
) : ViewModel() {

    /** Confirmations posted by screens that have since closed. */
    val messages: Flow<String> = appMessages.messages

    val removed: StateFlow<RemovedCopy?> = recentlyRemoved.removed

    /** Settings → Vibration, for the app-wide [app.slabless.ui.components.LocalHaptics]. */
    val vibration: StateFlow<Boolean> = settings.settings.map { it.vibration }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun undo(copy: RemovedCopy) {
        recentlyRemoved.clear(copy)
        viewModelScope.launch { collection.restore(copy.item) }
    }

    fun dismiss(copy: RemovedCopy) = recentlyRemoved.clear(copy)
}
