package app.slabless.ui.binders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.collection.BinderCovers
import app.slabless.data.collection.BinderRepository
import app.slabless.data.collection.CardGroup
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.BinderEntity
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.CardPicture
import app.slabless.ui.components.ControlShape
import app.slabless.ui.components.formatMoney
import app.slabless.ui.navigation.BinderCoverRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The binder and its cards (one per card, most valuable first), for the cover picker. */
data class BinderCoverUi(val binder: BinderEntity, val cards: List<CardGroup>, val automatic: OwnedCard?)

@HiltViewModel
class BinderCoverViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val binders: BinderRepository,
    collection: CollectionRepository,
) : ViewModel() {
    private val binderId = savedStateHandle.toRoute<BinderCoverRoute>().binderId

    val state: StateFlow<BinderCoverUi?> = combine(binders.observe(), collection.observeCollection()) { list, cards ->
        val binder = list.firstOrNull { it.id == binderId } ?: return@combine null
        val inBinder = cards.filter { it.binderId == binderId }
        BinderCoverUi(binder, CollectionGrouping.group(inBinder, CollectionSort.VALUE), BinderCovers.automatic(binder, cards))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** [cardId] null = Automatic. */
    fun use(cardId: String?, then: () -> Unit) {
        viewModelScope.launch {
            binders.setCover(binderId, cardId)
            then()
        }
    }
}

/** "Choose cover card" (approved mockup, Dec 2026): the binder's own cards; the picked one is shown on its tile. */
@Composable
fun BinderCoverScreen(onClose: () -> Unit, viewModel: BinderCoverViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    state?.let { ui -> BinderCoverContent(ui, onClose, onUse = { id -> viewModel.use(id, onClose) }) }
}

@Composable
fun BinderCoverContent(state: BinderCoverUi, onClose: () -> Unit, onUse: (String?) -> Unit) {
    val colors = SlablessTheme.colors
    // AUTOMATIC = no card chosen
    var picked by rememberSaveable { mutableStateOf(state.binder.coverCardId ?: AUTOMATIC) }
    LaunchedEffect(state.binder.coverCardId) { if (state.cards.none { it.cardId == picked }) picked = AUTOMATIC }
    var query by rememberSaveable { mutableStateOf("") }
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val shown = state.cards.filter { group ->
        val text = listOfNotNull(group.name, group.setName, group.setCode, group.displayNumber).joinToString(" ").lowercase()
        words.all { it in text }
    }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.padding(start = 4.dp, top = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = colors.text) }
            Column(Modifier.weight(1f)) {
                Text(
                    "Cover for ${state.binder.name}", style = MaterialTheme.typography.titleLarge, color = colors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() },
                )
                Text(
                    "${state.cards.sumOf { it.totalQuantity }} cards · pick the one shown on the binder",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.cards.size > 6) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Find a card in this binder") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        shape = ControlShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
                            focusedBorderColor = colors.mutedText, unfocusedBorderColor = colors.border,
                            focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                            focusedPlaceholderColor = colors.mutedText, unfocusedPlaceholderColor = colors.mutedText,
                            focusedLeadingIconColor = colors.mutedText, unfocusedLeadingIconColor = colors.mutedText,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(ControlShape)
                        .border(1.dp, if (picked == AUTOMATIC) colors.accent else colors.border, ControlShape)
                        .selectable(selected = picked == AUTOMATIC, role = Role.RadioButton, onClick = { picked = AUTOMATIC })
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = picked == AUTOMATIC, onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.mutedText),
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    Text("Automatic", style = MaterialTheme.typography.bodyLarge, color = colors.text)
                    Text(" · the most valuable card", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                }
            }
            items(shown, key = { it.cardId }) { group ->
                val on = picked == group.cardId
                Column(
                    Modifier.clip(RoundedCornerShape(8.dp)).selectable(selected = on, role = Role.RadioButton, onClick = { picked = group.cardId }),
                ) {
                    Box {
                        CardPicture(
                            group.imageUrl, RoundedCornerShape(6.dp),
                            Modifier.fillMaxWidth().aspectRatio(63f / 88f)
                                .then(if (on) Modifier.border(3.dp, colors.accent, RoundedCornerShape(6.dp)) else Modifier),
                        )
                        if (on) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).background(colors.primary, CircleShape)
                                    .border(2.dp, colors.background, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Text(
                        group.name, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                    )
                    Text(
                        if (group.hasAnyEurPrice) formatMoney(group.valueEurCents, "EUR") else "No price",
                        style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText,
                    )
                }
            }
        }
        val chosen = state.cards.firstOrNull { it.cardId == picked }
        val previewName = chosen?.name ?: state.automatic?.name
        Surface(color = colors.surface, border = BorderStroke(0.dp, colors.surface)) {
            Column {
                HorizontalDivider(color = colors.border)
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            previewName ?: "Automatic", style = MaterialTheme.typography.titleSmall, color = colors.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (chosen == null) "chosen automatically for ${state.binder.name}" else "as the cover of ${state.binder.name}",
                            style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 2,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        shape = ControlShape,
                        onClick = { onUse(picked.takeIf { it != AUTOMATIC }) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                    ) { Text("Use as cover") }
                }
            }
        }
    }
}

private const val AUTOMATIC = ""
