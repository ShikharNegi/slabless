package app.slabless.ui.scan

import app.slabless.ui.components.showUndo
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.batch.BatchEntry
import app.slabless.data.db.entity.CardLanguage
import app.slabless.ui.components.LanguageChip
import app.slabless.data.batch.BatchScanOutcome
import app.slabless.scan.ScanReading
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.LocalHaptics
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.formatMoney
import kotlinx.coroutines.delay
import app.slabless.ui.components.ControlShape

@Composable
fun ScanScreen(
    onBack: () -> Unit,
    onTypeIt: () -> Unit,
    onSearch: (query: String) -> Unit,
    onReview: () -> Unit,
    viewModel: ScanViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    val haptics = LocalHaptics.current
    // Eyes are on the card while scanning: a buzz says it went into the tray (or didn't).
    LaunchedEffect(state.banner?.seq) { state.banner?.let { haptics.play(batchBuzz(it.outcome)) } }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbar.currentSnackbarData?.dismiss()
            when (event) {
                ScanEvent.NothingReadYet ->
                    snackbar.showSnackbar("Couldn't read the card yet. Hold it steady, or type it in.")
                ScanEvent.AlreadyInBatch ->
                    snackbar.showSnackbar("That card is already in the batch. For another copy, take it out of view and show it again.")
                is ScanEvent.WaitingNotFound -> snackbar.showSnackbar(
                    "Nothing matched ${event.readings.joinToString { describe(it) ?: "a scan" }} (scanned offline), so it was taken out of the batch.",
                    duration = SnackbarDuration.Long,
                )
                is ScanEvent.Removed -> {
                    val result = snackbar.showUndo("Removed ${event.title}")
                    if (result == SnackbarResult.ActionPerformed) viewModel.undoRemove(event.item)
                }
            }
        }
    }

    // Runtime permission: Android asks the user the first time the camera is needed.
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCamera = granted
        askedOnce = true
    }
    LaunchedEffect(Unit) { if (!hasCamera && !askedOnce) permissionLauncher.launch(Manifest.permission.CAMERA) }

    var openId by rememberSaveable { mutableStateOf<Long?>(null) }

    ScanContent(
        state = state,
        hasCameraPermission = hasCamera,
        permissionAsked = askedOnce,
        snackbar = snackbar,
        onBack = onBack,
        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
        onOpenSettings = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        },
        onFrame = viewModel::onFrame,
        onShutter = viewModel::onShutter,
        onTypeIt = onTypeIt,
        onReview = onReview,
        onOpenEntry = { openId = it.id },
        camera = { onFrame, torch ->
            CardCamera(
                onReading = onFrame, torchOn = torch, modifier = Modifier.fillMaxSize(),
                onLines = viewModel::onLines, onPicture = viewModel::onPicture,
            )
        },
    )

    state.entries.firstOrNull { it.id == openId }?.let { entry ->
        BatchEntrySheet(
            entry = entry,
            onDismiss = { openId = null },
            onPick = { viewModel.pick(entry, it); openId = null },
            onSearch = { viewModel.remove(entry); openId = null; onSearch(searchQuery(entry)) },
            onRemove = { viewModel.remove(entry); openId = null },
            onRemoveOne = { viewModel.removeOne(entry); openId = null },
        )
    }
}

