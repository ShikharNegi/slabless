package app.slabless.ui.sets

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.cards.ReprintPictures
import app.slabless.data.sets.SetPageModel
import app.slabless.data.sets.SetProgressRepository
import app.slabless.data.sets.SetTile
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.CardPicture
import app.slabless.ui.components.ControlShape
import app.slabless.ui.components.formatMoney
import app.slabless.ui.navigation.SetPageRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** All / Have / Missing on a set's page. */
enum class SetShow { ALL, HAVE, MISSING }

@HiltViewModel
class SetPageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: SetProgressRepository,
    private val reprintPictures: ReprintPictures,
) : ViewModel() {
    private val setId = savedStateHandle.toRoute<SetPageRoute>().setId

    val page: StateFlow<SetPageModel?> = repository.observePage(setId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _load = MutableStateFlow<SetProgressRepository.ListLoad?>(null)
    /** How loading the card list went (null while loading). */
    val load: StateFlow<SetProgressRepository.ListLoad?> = _load.asStateFlow()

    init {
        viewModelScope.launch {
            _load.value = repository.ensureCards(setId)
            // a Classic Collection set: its reprints with no picture borrow their original's (looked up once)
            reprintPictures.resolveSet(setId)
            // a set with its own Classic Collection shows it at the end of its page
            repository.classicOf(setId)?.let { classic ->
                repository.ensureCards(classic.id)
                reprintPictures.resolveSet(classic.id)
            }
        }
    }
}

@Composable
fun SetPageScreen(onBack: () -> Unit, onOpenCard: (String) -> Unit, viewModel: SetPageViewModel = hiltViewModel()) {
    val page by viewModel.page.collectAsStateWithLifecycle()
    val load by viewModel.load.collectAsStateWithLifecycle()
    SetPageContent(page, load, onBack, onOpenCard)
}

/**
 * A set's page (approved mockup): name, code, series and release date; a progress card (count, value, bar, what's left);
 * All / Have / Missing; then every card by number, yours in full colour (×N when more than one), missing ones faded
 * with a dashed outline. Tap any card for its page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetPageContent(page: SetPageModel?, load: SetProgressRepository.ListLoad?, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val colors = SlablessTheme.colors
    var show by rememberSaveable { mutableStateOf(SetShow.ALL) }
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Set") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        if (page == null) return@Scaffold
        fun List<SetTile>.shown() = filter {
            when (show) {
                SetShow.ALL -> true
                SetShow.HAVE -> it.owned > 0
                SetShow.MISSING -> it.owned == 0
            }
        }
        val tiles = page.tiles.shown()
        val classic = page.classic?.takeIf { it.tiles.isNotEmpty() }
        val classicTiles = classic?.tiles?.shown().orEmpty()
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Header(page) }
            item(span = { GridItemSpan(maxLineSpan) }) { ProgressCard(page) }
            if (page.tiles.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { ShowSwitch(page, show) { show = it } }
            }
            items(tiles, key = { it.cardId ?: "slot-${it.label}" }) { tile -> Tile(tile, onOpenCard) }
            if (classic != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { ClassicHeader(classic) }
                items(classicTiles, key = { it.cardId ?: "classic-slot-${it.label}" }) { tile -> Tile(tile, onOpenCard) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    when {
                        page.listKnown -> "Card list from TCGdex, saved on your phone once loaded"
                        load == null -> "Loading the set’s card list…"
                        load == SetProgressRepository.ListLoad.OFFLINE ->
                            "You’re offline: the card list loads next time. Numbers with no card yet show as empty slots."
                        else -> "The card list couldn’t be loaded. Numbers with no card yet show as empty slots."
                    },
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** The set's own Classic Collection, after its cards: its name and how many of it you have. */
@Composable
private fun ClassicHeader(classic: SetPageModel) {
    val colors = SlablessTheme.colors
    Column(Modifier.padding(top = 16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                classic.name, style = MaterialTheme.typography.titleMedium, color = colors.text,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            classic.printedTotal?.let {
                Text("${classic.owned} / $it", style = MaterialTheme.typography.bodyMedium.mono(), color = colors.mutedText)
            }
        }
        Text(
            "Reprints in the same packs, numbered on their own",
            style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
        )
    }
}

@Composable
private fun Header(page: SetPageModel) {
    val colors = SlablessTheme.colors
    Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        Text(page.name, style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
        val parts = listOfNotNull(page.serieName, releaseText(page.releaseDate)?.let { "released $it" })
        Text(
            buildAnnotatedString {
                page.code?.let { withStyle(SpanStyle(fontFamily = MaterialTheme.typography.bodyMedium.mono().fontFamily)) { append(it) } }
                parts.forEach { append(if (length > 0) " · " else ""); append(it) }
            },
            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
        )
    }
}

/** "17% · 163 to go, plus 2 of the 33 numbered above 197 (shown with *)", and the variants of that sentence. */
internal fun progressText(page: SetPageModel): String {
    if (!page.hasTotal) return "${page.owned} ${if (page.owned == 1) "card" else "cards"} · promos have no printed total"
    val total = page.printedTotal!!
    val head = if (page.complete) "Complete" else "${page.percent}% · ${total - page.owned} to go"
    val extra = when {
        page.extraInList != null && page.extraInList > 0 -> ", plus ${page.extraOwned} of the ${page.extraInList} numbered above $total (shown with *)"
        page.extraOwned > 0 -> ", plus ${page.extraOwned} numbered above $total (shown with *)"
        else -> ""
    }
    return head + extra
}

@Composable
private fun ProgressCard(page: SetPageModel) {
    val colors = SlablessTheme.colors
    Surface(shape = RoundedCornerShape(12.dp), color = colors.surface, border = BorderStroke(1.dp, colors.border.copy(alpha = 0.5f))) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("You have", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                    Text(
                        buildAnnotatedString {
                            append("${page.owned}")
                            if (page.hasTotal) withStyle(SpanStyle(color = colors.mutedText, fontSize = 20.sp)) { append(" / ${page.printedTotal}") }
                        },
                        style = MaterialTheme.typography.headlineMedium.mono().copy(fontWeight = FontWeight.Medium, fontSize = 28.sp),
                        color = colors.text,
                    )
                }
                if (page.valueEurCents > 0) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Yours are worth", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                        Text(
                            formatMoney(page.valueEurCents, "EUR"),
                            style = MaterialTheme.typography.titleMedium.mono().copy(fontWeight = FontWeight.Medium), color = colors.text,
                        )
                    }
                }
            }
            if (page.hasTotal) ProgressBar((page.owned.toFloat() / page.printedTotal!!).coerceAtMost(1f), page.complete, 8.dp)
            Text(progressText(page), style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        }
    }
}

