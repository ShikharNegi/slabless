package app.slabless.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.slabless.data.db.SlablessDatabase
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeRepository
import app.slabless.theme.ThemeSelection
import app.slabless.ui.binders.BinderDot
import app.slabless.ui.binders.UNSORTED_LABEL
import app.slabless.ui.components.ControlShape
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/** One choice of cards on the setup screen, with how many cards it holds. */
data class WidgetSource(val label: String, val colorKey: String?, val count: Int, val wholeCollection: Boolean, val binderId: Long?)

/** Opens when a binder widget is added, and from the widget's Edit (Android 12+). */
@AndroidEntryPoint
class BinderWidgetSetupActivity : ComponentActivity() {
    @Inject lateinit var db: SlablessDatabase
    @Inject lateinit var themes: ThemeRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // leaving with Back cancels adding the widget
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        val store = BinderWidgetStore(this)
        val existing = store.get(id)
        setContent {
            val selection by produceState<ThemeSelection?>(null) { themes.selection.collect { value = it } }
            val sources by produceState<List<WidgetSource>?>(null) { value = sources() }
            val palette = selection?.palette(isSystemInDarkTheme()) ?: return@setContent
            SlablessTheme(palette) {
                sources?.let { list ->
                    BinderWidgetSetupContent(list, existing ?: BinderWidgetConfig(), editing = existing != null) { config ->
                        store.put(id, config)
                        BinderWidgetProvider.refresh(this, id)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    }
                }
            }
        }
    }

    private suspend fun sources(): List<WidgetSource> {
        val dao = db.collectionDao()
        val binders = db.binderDao().getAll()
        return listOf(WidgetSource("Whole collection", null, dao.widgetCards(true, null).size, true, null)) +
            binders.map { WidgetSource(it.name, it.color, dao.widgetCards(false, it.id).size, false, it.id) } +
            WidgetSource(UNSORTED_LABEL, null, dao.widgetCards(false, null).size, false, null)
    }
}

/** The setup screen (mockup approved Dec 2026): which cards, how often, prices or not. */
@Composable
fun BinderWidgetSetupContent(sources: List<WidgetSource>, start: BinderWidgetConfig, editing: Boolean, onSave: (BinderWidgetConfig) -> Unit) {
    val colors = SlablessTheme.colors
    var config by remember { mutableStateOf(start) }
    Column(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Binder widget", style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
        Text("Which cards", style = MaterialTheme.typography.titleSmall, color = colors.mutedText)
        Column(Modifier.selectableGroup()) {
            sources.forEachIndexed { i, s ->
                val chosen = s.wholeCollection == config.wholeCollection && (s.wholeCollection || s.binderId == config.binderId)
                if (i > 0) HorizontalDivider(color = colors.border)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .background(if (chosen) colors.surface else Color.Transparent)
                        .selectable(chosen, role = Role.RadioButton) { config = config.copy(wholeCollection = s.wholeCollection, binderId = s.binderId) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (s.wholeCollection) Spacer12() else BinderDot(s.colorKey)
                    Text(s.label, style = MaterialTheme.typography.bodyLarge, color = colors.text, modifier = Modifier.weight(1f))
                    if (chosen) Icon(Icons.Filled.Check, contentDescription = "Chosen", tint = colors.accentText)
                    else Text("${s.count}", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                }
            }
        }
        Text("Change the card every", style = MaterialTheme.typography.titleSmall, color = colors.mutedText, modifier = Modifier.padding(top = 8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            WidgetInterval.entries.forEachIndexed { i, interval ->
                SegmentedButton(
                    selected = config.interval == interval,
                    onClick = { config = config.copy(interval = interval) },
                    shape = SegmentedButtonDefaults.itemShape(i, WidgetInterval.entries.size, ControlShape),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = colors.surface, activeContentColor = colors.text, activeBorderColor = colors.border,
                        inactiveContainerColor = Color.Transparent, inactiveContentColor = colors.mutedText, inactiveBorderColor = colors.border,
                    ),
                ) { Text(interval.label) }
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .toggleable(config.showPrices, role = Role.Switch) { config = config.copy(showPrices = it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Show prices", style = MaterialTheme.typography.bodyLarge, color = colors.text)
                Text("Cardmarket price under each card", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            Switch(
                checked = config.showPrices, onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.onPrimary, checkedTrackColor = colors.primary,
                    uncheckedThumbColor = colors.mutedText, uncheckedTrackColor = colors.surface, uncheckedBorderColor = colors.border,
                ),
            )
        }
        Text(
            "Cards are picked at random. From a big binder, a new batch of ${BinderWidgetConfig.BATCH} every half hour.",
            style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
        )
        Button(
            onClick = { onSave(config) }, shape = ControlShape,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 8.dp),
        ) { Text(if (editing) "Save" else "Add widget") }
    }
}

@Composable
private fun Spacer12() = androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
