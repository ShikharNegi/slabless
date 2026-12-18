package app.slabless.ui.cardpage

import app.slabless.ui.components.CardPicture
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.cards.CollectorNumberFormat
import app.slabless.data.collection.CardPageData
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.prices.PriceRefreshRepository.CardFetch
import app.slabless.theme.SlablessTheme
import app.slabless.ui.binders.BinderDot
import app.slabless.ui.binders.BinderField
import app.slabless.ui.binders.BinderSlot
import app.slabless.ui.binders.UNSORTED_LABEL
import app.slabless.ui.components.ChartSeries
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.PriceChart
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.formatMoney
import androidx.compose.ui.text.font.FontWeight
import app.slabless.theme.mono
import app.slabless.ui.components.GradeSlab
import app.slabless.ui.components.formatUpdated
import app.slabless.ui.scan.AddDetailsForm
import app.slabless.ui.scan.AddDetailsState
import app.slabless.ui.scan.VariantSelector
import app.slabless.ui.scan.label
import app.slabless.ui.scan.rememberAddDetails
import coil3.compose.AsyncImage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import app.slabless.ui.grades.PreGradePhoto
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.slabless.ui.components.ControlShape
import app.slabless.data.db.entity.CardLanguage
import app.slabless.ui.components.LanguageChip
import app.slabless.ui.components.LanguageField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardPageScreen(
    onClose: () -> Unit,
    /** Opens a pre-grade ([inProgress]: still analysing or failed, so its progress screen). */
    onOpenPreGrade: (id: Long, inProgress: Boolean) -> Unit = { _, _ -> },
    /** "Pre-grade it again": a new pre-grade of this card. */
    onPreGrade: () -> Unit = {},
    /** Opens the card's set (set progress). */
    onOpenSet: ((String) -> Unit)? = null,
    viewModel: CardPageViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pictureStep by viewModel.pictureStep.collectAsStateWithLifecycle()
    val wanted by viewModel.wanted.collectAsStateWithLifecycle()
    val colors = SlablessTheme.colors
    (state as? CardPageUiState.Loaded)?.let { loaded ->
        val newest = loaded.preGrades.firstOrNull { it.photo != null }
        OwnPictureFlow(
            step = pictureStep,
            cardName = loaded.data.card.name,
            preGrade = newest?.let {
                PreGradePicture(it.summary.id, it.photo!!, (if (it.fromPhoto) "Photo check" else if (it.detailed) "Detailed check" else "Quick check") + " · " + shortDate(it.createdAt))
            },
            hasOwn = loaded.data.card.showsOwnPicture,
            onPhoto = viewModel::photoPicked,
            onPreGrade = viewModel::usePreGradePicture,
            onRemove = viewModel::removePicture,
            onUse = viewModel::usePrepared,
            onChooseAgain = viewModel::choosePicture,
            onClose = viewModel::closePicture,
        )
    }
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Card") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.text,
                    navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        when (val s = state) {
            CardPageUiState.Loading -> Unit
            is CardPageUiState.Unavailable -> EmptyState(
                SlablessIcons.Collection,
                if (s.offline) "You're offline" else "Card not found",
                if (s.offline) "This card isn't saved on your phone yet. Connect to the internet to load it." else "The card database doesn't have this card.",
                Modifier.padding(padding),
            )
            is CardPageUiState.Loaded -> CardPageContent(
                data = s.data,
                rows = s.rows,
                fetch = s.fetch,
                onPlus = viewModel::plus,
                onMinus = viewModel::minus,
                onSave = viewModel::save,
                onRemove = viewModel::remove,
                onMove = viewModel::move,
                modifier = Modifier.padding(padding),
                binderSlot = { selected, onSelect -> BinderField(selected, onSelect, label = "Move to") },
                preGrades = s.preGrades,
                onOpenPreGrade = onOpenPreGrade,
                onPreGrade = onPreGrade,
                onAddPicture = viewModel::choosePicture,
                onOpenSet = onOpenSet,
                wanted = wanted,
                onToggleWant = viewModel::toggleWant,
            )
        }
    }
}

