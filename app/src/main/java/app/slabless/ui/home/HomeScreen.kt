package app.slabless.ui.home

import app.slabless.ui.components.CardPicture
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.theme.PreviewPalettes
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.GradeRing
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.SearchBox
import app.slabless.ui.components.SlablessLogo
import app.slabless.ui.components.formatMoney
import app.slabless.ui.components.formatMoneyChange
import app.slabless.ui.components.formatUpdated
import androidx.compose.runtime.getValue

/** Stateful entry point: gets its ViewModel from Hilt and passes plain state down. */
@Composable
fun HomeScreen(
    onSearch: () -> Unit,
    onScan: () -> Unit,
    onPreGrade: () -> Unit,
    onSeeAll: () -> Unit,
    onOpenGrades: () -> Unit,
    onOpenCard: (String) -> Unit,
    onOpenPreGrade: (id: Long, inProgress: Boolean) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    // collectAsStateWithLifecycle stops collecting while the app is in the background.
    val state by viewModel.state.collectAsStateWithLifecycle()
    state?.let { HomeContent(it, onSearch, onScan, onPreGrade, onSeeAll, onOpenGrades, onOpenCard, onOpenPreGrade) }
}

/** Stateless UI: easy to preview and test because it only takes data and callbacks. */
@Composable
fun HomeContent(
    state: HomeUiState,
    onSearch: () -> Unit = {},
    onScan: () -> Unit = {},
    onPreGrade: () -> Unit = {},
    onSeeAll: () -> Unit = {},
    onOpenGrades: () -> Unit = {},
    onOpenCard: (String) -> Unit = {},
    onOpenPreGrade: (id: Long, inProgress: Boolean) -> Unit = { _, _ -> },
) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SlablessLogo()
        SearchBox(onClick = onSearch)
        ValueCard(state.summary)
        ActionButtons(onScan, onPreGrade)
        if (state.recentlyAdded.isEmpty()) EmptyCollectionHint() else RecentlyAdded(state.recentlyAdded, onSeeAll, onOpenCard)
        state.lastPreGrade?.let { grade -> LastPreGrade(grade, onSeeAll = onOpenGrades, onOpen = { onOpenPreGrade(grade.id, grade.inProgress) }) }
        Spacer(Modifier.padding(4.dp))
    }
}

@Composable
private fun ValueCard(summary: SummaryUi) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Collection value", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
            Text(
                formatMoney(summary.totalValueCents, summary.currency),
                style = MaterialTheme.typography.headlineLarge,
                color = colors.text,
            )
            summary.weeklyChangeCents?.let { change ->
                val up = change >= 0
                Text(
                    "${formatMoneyChange(change, summary.currency)} this week",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (up) colors.successText else colors.warningText,
                )
            }
            Spacer(Modifier.padding(4.dp))
            Text(
                "${summary.cardCount} cards · ${summary.setCount} sets",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.text,
            )
            Text(
                "Prices from Cardmarket" + (summary.pricesUpdatedAt?.let { " · updated ${formatUpdated(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText,
            )
        }
    }
}

@Composable
private fun ActionButtons(onScan: () -> Unit, onPreGrade: () -> Unit) {
    val colors = SlablessTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = onScan,
            modifier = Modifier.weight(1f).heightIn(min = 72.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { ButtonLabel(SlablessIcons.Camera, "Scan a card") }
        OutlinedButton(
            onClick = onPreGrade,
            modifier = Modifier.weight(1f).heightIn(min = 72.dp),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.border),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.text),
        ) { ButtonLabel(SlablessIcons.Tilt, "Pre-grade") }
    }
}

@Composable
private fun ButtonLabel(icon: ImageVector, text: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun SectionHeader(title: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = SlablessTheme.colors.text,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (action != null) {
            TextButton(onClick = onAction) { Text(action, color = SlablessTheme.colors.accentText) }
        }
    }
}

@Composable
private fun RecentlyAdded(cards: List<RecentCardUi>, onSeeAll: () -> Unit, onOpen: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Recently added", "See all", onSeeAll)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            cards.take(3).forEach { card ->
                RecentCard(card, Modifier.weight(1f), onClick = card.cardId?.let { id -> { onOpen(id) } })
            }
            repeat(3 - cards.size.coerceAtMost(3)) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun RecentCard(card: RecentCardUi, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val colors = SlablessTheme.colors
    SlablessCard(modifier, onClick = onClick) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // standard trading card proportions
            CardPicture(card.imageUrl, RoundedCornerShape(8.dp), Modifier.fillMaxWidth().aspectRatio(63f / 88f))
            Spacer(Modifier.padding(2.dp))
            Text(
                card.name, style = MaterialTheme.typography.bodyMedium, color = colors.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${card.setCode} ${card.number}".trim(), style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                card.priceCents?.let { formatMoney(it, card.currency) } ?: "No price",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accentText,
            )
        }
    }
}

@Composable
private fun EmptyCollectionHint() {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Start your collection", style = MaterialTheme.typography.titleMedium, color = colors.text)
            Text(
                "Tap \"Scan a card\" and point your camera at a card. Slabless reads its number and finds it for you.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.mutedText,
            )
        }
    }
}

@Composable
private fun LastPreGrade(grade: PreGradeUi, onSeeAll: () -> Unit, onOpen: () -> Unit) {
    val colors = SlablessTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Last pre-grade", "See all", onSeeAll)
        SlablessCard(Modifier.fillMaxWidth(), onClick = onOpen) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GradeRing(
                    grade.gradeRange, grade.ringFraction,
                    Modifier.semantics {
                        contentDescription = if (grade.ringFraction > 0f) "Estimated grade ${grade.gradeRange}" else grade.label
                    },
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(grade.label, style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                        if (grade.isNew) {
                            Spacer(Modifier.width(8.dp))
                            Surface(shape = RoundedCornerShape(8.dp), color = colors.primary) {
                                Text(
                                    "NEW", style = MaterialTheme.typography.labelSmall, color = colors.onPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    grade.centering?.let { Text("Centering $it", style = MaterialTheme.typography.bodyMedium, color = colors.text) }
                    grade.flaggedIssue?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = "Issue", tint = colors.warning, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.warningText)
                        }
                    }
                    grade.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
                }
            }
        }
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun HomeLightPreview() {
    SlablessTheme(PreviewPalettes.ClassicLight) {
        Box(Modifier.background(SlablessTheme.colors.background)) { HomeContent(PlaceholderHomeData.state) }
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun HomeDarkPreview() {
    SlablessTheme(PreviewPalettes.ClassicDark) {
        Box(Modifier.background(SlablessTheme.colors.background)) { HomeContent(PlaceholderHomeData.state) }
    }
}