/**
 * Stateless scan UI: camera on top, the batch tray below. The camera is passed in as a slot
 * so tests and previews can render every state without real camera hardware.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanContent(
    state: ScanUiState,
    hasCameraPermission: Boolean,
    permissionAsked: Boolean,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onFrame: (ScanReading) -> Unit,
    onShutter: () -> Unit,
    onTypeIt: () -> Unit,
    onReview: () -> Unit,
    onOpenEntry: (BatchEntry) -> Unit,
    camera: @Composable (onFrame: (ScanReading) -> Unit, torchOn: Boolean) -> Unit,
    bannerMillis: Long = 5_000,
) {
    val colors = SlablessTheme.colors
    var torchOn by rememberSaveable { mutableStateOf(false) }
    // The latest result shows for a few seconds; saved, so it doesn't come back after a visit to search.
    var hiddenSeq by rememberSaveable { mutableIntStateOf(0) }
    val seq = state.banner?.seq ?: 0
    LaunchedEffect(seq) {
        if (seq > hiddenSeq) {
            delay(bannerMillis)
            hiddenSeq = seq
        }
    }
    val shown = if (seq > hiddenSeq) state else state.copy(banner = null)

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbar) },
        // The app shell already pads for the status bar; don't add it twice.
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Scan cards") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (hasCameraPermission) {
                        IconToggleButton(checked = torchOn, onCheckedChange = { torchOn = it }) {
                            Icon(
                                SlablessIcons.Flash,
                                contentDescription = if (torchOn) "Turn torch off" else "Turn torch on",
                                tint = if (torchOn) colors.accent else colors.text,
                            )
                        }
                    }
                    TextButton(onClick = onTypeIt) { Text("Type it in", color = colors.accentText) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.text,
                    navigationIconContentColor = colors.text,
                    actionIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(20.dp)),
            ) {
                if (hasCameraPermission) {
                    CameraStage(shown, torchOn, onFrame, onShutter, camera)
                } else {
                    Box(Modifier.fillMaxSize().background(colors.surface)) {
                        PermissionNeeded(permissionAsked, onRequestPermission, onOpenSettings, onTypeInstead = onTypeIt)
                    }
                }
            }
            Tray(state, onOpenEntry)
            BatchBar(state, onReview)
        }
    }
}

@Composable
private fun CameraStage(
    state: ScanUiState,
    torchOn: Boolean,
    onFrame: (ScanReading) -> Unit,
    onShutter: () -> Unit,
    camera: @Composable (onFrame: (ScanReading) -> Unit, torchOn: Boolean) -> Unit,
) {
    // Fixed dark scrim: the camera image is unpredictable, so this doesn't follow the theme.
    val scrim = Color.Black.copy(alpha = 0.72f)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Tapping the picture looks the card up right away (e.g. a card read only by name).
            .clickable(onClickLabel = "Scan now", onClick = onShutter),
    ) {
        camera(onFrame, torchOn)
        CardFrameOverlay(Modifier.fillMaxSize())
        ScanStatus(state, Modifier.align(Alignment.TopCenter).padding(14.dp))
        Text(
            "Cards are added on their own. Hold each one in the frame, or tap to scan now.",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
                .background(scrim, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** The latest scan's result as a pill over the camera; read out by TalkBack. */
