package app.slabless.ui.collection

import app.slabless.ui.components.CardPicture
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.slabless.theme.mono
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.collection.CardGroup
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.CollectionView
import app.slabless.data.collection.OwnedCard
import app.slabless.data.sets.SetSort
import app.slabless.ui.sets.SetProgressRowItem
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.theme.SlablessTheme
import app.slabless.ui.binders.BinderDot
import app.slabless.ui.binders.BinderDropdown
import app.slabless.ui.binders.BinderField
import app.slabless.ui.binders.BinderSlot
import app.slabless.ui.binders.UNSORTED_LABEL
import app.slabless.ui.components.CardShape
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SearchBox
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.formatMoney
import app.slabless.ui.components.formatUpdated
import app.slabless.ui.scan.label
import app.slabless.ui.components.ControlShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    onScan: () -> Unit,
    onSearch: () -> Unit,
    onOpenPending: (Long) -> Unit,
    onOpenCard: (String) -> Unit,
    onManageBinders: () -> Unit,
    onOpenSet: (String) -> Unit = {},
    onOpenTrade: () -> Unit = {},
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) }
    }
    // While selecting, the system Back gesture leaves selection mode instead of the tab.
    BackHandler(enabled = state?.selecting == true) { viewModel.clearSelection() }

    // Pull down to refresh prices (Material's standard swipe-to-refresh gesture).
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = viewModel::refreshPrices, modifier = Modifier.fillMaxSize()) {
        state?.let {
            CollectionContent(
                state = it,
                onScan = onScan,
                onSearch = onSearch,
                onOpenPending = onOpenPending,
                onOpenCard = onOpenCard,
                onSort = viewModel::setSort,
                onView = viewModel::setView,
                onRetry = viewModel::retryPending,
                onDiscard = viewModel::discardPending,
                onFilter = viewModel::setFilter,
                onManageBinders = onManageBinders,
                onToggleSelected = viewModel::toggleSelected,
                onSelectAll = viewModel::selectAll,
                onClearSelection = viewModel::clearSelection,
                onMoveSelected = viewModel::moveSelected,
                binderSlot = { selected, onSelect -> BinderField(selected, onSelect, label = "Move to") },
                onOpenSet = onOpenSet,
                onSetSort = viewModel::setSetSort,
                onOpenTrade = onOpenTrade,
                onTradeSelected = viewModel::addSelectedToTrade,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionContent(
    state: CollectionUiState,
    onScan: () -> Unit,
    onSearch: () -> Unit,
    onOpenPending: (Long) -> Unit,
    onOpenCard: (String) -> Unit,
    onSort: (CollectionSort) -> Unit,
    onRetry: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
    onFilter: (BinderFilter) -> Unit = {},
    onManageBinders: () -> Unit = {},
    onToggleSelected: (String) -> Unit = {},
    onSelectAll: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onMoveSelected: (Long?) -> Unit = {},
    binderSlot: BinderSlot? = null,
    onView: (CollectionView) -> Unit = {},
    onOpenSet: (String) -> Unit = {},
    onSetSort: (SetSort) -> Unit = {},
    onOpenTrade: () -> Unit = {},
    onTradeSelected: () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    var moving by rememberSaveable { mutableStateOf(false) }
    val nothingAtAll = state.chips.firstOrNull { it.filter == BinderFilter.All }?.copies == 0 && state.pending.isEmpty()

    if (nothingAtAll || (state.chips.isEmpty() && state.groups.isEmpty() && state.pending.isEmpty())) {
        // verticalScroll keeps pull-to-refresh working on the empty screen too.
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            SearchBox(onClick = onSearch, modifier = Modifier.padding(16.dp))
            EmptyState(
                icon = SlablessIcons.Collection,
                title = "Your collection is empty",
                message = "Scan a card to add it. Its price comes along automatically.",
                modifier = Modifier.heightIn(min = 400.dp),
            )
            Button(
                shape = ControlShape,
                onClick = onScan,
                modifier = Modifier.padding(bottom = 32.dp).heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Scan a card") }
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.selecting) {
            item { SelectionBar(state, onSelectAll, onClearSelection, onMove = { moving = true }, onTrade = onTradeSelected) }
        } else {
            item { SearchBox(onClick = onSearch) }
            item { BinderChips(state, onFilter, onManageBinders) }
            item { Header(state, onSort, onView, onSetSort, onOpenTrade) }
        }
        if (state.pending.isNotEmpty() && !state.selecting) {
            item { SectionTitle("Waiting (${state.pending.size})") }
            items(state.pending, key = { "p${it.id}" }) { PendingRow(it, onOpenPending, onRetry, onDiscard) }
            if (state.groups.isNotEmpty()) item { SectionTitle("Your cards") }
        }
        if (state.groups.isEmpty()) {
            item {
                Text(
                    "No cards in ${state.currentChip?.label ?: "this binder"} yet. Long-press cards under All to select them, then move them here.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
        }
        if (state.view == CollectionView.SETS && !state.selecting) {
            items(state.setRows, key = { "s${it.setId}" }) { row -> SetProgressRowItem(row) { onOpenSet(row.setId) } }
        } else if (state.view == CollectionView.GRID) {
            // rows of GRID_COLUMNS pictures, inside the same list so search, binders and waiting scans scroll with them
            items(state.groups.chunked(GRID_COLUMNS), key = { row -> "r${row.first().cardId}" }) { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { group ->
                        CardTile(
                            group = group,
                            selecting = state.selecting,
                            selected = group.cardId in state.selected,
                            onClick = { if (state.selecting) onToggleSelected(group.cardId) else onOpenCard(group.cardId) },
                            onLongClick = { onToggleSelected(group.cardId) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else {
            items(state.groups, key = { "g${it.cardId}" }) { group ->
                CardGroupRow(
                    group = group,
                    selecting = state.selecting,
                    selected = group.cardId in state.selected,
                    showBinder = state.filter == BinderFilter.All,
                    onClick = { if (state.selecting) onToggleSelected(group.cardId) else onOpenCard(group.cardId) },
                    onLongClick = { onToggleSelected(group.cardId) },
                )
            }
        }
    }

    if (moving) {
        ModalBottomSheet(onDismissRequest = { moving = false }, containerColor = colors.surface) {
            MoveSelectedForm(
                count = state.selected.size,
                binderSlot = binderSlot,
                binders = state.binders,
                onMove = { target -> moving = false; onMoveSelected(target) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BinderChips(state: CollectionUiState, onFilter: (BinderFilter) -> Unit, onManage: () -> Unit) {
    val colors = SlablessTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.chips, key = { it.filter.toString() }) { chip ->
                val selected = chip.filter == state.filter
                FilterChip(
                    selected = selected,
                    onClick = { onFilter(chip.filter) },
                    label = { Text("${chip.label} · ${chip.copies}") },
                    leadingIcon = if (chip.filter is BinderFilter.Binder) {
                        { BinderDot(chip.colorKey, size = 10.dp) }
                    } else {
                        null
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        // the chosen binder is a step lighter, not a coloured fill
                        containerColor = Color.Transparent,
                        labelColor = colors.mutedText,
                        selectedContainerColor = colors.surface,
                        selectedLabelColor = colors.text,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true, selected = selected, borderColor = colors.border, selectedBorderColor = colors.mutedText,
                    ),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // Always visible (not scrolled away with the chips), so binders are easy to find.
        AssistChip(
            onClick = onManage,
            label = { Text("Binders") },
            leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = Color.Transparent, labelColor = colors.text, leadingIconContentColor = colors.mutedText,
            ),
            border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colors.border),
        )
    }
}

@Composable
private fun Header(
    state: CollectionUiState,
    onSort: (CollectionSort) -> Unit,
    onView: (CollectionView) -> Unit,
    onSetSort: (SetSort) -> Unit,
    onOpenTrade: () -> Unit,
) {
    val colors = SlablessTheme.colors
    // Title and totals with the Trade button beside them; Sort and List / Grid go on a row of their own under them
    // (beside the title they squeezed it to two letters a line at Android's largest text size; Trade beside Sort
    // pushed "Recently added" onto three lines).
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.filter is BinderFilter.Binder) {
                        BinderDot(state.currentChip?.colorKey, size = 14.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        when (state.filter) {
                            BinderFilter.All -> "Collection"
                            else -> state.currentChip?.label ?: "Collection"
                        },
                        style = MaterialTheme.typography.headlineSmall, color = colors.text,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                Text(
                    if (state.view == CollectionView.SETS) {
                        "${state.setRows.size} ${if (state.setRows.size == 1) "set" else "sets"} · tap one to see what’s missing"
                    } else {
                        "${state.copyCount} ${if (state.copyCount == 1) "card" else "cards"} · ${formatMoney(state.valueEurCents, "EUR")}" +
                            (state.pricesUpdatedAt?.let { " · prices updated ${formatUpdated(it)}" } ?: "")
                    },
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
            Spacer(Modifier.width(8.dp))
            // the trade sheet (approved mockups): a labelled button, the bare icon wasn't noticed; the badge counts
            // the cards on the sheet (copies offered + cards looked for)
            OutlinedButton(
                onClick = onOpenTrade,
                shape = ControlShape,
                border = BorderStroke(1.dp, colors.mutedText),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.text),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                    contentDescription = if (state.tradeCount > 0) "Trade sheet, ${state.tradeCount} ${if (state.tradeCount == 1) "card" else "cards"} on it" else "Trade sheet"
                    role = Role.Button
                },
            ) {
                Icon(SlablessIcons.Trade, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Trade")
                if (state.tradeCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).background(colors.primary, CircleShape).padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${state.tradeCount}", style = MaterialTheme.typography.labelMedium.mono(), color = colors.onPrimary)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                when {
                    state.view == CollectionView.SETS -> if (state.setRows.size > 1) SetSortMenu(state.setSort, onSetSort)
                    state.groups.size > 1 -> SortMenu(state.sort, onSort)
                }
            }
            ViewSwitch(state.view, onView)
        }
    }
}

/** List / Grid (approved mockup): a two-button segmented control; the choice is remembered. */
@Composable
private fun ViewSwitch(view: CollectionView, onView: (CollectionView) -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.border(1.dp, colors.border, ControlShape).padding(2.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(
            Triple(CollectionView.LIST, SlablessIcons.ListView, "Show as a list"),
            Triple(CollectionView.GRID, SlablessIcons.GridView, "Show as a grid"),
            Triple(CollectionView.SETS, SlablessIcons.Sets, "Show by set"),
        ).forEach { (option, icon, label) ->
            val on = view == option
            Box(
                Modifier
                    .size(48.dp) // the touch target guideline's minimum
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) colors.surface else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onView(option) })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = if (on) colors.accent else colors.mutedText, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * One card in the grid (approved mockup): its picture, name and value; ×N on the picture when you own more than one.
 * Variant, condition and binder are on the card page. Tap opens it; long-press starts selecting, as in the list.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardTile(
    group: CardGroup,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    val value = if (group.hasAnyEurPrice) formatMoney(group.valueEurCents, "EUR") else "No price"
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                role = if (selecting) Role.Checkbox else Role.Button,
                onClickLabel = if (selecting) "Select" else "Open",
                onLongClickLabel = "Select",
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics(mergeDescendants = true) {
                if (selecting) this.selected = selected
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            CardPicture(
                group.imageUrl, RoundedCornerShape(6.dp),
                Modifier.fillMaxWidth().aspectRatio(63f / 88f)
                    .then(if (selected) Modifier.border(2.dp, colors.accent, RoundedCornerShape(6.dp)) else Modifier),
            )
            if (group.totalQuantity > 1) {
                Text(
                    "\u00d7${group.totalQuantity}",
                    style = MaterialTheme.typography.labelMedium.mono(), color = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                        .semantics { contentDescription = "${group.totalQuantity} copies" },
                )
            }
            if (selecting) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    if (selected) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.accent, modifier = Modifier.background(colors.background, CircleShape))
                    } else {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).border(1.5.dp, Color.White, CircleShape))
                    }
                }
            }
        }
        Text(
            group.name, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = colors.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            style = if (group.hasAnyEurPrice) MaterialTheme.typography.bodySmall.mono().copy(fontWeight = FontWeight.Medium) else MaterialTheme.typography.bodySmall,
            color = if (group.hasAnyEurPrice) colors.text else colors.mutedText,
        )
    }
}

/** Cards per row in the grid: 3 on a phone (picture, name and price; the mockup's 2-column option was not chosen). */
private const val GRID_COLUMNS = 3

@Composable
private fun SelectionBar(state: CollectionUiState, onSelectAll: () -> Unit, onClear: () -> Unit, onMove: () -> Unit, onTrade: () -> Unit) {
    val colors = SlablessTheme.colors
    Surface(shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.accent)) {
        Column {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = "Cancel selection", tint = colors.text) }
                Text(
                    "${state.selected.size} selected",
                    style = MaterialTheme.typography.titleMedium, color = colors.text,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (state.selected.size < state.groups.size) {
                    TextButton(onClick = onSelectAll) { Text("All", color = colors.accentText) }
                }
            }
            // two actions on a row of their own, so both fit at large text sizes
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    shape = ControlShape,
                    onClick = onTrade,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Add to trade sheet", color = colors.text, textAlign = TextAlign.Center) }
                Button(
                    shape = ControlShape,
                    onClick = onMove,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) { Text("Move to binder", textAlign = TextAlign.Center) }
            }
        }
    }
}

@Composable
private fun MoveSelectedForm(
    count: Int,
    binderSlot: BinderSlot?,
    binders: List<app.slabless.data.db.entity.BinderEntity>,
    onMove: (Long?) -> Unit,
) {
    val colors = SlablessTheme.colors
    var target by rememberSaveable { mutableStateOf<Long?>(null) }
    Column(
        Modifier.navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Move $count ${if (count == 1) "card" else "cards"}", style = MaterialTheme.typography.titleLarge, color = colors.text,
        )
        Text("All copies of the selected cards shown in this view will move.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        if (binderSlot != null) binderSlot(target) { target = it } else BinderDropdown(binders, target, { target = it }, onNewBinder = {}, label = "Move to")
        Button(
            shape = ControlShape,
            onClick = { onMove(target) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Move to ${binders.firstOrNull { it.id == target }?.name ?: UNSORTED_LABEL}") }
    }
}

@Composable
private fun SortMenu(sort: CollectionSort, onSort: (CollectionSort) -> Unit) {
    val colors = SlablessTheme.colors
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("Sort: ${sort.label}", color = colors.text)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.mutedText)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surface) {
            CollectionSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, color = colors.text) },
                    onClick = { onSort(option); open = false },
                )
            }
        }
    }
}