@Composable
private fun ShowSwitch(page: SetPageModel, show: SetShow, onShow: (SetShow) -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().border(1.dp, colors.border, ControlShape).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf(
            SetShow.ALL to "All ${page.tiles.size + (page.classic?.tiles?.size ?: 0)}",
            SetShow.HAVE to "Have ${page.haveCount + (page.classic?.haveCount ?: 0)}",
            SetShow.MISSING to "Missing ${page.missingCount + (page.classic?.missingCount ?: 0)}",
        ).forEach { (option, label) ->
            val on = show == option
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (on) colors.border else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onShow(option) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) colors.text else colors.mutedText)
            }
        }
    }
}

@Composable
private fun Tile(tile: SetTile, onOpenCard: (String) -> Unit) {
    val colors = SlablessTheme.colors
    val have = tile.owned > 0
    val description = buildString {
        append(tile.label.removeSuffix("*"))
        tile.name?.let { append(", $it") }
        if (!tile.inSet) append(", above the printed total")
        append(if (have) ", you have ${tile.owned}" else ", missing")
    }
    Column(
        Modifier.clip(RoundedCornerShape(6.dp))
            .then(if (tile.cardId != null) Modifier.clickable(onClickLabel = "Open the card") { onOpenCard(tile.cardId) } else Modifier)
            .clearAndSetSemantics { contentDescription = description; if (tile.cardId != null) role = Role.Button },
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(63f / 88f)) {
            if (have) {
                CardPicture(tile.picture, RoundedCornerShape(5.dp), Modifier.fillMaxSize())
            } else {
                // missing: faded picture inside a dashed outline (an empty slot when the list isn't loaded)
                val dash = colors.mutedText
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        drawRoundRect(
                            dash.copy(alpha = 0.6f), cornerRadius = CornerRadius(5.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                        )
                    }.padding(2.dp),
                ) {
                    if (tile.picture != null) {
                        CardPicture(tile.picture, RoundedCornerShape(3.dp), Modifier.fillMaxSize().alpha(0.32f))
                    } else {
                        Spacer(Modifier.fillMaxSize())
                    }
                }
            }
            if (tile.owned > 1) {
                Text(
                    "×${tile.owned}", style = MaterialTheme.typography.labelSmall.mono().copy(fontWeight = FontWeight.SemiBold), color = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp)
                        .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            tile.label, style = MaterialTheme.typography.labelSmall.mono(), color = if (have) colors.text else colors.mutedText,
            textAlign = TextAlign.Center, maxLines = 1,
        )
    }
}