@Composable
private fun ScanStatus(state: ScanUiState, modifier: Modifier) {
    val colors = SlablessTheme.colors
    val outcome = state.banner?.outcome
    if (!state.lookingUp && outcome == null) return
    Surface(
        shape = RoundedCornerShape(50),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border),
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.lookingUp) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Looking up card…", style = MaterialTheme.typography.labelLarge, color = colors.text)
                return@Row
            }
            val status = outcome?.let(::statusOf) ?: return@Row
            Icon(status.icon, contentDescription = null, tint = status.tint(), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                status.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (status.language.chip != null) {
                Spacer(Modifier.width(6.dp))
                LanguageChip(status.language)
            }
            status.detail?.let {
                Text(" · $it", style = MaterialTheme.typography.labelLarge, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private enum class StatusKind { DONE, LOOK, FAILED }

private data class ScanStatusText(
    val kind: StatusKind,
    val title: String,
    val detail: String?,
    /** Marked beside the title when it isn't English. */
    val language: CardLanguage = CardLanguage.ENGLISH,
) {
    val icon: ImageVector
        get() = when (kind) {
            StatusKind.DONE -> Icons.Filled.Check
            StatusKind.LOOK -> Icons.Filled.Info
            StatusKind.FAILED -> Icons.Filled.Close
        }

    @Composable
    fun tint(): Color = when (kind) {
        StatusKind.DONE -> SlablessTheme.colors.successText
        StatusKind.LOOK -> SlablessTheme.colors.accentText
        StatusKind.FAILED -> SlablessTheme.colors.warningText
    }
}

private fun statusOf(outcome: BatchScanOutcome): ScanStatusText = when (outcome) {
    is BatchScanOutcome.Added ->
        if (outcome.entry.needsPick) {
            ScanStatusText(StatusKind.LOOK, "${outcome.entry.title} added", "pick its version later", outcome.entry.item.language)
        } else if (outcome.entry.item.language != CardLanguage.ENGLISH) {
            // what was made of it, to check at a glance: "Cinderhorn DE · Glutgeweih 125/197"
            val printed = listOfNotNull(outcome.entry.printedName?.takeIf { it != outcome.entry.title }, outcome.entry.displayNumber).joinToString(" ")
            ScanStatusText(StatusKind.DONE, outcome.entry.title, printed, outcome.entry.item.language)
        } else {
            ScanStatusText(StatusKind.DONE, "${outcome.entry.title} added", "show the next card")
        }
    is BatchScanOutcome.AddedAgain ->
        ScanStatusText(StatusKind.DONE, "${outcome.entry.title} ×${outcome.entry.quantity}", "another copy", outcome.entry.item.language)
    is BatchScanOutcome.Waiting ->
        ScanStatusText(StatusKind.LOOK, "Saved ${describe(outcome.reading) ?: "scan"}", if (outcome.offline) "you're offline" else "looked up later")
    is BatchScanOutcome.NotFound ->
        ScanStatusText(StatusKind.FAILED, "Nothing matched ${describe(outcome.reading) ?: "that"}", "try again or type it in")
    is BatchScanOutcome.Error ->
        ScanStatusText(StatusKind.FAILED, "Lookup failed (${outcome.code})", "try again")
    // not shown: the screen just keeps scanning
    is BatchScanOutcome.Doubtful -> ScanStatusText(StatusKind.LOOK, "Looking again", "hold the card steady")
}

/** The cards scanned so far, newest first; tap one to pick its version or remove it. */
@Composable
private fun Tray(state: ScanUiState, onOpenEntry: (BatchEntry) -> Unit) {
    val colors = SlablessTheme.colors
    val shown = state.entries.filterNot { it.waiting }
    val waiting = state.summary.waiting
    val listState = rememberLazyListState()
    // A new scan goes in front: bring it into view.
    LaunchedEffect(state.latestId) { if (shown.isNotEmpty()) listState.animateScrollToItem(0) }
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                "This batch", style = MaterialTheme.typography.titleSmall, color = colors.text,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (shown.size > 2) Text("Swipe for more", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
        if (state.entries.isEmpty()) {
            Text(
                "Cards you scan collect here. Set quantity, condition and binder for all of them at the end.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                modifier = Modifier.padding(horizontal = 16.dp).heightIn(min = 56.dp),
            )
        } else if (shown.isNotEmpty()) {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown, key = { it.id }) { entry ->
                    TrayTile(entry, highlighted = entry.id == state.latestId, onClick = { onOpenEntry(entry) })
                }
            }
        }
        if (waiting > 0) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(SlablessIcons.Clock, contentDescription = null, tint = colors.mutedText, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "$waiting waiting to be looked up (no connection)",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
        }
    }
}

@Composable
private fun TrayTile(entry: BatchEntry, highlighted: Boolean, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    val needsPick = entry.needsPick
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        border = BorderStroke(
            if (highlighted) 2.dp else 1.dp,
            if (highlighted || needsPick) colors.accent else colors.border,
        ),
        modifier = Modifier.width(176.dp).clickable(onClickLabel = if (needsPick) "Pick version" else "Options", onClick = onClick),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (needsPick) {
                Box(
                    Modifier.width(40.dp).height(56.dp).background(colors.border, RoundedCornerShape(5.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Info, contentDescription = null, tint = colors.accentText, modifier = Modifier.size(20.dp)) }
            } else {
                CardThumb(entry.chosen?.card?.smallPicture, Modifier.width(40.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.title, style = MaterialTheme.typography.titleSmall, color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.item.language.chip != null) {
                        Spacer(Modifier.width(6.dp))
                        LanguageChip(entry.item.language)
                    }
                    if (entry.quantity > 1) {
                        Spacer(Modifier.width(6.dp))
                        QuantityBadge(entry.quantity)
                    }
                }
                entry.displayNumber?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
                if (needsPick) {
                    Text("Pick version", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = colors.accentText)
                } else {
                    val price = entry.unitEurCents?.let { formatMoney(it * entry.quantity, "EUR") }
                        ?: entry.variant?.let(::variantPriceText)
                    Text(price ?: "No price", style = MaterialTheme.typography.labelMedium, color = if (price != null) colors.text else colors.mutedText)
                }
            }
        }
    }
}

