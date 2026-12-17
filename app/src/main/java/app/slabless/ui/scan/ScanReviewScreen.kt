package app.slabless.ui.scan

import app.slabless.ui.components.showUndo
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.batch.BatchEntry
import app.slabless.data.batch.BatchSummary
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage
import app.slabless.theme.SlablessTheme
import app.slabless.ui.binders.BinderField
import app.slabless.ui.binders.BinderSlot
import app.slabless.ui.components.LanguageChip
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.formatMoney
import app.slabless.ui.components.parseMoneyInput
import java.util.Locale
import app.slabless.ui.components.ControlShape

@Composable
fun ScanReviewScreen(
    onBack: () -> Unit,
    onSearch: (query: String) -> Unit,
    onDone: () -> Unit,
    viewModel: ScanReviewViewModel = hiltViewModel(),
) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) { if (done) onDone() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbar.currentSnackbarData?.dismiss()
            when (event) {
                is ReviewEvent.Removed -> {
                    val result = snackbar.showUndo("Removed ${event.title}")
                    if (result == SnackbarResult.ActionPerformed) viewModel.undoRemove(event.item)
                }
                is ReviewEvent.WaitingNotFound -> snackbar.showSnackbar(
                    "Nothing matched ${event.readings.joinToString { describe(it) ?: "a scan" }} (scanned offline), so it was taken out of the batch.",
                    duration = SnackbarDuration.Long,
                )
            }
        }
    }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }

    ScanReviewContent(
        entries = entries,
        snackbar = snackbar,
        onBack = onBack,
        actions = ReviewActions(
            onVariant = viewModel::setVariant,
            onCondition = viewModel::setCondition,
            onLanguage = viewModel::setLanguage,
            onQuantity = viewModel::setQuantity,
            onPrice = viewModel::setPrice,
            onConditionForAll = viewModel::setConditionForAll,
            onBinderForAll = viewModel::setBinderForAll,
            onSplit = viewModel::splitOne,
            onPick = { openId = it.id },
            onRemove = viewModel::remove,
            onAddAll = viewModel::addAll,
        ),
        binderSlot = { selected, onSelect -> BinderField(selected, onSelect) },
    )

    entries?.firstOrNull { it.id == openId }?.let { entry ->
        BatchEntrySheet(
            entry = entry,
            onDismiss = { openId = null },
            onPick = { viewModel.pick(entry, it); openId = null },
            onSearch = { viewModel.remove(entry); openId = null; onSearch(searchQuery(entry)) },
            onRemove = { viewModel.remove(entry); openId = null },
            onRemoveOne = { viewModel.setQuantity(entry, entry.quantity - 1); openId = null },
        )
    }
}

/** Everything the review screen can do, so the content stays free of the ViewModel (and testable). */
class ReviewActions(
    val onVariant: (BatchEntry, String) -> Unit = { _, _ -> },
    val onCondition: (BatchEntry, CardCondition) -> Unit = { _, _ -> },
    val onLanguage: (BatchEntry, CardLanguage) -> Unit = { _, _ -> },
    /** 0 removes the row. */
    val onQuantity: (BatchEntry, Int) -> Unit = { _, _ -> },
    val onPrice: (BatchEntry, Long?) -> Unit = { _, _ -> },
    val onConditionForAll: (CardCondition) -> Unit = {},
    val onBinderForAll: (Long?) -> Unit = {},
    val onSplit: (BatchEntry) -> Unit = {},
    val onPick: (BatchEntry) -> Unit = {},
    val onRemove: (BatchEntry) -> Unit = {},
    val onAddAll: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanReviewContent(
    entries: List<BatchEntry>?,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    actions: ReviewActions,
    binderSlot: BinderSlot? = null,
) {
    val colors = SlablessTheme.colors
    val summary = BatchSummary.of(entries.orEmpty())
    // Rows whose "price paid" can't be read; adding waits until they're fixed.
    val priceErrors = remember { mutableStateMapOf<Long, Boolean>() }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text(if (summary.cards > 0) "Review ${cardsText(summary.cards)}" else "Review") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to scanning") }
                },
                actions = { TextButton(onClick = onBack) { Text("Scan more", color = colors.accentText) } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            if (entries != null && entries.isEmpty()) {
                EmptyBatch(onBack, Modifier.weight(1f))
                return@Column
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "all") { SetForAll(entries.orEmpty(), actions, binderSlot) }
                items(entries.orEmpty(), key = { it.id }) { entry ->
                    when {
                        entry.needsPick -> PickRow(entry, actions)
                        entry.waiting -> WaitingRow(entry, actions)
                        else -> ReviewRow(entry, actions, onPriceError = { priceErrors[entry.id] = it })
                    }
                }
            }
            HorizontalDivider(color = colors.border)
            Surface(color = colors.surface) {
                AddBar(summary, entries.orEmpty(), enabled = summary.cards > 0 && priceErrors.none { (id, bad) -> bad && entries.orEmpty().any { it.id == id } }, actions.onAddAll)
            }
        }
    }
}

