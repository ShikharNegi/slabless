package app.slabless.ui.binders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.BinderNameException
import app.slabless.data.collection.BinderRepository
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.BinderColors
import app.slabless.data.db.entity.BinderEntity
import app.slabless.theme.SlablessTheme
import app.slabless.ui.collection.BinderChip
import app.slabless.ui.collection.BinderFilter
import app.slabless.ui.collection.CollectionViewModel
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.formatMoney
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.slabless.ui.components.ControlShape

data class BinderRow(val binder: BinderEntity, val copies: Int, val valueEurCents: Long)

/** Which sheet is open: none, "new", or editing a binder id. */
sealed interface BinderEditing {
    data object None : BinderEditing
    data object New : BinderEditing
    data class Existing(val id: Long) : BinderEditing
}

@HiltViewModel
class ManageBindersViewModel @Inject constructor(
    private val binders: BinderRepository,
    collection: CollectionRepository,
) : ViewModel() {

    val rows: StateFlow<List<BinderRow>?> = combine(binders.observe(), collection.observeCollection()) { list, cards ->
        val chips = CollectionViewModel.chips(cards, list).associateBy { it.filter }
        list.map { b ->
            val chip: BinderChip? = chips[BinderFilter.Binder(b.id)]
            BinderRow(b, chip?.copies ?: 0, chip?.valueEurCents ?: 0)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _editing = MutableStateFlow<BinderEditing>(BinderEditing.None)
    val editing: StateFlow<BinderEditing> = _editing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun startNew() { _error.value = null; _editing.value = BinderEditing.New }
    fun startEdit(id: Long) { _error.value = null; _editing.value = BinderEditing.Existing(id) }
    fun close() { _editing.value = BinderEditing.None }

    fun save(name: String, color: String) {
        val editing = _editing.value
        viewModelScope.launch {
            try {
                when (editing) {
                    BinderEditing.New -> binders.create(name, color)
                    is BinderEditing.Existing -> binders.update(editing.id, name, color)
                    BinderEditing.None -> Unit
                }
                _editing.value = BinderEditing.None
            } catch (e: BinderNameException) {
                _error.value = binderNameMessage(e.problem)
            }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            binders.delete(id)
            _editing.value = BinderEditing.None
        }
    }

    fun move(id: Long, direction: Int) {
        viewModelScope.launch { binders.move(id, direction) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageBindersScreen(onBack: () -> Unit, viewModel: ManageBindersViewModel = hiltViewModel()) {
    val colors = SlablessTheme.colors
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val editing by viewModel.editing.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Binders") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        rows?.let {
            ManageBindersContent(
                rows = it,
                editing = editing,
                error = error,
                onNew = viewModel::startNew,
                onEdit = viewModel::startEdit,
                onMove = viewModel::move,
                onSave = viewModel::save,
                onDelete = viewModel::delete,
                onClose = viewModel::close,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
fun ManageBindersContent(
    rows: List<BinderRow>,
    editing: BinderEditing,
    error: String?,
    onNew: () -> Unit,
    onEdit: (Long) -> Unit,
    onMove: (id: Long, direction: Int) -> Unit,
    onSave: (name: String, color: String) -> Unit,
    onDelete: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    var confirmDelete by rememberSaveable { mutableStateOf<Long?>(null) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "Sort your cards into binders. A card can be in one binder; cards without one are Unsorted. " +
                    "Deleting a binder never deletes cards.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
        }
        item {
            Button(
                shape = ControlShape,
                onClick = onNew,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("New binder")
            }
        }
        if (rows.isEmpty()) {
            item { Text("No binders yet.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText) }
        }
        itemsIndexed(rows, key = { _, r -> r.binder.id }) { index, row ->
            SlablessCard(Modifier.fillMaxWidth(), onClick = { onEdit(row.binder.id) }) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BinderDot(row.binder.color, size = 16.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.binder.name, style = MaterialTheme.typography.titleMedium, color = colors.text)
                        Text(
                            "${row.copies} ${if (row.copies == 1) "card" else "cards"} · ${formatMoney(row.valueEurCents, "EUR")}",
                            style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                        )
                    }
                    IconButton(onClick = { onMove(row.binder.id, -1) }, enabled = index > 0) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move ${row.binder.name} up", tint = if (index > 0) colors.text else colors.border)
                    }
                    IconButton(onClick = { onMove(row.binder.id, 1) }, enabled = index < rows.lastIndex) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown, contentDescription = "Move ${row.binder.name} down",
                            tint = if (index < rows.lastIndex) colors.text else colors.border,
                        )
                    }
                }
            }
        }
    }

    when (editing) {
        BinderEditing.None -> Unit
        BinderEditing.New -> BinderEditSheet("New binder", "", BinderColors.DEFAULT, error, onSave, onClose)
        is BinderEditing.Existing -> {
            val row = rows.firstOrNull { it.binder.id == editing.id }
            if (row != null) {
                BinderEditSheet(
                    "Edit binder", row.binder.name, row.binder.color, error, onSave, onClose,
                    onDelete = { confirmDelete = row.binder.id },
                )
            }
        }
    }

    confirmDelete?.let { id ->
        val row = rows.firstOrNull { it.binder.id == id }
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = colors.surface,
            title = { Text("Delete ${row?.binder?.name ?: "binder"}?", color = colors.text) },
            text = {
                Text(
                    "Its ${row?.copies ?: 0} ${if (row?.copies == 1) "card moves" else "cards move"} to Unsorted. No cards are deleted.",
                    color = colors.text,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; onDelete(id) }) { Text("Delete", color = colors.warningText) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel", color = colors.accentText) } },
        )
    }
}
