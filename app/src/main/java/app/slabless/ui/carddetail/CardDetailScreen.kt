package app.slabless.ui.carddetail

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.cards.CollectorNumberFormat
import app.slabless.data.db.dao.CollectionItemWithCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.PriceSource
import app.slabless.theme.SlablessTheme
import app.slabless.data.prices.PricePoint
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.PriceChart
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.formatMoney
import app.slabless.ui.components.formatUpdated
import app.slabless.ui.scan.AddDetailsForm
import app.slabless.ui.scan.AddDetailsState
import app.slabless.ui.scan.VariantSelector
import app.slabless.ui.scan.rememberAddDetails
import coil3.compose.AsyncImage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailScreen(onClose: () -> Unit, viewModel: CardDetailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.events.collect { onClose() } }
    val colors = SlablessTheme.colors

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Your card") },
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
            CardDetailUiState.Loading -> Unit
            CardDetailUiState.Missing -> EmptyState(
                SlablessIcons.Collection, "Card not found", "This card is no longer in your collection.", Modifier.padding(padding),
            )
            is CardDetailUiState.Loaded -> CardDetailContent(
                copy = s.copy,
                history = s.history,
                onSave = viewModel::save,
                onRemove = viewModel::remove,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
fun CardDetailContent(
    copy: CollectionItemWithCard,
    onSave: (variantId: String, quantity: Int, condition: CardCondition, purchasePriceCents: Long?) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    history: List<PricePoint> = emptyList(),
    now: Long = System.currentTimeMillis(),
) {
    val colors = SlablessTheme.colors
    val item = copy.item
    val card = copy.card
    // Form starts from the saved values; keyed by the item so it resets if the copy changes.
    val details = rememberAddDetails(item.id) {
        AddDetailsState(
            quantity = item.quantity,
            condition = item.condition,
            priceText = item.purchasePriceCents?.let { "%d.%02d".format(it / 100, it % 100) }.orEmpty(),
        )
    }
    var variantId by rememberSaveable(item.id) { mutableStateOf(item.variantId) }
    var zoomed by rememberSaveable { mutableStateOf(false) }

    val changed = variantId != item.variantId ||
        details.quantity != item.quantity ||
        details.condition != item.condition ||
        (!details.priceError && details.purchasePriceCents != item.purchasePriceCents)
    val selectedVariant = copy.variants.firstOrNull { it.variantId == variantId }

    Column(modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val image = Modifier.fillMaxWidth(0.55f).aspectRatio(63f / 88f).clip(RoundedCornerShape(12.dp))
                    if (card.imageLargeUrl != null || card.imageSmallUrl != null) {
                        AsyncImage(
                            model = card.imageLargeUrl ?: card.imageSmallUrl,
                            contentDescription = "Card image. Tap to enlarge",
                            contentScale = ContentScale.Fit,
                            modifier = image.clickable(role = Role.Button) { zoomed = true },
                        )
                    } else {
                        Box(image.background(colors.border))
                    }
                }
            }
            item {
                Text(card.name, style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
                Text(listOfNotNull(card.setName, card.setCode).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                Text(
                    listOfNotNull(CollectorNumberFormat.display(card.number, card.setPrintedTotal), card.rarity).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
            item { PriceCard(copy, variantId, now) }
            item { HistoryCard(history, now) }
            item {
                Text(
                    "Your copy", style = MaterialTheme.typography.titleMedium, color = colors.text,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                )
                val added = Instant.ofEpochMilli(item.dateAdded).atZone(ZoneId.systemDefault()).toLocalDate()
                Text(
                    "Added ${added.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
            if (copy.variants.size > 1) {
                item {
                    if (selectedVariant == null) {
                        Text("Choose which variant you own.", style = MaterialTheme.typography.bodyMedium, color = colors.warningText)
                    }
                    VariantSelector(copy.variants, variantId, onSelect = { variantId = it })
                }
            }
            item { AddDetailsForm(details) }
            item {
                TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = colors.warningText)
                    Spacer(Modifier.width(8.dp))
                    Text("Remove from collection", color = colors.warningText)
                }
            }
        }
        HorizontalDivider(color = colors.border)
        Surface(color = colors.surface) {
            Button(
                onClick = { onSave(variantId, details.quantity, details.condition, details.purchasePriceCents) },
                enabled = changed && !details.priceError,
                modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text(if (changed) "Save changes" else "No changes") }
        }
    }

    if (zoomed) {
        Dialog(onDismissRequest = { zoomed = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.9f)).clickable(onClickLabel = "Close") { zoomed = false },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = card.imageLargeUrl ?: card.imageSmallUrl,
                    contentDescription = card.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }
}

/** Cardmarket price history with a 30/90-day range toggle. */
@Composable
private fun HistoryCard(history: List<PricePoint>, now: Long) {
    val colors = SlablessTheme.colors
    var days by rememberSaveable { mutableIntStateOf(30) }
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    val visible = history.filter { it.epochDay > today - days }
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
                                activeContainerColor = colors.primary,
                                activeContentColor = colors.onPrimary,
                                activeBorderColor = colors.border,
                                inactiveContainerColor = colors.surface,
                                inactiveContentColor = colors.text,
                                inactiveBorderColor = colors.border,
                            ),
                            icon = {},
                        ) { Text("${option}d") }
                    }
                }
            }
            PriceChart(visible, "EUR")
        }
    }
}

/** Current market price of the selected variant (or the card, if no variant is set). */
@Composable
private fun PriceCard(copy: CollectionItemWithCard, variantId: String, now: Long) {
    val colors = SlablessTheme.colors
    val variant = copy.variants.firstOrNull { it.variantId == variantId }
    val (eur, usd, updatedAt) = if (variant != null) {
        Triple(variant.cardmarketEurCents, variant.tcgplayerUsdCents, variant.pricesUpdatedAt)
    } else {
        val c = copy.card
        Triple(
            c.latestPriceCents.takeIf { c.latestPriceSource == PriceSource.CARDMARKET },
            c.latestPriceCents.takeIf { c.latestPriceSource == PriceSource.TCGPLAYER },
            c.priceUpdatedAt,
        )
    }
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Market price${variant?.let { " · ${it.label}" } ?: ""}", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
            Text(
                eur?.let { formatMoney(it, "EUR") } ?: "No Cardmarket price",
                style = MaterialTheme.typography.headlineSmall,
                color = if (eur != null) colors.text else colors.mutedText,
            )
            usd?.let { Text("TCGplayer ${formatMoney(it, "USD")}", style = MaterialTheme.typography.bodyMedium, color = colors.text) }
            val averages = listOfNotNull(
                variant?.cardmarketAvg7Cents?.let { "7-day avg ${formatMoney(it, "EUR")}" },
                variant?.cardmarketAvg30Cents?.let { "30-day avg ${formatMoney(it, "EUR")}" },
            )
            if (averages.isNotEmpty()) {
                Text(averages.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            updatedAt?.let {
                Text("Updated ${formatUpdated(it, now)}", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            if (eur != null && copy.item.quantity > 1) {
                Text(
                    "Your ${copy.item.quantity} copies: ${formatMoney(eur * copy.item.quantity, "EUR")}",
                    style = MaterialTheme.typography.bodyMedium, color = colors.accentText,
                )
            }
        }
    }
}