@Composable
private fun EmptyBatch(onScan: () -> Unit, modifier: Modifier) {
    val colors = SlablessTheme.colors
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("The batch is empty", style = MaterialTheme.typography.titleLarge, color = colors.text)
        Text("Scanned cards show up here before they're added.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center)
        Button(
            shape = ControlShape,
            onClick = onScan,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Scan cards") }
    }
}

/** Condition and binder for every card at once. */
@Composable
private fun SetForAll(entries: List<BatchEntry>, actions: ReviewActions, binderSlot: BinderSlot?) {
    val colors = SlablessTheme.colors
    Surface(shape = RoundedCornerShape(14.dp), color = colors.surface, border = BorderStroke(1.dp, colors.border)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Set for all cards", style = MaterialTheme.typography.titleSmall, color = colors.text, modifier = Modifier.semantics { heading() })
            val common = entries.map { it.item.condition }.distinct().singleOrNull()
            Dropdown(
                text = "Condition: ${common?.label ?: "Mixed"}",
                options = CardCondition.entries.map { it.label },
                onSelect = { actions.onConditionForAll(CardCondition.entries[it]) },
                modifier = Modifier.fillMaxWidth(),
                fullWidth = true,
            )
            binderSlot?.invoke(entries.firstOrNull()?.item?.binderId, actions.onBinderForAll)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewRow(entry: BatchEntry, actions: ReviewActions, onPriceError: (Boolean) -> Unit) {
    val colors = SlablessTheme.colors
    val chosen = entry.chosen ?: return
    RowCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardThumb(chosen.card.smallPicture, Modifier.width(48.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        entry.title, style = MaterialTheme.typography.titleMedium, color = colors.text, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    LanguageChip(entry.item.language)
                }
                val price = entry.unitEurCents?.let { formatMoney(it, "EUR") } ?: entry.variant?.let(::variantPriceText)
                Text(
                    listOfNotNull(entry.printedName?.takeIf { it != entry.title }, chosen.card.setName, entry.displayNumber, price?.let { if (entry.quantity > 1) "$it each" else it })
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (chosen.variants.size > 1) {
                Dropdown(
                    text = entry.variant?.label ?: "Variant",
                    options = chosen.variants.map { v -> listOfNotNull(v.label, variantPriceText(v)).joinToString(" · ") },
                    onSelect = { actions.onVariant(entry, chosen.variants[it].variantId) },
                    description = "Variant of ${entry.title}",
                )
            }
            Dropdown(
                text = entry.item.condition.label,
                options = CardCondition.entries.map { it.label },
                onSelect = { actions.onCondition(entry, CardCondition.entries[it]) },
                description = "Condition of ${entry.title}",
            )
            Dropdown(
                text = entry.item.language.label,
                options = CardLanguage.entries.map { it.label },
                onSelect = { actions.onLanguage(entry, CardLanguage.entries[it]) },
                description = "Language of ${entry.title}",
            )
            Stepper(entry, actions)
            PaidField(entry, actions, onPriceError)
        }
        if (entry.quantity > 1) {
            TextButton(onClick = { actions.onSplit(entry) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text("Different version, condition or language? Split one off", color = colors.accentText)
            }
        }
    }
}

@Composable
private fun PickRow(entry: BatchEntry, actions: ReviewActions) {
    val colors = SlablessTheme.colors
    RowCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(Icons.Filled.Info, colors.accentText)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium, color = colors.text)
                val number = entry.displayNumber
                Text(
                    listOfNotNull(
                        if (number != null) "$number · printed in ${entry.candidates.size} sets" else "${entry.candidates.size} possible cards",
                        if (entry.quantity > 1) "${entry.quantity} copies" else null,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
        }
        OutlinedButton(
            shape = ControlShape,
            onClick = { actions.onPick(entry) },
            border = BorderStroke(1.dp, colors.accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Pick which one", color = colors.text) }
    }
}

@Composable
private fun WaitingRow(entry: BatchEntry, actions: ReviewActions) {
    val colors = SlablessTheme.colors
    RowCard {
        Row(verticalAlignment = Alignment.Top) {
            IconBox(SlablessIcons.Clock, colors.mutedText)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(
                        entry.reading.collectorNumber?.toString() ?: "No number",
                        entry.item.nameGuess?.takeIf { it.isNotBlank() } ?: "name unread",
                    ).joinToString(" · ") + if (entry.quantity > 1) " · ${entry.quantity} copies" else "",
                    style = MaterialTheme.typography.titleMedium, color = colors.text,
                )
                Text(
                    "Couldn't be looked up when scanned (no connection). Goes to Waiting and is looked up when you're back online.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
            IconButton(onClick = { actions.onRemove(entry) }) {
                Icon(Icons.Filled.Close, contentDescription = "Remove ${entry.reading.collectorNumber ?: "scan"} from batch", tint = colors.mutedText)
            }
        }
    }
}

@Composable
private fun RowCard(content: @Composable () -> Unit) {
    val colors = SlablessTheme.colors
    Surface(shape = RoundedCornerShape(14.dp), color = colors.surface, border = BorderStroke(1.dp, colors.border)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun IconBox(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier.width(48.dp).height(67.dp).background(SlablessTheme.colors.border, RoundedCornerShape(5.dp)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp)) }
}

/** Compact drop-down button: shows [text], lists [options]. */
@Composable
private fun Dropdown(
    text: String,
    options: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    fullWidth: Boolean = false,
) {
    val colors = SlablessTheme.colors
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            shape = ControlShape,
            onClick = { open = true },
            border = BorderStroke(1.dp, colors.mutedText),
            contentPadding = PaddingValues(start = 12.dp, end = 6.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
                .semantics { if (description != null) contentDescription = "$description: $text" },
        ) {
            Text(text, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = fullWidth))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.text)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surface) {
            options.forEachIndexed { i, option ->
                DropdownMenuItem(text = { Text(option, color = colors.text) }, onClick = { open = false; onSelect(i) })
            }
        }
    }
}

@Composable
private fun Stepper(entry: BatchEntry, actions: ReviewActions) {
    val colors = SlablessTheme.colors
    val stepperColors = IconButtonDefaults.outlinedIconButtonColors(contentColor = colors.text)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedIconButton(
            onClick = { actions.onQuantity(entry, entry.quantity - 1) },
            colors = stepperColors,
            border = BorderStroke(1.dp, colors.mutedText),
        ) {
            Icon(
                SlablessIcons.Minus,
                contentDescription = if (entry.quantity > 1) "Fewer copies of ${entry.title}" else "Remove ${entry.title} from batch",
            )
        }
        Text(
            "${entry.quantity}",
            style = MaterialTheme.typography.titleMedium,
            color = colors.text,
            modifier = Modifier.padding(horizontal = 12.dp).semantics {
                contentDescription = "${entry.quantity} of ${entry.title}"
                liveRegion = LiveRegionMode.Polite
            },
        )
        OutlinedIconButton(
            onClick = { actions.onQuantity(entry, entry.quantity + 1) },
            enabled = entry.quantity < 99,
            colors = stepperColors,
            border = BorderStroke(1.dp, colors.mutedText),
        ) { Icon(Icons.Filled.Add, contentDescription = "More copies of ${entry.title}") }
    }
}

/** Price paid per copy; saved as soon as it reads as an amount. */
@Composable
private fun PaidField(entry: BatchEntry, actions: ReviewActions, onError: (Boolean) -> Unit) {
    var text by rememberSaveable(entry.id) { mutableStateOf(entry.item.purchasePriceCents?.let(::centsInput).orEmpty()) }
    var error by rememberSaveable(entry.id) { mutableStateOf(false) }
    OutlinedTextField(
        value = text,
        onValueChange = { value ->
            text = value
            val parsed = runCatching { parseMoneyInput(value) }
            error = parsed.isFailure
            onError(error)
            parsed.getOrNull().let { cents -> if (parsed.isSuccess) actions.onPrice(entry, cents) }
        },
        label = { Text("Paid €") },
        isError = error,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(100.dp).semantics { contentDescription = "Price paid per copy of ${entry.title}" },
    )
}

private fun centsInput(cents: Long) = String.format(Locale.ROOT, "%d.%02d", cents / 100, cents % 100)

@Composable
private fun AddBar(summary: BatchSummary, entries: List<BatchEntry>, enabled: Boolean, onAddAll: () -> Unit) {
    val colors = SlablessTheme.colors
    val toWaiting = summary.waiting + summary.needsPick
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (summary.needsPick > 0) {
            val unpicked = entries.filter { it.needsPick }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = colors.accentText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    (if (unpicked.size == 1) "${unpicked.single().title} still needs a version" else "${unpicked.size} cards still need a version") +
                        ". Add now and it waits under Collection → Waiting.",
                    style = MaterialTheme.typography.bodySmall, color = colors.text,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                worthText(summary.eurCents) ?: "No prices yet",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, modifier = Modifier.weight(1f),
            )
            Button(
                shape = ControlShape,
                onClick = onAddAll,
                enabled = enabled,
                modifier = Modifier.heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Text(
                    when {
                        summary.ready > 0 && toWaiting > 0 -> "Add ${cardsText(summary.ready)} · $toWaiting to Waiting"
                        summary.ready > 0 -> "Add ${cardsText(summary.ready)}"
                        else -> "Send $toWaiting to Waiting"
                    },
                    maxLines = 1,
                )
            }
        }
    }
}
