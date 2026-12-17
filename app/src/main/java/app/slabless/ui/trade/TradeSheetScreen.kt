package app.slabless.ui.trade

import android.content.ActivityNotFoundException
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.TradeWantEntity
import app.slabless.data.trade.TradeLook
import app.slabless.data.trade.TradeOffer
import app.slabless.data.trade.TradeSize
import app.slabless.data.trade.TradeStyle
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.CardPicture
import app.slabless.ui.components.CardShape
import app.slabless.ui.components.ControlShape
import app.slabless.ui.scan.label

@Composable
fun TradeSheetScreen(onBack: () -> Unit, onFindCard: () -> Unit, viewModel: TradeSheetViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val sharing by viewModel.sharing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.shareIntents.collect { intent ->
            try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { /* no app to share to */ }
        }
    }
    TradeSheetContent(
        state = state,
        preview = preview?.let { remember(it) { it.picture.asImageBitmap() } },
        pictureCount = preview?.count ?: 0,
        sharing = sharing,
        onBack = onBack,
        onLook = viewModel::setLook,
        onQuantity = viewModel::setOfferQuantity,
        onRemoveOffer = viewModel::removeOffer,
        onRemoveWant = viewModel::removeWant,
        onAddOffers = viewModel::addOffers,
        onFindCard = onFindCard,
        onShare = viewModel::share,
    )
}

