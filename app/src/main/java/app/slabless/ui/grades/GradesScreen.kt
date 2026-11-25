package app.slabless.ui.grades

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.backCentering
import app.slabless.data.grading.frontCentering
import app.slabless.grading.CardFace
import app.slabless.data.grading.edgesUnclear
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class PreGradeListItem(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val thumbnail: File?,
    val summary: String,
    val gradeRange: String?,
)

@HiltViewModel
class GradesViewModel @Inject constructor(repository: PreGradeRepository) : ViewModel() {
    val items: StateFlow<List<PreGradeListItem>?> = repository.observeAll().map { rows ->
        rows.map { row ->
            val p = row.preGrade
            val front = p.frontCentering()
            val back = p.backCentering()
            PreGradeListItem(
                id = p.id,
                title = row.card?.name ?: "Pre-grade",
                createdAt = p.createdAt,
                thumbnail = repository.sideImage(p, back = false)?.file,
                summary = listOfNotNull(
                    front?.let { "Front ${ratioText(it.leftRightPercent)} · ${ratioText(it.topBottomPercent)}" + unclear(p, CardFace.FRONT) },
                    back?.let { "Back ${ratioText(it.leftRightPercent)} · ${ratioText(it.topBottomPercent)}" + unclear(p, CardFace.BACK) },
                ).joinToString("\n").ifBlank { "Centering not measured" },
                gradeRange = if (p.gradeLow != null && p.gradeHigh != null) {
                    if (p.gradeLow == p.gradeHigh) "${p.gradeLow}" else "${p.gradeLow}–${p.gradeHigh}"
                } else {
                    null
                },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun GradesScreen(onNew: () -> Unit, onOpen: (Long) -> Unit, viewModel: GradesViewModel = hiltViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    items?.let { GradesContent(it, onNew, onOpen) }
}

@Composable
fun GradesContent(items: List<PreGradeListItem>, onNew: () -> Unit, onOpen: (Long) -> Unit) {
    val colors = SlablessTheme.colors
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Pre-grades", style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
            Text(
                "Record a short video of a card to estimate its centering and condition. Estimates only, never an official grade.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
        }
        item {
            Button(
                onClick = onNew,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("New pre-grade")
            }
        }
        if (items.isEmpty()) {
            item { EmptyState(SlablessIcons.Grade, "No pre-grades yet", "Your results will appear here.", Modifier.heightIn(max = 320.dp)) }
        }
        items(items, key = { it.id }) { item -> GradeRow(item, onClick = { onOpen(item.id) }) }
    }
}

@Composable
private fun GradeRow(item: PreGradeListItem, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val thumb = Modifier.width(52.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(5.dp))
            if (item.thumbnail != null) {
                coil3.compose.AsyncImage(item.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb)
            } else {
                Box(thumb.background(colors.border))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, color = colors.text)
                Text(
                    Instant.ofEpochMilli(item.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                Text(item.summary, style = MaterialTheme.typography.bodySmall, color = colors.text)
            }
            item.gradeRange?.let { Text(it, style = MaterialTheme.typography.headlineSmall, color = colors.accentText) }
        }
    }
}

/** Marks a side whose centering isn't counted because its edges were unclear against the surface. */
private fun unclear(p: app.slabless.data.db.entity.PreGradeEntity, face: CardFace) =
    if (p.edgesUnclear(face) != null) " (edges unclear)" else ""