private fun shortDate(millis: Long): String =
    DateTimeFormatter.ofPattern("d MMM").format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardPageContent(
    data: CardPageData,
    rows: List<CopyRow>,
    fetch: CardFetch?,
    onPlus: (CopyRow) -> Unit,
    onMinus: (CopyRow) -> Unit,
    onSave: (itemId: Long, variantId: String, quantity: Int, condition: CardCondition, purchasePriceCents: Long?, language: CardLanguage) -> Unit,
    onRemove: (itemId: Long) -> Unit,
    onMove: (itemId: Long, quantity: Int, binderId: Long?) -> Unit,
    modifier: Modifier = Modifier,
    binderSlot: BinderSlot? = null,
    now: Long = System.currentTimeMillis(),
    preGrades: List<CardPreGrade> = emptyList(),
    onOpenPreGrade: (id: Long, inProgress: Boolean) -> Unit = { _, _ -> },
    onPreGrade: () -> Unit = {},
    /** Opens "A picture for …" (adding or changing the user's own picture where TCGdex has none). */
    onAddPicture: (() -> Unit)? = null,
    onOpenSet: ((String) -> Unit)? = null,
    /** On the trade sheet's "Looking for" list; [onToggleWant] adds or removes it (null: no button). */
    wanted: Boolean = false,
    onToggleWant: (() -> Unit)? = null,
) {
    val colors = SlablessTheme.colors
    val card = data.card
    var movingItemId by rememberSaveable { mutableStateOf<Long?>(null) }
    var zoomed by rememberSaveable { mutableStateOf(false) }
    var editingItemId by rememberSaveable { mutableStateOf<Long?>(null) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.width(120.dp)) {
                    val image = Modifier.fillMaxWidth().aspectRatio(63f / 88f)
                    val url = card.largePicture
                    CardPicture(
                        url = url,
                        shape = RoundedCornerShape(8.dp),
                        contentDescription = when {
                            card.showsOwnPicture -> "Your picture of the card. Tap to enlarge"
                            card.showsStandIn && card.isJapanese -> "Picture of the English printing. Tap to enlarge"
                            card.showsStandIn -> "Picture of the original printing. Tap to enlarge"
                            else -> "Card image. Tap to enlarge"
                        },
                        contentScale = ContentScale.Fit,
                        label = true,
                        onAdd = onAddPicture?.takeIf { url == null },
                        modifier = if (url != null) image.clickable(role = Role.Button) { zoomed = true } else image,
                    )
                    if (card.showsStandIn) {
                        // a reprint shown with its original's picture: say so, and let the user add their own
                        Text(if (card.isJapanese) "English printing's picture" else "Original printing's picture", style = MaterialTheme.typography.labelMedium, color = colors.mutedText, modifier = Modifier.padding(top = 4.dp))
                        if (onAddPicture != null) {
                            TextButton(
                                onClick = onAddPicture,
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Add yours", color = colors.text, style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                    if (card.showsOwnPicture && onAddPicture != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Your picture", style = MaterialTheme.typography.labelMedium, color = colors.mutedText, modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = onAddPicture,
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Change", color = colors.text, style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(card.displayName, style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
                    Text(
                        listOfNotNull(card.setName, card.setCode).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            textDecoration = if (onOpenSet != null) androidx.compose.ui.text.style.TextDecoration.Underline else null,
                        ),
                        color = colors.mutedText,
                        modifier = if (onOpenSet != null) {
                            Modifier.clickable(onClickLabel = "Open the set", role = Role.Button) { onOpenSet(card.setId) }
                        } else {
                            Modifier
                        },
                    )
                    Text(
                        listOfNotNull(CollectorNumberFormat.display(card.number, card.setPrintedTotal), card.rarity).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                    )
                    // the name as printed on the copies in other languages: "German: Glutgeweih"
                    data.copies.map { it.language }.distinct().sorted().forEach { language ->
                        data.printedNames[language]?.let { Text("${language.label}: $it", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText) }
                    }
                    Text(
                        when (fetch) {
                            null -> "Updating prices…"
                            CardFetch.OFFLINE -> card.priceUpdatedAt?.let { "Offline · prices from ${formatUpdated(it, now)}" }
                                ?: "Offline · prices load once you're online"
                            else -> card.priceUpdatedAt?.let { "Prices updated ${formatUpdated(it, now)}" } ?: "No prices yet"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
        item { TotalCard(data) }
        priceBlocks(data.variants).takeIf { it.isNotEmpty() }?.let { blocks -> item { PricesCard(blocks) } }
        if (onToggleWant != null) {
            item {
                OutlinedButton(
                    shape = ControlShape,
                    onClick = onToggleWant,
                    border = BorderStroke(1.dp, if (wanted) colors.accent else colors.border),
                    modifier = Modifier.heightIn(min = 48.dp).semantics { stateDescription = if (wanted) "On your trade sheet" else "Not on your trade sheet" },
                ) {
                    Icon(SlablessIcons.Trade, contentDescription = null, tint = if (wanted) colors.accent else colors.text, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (wanted) "Looking for it · on your trade sheet" else "Looking for", color = colors.text)
                }
            }
        }
        item {
            Text(
                "Pre-grades", style = MaterialTheme.typography.titleMedium, color = colors.text,
                modifier = Modifier.padding(top = 4.dp).semantics { heading() },
            )
        }
        if (preGrades.isEmpty()) {
            item { Text("Not pre-graded yet.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText) }
        }
        items(preGrades, key = { "pregrade-${it.summary.id}" }) { g ->
            PreGradeListRow(g) { onOpenPreGrade(g.summary.id, g.summary.inProgress) }
        }
        item {
            OutlinedButton(shape = ControlShape, onClick = onPreGrade, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (preGrades.isEmpty()) "Pre-grade it" else "Pre-grade it again", color = colors.text)
            }
        }
        if (data.copies.isNotEmpty()) item { HistoryCard(data, rows, now) }
        item {
            Text(
                "Your copies", style = MaterialTheme.typography.titleMedium, color = colors.text,
                modifier = Modifier.padding(top = 4.dp).semantics { heading() },
            )
            Text(
                "Tap + to add a variant (Near mint, no price paid). Use ⋮ to change condition, language or price paid.",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
        items(rows, key = { "${it.itemId ?: "new"}-${it.variantId}" }) { row ->
            CopyRowItem(
                row, onPlus = { onPlus(row) }, onMinus = { onMinus(row) }, onMore = { editingItemId = row.itemId },
                onOpenPreGrade = { id -> onOpenPreGrade(id, preGrades.firstOrNull { it.summary.id == id }?.summary?.inProgress == true) },
            )
        }
        data.copies.map { it.language }.filter { it != CardLanguage.ENGLISH }.distinct().let { other ->
            if (other.isNotEmpty()) item {
                val which = other.singleOrNull()?.let { if (it == CardLanguage.ITALIAN) "an Italian copy" else "a ${it.label} copy" } ?: "copies in other languages"
                Text(
                    "There's one Cardmarket price for all languages, so $which may sell for more or less.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
        }
    }

    editingItemId?.let { id ->
        val copy = data.copies.firstOrNull { it.id == id }
        if (copy == null) {
            editingItemId = null
        } else {
            ModalBottomSheet(onDismissRequest = { editingItemId = null }, containerColor = colors.surface) {
                EditCopyForm(
                    data = data,
                    itemId = id,
                    onSave = { v, q, c, p, l -> editingItemId = null; onSave(id, v, q, c, p, l) },
                    onRemove = { editingItemId = null; onRemove(id) },
                    onMove = { editingItemId = null; movingItemId = id },
                )
            }
        }
    }

    movingItemId?.let { id ->
        val copy = data.copies.firstOrNull { it.id == id }
        if (copy == null) {
            movingItemId = null
        } else {
            ModalBottomSheet(onDismissRequest = { movingItemId = null }, containerColor = colors.surface) {
                MoveCopiesForm(
                    data = data,
                    itemId = id,
                    binderSlot = binderSlot,
                    onMove = { qty, binderId -> movingItemId = null; onMove(id, qty, binderId) },
                )
            }
        }
    }

    if (zoomed) {
        Dialog(onDismissRequest = { zoomed = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.9f)).clickable(onClickLabel = "Close") { zoomed = false },
                contentAlignment = Alignment.Center,
            ) {
                CardPicture(card.largePicture, RoundedCornerShape(12.dp), contentDescription = card.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
        }
    }
}

@Composable
private fun TotalCard(data: CardPageData) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("In your collection", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                Text(
                    if (data.totalCopies == 0) "None yet" else "${data.totalCopies} ${if (data.totalCopies == 1) "copy" else "copies"}",
                    style = MaterialTheme.typography.titleMedium, color = colors.text,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Total", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                Text(formatMoney(data.totalEurCents, "EUR"), style = MaterialTheme.typography.headlineSmall.mono().copy(fontWeight = FontWeight.Medium), color = colors.text)
            }
        }
    }
}

@Composable
private fun HistoryCard(data: CardPageData, rows: List<CopyRow>, now: Long) {
    val colors = SlablessTheme.colors
    var days by rememberSaveable { mutableIntStateOf(30) }
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    // One line per owned variant.
    val owned = rows.filter { it.itemId != null }.map { it.variantId to it.variantLabel }.distinct()
    val series = owned.map { (variantId, label) ->
        ChartSeries(label, data.history[variantId].orEmpty().filter { it.epochDay > today - days })
    }
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Price history (Cardmarket)", style = MaterialTheme.typography.labelLarge, color = colors.mutedText,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                SingleChoiceSegmentedButtonRow {
                    listOf(30, 90).forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = days == option,
                            onClick = { days = option },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = colors.primary, activeContentColor = colors.onPrimary, activeBorderColor = colors.border,
                                inactiveContainerColor = colors.surface, inactiveContentColor = colors.text, inactiveBorderColor = colors.border,
                            ),
                            icon = {},
                        ) { Text("${option}d") }
                    }
                }
            }
            PriceChart(series, "EUR")
        }
    }
}