/**
 * The trade sheet editor (mockup approved Dec 2026): a preview of the picture, its style and size, title and note,
 * the "For trade" copies (−/+ how many) and "Looking for" cards, what goes on the picture, and Share.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TradeSheetContent(
    state: TradeSheetUi?,
    preview: ImageBitmap?,
    pictureCount: Int,
    sharing: Boolean,
    onBack: () -> Unit,
    onLook: (TradeLook) -> Unit,
    onQuantity: (Long, Int) -> Unit,
    onRemoveOffer: (Long) -> Unit,
    onRemoveWant: (String, String) -> Unit,
    onAddOffers: (List<Long>) -> Unit,
    onFindCard: () -> Unit,
    onShare: () -> Unit,
) {
    val colors = SlablessTheme.colors
    var picking by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Trade sheet") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
        bottomBar = {
            val empty = state?.sheet?.isEmpty != false
            Surface(color = colors.background) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Button(
                        onClick = onShare,
                        enabled = !empty && !sharing,
                        shape = ControlShape,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary, contentColor = colors.onPrimary,
                            disabledContainerColor = colors.surface, disabledContentColor = colors.mutedText,
                        ),
                    ) {
                        if (sharing) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = colors.onPrimary, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(if (pictureCount > 1) "Share $pictureCount pictures" else "Share picture")
                    }
                }
            }
        },
    ) { padding ->
        val ui = state ?: return@Scaffold
        val look = ui.look
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Preview(preview, pictureCount, look) }
            item { StyleSwatches(look.style) { onLook(look.copy(style = it)) } }
            item { SizeSwitch(look.size) { onLook(look.copy(size = it)) } }
            item {
                Field(look.title, "Title", placeholder = TradeLook.DEFAULT_TITLE) { onLook(look.copy(title = it.take(40))) }
            }
            item {
                Field(look.note, "Note (optional): where you are, how to reach you", placeholder = null) { onLook(look.copy(note = it.take(80))) }
            }

            item {
                SectionHead("For trade", ui.sheet.offers.sumOf { it.quantity }) {
                    OutlinedButton(onClick = { picking = true }, shape = ControlShape, border = BorderStroke(1.dp, colors.border)) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = colors.text, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("From collection", color = colors.text)
                    }
                }
            }
            items(ui.sheet.offers, key = { "o${it.card.itemId}" }) { OfferRow(it, onQuantity, onRemoveOffer) }
            item {
                Hint(
                    if (ui.sheet.offers.isEmpty()) "Nothing for trade yet. Add cards from your collection, or a whole binder at once, or long-press cards in Collection → Add to trade sheet."
                    else "Or add a whole binder, or pick cards in Collection (long-press) → Add to trade sheet.",
                )
            }

            item {
                SectionHead("Looking for", ui.sheet.wants.size) {
                    OutlinedButton(onClick = onFindCard, shape = ControlShape, border = BorderStroke(1.dp, colors.border)) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = colors.text, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Find a card", color = colors.text)
                    }
                }
            }
            items(ui.sheet.wants, key = { "w${it.cardId}/${it.variantId}" }) { WantRow(it, onRemoveWant) }
            item { Hint("Or tap “Looking for” on any card page, a set’s missing cards included.") }

            item {
                Text(
                    "On the picture", style = MaterialTheme.typography.titleMedium, color = colors.text,
                    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                )
            }
            item {
                SwitchRow("Card pictures", "Off: names and numbers only, a smaller picture", look.pictures) { onLook(look.copy(pictures = it)) }
            }
            item {
                SwitchRow("Prices", "Cardmarket trend price, with its date", look.prices) { onLook(look.copy(prices = it)) }
            }
        }
    }
    if (picking && state != null) {
        CollectionPicker(
            owned = state.owned,
            already = state.sheet.offers.map { it.card.itemId }.toSet(),
            onDismiss = { picking = false },
            onAdd = { ids -> onAddOffers(ids); picking = false },
        )
    }
}

@Composable
private fun Preview(preview: ImageBitmap?, count: Int, look: TradeLook) {
    val colors = SlablessTheme.colors
    val ratio = look.size.width.toFloat() / look.size.height
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.height(280.dp).aspectRatio(ratio).clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(look.style.stops.map { Color(it) }))
                .border(1.dp, colors.border, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (preview != null) {
                Image(preview, contentDescription = "Preview of the picture", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    "Add cards to see the picture", style = MaterialTheme.typography.bodySmall, color = Color.White,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (count > 1) {
            Text(
                "First of $count pictures: more cards than fit on one",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun StyleSwatches(selected: TradeStyle, onPick: (TradeStyle) -> Unit) {
    val colors = SlablessTheme.colors
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TradeStyle.entries.forEach { style ->
            val on = style == selected
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onPick(style) })
                    .semantics { contentDescription = "${style.label} colours" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(if (on) 44.dp else 36.dp)
                        .then(if (on) Modifier.border(2.dp, colors.accent, CircleShape).padding(4.dp) else Modifier)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(style.stops.map { Color(it) })),
                )
            }
        }
    }
}

@Composable
private fun SizeSwitch(size: TradeSize, onPick: (TradeSize) -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().border(1.dp, colors.border, ControlShape).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        TradeSize.entries.forEach { option ->
            val on = option == size
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (on) colors.primary else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onPick(option) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(option.label, style = MaterialTheme.typography.labelLarge, color = if (on) colors.onPrimary else colors.text)
            }
        }
    }
}

@Composable
private fun Field(value: String, label: String, placeholder: String?, onChange: (String) -> Unit) {
    val colors = SlablessTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        shape = ControlShape,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = colors.text, unfocusedTextColor = colors.text,
            focusedBorderColor = colors.accent, unfocusedBorderColor = colors.border,
            focusedLabelColor = colors.accentText, unfocusedLabelColor = colors.mutedText,
            focusedPlaceholderColor = colors.mutedText, unfocusedPlaceholderColor = colors.mutedText,
            cursorColor = colors.accent,
        ),
    )
}

@Composable
private fun SectionHead(title: String, count: Int, action: @Composable () -> Unit) {
    val colors = SlablessTheme.colors
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.semantics { heading() })
            Text("$count ${if (count == 1) "card" else "cards"}", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
        action()
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = SlablessTheme.colors.mutedText)
}

@Composable
private fun OfferRow(offer: TradeOffer, onQuantity: (Long, Int) -> Unit, onRemove: (Long) -> Unit) {
    val colors = SlablessTheme.colors
    val card = offer.card
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            CardPicture(card.imageUrl, RoundedCornerShape(4.dp), Modifier.width(40.dp).aspectRatio(63f / 88f))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(card.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(card.setCode, card.displayNumber).joinToString(" "),
                    style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText,
                )
                Text(
                    listOfNotNull(card.variantLabel, card.condition.label, card.language.takeIf { it.chip != null }?.label).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (card.quantity > 1) {
                IconButton(onClick = { onQuantity(card.itemId, offer.quantity - 1) }, enabled = offer.quantity > 1) {
                    Text("−", style = MaterialTheme.typography.titleMedium, color = if (offer.quantity > 1) colors.text else colors.mutedText)
                }
                Text(
                    "${offer.quantity} of ${card.quantity}", style = MaterialTheme.typography.bodySmall.mono(), color = colors.text,
                    modifier = Modifier.semantics { stateDescription = "${offer.quantity} of ${card.quantity} copies offered" },
                )
                IconButton(onClick = { onQuantity(card.itemId, offer.quantity + 1) }, enabled = offer.quantity < card.quantity) {
                    Icon(Icons.Filled.Add, contentDescription = "One more of ${card.name}", tint = if (offer.quantity < card.quantity) colors.text else colors.mutedText)
                }
            }
            IconButton(onClick = { onRemove(card.itemId) }) {
                Icon(Icons.Filled.Close, contentDescription = "Take ${card.name} off the sheet", tint = colors.mutedText)
            }
        }
        HorizontalDivider(color = colors.border)
    }
}

@Composable
private fun WantRow(want: TradeWantEntity, onRemove: (String, String) -> Unit) {
    val colors = SlablessTheme.colors
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            CardPicture(want.picture, RoundedCornerShape(4.dp), Modifier.width(40.dp).aspectRatio(63f / 88f))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(want.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(want.setCode, want.number).joinToString(" "), style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText)
                Text(want.variantLabel ?: "Any version", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            IconButton(onClick = { onRemove(want.cardId, want.variantId) }) {
                Icon(Icons.Filled.Close, contentDescription = "Take ${want.name} off the list", tint = colors.mutedText)
            }
        }
        HorizontalDivider(color = colors.border)
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.text)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
        Switch(
            checked = on, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = colors.primary, checkedThumbColor = colors.onPrimary),
        )
    }
}

/** "From collection": the copies not yet on the sheet, filtered by binder, ticked and added together. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionPicker(owned: List<OwnedCard>, already: Set<Long>, onDismiss: () -> Unit, onAdd: (List<Long>) -> Unit) {
    val colors = SlablessTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var binder by remember { mutableStateOf<Long?>(ALL) }
    var ticked by remember { mutableStateOf(emptySet<Long>()) }
    var query by remember { mutableStateOf("") }
    val available = owned.filter { it.itemId !in already }.sortedBy { it.name.lowercase() }
    val binders = available.map { it.binderId to (it.binderName ?: "Unsorted") }.distinct().sortedBy { it.second.lowercase() }
    val inBinder = available.filter { binder == ALL || it.binderId == binder }
    val shown = PickerSearch.filter(inBinder, query)
    val searching = query.isNotBlank()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = colors.background) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("From collection", style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() })
            if (available.isEmpty()) {
                Text("Every card you own is on the sheet already.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, modifier = Modifier.padding(vertical = 24.dp))
                return@Column
            }
            // search (approved mockup): filters as you type; ticked cards stay ticked when they're filtered out
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Name, set code or number") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
                },
                shape = ControlShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                    focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
                    focusedBorderColor = colors.mutedText, unfocusedBorderColor = colors.border,
                    focusedLeadingIconColor = colors.text, unfocusedLeadingIconColor = colors.text,
                    focusedTrailingIconColor = colors.mutedText, unfocusedTrailingIconColor = colors.mutedText,
                    focusedPlaceholderColor = colors.mutedText, unfocusedPlaceholderColor = colors.mutedText,
                    cursorColor = colors.text,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).semantics { contentDescription = "Search your cards" },
            )
            if (binders.size > 1) {
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    item { PickerChip("All", binder == ALL) { binder = ALL } }
                    items(binders) { (id, name) -> PickerChip(name, binder == id) { binder = id } }
                }
            }
            val allShownTicked = shown.isNotEmpty() && shown.all { it.itemId in ticked }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        searching -> "${shown.size} of ${inBinder.size} match"
                        binder == ALL -> "${shown.size} to pick from"
                        else -> "${shown.size} in this binder"
                    },
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (shown.isNotEmpty()) {
                    androidx.compose.material3.TextButton(onClick = {
                        ticked = if (allShownTicked) ticked - shown.map { it.itemId }.toSet() else ticked + shown.map { it.itemId }
                    }) {
                        Text(
                            when {
                                allShownTicked -> "Clear"
                                searching -> "Tick these ${shown.size}"
                                binder == ALL -> "Tick all"
                                else -> "Tick the whole binder"
                            },
                            color = colors.accentText,
                        )
                    }
                }
            }
            if (shown.isEmpty()) {
                Text(
                    "No cards match “${query.trim()}”." + if (ticked.isNotEmpty()) " Ticked cards stay ticked." else "",
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 460.dp)) {
                items(shown, key = { it.itemId }) { card ->
                    val on = card.itemId in ticked
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(value = on, role = Role.Checkbox, onValueChange = { ticked = if (it) ticked + card.itemId else ticked - card.itemId })
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = colors.primary, checkmarkColor = colors.onPrimary, uncheckedColor = colors.mutedText))
                        Spacer(Modifier.width(12.dp))
                        CardPicture(card.imageUrl, RoundedCornerShape(4.dp), Modifier.width(32.dp).aspectRatio(63f / 88f))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(card.name, style = MaterialTheme.typography.bodyMedium, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(card.setCode, card.displayNumber, card.variantLabel, card.condition.label, card.language.takeIf { it.chip != null }?.label).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (card.quantity > 1) Text("×${card.quantity}", style = MaterialTheme.typography.bodySmall.mono(), color = colors.text)
                    }
                }
            }
            Button(
                onClick = { onAdd(ticked.toList()) },
                enabled = ticked.isNotEmpty(),
                shape = ControlShape,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary, contentColor = colors.onPrimary,
                    disabledContainerColor = colors.surface, disabledContentColor = colors.mutedText,
                ),
            ) {
                val hidden = ticked.count { id -> shown.none { it.itemId == id } }
                Text(
                    when {
                        ticked.isEmpty() -> "Tick cards to add"
                        hidden > 0 -> "Add ${ticked.size} to the sheet ($hidden not shown)"
                        else -> "Add ${ticked.size} to the sheet"
                    },
                )
            }
        }
    }
}

@Composable
private fun PickerChip(label: String, on: Boolean, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    FilterChip(
        selected = on, onClick = onClick, label = { Text(label) }, shape = ControlShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent, labelColor = colors.text,
            selectedContainerColor = colors.surface, selectedLabelColor = colors.text,
        ),
        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = on, borderColor = colors.border, selectedBorderColor = colors.accent),
    )
}

/** Binder filter "All" (null is Unsorted). */
private const val ALL = Long.MIN_VALUE