@Composable
private fun SetSortMenu(sort: SetSort, onSort: (SetSort) -> Unit) {
    val colors = SlablessTheme.colors
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("Sort: ${sort.label}", color = colors.text)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.mutedText)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surface) {
            SetSort.entries.forEach { option ->
                DropdownMenuItem(text = { Text(option.label, color = colors.text) }, onClick = { onSort(option); open = false })
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = SlablessTheme.colors.text,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

/**
 * One card with each owned variant/condition beneath it. Tap opens the card page; long-press
 * starts selecting (then taps toggle selection).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardGroupRow(
    group: CardGroup,
    selecting: Boolean,
    selected: Boolean,
    showBinder: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = SlablessTheme.colors
    Surface(
        color = if (selected) colors.surface else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                role = if (selecting) Role.Checkbox else Role.Button,
                onClickLabel = if (selecting) "Select" else "Open",
                onLongClickLabel = "Select",
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics { if (selecting) this.selected = selected },
    ) {
        Column {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CardPicture(group.imageUrl, RoundedCornerShape(5.dp), Modifier.width(48.dp).aspectRatio(63f / 88f))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        group.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(group.setCode ?: group.setName, group.displayNumber).joinToString(" "),
                        style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        if (group.hasAnyEurPrice) formatMoney(group.valueEurCents, "EUR") else "No price",
                        style = if (group.hasAnyEurPrice) MaterialTheme.typography.bodyLarge.mono().copy(fontWeight = FontWeight.Medium)
                        else MaterialTheme.typography.bodyMedium,
                        color = if (group.hasAnyEurPrice) colors.text else colors.mutedText,
                    )
                    Text("×${group.totalQuantity}", style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText)
                }
                if (selecting) {
                    Spacer(Modifier.width(8.dp))
                    if (selected) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.accent)
                    } else {
                        Box(Modifier.size(22.dp).clip(RoundedCornerShape(11.dp)).background(colors.border))
                    }
                }
            }
            group.entries.forEach { entry -> CopyLine(entry, showBinder) }
            HorizontalDivider(color = colors.border)
        }
    }
}

@Composable
private fun CopyLine(entry: OwnedCard, showBinder: Boolean) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 60.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                listOf(entry.variantLabel ?: "Variant not set", entry.condition.label).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = colors.text,
            )
            Text(
                buildString {
                    append("×${entry.quantity}")
                    entry.latestPriceCents?.let { append(" · ${formatMoney(it, entry.latestPriceCurrency ?: "EUR")} each") }
                },
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
        if (showBinder) {
            BinderDot(entry.binderColor, size = 10.dp)
            Spacer(Modifier.width(6.dp))
            Text(entry.binderName ?: UNSORTED_LABEL, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
    }
}

@Composable
private fun PendingRow(scan: PendingScanEntity, onOpen: (Long) -> Unit, onRetry: (Long) -> Unit, onDiscard: (Long) -> Unit) {
    val colors = SlablessTheme.colors
    val label = listOfNotNull(
        scan.collectorNumber?.let { n -> scan.printedTotal?.let { "$n/$it" } ?: n },
        scan.nameGuess,
    ).joinToString(" · ").ifBlank { "Scan" }
    val ready = scan.status == PendingScanStatus.READY
    SlablessCard(Modifier.fillMaxWidth(), onClick = if (ready) ({ onOpen(scan.id) }) else null) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = colors.text)
            val (status, color) = when (scan.status) {
                PendingScanStatus.PENDING -> "Waiting for a connection" to colors.mutedText
                PendingScanStatus.READY -> "Found ${scan.candidates.size} " +
                    (if (scan.candidates.size == 1) "match" else "matches") + " · tap to choose" to colors.successText
                PendingScanStatus.NO_MATCH -> "No matching card found" to colors.warningText
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = color)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (scan.status == PendingScanStatus.NO_MATCH) {
                    TextButton(onClick = { onRetry(scan.id) }) { Text("Try again", color = colors.accentText) }
                }
                TextButton(onClick = { onDiscard(scan.id) }) { Text("Discard", color = colors.accentText) }
            }
        }
    }
}
