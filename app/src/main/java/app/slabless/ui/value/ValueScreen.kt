package app.slabless.ui.value

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slabless.data.value.ValueHistoryRepository
import app.slabless.data.value.ValueMove
import app.slabless.data.value.ValueSeries
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.CardPicture
import app.slabless.ui.components.ControlShape
import app.slabless.ui.components.formatMoney
import app.slabless.ui.components.formatMoneyChange
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The periods on the Collection value page. */
enum class ValuePeriod(val days: Int, val label: String) { D30(30, "30 days"), D90(90, "90 days"), Y1(365, "1 year") }

data class ValueUi(val period: ValuePeriod, val series: ValueSeries)

@HiltViewModel
class ValueViewModel @Inject constructor(repository: ValueHistoryRepository) : ViewModel() {
    private val period = MutableStateFlow(ValuePeriod.D30)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ValueUi?> = period.flatMapLatest { p -> repository.observe(p.days).map { ValueUi(p, it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPeriod(p: ValuePeriod) {
        period.value = p
    }
}

@Composable
fun ValueScreen(onBack: () -> Unit, onOpenCard: (String) -> Unit, viewModel: ValueViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ValueContent(state, onBack, onOpenCard, viewModel::setPeriod)
}

private val shortDate = DateTimeFormatter.ofPattern("d MMM")
private val longDate = DateTimeFormatter.ofPattern("d MMM yyyy")

/** "2 Nov", or "2 Dec 2025" when not this year (relative to [today]). */
internal fun dayText(day: Long, today: Long): String {
    val date = LocalDate.ofEpochDay(day)
    return date.format(if (date.year == LocalDate.ofEpochDay(today).year) shortDate else longDate)
}

/** "+€88.10 (+3.9%) in 30 days", or "… since 18 Oct" when tracking started inside the period. */
internal fun changeText(series: ValueSeries, period: ValuePeriod): String {
    val pct = if (series.start > 0) {
        val p = series.change * 1000 / series.start / 10.0
        " (${if (series.change >= 0) "+" else "−"}${"%.1f".format(abs(p))}%)"
    } else {
        ""
    }
    val since = if (series.partial) "since ${dayText(series.trackedSince!!, series.toDay)}" else "in ${period.label}"
    return formatMoneyChange(series.change, "EUR") + pct + " " + since
}

/**
 * The Collection value page (approved mockup): the value, its change over 30 days / 90 days / 1 year, a line with high
 * and low (dashed where tracking started), the cards that moved most per copy, and how it's worked out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ValueContent(state: ValueUi?, onBack: () -> Unit, onOpenCard: (String) -> Unit, onPeriod: (ValuePeriod) -> Unit) {
    val colors = SlablessTheme.colors
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Collection value") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        val ui = state ?: return@Scaffold
        val s = ui.series
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column {
                Text(
                    formatMoney(s.end, "EUR"),
                    style = MaterialTheme.typography.headlineLarge.mono().copy(fontWeight = FontWeight.Medium, fontSize = 34.sp, lineHeight = 42.sp),
                    color = colors.text,
                )
                if (s.hasLine) {
                    Text(changeText(s, ui.period), style = MaterialTheme.typography.bodyMedium, color = if (s.change >= 0) colors.successText else colors.warningText)
                }
            }
            PeriodSwitch(ui.period, onPeriod)
            if (s.hasLine) {
                Chart(s)
            } else {
                Text(
                    "The line builds up as prices are refreshed each day. Come back in a day or two.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
            if (s.moves.isNotEmpty()) {
                Column {
                    Text("Biggest moves", style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.semantics { heading() })
                    Text(
                        if (s.partial) "Since ${dayText(s.trackedSince!!, s.toDay)}, per copy" else "In the last ${ui.period.label}, per copy",
                        style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                    )
                    s.moves.forEach { MoveRow(it, onOpenCard) }
                }
            }
            Text(
                "How it’s worked out: the cards you own today at each day’s Cardmarket price (each version at its own price). " +
                    "Adding or removing cards doesn’t make the line jump; it shows how the market moved for what you have.",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
    }
}

@Composable
private fun PeriodSwitch(period: ValuePeriod, onPeriod: (ValuePeriod) -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().border(1.dp, colors.border, ControlShape).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ValuePeriod.entries.forEach { option ->
            val on = option == period
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (on) colors.primary else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onPeriod(option) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(option.label, style = MaterialTheme.typography.labelLarge, color = if (on) colors.onPrimary else colors.mutedText)
            }
        }
    }
}

@Composable
private fun Chart(s: ValueSeries) {
    val colors = SlablessTheme.colors
    val from = dayText(s.fromDay, s.toDay)
    val description = "Collection value from ${formatMoney(s.start, "EUR")} on $from to ${formatMoney(s.end, "EUR")} today. " +
        "High ${formatMoney(s.high, "EUR")}, low ${formatMoney(s.low, "EUR")}."
    Column(Modifier.clearAndSetSemantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("High ${formatMoney(s.high, "EUR")}", style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText, modifier = Modifier.weight(1f))
            Text("Low ${formatMoney(s.low, "EUR")}", style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText)
        }
        ValueLine(
            s.values, Modifier.fillMaxWidth().height(160.dp), baseline = true,
            markIndex = if (s.partial) (s.trackedSince!! - s.fromDay).toInt() else null,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(from, style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.weight(1f))
            Text("today", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
        if (s.partial) {
            Text(
                "Prices tracked since ${dayText(s.trackedSince!!, s.toDay)} (when you added your first cards). " +
                    "Before that the line holds each card’s first price.",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
    }
}

@Composable
private fun MoveRow(move: ValueMove, onOpenCard: (String) -> Unit) {
    val colors = SlablessTheme.colors
    val number = listOfNotNull(move.setCode, move.displayNumber).joinToString(" ")
    val description = "${move.name}, $number${move.variantLabel?.let { ", $it" } ?: ""}" +
        (if (move.copies > 1) ", ${move.copies} copies" else "") +
        ", ${if (move.deltaPerCopyCents > 0) "up" else "down"} ${formatMoney(abs(move.deltaPerCopyCents), "EUR")} per copy, now ${formatMoney(move.nowPerCopyCents, "EUR")}"
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Open the card") { onOpenCard(move.cardId) }
                .heightIn(min = 64.dp).padding(vertical = 10.dp)
                .clearAndSetSemantics { contentDescription = description; role = Role.Button },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CardPicture(move.picture, RoundedCornerShape(4.dp), Modifier.width(36.dp).aspectRatio(63f / 88f))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(move.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    number + (move.variantLabel?.let { " · $it" } ?: "") + (if (move.copies > 1) " · ×${move.copies}" else ""),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatMoneyChange(move.deltaPerCopyCents, "EUR"), style = MaterialTheme.typography.bodyMedium.mono().copy(fontWeight = FontWeight.Medium),
                    color = if (move.deltaPerCopyCents > 0) colors.successText else colors.warningText,
                )
                Text(formatMoney(move.nowPerCopyCents, "EUR"), style = MaterialTheme.typography.bodySmall.mono(), color = colors.mutedText)
            }
        }
        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
    }
}
