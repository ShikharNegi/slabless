package app.slabless.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.RememberedSpotsRepository
import app.slabless.grading.CardGeometry
import app.slabless.grading.RememberedSpot
import app.slabless.grading.RememberedSpots
import app.slabless.grading.ReportContent
import app.slabless.grading.SurfaceMark
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.ControlShape
import app.slabless.ui.components.SlablessCard
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class RememberedSpotsViewModel @Inject constructor(private val repository: RememberedSpotsRepository) : ViewModel() {
    val spots: StateFlow<List<RememberedSpot>?> = repository.spots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun forget(spot: RememberedSpot) { viewModelScope.launch { repository.forget(spot) } }
    fun forgetAll() { viewModelScope.launch { repository.forgetAll() } }
}

/** Settings → Your data → Remembered spots (mockup approved Dec 2026): the back spots called Not a flaw, with Forget. */
@Composable
fun RememberedSpotsScreen(onBack: () -> Unit, viewModel: RememberedSpotsViewModel = hiltViewModel()) {
    val spots by viewModel.spots.collectAsStateWithLifecycle()
    spots?.let { RememberedSpotsContent(it, onBack, viewModel::forget, viewModel::forgetAll) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RememberedSpotsContent(spots: List<RememberedSpot>, onBack: () -> Unit, onForget: (RememberedSpot) -> Unit, onForgetAll: () -> Unit) {
    val colors = SlablessTheme.colors
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Remembered spots") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    "Spots on card backs you called Not a flaw. A mark found at one of them on a later back starts as Seen " +
                        "before and is left out of the estimate.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
            if (spots.isEmpty()) {
                item {
                    Text(
                        "None yet. After Not a flaw on a back mark, the pre-grade asks whether to remember its spot.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.text,
                    )
                }
                return@LazyColumn
            }
            item {
                SlablessCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        SpotsPicture(spots, Modifier.width(104.dp))
                        Text(
                            "Shown as you recorded them. A spot also counts with the card turned round, since backs are often " +
                                "recorded upside down.",
                            style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            item {
                SlablessCard(Modifier.fillMaxWidth()) {
                    Column {
                        spots.forEachIndexed { i, s ->
                            if (i > 0) HorizontalDivider(color = colors.border, modifier = Modifier.padding(start = 50.dp))
                            Row(
                                Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SpotNumber(i + 1)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(RememberedSpots.describe(s), style = MaterialTheme.typography.titleSmall, color = colors.text)
                                    Text(spotDetail(s), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                                }
                                OutlinedButton(shape = ControlShape, onClick = { onForget(s) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Forget", color = colors.accentText)
                                }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    "Forgetting a spot doesn't change results already saved. Marks there on new pre-grades go back to asking you.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
            item {
                OutlinedButton(shape = ControlShape, onClick = { confirmAll = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Forget all", color = colors.accentText)
                }
            }
        }
    }
    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Forget all ${spots.size} spots?") },
            text = { Text("Marks at these spots on new pre-grades will ask you again.") },
            confirmButton = { TextButton(onClick = { confirmAll = false; onForgetAll() }) { Text("Forget all", color = colors.accentText) } },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel", color = colors.accentText) } },
            containerColor = colors.surface,
        )
    }
}

/** "Upper left · 4 cards · last 8 Dec". */
internal fun spotDetail(s: RememberedSpot, zone: ZoneId = ZoneId.systemDefault()): String {
    val where = ReportContent.surfaceWhere(SurfaceMark(s.xMm, s.yMm, 0.0, s.angleDeg, 0.0, 0)).replaceFirstChar { it.uppercase() }
    val day = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()).format(Instant.ofEpochMilli(s.lastMillis).atZone(zone))
    return "$where · ${s.cards} ${if (s.cards == 1) "card" else "cards"} · last $day"
}

@Composable
private fun SpotNumber(n: Int, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    Box(modifier.size(24.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
        Text("$n", color = colors.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A plain card outline (no artwork) with each spot numbered where it is. */
@Composable
private fun SpotsPicture(spots: List<RememberedSpot>, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    val describe = "Card back with ${spots.size} remembered ${if (spots.size == 1) "spot" else "spots"}"
    Surface(
        shape = RoundedCornerShape(6.dp), color = colors.background, border = BorderStroke(1.dp, colors.border),
        modifier = modifier.aspectRatio((CardGeometry.WIDTH_MM / CardGeometry.HEIGHT_MM).toFloat()).semantics { contentDescription = describe },
    ) {
        BoxWithConstraints {
            val dot = 20.dp
            spots.forEachIndexed { i, s ->
                val x = maxWidth * (s.xMm / CardGeometry.WIDTH_MM).toFloat() - dot / 2
                val y = maxHeight * (s.yMm / CardGeometry.HEIGHT_MM).toFloat() - dot / 2
                SpotNumber(i + 1, Modifier.offset(x, y).size(dot))
            }
        }
    }
}
