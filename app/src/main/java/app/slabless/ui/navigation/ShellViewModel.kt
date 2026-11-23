package app.slabless.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.RecentlyRemoved
import app.slabless.data.collection.RemovedCopy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** App-wide UI state for the shell: currently the "Removed … Undo" message. */
@HiltViewModel
class ShellViewModel @Inject constructor(
    private val recentlyRemoved: RecentlyRemoved,
    private val collection: CollectionRepository,
) : ViewModel() {

    val removed: StateFlow<RemovedCopy?> = recentlyRemoved.removed

    fun undo(copy: RemovedCopy) {
        recentlyRemoved.clear(copy)
        viewModelScope.launch { collection.restore(copy.item) }
    }

    fun dismiss(copy: RemovedCopy) = recentlyRemoved.clear(copy)
}
