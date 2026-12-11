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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.platform.LocalContext
import app.slabless.ui.updates.UpdateBanner
import app.slabless.ui.updates.UpdatesViewModel
import app.slabless.ui.updates.WhatsNewSheet
import app.slabless.ui.updates.openPlayStore
import app.slabless.theme.PreviewPalettes
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.SearchBox
import app.slabless.ui.components.SlablessLogo
import app.slabless.ui.components.formatMoney
import app.slabless.ui.components.formatMoneyChange
import app.slabless.ui.components.formatUpdated
import androidx.compose.runtime.getValue
import app.slabless.ui.components.NewMark
import app.slabless.ui.components.GradeSlab
import app.slabless.theme.mono
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import app.slabless.ui.components.ControlShape
import app.slabless.ui.value.ValueLine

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
    onOpenValue: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
    updates: UpdatesViewModel = hiltViewModel(),
) {
    // collectAsStateWithLifecycle stops collecting while the app is in the background.
    val state by viewModel.state.collectAsStateWithLifecycle()
    val updateAvailable by updates.updateAvailable.collectAsStateWithLifecycle()
    val news by updates.news.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(updates) {
        updates.check()
        onPauseOrDispose {}
    }
    state?.let {
        HomeContent(it, onSearch, onScan, onPreGrade, onSeeAll, onOpenGrades, onOpenCard, onOpenPreGrade, onOpenValue) {
            if (updateAvailable) UpdateBanner(onUpdate = { openPlayStore(context) }, onLater = updates::later)
        }
    }
    if (news.isNotEmpty()) WhatsNewSheet(news, onDismiss = updates::newsSeen)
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
    onOpenValue: () -> Unit = {},
    banner: @Composable () -> Unit = {},
) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SlablessLogo()
        banner()
        SearchBox(onClick = onSearch)
        ValueCard(state.summary, onOpenValue)
        ActionButtons(onScan, onPreGrade)
        if (state.recentlyAdded.isEmpty()) EmptyCollectionHint() else RecentlyAdded(state.recentlyAdded, onSeeAll, onOpenCard)
        state.lastPreGrade?.let { grade -> LastPreGrade(grade, onSeeAll = onOpenGrades, onOpen = { onOpenPreGrade(grade.id, grade.inProgress) }) }
        // room for the floating bar, so the last card can scroll fully above it
        Spacer(Modifier.padding(bottom = app.slabless.ui.components.LocalBottomBarSpace.current).padding(4.dp))
    }
}

@Composable
private fun ValueCard(summary: SummaryUi, onOpen: () -> Unit) {
    val colors = SlablessTheme.colors
    // No box around it: the figure itself is the block. Tapping it opens the Collection value page.
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = "Open the value chart", role = androidx.compose.ui.semantics.Role.Button, onClick = onOpen)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Collection value", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        Text(
            formatMoney(summary.totalValueCents, summary.currency),
            style = MaterialTheme.typography.headlineLarge.mono().copy(fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 44.sp),
            color = colors.text,
        )
        summary.weeklyChangeCents?.let { change ->
            Text(
                "${formatMoneyChange(change, summary.currency)} vs last week",
                style = MaterialTheme.typography.bodyMedium,
                color = if (change >= 0) colors.successText else colors.warningText,
            )
        }
        if (summary.valueLine.size > 1) {
            // a 30-day sparkline (decoration: the change above says it in words)
            ValueLine(summary.valueLine, Modifier.fillMaxWidth().height(64.dp).padding(top = 6.dp), area = true)
            Row(Modifier.fillMaxWidth()) {
                Text("30 days ago", style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.weight(1f))
                Text("today", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
        }
        Text("${summary.cardCount} cards · ${summary.setCount} sets", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        Text(
            "Prices from Cardmarket" + (summary.pricesUpdatedAt?.let { " · updated ${formatUpdated(it)}" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = colors.mutedText,
        )
    }
}

@Composable
private fun ActionButtons(onScan: () -> Unit, onPreGrade: () -> Unit) {
    val colors = SlablessTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            shape = ControlShape,
            onClick = onScan,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { ButtonLabel(SlablessIcons.Camera, "Scan a card") }
        OutlinedButton(
            shape = ControlShape,
            onClick = onPreGrade,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.border),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.text),
        ) { ButtonLabel(SlablessIcons.Tilt, "Pre-grade") }
    }
}

@Composable
private fun ButtonLabel(icon: ImageVector, text: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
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
            TextButton(onClick = onAction) { Text(action, color = SlablessTheme.colors.mutedText) }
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
    val figures = MaterialTheme.typography.bodySmall.mono()
    // The card picture is the box; no frame around it.
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // standard trading card proportions
        CardPicture(card.imageUrl, RoundedCornerShape(6.dp), Modifier.fillMaxWidth().aspectRatio(63f / 88f))
        Spacer(Modifier.height(4.dp))
        Text(
            card.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            "${card.setCode} ${card.number}".trim(), style = figures, color = colors.mutedText,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(card.priceCents?.let { formatMoney(it, card.currency) } ?: "No price", style = figures, color = colors.text)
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
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(grade.label, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                        if (grade.isNew) {
                            Spacer(Modifier.width(8.dp))
                            NewMark()
                        }
                    }
                    grade.centering?.let { Text("Centering $it", style = MaterialTheme.typography.bodyMedium, color = colors.text) }
                    grade.flaggedIssue?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
                    grade.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
                }
                Spacer(Modifier.width(12.dp))
                GradeSlab(
                    grade.gradeRange,
                    Modifier.semantics {
                        contentDescription = if (grade.ringFraction > 0f) "Estimated grade ${grade.gradeRange}" else grade.label
                    },
                    highlighted = !grade.inProgress,
                )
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