@Composable
private fun CopyRowItem(row: CopyRow, onPlus: () -> Unit, onMinus: () -> Unit, onMore: () -> Unit, onOpenPreGrade: (Long) -> Unit = {}) {
    val colors = SlablessTheme.colors
    val owned = row.itemId != null
    SlablessCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.variantLabel, style = MaterialTheme.typography.bodyLarge, color = colors.text, modifier = Modifier.weight(1f, fill = false))
                    LanguageChip(row.language)
                }
                Text(
                    if (!owned) {
                        "Not in your collection"
                    } else {
                        listOfNotNull(row.condition?.label, row.purchasePriceCents?.let { "paid ${formatMoney(it, "EUR")}" }).joinToString(" · ")
                    },
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                if (owned) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BinderDot(row.binderColor, size = 10.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(row.binderName ?: UNSORTED_LABEL, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    }
                }
                if (row.preGradeId != null) {
                    Surface(
                        onClick = { onOpenPreGrade(row.preGradeId) },
                        shape = RoundedCornerShape(12.dp), color = colors.background, border = BorderStroke(1.dp, colors.mutedText),
                        modifier = Modifier.padding(vertical = 2.dp).heightIn(min = 32.dp)
                            .semantics { contentDescription = "Pre-graded ${row.preGradeRange}. Open the result" },
                    ) {
                        Text(
                            "Pre-graded ${row.preGradeRange}", style = MaterialTheme.typography.labelMedium, color = colors.text,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                Text(
                    when {
                        row.eurCents != null -> formatMoney(row.eurCents, "EUR")
                        row.usdCents != null -> "${formatMoney(row.usdCents, "USD")} · TCGplayer"
                        else -> "No price"
                    },
                    style = MaterialTheme.typography.bodyMedium.mono(),
                    color = if (row.eurCents != null || row.usdCents != null) colors.text else colors.mutedText,
                )
            }
            val stepperColors = IconButtonDefaults.outlinedIconButtonColors(contentColor = colors.text)
            OutlinedIconButton(
                onClick = onMinus,
                enabled = owned,
                colors = stepperColors,
                border = BorderStroke(1.dp, if (owned) colors.mutedText else colors.border),
                modifier = Modifier.size(40.dp),
            ) { Icon(SlablessIcons.Minus, contentDescription = "Remove one ${row.variantLabel}") }
            Text(
                "${row.quantity}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                modifier = Modifier.widthIn(min = 32.dp).padding(horizontal = 4.dp).semantics {
                    contentDescription = "${row.quantity} ${row.variantLabel}"
                    liveRegion = LiveRegionMode.Polite
                },
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            OutlinedIconButton(
                onClick = onPlus,
                colors = stepperColors,
                border = BorderStroke(1.dp, colors.mutedText),
                modifier = Modifier.size(40.dp),
            ) { Icon(Icons.Filled.Add, contentDescription = "Add one ${row.variantLabel}") }
            if (owned) {
                IconButton(onClick = onMore) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Edit ${row.variantLabel}", tint = colors.text)
                }
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }
    }
}

