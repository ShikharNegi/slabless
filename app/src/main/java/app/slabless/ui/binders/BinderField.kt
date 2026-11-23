package app.slabless.ui.binders

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.BinderNameException
import app.slabless.data.collection.BinderRepository
import app.slabless.data.db.entity.BinderColors
import app.slabless.data.db.entity.BinderEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Supplies the binder list and creates new binders for [BinderField]. */
@HiltViewModel
class BinderPickerViewModel @Inject constructor(private val binders: BinderRepository) : ViewModel() {

    val all: StateFlow<List<BinderEntity>> =
        binders.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun create(name: String, color: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            try {
                val id = binders.create(name, color)
                _error.value = null
                onCreated(id)
            } catch (e: BinderNameException) {
                _error.value = binderNameMessage(e.problem)
            }
        }
    }

    fun clearError() {
        _error.value = null
    }
}

/**
 * Binder drop-down wired to the database, including "New binder…". Screens pass this into
 * forms as a slot, so the forms themselves stay testable without Hilt.
 */
@Composable
fun BinderField(selectedId: Long?, onSelect: (Long?) -> Unit, modifier: Modifier = Modifier, label: String = "Binder") {
    val vm: BinderPickerViewModel = hiltViewModel()
    val binders by vm.all.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    BinderDropdown(binders, selectedId, onSelect, onNewBinder = { vm.clearError(); creating = true }, modifier, label)
    if (creating) {
        BinderEditSheet(
            title = "New binder",
            initialName = "",
            initialColor = BinderColors.DEFAULT,
            error = error,
            onSave = { name, color -> vm.create(name, color) { id -> onSelect(id); creating = false } },
            onDismiss = { creating = false },
        )
    }
}

/** Type of the binder slot passed into forms: (selected binder id, on select). */
typealias BinderSlot = @Composable (selectedId: Long?, onSelect: (Long?) -> Unit) -> Unit
