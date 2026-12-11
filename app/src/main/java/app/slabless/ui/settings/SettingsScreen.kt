package app.slabless.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import app.slabless.ui.components.SlablessIcons
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import app.slabless.theme.mono
import app.slabless.ui.components.ControlShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.theme.Appearance
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemePalette
import app.slabless.theme.toColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.TextButton
import app.slabless.ui.updates.RELEASES
import app.slabless.ui.updates.WhatsNewSheet

@Composable
fun SettingsScreen(
    onRememberedSpots: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    backupViewModel: BackupViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val backupState by backupViewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(backupViewModel) {
        backupViewModel.messages.collect { message ->
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message.text,
                actionLabel = if (message.offerUndo) "Undo" else null,
                duration = if (message.offerUndo) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && message.offerUndo) backupViewModel.undoRestore()
        }
    }
    Box(Modifier.fillMaxSize()) {
        state?.let {
            SettingsContent(
                it, viewModel::selectTheme, viewModel::setAppearance, onVibration = viewModel::setVibration,
                onAnalysisVideo = viewModel::setAnalysisVideo.takeIf { app.slabless.BuildConfig.DEBUG },
                onRememberedSpots = onRememberedSpots,
            ) {
                BackupSection(
                    state = backupState,
                    backupFileName = backupViewModel::backupFileName,
                    csvFileName = backupViewModel.csvFileName(),
                    onOpenExport = backupViewModel::openExport,
                    onCloseExport = backupViewModel::closeExport,
                    onExport = backupViewModel::export,
                    onExportCsv = backupViewModel::exportCsv,
                    onPickRestore = backupViewModel::pickForRestore,
                    onConfirmRestore = backupViewModel::confirmRestore,
                    onCancelRestore = backupViewModel::cancelRestore,
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun SettingsContent(
    state: SettingsUiState,
    onSelectTheme: (String) -> Unit,
    onAppearance: (Appearance) -> Unit,
    onVibration: (Boolean) -> Unit = {},
    /** Debug builds only (null hides the Debug section). */
    onAnalysisVideo: ((Boolean) -> Unit)? = null,
    onRememberedSpots: () -> Unit = {},
    dataSection: @Composable () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    val systemDark = isSystemInDarkTheme()
    LazyColumn(
        Modifier.fillMaxSize().selectableGroup(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + app.slabless.ui.components.LocalBottomBarSpace.current),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "Settings", style = MaterialTheme.typography.headlineSmall, color = colors.text,
                modifier = Modifier.semantics { heading() },
            )
        }
        item { SectionTitle("Appearance") }
        item {
            AppearanceSelector(state, onAppearance)
        }
        item { SectionTitle("Theme") }
        // Three tiles a row, so all themes fit on about one screen. Each tile shows the variant you'd see now.
        val dark = when (state.appearance) {
            Appearance.SYSTEM -> systemDark
            Appearance.LIGHT -> false
            Appearance.DARK -> true
        }
        items(state.themes.chunked(3), key = { row -> row.first().theme.id }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { option ->
                    ThemeTile(
                        option = option,
                        palette = option.theme.palette(dark),
                        selected = option.theme.id == state.selectedThemeId,
                        onClick = { onSelectTheme(option.theme.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (state.themes.any { it.theme.isDarkOnly }) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(SlablessIcons.DarkOnly, contentDescription = null, tint = colors.mutedText, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Dark only", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                }
            }
        }
        item { SectionTitle("Feedback") }
        item {
            SwitchRow(
                "Vibration",
                "A short buzz when a card is recognised and while recording a pre-grade. Also follows your phone's vibration setting.",
                state.vibration, onVibration,
            )
        }
        if (onAnalysisVideo != null) {
            item { SectionTitle("Debug") }
            item {
                SwitchRow(
                    "Pre-grade video for analysis",
                    "Records with the phone's video stabilisation off and a higher bitrate. Off: the phone's usual video. " +
                        "Each debug note says which was used.",
                    state.analysisVideo, onAnalysisVideo,
                )
            }
        }
        item { SectionTitle("Your data") }
        item { dataSection() }
        item { RememberedSpotsRow(state.rememberedSpots, onRememberedSpots) }
        item { SectionTitle("About") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Card data and prices from TCGdex (tcgdex.dev). Prices come from Cardmarket (EUR) and " +
                        "TCGplayer (USD) and are a guide only.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.text,
                )
                Text(
                    "Text set in Inter and JetBrains Mono (SIL Open Font License).",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                Text(
                    "Slabless is an independent, free app. It is not affiliated with or endorsed by any " +
                        "trading card game publisher. Card names and images belong to their owners.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                Text(
                    versionLine(app.slabless.BuildConfig.VERSION_NAME, app.slabless.BuildConfig.GIT_COMMIT),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                var showNews by rememberSaveable { mutableStateOf(false) }
                TextButton(onClick = { showNews = true }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("What's new", color = colors.accentText)
                }
                if (showNews) WhatsNewSheet(RELEASES) { showNews = false }
            }
        }
    }
}

/**
 * "Version 0.1.0", and in test builds "· test build <commit>" (the commit Gradle built it from), so the owner can
 * tell which build is on the phone: the version number stays the same between test builds. Release builds have none.
 */
internal fun versionLine(version: String, commit: String): String =
    "Version $version" + if (commit.isNotEmpty()) " · test build $commit" else ""

/** Opens the remembered card-back spots (count on the right). */
@Composable
private fun RememberedSpotsRow(count: Int, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = "Open", role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Remembered back spots", style = MaterialTheme.typography.bodyLarge, color = colors.text)
            Text("Spots on card backs you called Not a flaw in a pre-grade", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
        Text("$count", style = MaterialTheme.typography.bodyLarge, color = colors.mutedText)
    }
}

/** The whole row toggles (a large touch target), and screen readers announce it as one switch. */
@Composable
private fun SwitchRow(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.text)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
        Switch(
            checked = on, onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary, checkedTrackColor = colors.primary,
                uncheckedThumbColor = colors.mutedText, uncheckedTrackColor = colors.surface, uncheckedBorderColor = colors.border,
            ),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = SlablessTheme.colors.text,
        modifier = Modifier.padding(top = 12.dp).semantics { heading() },
    )
}

@Composable
private fun AppearanceSelector(state: SettingsUiState, onAppearance: (Appearance) -> Unit) {
    val colors = SlablessTheme.colors
    val options = listOf(Appearance.SYSTEM to "System", Appearance.LIGHT to "Light", Appearance.DARK to "Dark")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = state.appearance == value,
                    onClick = { onAppearance(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size, ControlShape),
                    colors = SegmentedButtonDefaults.colors(
                        // the chosen one is a step lighter, not a button-coloured fill
                        activeContainerColor = colors.surface,
                        activeContentColor = colors.text,
                        activeBorderColor = colors.border,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = colors.mutedText,
                        inactiveBorderColor = colors.border,
                    ),
                ) { Text(label) }
            }
        }
        val selected = state.selectedTheme
        if (selected != null && (selected.isDarkOnly || selected.isLightOnly)) {
            Text(
                "${selected.name} is ${if (selected.isDarkOnly) "dark" else "light"} only, so this setting doesn't change it.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText,
            )
        }
    }
}

/** A small card in the theme's colours (ground, a card, the accent, a button), with its number and name. */
@Composable
private fun ThemeTile(option: ThemeOption, palette: ThemePalette, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    val theme = option.theme
    val label = buildString {
        theme.number?.let { append("Number $it, ") }
        append(theme.name)
        if (theme.isDarkOnly) append(", dark only")
        if (!option.unlocked) append(", locked")
    }
    Surface(
        shape = ControlShape,
        color = if (selected) colors.surface else Color.Transparent,
        border = if (selected) BorderStroke(1.5.dp, colors.accent) else null,
        modifier = modifier
            .selectable(selected = selected, enabled = option.unlocked, role = Role.RadioButton, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = label
                this.selected = selected
                role = Role.RadioButton
            },
    ) {
        Box {
            Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    Modifier.size(36.dp, 50.dp)
                        .background(palette.background.toColor(), RoundedCornerShape(4.dp))
                        .border(1.dp, palette.border.toColor(), RoundedCornerShape(4.dp))
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(14.dp).background(palette.surface.toColor(), RoundedCornerShape(2.dp)))
                    Box(Modifier.fillMaxWidth(0.7f).height(4.dp).background(palette.accent.toColor(), RoundedCornerShape(2.dp)))
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.fillMaxWidth().height(8.dp).background(palette.primary.toColor(), RoundedCornerShape(2.dp)))
                }
                Spacer(Modifier.height(8.dp))
                Text(theme.number?.let { "#$it" } ?: " ", style = MaterialTheme.typography.labelMedium.mono(), color = colors.mutedText)
                Text(theme.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.text, maxLines = 1)
            }
            when {
                !option.unlocked -> Icon(
                    Icons.Filled.Lock, contentDescription = null, tint = colors.mutedText,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(14.dp),
                )
                theme.isDarkOnly -> Icon(
                    SlablessIcons.DarkOnly, contentDescription = null, tint = colors.mutedText,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(14.dp),
                )
            }
        }
    }
}