/** ⋮ sheet: move to another variant, change quantity/condition/price paid, or remove. */
@Composable
private fun EditCopyForm(
    data: CardPageData,
    itemId: Long,
    onSave: (variantId: String, quantity: Int, condition: CardCondition, purchasePriceCents: Long?, language: CardLanguage) -> Unit,
    onRemove: () -> Unit,
    onMove: () -> Unit,
) {
    val colors = SlablessTheme.colors
    val copy = data.copies.first { it.id == itemId }
    val details = rememberAddDetails(itemId) {
        AddDetailsState(
            quantity = copy.quantity,
            condition = copy.condition,
            priceText = copy.purchasePriceCents?.let { "%d.%02d".format(it / 100, it % 100) }.orEmpty(),
        )
    }
    var variantId by rememberSaveable(itemId) { mutableStateOf(copy.variantId) }
    val variant = data.variant(variantId)
    var language by rememberSaveable(itemId) { mutableStateOf(copy.language) }
    val changed = variantId != copy.variantId || language != copy.language || details.quantity != copy.quantity ||
        details.condition != copy.condition || (!details.priceError && details.purchasePriceCents != copy.purchasePriceCents)

    LazyColumn(
        Modifier.navigationBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(data.card.name, style = MaterialTheme.typography.titleLarge, color = colors.text)
            Text(variant?.label ?: CardPageViewModel.NO_VARIANT_LABEL, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            val averages = listOfNotNull(
                variant?.cardmarketAvg7Cents?.let { "7-day avg ${formatMoney(it, "EUR")}" },
                variant?.cardmarketAvg30Cents?.let { "30-day avg ${formatMoney(it, "EUR")}" },
                variant?.tcgplayerUsdCents?.let { "TCGplayer ${formatMoney(it, "USD")}" },
            )
            if (averages.isNotEmpty()) {
                Text(averages.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
        }
        if (data.variants.size > 1 || (data.variants.isNotEmpty() && variant == null)) {
            item { VariantSelector(data.variants, variantId, onSelect = { variantId = it }) }
        }
        item { AddDetailsForm(details) }
        item { LanguageField(language, onSelect = { language = it }, options = CardLanguage.choicesFor(data.card.id)) }
        item {
            Button(
                shape = ControlShape,
                onClick = { onSave(variantId, details.quantity, details.condition, details.purchasePriceCents, language) },
                enabled = changed && !details.priceError,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text(if (changed) "Save changes" else "No changes") }
            HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
            TextButton(onClick = onMove, modifier = Modifier.heightIn(min = 48.dp)) {
                BinderDot(data.binder(copy.binderId)?.color)
                Spacer(Modifier.width(8.dp))
                Text("Move to binder… (now in ${data.binder(copy.binderId)?.name ?: UNSORTED_LABEL})", color = colors.accentText)
            }
            TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = colors.warningText)
                Spacer(Modifier.width(8.dp))
                Text("Remove from collection", color = colors.warningText)
            }
        }
    }
}

