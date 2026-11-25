package app.slabless.ui.scan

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.cards.CardMatch
import app.slabless.scan.ScanReading
import app.slabless.theme.SlablessTheme
import app.slabless.ui.binders.BinderField
import app.slabless.ui.binders.BinderSlot
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.Buzz
import app.slabless.ui.components.LocalHaptics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
fun ScanScreen(onBack: () -> Unit, onTypeIt: () -> Unit, viewModel: ScanViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    val haptics = LocalHaptics.current
    // Eyes are on the card while scanning: a buzz says it was recognised (or not).
    val lastState = remember { arrayOfNulls<ScanUiState>(1) }
    LaunchedEffect(state) {
        scanBuzz(lastState[0], state)?.let(haptics::play)
        lastState[0] = state
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            haptics.play(if (event is ScanEvent.Added) Buzz.CONFIRM else Buzz.REJECT)
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(
                when (event) {
                    is ScanEvent.Added -> "Added ${event.cardName} to your collection"
                    ScanEvent.NothingReadYet -> "Couldn't read the card yet. Hold it steady, or type the number."
                },
            )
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
        onAdd = viewModel::add,
        onRescan = viewModel::rescan,
        camera = { onFrame, torch -> CardCamera(onReading = onFrame, torchOn = torch, modifier = Modifier.fillMaxSize()) },
        binderSlot = { selected, onSelect -> BinderField(selected, onSelect) },
    )
}

/**
 * Stateless scan UI. The camera is passed in as a slot so tests and previews can render
 * every state without real camera hardware.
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
    onAdd: (CardMatch, String?, Int, app.slabless.data.db.entity.CardCondition, Long?, Long?) -> Unit,
    onRescan: () -> Unit,
    camera: @Composable (onFrame: (ScanReading) -> Unit, torchOn: Boolean) -> Unit,
    binderSlot: BinderSlot? = null,
) {
    val colors = SlablessTheme.colors

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbar) },
        // The app shell already pads for the status bar; don't add it twice.
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Scan a card") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    TextButton(onClick = onTypeIt) {
                        Icon(SlablessIcons.Keyboard, contentDescription = null, tint = colors.accentText)
                        Spacer(Modifier.size(8.dp))
                        Text("Type it in", color = colors.accentText)
                    }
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
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                ScanUiState.Scanning, is ScanUiState.LookingUp ->
                    if (hasCameraPermission) {
                        CameraStage(state is ScanUiState.LookingUp, onFrame, onShutter, camera)
                    } else {
                        PermissionNeeded(permissionAsked, onRequestPermission, onOpenSettings, onTypeInstead = onTypeIt)
                    }
                is ScanUiState.Matches -> MatchPicker(
                    title = if (state.matches.size == 1) "Is this your card?" else "Which card is it?",
                    subtitle = describe(state.reading)?.let { "Scanned: $it" },
                    matches = state.matches,
                    onAdd = onAdd,
                    binderSlot = binderSlot,
                    footer = { ScanAgainButtons(onRescan, onType = onTypeIt) },
                )
                is ScanUiState.NotFound -> Message(
                    title = "No matching card found",
                    body = "Nothing matched ${describe(state.reading) ?: "that scan"}. Try again with the number in focus, or type it in.",
                    onRescan = onRescan,
                    onType = onTypeIt,
                )
                is ScanUiState.SavedForLater -> Message(
                    title = "Saved for later",
                    body = (if (state.offline) "You're offline. " else "The card database isn't responding right now. ") +
                        "This scan will be looked up automatically once it's reachable. " +
                        "You'll find it under Collection → Waiting.",
                    onRescan = onRescan,
                    rescanLabel = "Scan next card",
                )
                is ScanUiState.Error -> Message(
                    title = "Lookup failed",
                    body = "The card database returned an error (${state.code}). Please try again.",
                    onRescan = onRescan,
                    onType = onTypeIt,
                )
            }
        }
    }

}

private fun describe(reading: ScanReading): String? =
    listOfNotNull(reading.collectorNumber?.toString(), reading.name).joinToString(" · ").ifBlank { null }

@Composable
private fun CameraStage(
    lookingUp: Boolean,
    onFrame: (ScanReading) -> Unit,
    onShutter: () -> Unit,
    camera: @Composable (onFrame: (ScanReading) -> Unit, torchOn: Boolean) -> Unit,
    binderSlot: BinderSlot? = null,
) {
    var torchOn by rememberSaveable { mutableStateOf(false) }
    // Fixed dark scrims: the camera image is unpredictable, so these don't follow the theme.
    val scrim = Color.Black.copy(alpha = 0.72f)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        camera(onFrame, torchOn)
        CardFrameOverlay(Modifier.fillMaxSize())
        Text(
            if (lookingUp) "Looking up card…" else "Fit the card inside the frame. Keep the number at the bottom in focus.",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(16.dp)
                .background(scrim, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (lookingUp) {
                CircularProgressIndicator(color = SlablessTheme.colors.primary, modifier = Modifier.size(56.dp))
            } else {
                FilledIconButton(
                    onClick = onShutter,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = SlablessTheme.colors.primary,
                        contentColor = SlablessTheme.colors.onPrimary,
                    ),
                ) { Icon(SlablessIcons.Camera, contentDescription = "Scan now", modifier = Modifier.size(32.dp)) }
            }
        }
        IconToggleButton(
            checked = torchOn,
            onCheckedChange = { torchOn = it },
            modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp).background(scrim, CircleShape),
        ) {
            Icon(
                SlablessIcons.Flash,
                contentDescription = if (torchOn) "Turn torch off" else "Turn torch on",
                tint = if (torchOn) SlablessTheme.colors.primary else Color.White,
            )
        }
    }
}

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

@Composable
private fun Message(
    title: String,
    body: String,
    onRescan: () -> Unit,
    rescanLabel: String = "Scan again",
    onType: (() -> Unit)? = null,
) {
    val colors = SlablessTheme.colors
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center)
        Spacer(Modifier.size(4.dp))
        Button(
            onClick = onRescan,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text(rescanLabel) }
        if (onType != null) {
            TextButton(onClick = onType) { Text("Type the number instead", color = colors.accentText) }
        }
    }
}

@Composable
private fun ScanAgainButtons(onRescan: () -> Unit, onType: () -> Unit) {
    val colors = SlablessTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Not the right card?", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        OutlinedButton(
            onClick = onRescan,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Scan again", color = colors.text) }
        TextButton(onClick = onType) { Text("Type the number instead", color = colors.accentText) }
    }
}