/** Count, value and the way on to review. */
@Composable
private fun BatchBar(state: ScanUiState, onReview: () -> Unit) {
    val colors = SlablessTheme.colors
    val summary = state.summary
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(cardsText(summary.cards), style = MaterialTheme.typography.titleMedium, color = colors.text)
            worthText(summary.eurCents)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
        }
        Button(
            shape = ControlShape,
            onClick = onReview,
            enabled = summary.cards > 0,
            modifier = Modifier.heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) {
            Text("Review")
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

fun describe(reading: ScanReading): String? =
    listOfNotNull(reading.collectorNumber?.toString(), reading.name).joinToString(" · ").ifBlank { null }

/** What "Search instead" types into the search box: the name and number read. */
fun searchQuery(entry: BatchEntry): String =
    listOfNotNull(entry.candidates.firstOrNull()?.card?.name ?: entry.item.nameGuess, entry.reading.collectorNumber?.toString())
        .joinToString(" ")

/** Darkens everything outside a card-shaped window to guide framing. */
@Composable
private fun CardFrameOverlay(modifier: Modifier) {
    val outline = SlablessTheme.colors.primary
    Canvas(modifier) {
        val w = size.width * 0.78f
        val h = w * 88f / 63f
        val fitH = minOf(h, size.height * 0.7f)
        val fitW = fitH * 63f / 88f
        val topLeft = Offset((size.width - fitW) / 2, (size.height - fitH) / 2)
        val radius = CornerRadius(fitW * 0.045f)
        drawRect(Color.Black.copy(alpha = 0.35f), size = Size(size.width, topLeft.y))
        drawRect(Color.Black.copy(alpha = 0.35f), topLeft = Offset(0f, topLeft.y + fitH), size = Size(size.width, size.height - topLeft.y - fitH))
        drawRoundRect(outline, topLeft, Size(fitW, fitH), radius, style = Stroke(width = 3.dp.toPx()))
    }
}

@Composable
private fun PermissionNeeded(asked: Boolean, onRequest: () -> Unit, onOpenSettings: () -> Unit, onTypeInstead: () -> Unit) {
    val colors = SlablessTheme.colors
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(SlablessIcons.Camera, contentDescription = null, tint = colors.accent, modifier = Modifier.size(48.dp))
        Text("Camera access needed", style = MaterialTheme.typography.titleLarge, color = colors.text)
        Text(
            "Slabless reads the card number with your camera. Images are processed on your phone and never uploaded.",
            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center,
        )
        Button(
            shape = ControlShape,
            onClick = onRequest,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Allow camera") }
        if (asked) {
            // After "Don't allow" twice Android stops showing the prompt; settings is the only way back.
            TextButton(onClick = onOpenSettings) { Text("Open app settings", color = colors.accentText) }
        }
        TextButton(onClick = onTypeInstead) { Text("Type the number instead", color = colors.accentText) }
    }
}