/** Choose a binder and how many copies of this row to move there. */
@Composable
private fun MoveCopiesForm(
    data: CardPageData,
    itemId: Long,
    binderSlot: BinderSlot?,
    onMove: (quantity: Int, binderId: Long?) -> Unit,
) {
    val colors = SlablessTheme.colors
    val copy = data.copies.first { it.id == itemId }
    val variantLabel = data.variant(copy.variantId)?.label ?: CardPageViewModel.NO_VARIANT_LABEL
    var target by rememberSaveable(itemId) { mutableStateOf(copy.binderId) }
    var count by rememberSaveable(itemId) { mutableIntStateOf(copy.quantity) }
    Column(
        Modifier.navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Move to binder", style = MaterialTheme.typography.titleLarge, color = colors.text)
        Text(
            "${data.card.name} · $variantLabel · ${copy.condition.label} · now in ${data.binder(copy.binderId)?.name ?: UNSORTED_LABEL}",
            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
        )
        if (binderSlot != null) {
            binderSlot(target) { target = it }
        } else {
            app.slabless.ui.binders.BinderDropdown(data.binders, target, { target = it }, onNewBinder = {}, label = "Move to")
        }
        if (copy.quantity > 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("How many", style = MaterialTheme.typography.bodyLarge, color = colors.text, modifier = Modifier.weight(1f))
                val stepperColors = IconButtonDefaults.outlinedIconButtonColors(contentColor = colors.text)
                OutlinedIconButton(
                    onClick = { if (count > 1) count-- }, enabled = count > 1, colors = stepperColors,
                    border = BorderStroke(1.dp, if (count > 1) colors.mutedText else colors.border),
                ) { Icon(SlablessIcons.Minus, contentDescription = "Move fewer") }
                Text(
                    "$count of ${copy.quantity}", style = MaterialTheme.typography.titleMedium, color = colors.text,
                    modifier = Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                OutlinedIconButton(
                    onClick = { if (count < copy.quantity) count++ }, enabled = count < copy.quantity, colors = stepperColors,
                    border = BorderStroke(1.dp, if (count < copy.quantity) colors.mutedText else colors.border),
                ) { Icon(Icons.Filled.Add, contentDescription = "Move more") }
            }
        }
        Button(
            shape = ControlShape,
            onClick = { onMove(count, target) },
            enabled = target != copy.binderId,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) {
            Text(
                if (target == copy.binderId) {
                    "Choose another binder"
                } else {
                    "Move $count to ${data.binder(target)?.name ?: UNSORTED_LABEL}"
                },
            )
        }
    }
}

/** One pre-grade of this card: your photo, its range, date and which copy it is. */
@Composable
private fun PreGradeListRow(g: CardPreGrade, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    val date = Instant.ofEpochMilli(g.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            Modifier.heightIn(min = 76.dp).padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            g.photo?.let { PreGradePhoto(it, Modifier.width(44.dp)) }
            // the latest check gets the accent frame, earlier ones a quiet one
            GradeSlab(g.summary.gradeRange, highlighted = !g.earlier && !g.summary.inProgress)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "$date · ${if (g.summary.inProgress) g.summary.label else if (g.fromPhoto) "Photo" else if (g.detailed) "Detailed" else "Quick"}",
                    style = MaterialTheme.typography.titleSmall, color = colors.text,
                )
                g.copy?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
                if (!g.earlier) {
                    g.summary.flaggedIssue?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.mutedText)
        }
    }
}
