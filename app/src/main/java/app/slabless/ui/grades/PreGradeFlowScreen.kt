package app.slabless.ui.grades

import app.slabless.ui.components.Buzz
import app.slabless.ui.components.LocalHaptics
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.grading.CardCorner
import app.slabless.grading.Coverage
import app.slabless.grading.Tilt
import app.slabless.grading.TiltPlan
import app.slabless.grading.TiltProgress
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.ControlShape

/** Fixed length, used only on phones that can't run the live check next to recording. */
const val RECORD_MS = 10_000L

/** With the live check, recording stops when everything is captured, or after this. */
const val MAX_RECORD_MS = 30_000L

/** Prompts for fixed-length recordings, each for a quarter of the time. */
val TILT_PROMPTS = listOf("Slowly tilt left", "Now tilt right", "Tilt forward", "Tilt back")

/** Length of each quarter close-up in a detailed check (phones without tilt guidance). */
const val CLOSEUP_MS = 5_000L

/** With tilt guidance a close-up moves on once its 4 directions are done, never before this... */
const val CLOSEUP_MIN_MS = 3_000L

/** ...and at most after this. */
const val CLOSEUP_MAX_MS = 8_000L

/**
 * With tilt guidance, recording never stops before this even when every direction is done: the analysis
 * needs enough frames (it reads ~6 a second).
 */
const val MIN_GUIDED_MS = 6_000L

/**
 * What the recording screen shows while recording. [tilt]: the motion sensor's tilt guidance (the dial),
 * null on phones without one.
 */
data class RecordingProgress(val live: Boolean, val coverage: Coverage, val msLeft: Long, val tilt: TiltProgress? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreGradeFlowScreen(
    onClose: () -> Unit,
    /** Saved; `analysing`: a detailed check now analysed in the background. */
    onDone: (id: Long, analysing: Boolean) -> Unit,
    /** "Use photos instead": the photo check, in place of this flow. */
    onPhotos: () -> Unit = {},
    viewModel: PreGradeFlowViewModel = hiltViewModel(),
    tutorial: ScanTutorialViewModel = hiltViewModel(),
    notificationAsk: NotificationAskViewModel = hiltViewModel(),
) {
    val analysisVideo by tutorial.analysisVideo.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    // "How to scan": opens by itself the first time, and from the Ready screen's link any time.
    val tutorialSeen by tutorial.seen.collectAsStateWithLifecycle()
    var showTutorial by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tutorialSeen) { if (tutorialSeen == false) showTutorial = true }
    val context = LocalContext.current
    val colors = SlablessTheme.colors
    val recorder = remember { TiltRecorder() }
    var torch by rememberSaveable { mutableStateOf(true) }
    var msLeft by remember { mutableLongStateOf(RECORD_MS) }
    var stopRequested by remember { mutableStateOf(false) }
    val coverage by recorder.analyzer.coverage.collectAsStateWithLifecycle()
    // Tilt guidance from the motion sensor (approved mockup): which of 8 directions the phone has leaned.
    val tiltSensor = remember { TiltSensor(context) }
    val tilt by tiltSensor.progress.collectAsStateWithLifecycle()
    val guided = tiltSensor.available
    val detailed by viewModel.detailed.collectAsStateWithLifecycle()

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) permission.launch(Manifest.permission.CAMERA) }

    // Vibration: the user is looking at the card, not the screen, while tilting.
    val haptics = LocalHaptics.current
    val last = remember { arrayOfNulls<PreGradeFlowState>(1) }
    // set when the tilt guidance has already buzzed "all done" for the current recording
    val tiltConfirmed = remember { booleanArrayOf(false) }
    LaunchedEffect(state) {
        recordingEndBuzz(last[0], state, tiltConfirmed[0])?.let(haptics::play)
        if (!state.isRecording) tiltConfirmed[0] = false
        last[0] = state
    }
    val tiltsDone = if (guided) tilt.count else coverage.tiltsDone.size
    val tiltsBefore = remember { intArrayOf(0) }
    val wasRecording = remember { booleanArrayOf(false) }
    LaunchedEffect(tiltsDone, state.isRecording) {
        // close-ups are guided only by the motion sensor
        val allDone = if (guided || state is PreGradeFlowState.CloseUpRecording) tilt.allDone else coverage.done
        val recording = state.isRecording && (guided || state is PreGradeFlowState.Recording)
        // Just started: the dial may still show the previous side's count until the sensor restarts.
        if (recording && !wasRecording[0]) tiltsBefore[0] = tiltsDone
        wasRecording[0] = recording
        if (recording) {
            tiltBuzz(tiltsBefore[0], tiltsDone, allDone)?.let {
                haptics.play(it)
                if (it == Buzz.CONFIRM) tiltConfirmed[0] = true
            }
        }
        tiltsBefore[0] = if (recording) tiltsDone else 0
    }
    // a double buzz each time the phone goes past the "too far" ring (once, until it's back inside)
    val tooFar = guided && state.isRecording && tilt.tooFar
    val wasTooFar = remember { booleanArrayOf(false) }
    LaunchedEffect(tooFar) {
        tooFarBuzz(wasTooFar[0], tooFar)?.let(haptics::play)
        wasTooFar[0] = tooFar
    }

    // Recording is driven here because CameraX lives in the UI layer (bound to the screen).
    val current = state
    LaunchedEffect(current) {
        if (current is PreGradeFlowState.Recording) {
            val live = recorder.liveCoverage
            stopRequested = false
            if (live) recorder.analyzer.start()
            if (guided) tiltSensor.start(TiltPlan.FULL_CARD)
            val started = System.currentTimeMillis()
            // With the motion sensor, every tilt direction (plus, where the camera's live check runs too,
            // the card and its edges seen); else the live check's own tilts; else a fixed length.
            fun enough(): Boolean {
                val c = recorder.analyzer.coverage.value
                return when {
                    guided -> tiltSensor.progress.value.allDone && (!live || (c.framesDone && c.edgesDone == 4)) &&
                        System.currentTimeMillis() - started >= MIN_GUIDED_MS
                    live -> c.done
                    else -> false
                }
            }
            val ok = try {
                recorder.record(
                    context, current.file,
                    durationMs = if (live || guided) MAX_RECORD_MS else RECORD_MS,
                    // debug builds: the phone's rotation too, for working out the card's shape (bends)
                    logMotion = app.slabless.BuildConfig.DEBUG,
                    shouldStop = { stopRequested || enough() },
                ) { msLeft = it }
            } finally {
                recorder.analyzer.stop()
                tiltSensor.stop()
            }
            viewModel.onRecorded(ok)
        }
        if (current is PreGradeFlowState.CloseUpRecording) {
            stopRequested = false
            if (guided) tiltSensor.start(TiltPlan.CLOSE_UP)
            val started = System.currentTimeMillis()
            val ok = try {
                recorder.record(
                    context, current.file,
                    durationMs = if (guided) CLOSEUP_MAX_MS else CLOSEUP_MS,
                    // debug builds: log the tilt too, to tune the close-up dial's angles on real recordings
                    logMotion = app.slabless.BuildConfig.DEBUG,
                    shouldStop = {
                        stopRequested || (guided && tiltSensor.progress.value.allDone && System.currentTimeMillis() - started >= CLOSEUP_MIN_MS)
                    },
                ) { msLeft = it }
            } finally {
                tiltSensor.stop()
            }
            viewModel.onCloseUpRecorded(ok)
        }
        if (current is PreGradeFlowState.Done) onDone(current.id, current.analysing)
    }

    // Detailed checks finish in the background: the first time one is chosen, ask whether to notify
    // (Android 13+ needs the user's permission; the sheet says why before Android's own prompt).
    val asked by notificationAsk.asked.collectAsStateWithLifecycle()
    var askNotifications by rememberSaveable { mutableStateOf(false) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(detailed, asked) {
        if (detailed && asked == false && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications = true
        }
    }
    if (askNotifications) {
        NotificationAskSheet(
            onAllow = {
                askNotifications = false
                notificationAsk.markAsked()
                if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onNotNow = { askNotifications = false; notificationAsk.markAsked() },
        )
    }

    if (showTutorial) {
        ScanTutorial(includeCloseUps = detailed, onDone = { showTutorial = false; tutorial.markSeen() })
        return
    }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            PreGradeTopBar(
                cameraShown = hasCamera && state.isCameraStep,
                recording = state.isRecording,
                torch = torch,
                onTorch = { torch = it },
                onHowTo = { showTutorial = true },
                onClose = onClose,
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            PreGradeFlowContent(
                state = state,
                hasCamera = hasCamera,
                progress = RecordingProgress(recorder.liveCoverage, coverage, msLeft, tilt.takeIf { guided }),
                onRequestCamera = { permission.launch(Manifest.permission.CAMERA) },
                onStart = { msLeft = RECORD_MS; viewModel.startRecording() },
                onStop = { stopRequested = true },
                onRecordBack = viewModel::recordBack,
                onSkipBack = viewModel::skipBack,
                onRetry = viewModel::retry,
                detailed = detailed,
                onDetailed = viewModel::setDetailed,
                onStartCloseUp = { msLeft = CLOSEUP_MS; viewModel.startCloseUp() },
                onSkipCloseUps = viewModel::skipCloseUps,
                onPhotos = onPhotos,
                camera = {
                    val closeUp = state is PreGradeFlowState.CloseUpReady || state is PreGradeFlowState.CloseUpRecording
                    TiltCameraPreview(recorder, torch, Modifier.fillMaxSize(), liveCheck = !closeUp, forAnalysis = analysisVideo)
                },
            )
        }
    }
}

/** Stateless content; the camera is a slot so tests can render every step. */
@Composable
fun PreGradeFlowContent(
    state: PreGradeFlowState,
    hasCamera: Boolean,
    progress: RecordingProgress,
    onRequestCamera: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRecordBack: () -> Unit,
    onSkipBack: () -> Unit,
    onRetry: () -> Unit,
    detailed: Boolean = false,
    onDetailed: (Boolean) -> Unit = {},
    onStartCloseUp: () -> Unit = {},
    onSkipCloseUps: () -> Unit = {},
    /** "Use photos instead" (mockup approved): on the front's Ready screen and when camera access is refused. */
    onPhotos: () -> Unit = {},
    camera: @Composable () -> Unit,
) {
    val colors = SlablessTheme.colors
    when (state) {
        is PreGradeFlowState.Ready, is PreGradeFlowState.Recording, is PreGradeFlowState.CloseUpReady, is PreGradeFlowState.CloseUpRecording -> {
            val side = when (state) {
                is PreGradeFlowState.Ready -> state.side
                is PreGradeFlowState.Recording -> state.side
                is PreGradeFlowState.CloseUpReady -> state.side
                else -> (state as PreGradeFlowState.CloseUpRecording).side
            }
            val quarter = (state as? PreGradeFlowState.CloseUpReady)?.quarter ?: (state as? PreGradeFlowState.CloseUpRecording)?.quarter
            val recording = state is PreGradeFlowState.Recording || state is PreGradeFlowState.CloseUpRecording
            if (!hasCamera) {
                Message(
                    "Camera access needed",
                    "Pre-grading records a short video of the card. It's analysed on your phone and deleted straight after.",
                    "Allow camera", onRequestCamera,
                    alternative = {
                        Spacer(Modifier.size(12.dp))
                        HorizontalDivider(color = SlablessTheme.colors.border)
                        Spacer(Modifier.size(4.dp))
                        Text(
                            "Or check a photo you already have. From a photo you get centering only: corners, edges and surface need the video.",
                            style = MaterialTheme.typography.bodyMedium, color = SlablessTheme.colors.mutedText, textAlign = TextAlign.Center,
                        )
                        OutlinedButton(shape = ControlShape, onClick = onPhotos, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(SlablessIcons.Photo, contentDescription = null, tint = SlablessTheme.colors.text)
                            Spacer(Modifier.size(8.dp))
                            Text("Use photos instead", color = SlablessTheme.colors.text)
                        }
                    },
                )
                return
            }
            // Over the live camera the card outline must stay visible: text here grows with the phone's text size only
            // up to OVERLAY_MAX_FONT_SCALE (at 200% the instructions and buttons covered the outline).
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, OVERLAY_MAX_FONT_SCALE))) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                camera()
                if (quarter == null) CardGuide(Modifier.fillMaxSize()) else QuarterGuide(quarter, Modifier.fillMaxSize())
                val scrim = Color.Black.copy(alpha = 0.72f)
                val live = progress.live
                Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when {
                        quarter != null && !recording -> "Close-up ${quarter.ordinal + 1} of 4 (${side.label}): the ${quarter.label.lowercase()} corner. " +
                            "The camera zooms in 2×: keep the phone at the usual distance and move it so this corner and half of its two edges " +
                            "fill the frame, as shown. Then press Record and " +
                            if (progress.tilt != null) "rock the phone gently each way: the dial shows how far." else "tilt gently."
                        quarter != null && progress.tilt != null -> when {
                            progress.tilt.tooFar || progress.tilt.allDone -> progress.tilt.prompt
                            else -> "Close-up ${quarter.ordinal + 1} of 4: " + progress.tilt.prompt.replaceFirstChar { it.lowercase() }
                        }
                        quarter != null -> "Tilt gently, keeping the ${quarter.label.lowercase()} corner in the frame"
                        // shorter on the front (approved mockup, Dec 2026): the full version is in How to scan, and the
                        // outline needs the room
                        !recording && progress.tilt != null && side == CardSide.FRONT -> FRONT_READY_TEXT
                        !recording && progress.tilt != null -> "${side.label.replaceFirstChar { it.uppercase() }}: lay the card " +
                            "${if (side == CardSide.FRONT) "face up" else "face down"} on a plain, dark surface and fill the outline. Press Record, " +
                            "then tilt the phone slowly in a circle, so the light passes over the card from every side. " +
                            "Recording stops by itself once every direction is done."
                        !recording -> "${side.label.replaceFirstChar { it.uppercase() }}: lay the card ${if (side == CardSide.FRONT) "face up" else "face down"} on a plain, " +
                            "dark surface and fit it in the frame. Then press Record and slowly tilt the phone toward each side. " +
                            if (live) "Recording stops by itself once it has everything, usually within 10 seconds." else "Recording takes 10 seconds."
                        progress.tilt != null -> (if (live && progress.coverage.cardLost) progress.coverage.hint else null) ?: progress.tilt.prompt
                        live -> progress.coverage.hint ?: "Got everything"
                        else -> TILT_PROMPTS[((RECORD_MS - progress.msLeft) * TILT_PROMPTS.size / RECORD_MS).toInt().coerceIn(0, TILT_PROMPTS.lastIndex)]
                    },
                    color = Color.White,
                    style = if (recording) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(16.dp)
                        .background(scrim, RoundedCornerShape(12.dp))
                        .then(
                            if (recording && progress.tilt?.tooFar == true) Modifier.border(2.dp, TOO_FAR_COLOR, RoundedCornerShape(12.dp)) else Modifier,
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                // "Use photos instead" (mockup approved; smaller than Record on purpose: a photo gives centering only).
                // Up here, between the instructions and the outline: the space under the outline is taken by the
                // controls, and a row more there covered the outline's bottom edge.
                if (quarter == null && !recording && side == CardSide.FRONT) {
                    TextButton(onClick = onPhotos, modifier = Modifier.heightIn(min = 48.dp).background(scrim, RoundedCornerShape(50))) {
                        Icon(SlablessIcons.Photo, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        // one text, so it wraps as a whole on narrow screens or with large text
                        Text(
                            buildAnnotatedString {
                                append("Use photos instead")
                                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Normal)) { append(" · centering only") }
                            },
                            color = Color.White, textAlign = TextAlign.Center,
                        )
                    }
                }
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when {
                        quarter != null && recording && progress.tilt != null -> {
                            TiltDialPanel(
                                progress.tilt, null,
                                doneLine = if (quarter == CardCorner.BOTTOM_RIGHT) "Moving on…" else "Next corner…",
                                doneNote = "Moves on by itself.",
                            )
                            if (!progress.tilt.allDone) {
                                OutlinedButton(
                                    shape = ControlShape,
                                    onClick = onStop,
                                    modifier = Modifier.heightIn(min = 48.dp).background(scrim, RoundedCornerShape(50)),
                                ) { Text("Stop", color = Color.White) }
                            }
                        }
                        quarter != null && recording -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            ProgressRing(progress.msLeft.toFloat() / CLOSEUP_MS, "${((progress.msLeft + 999) / 1000).toInt()}")
                            OutlinedButton(
                                shape = ControlShape,
                                onClick = onStop,
                                modifier = Modifier.heightIn(min = 48.dp).background(scrim, RoundedCornerShape(50)),
                            ) { Text("Stop", color = Color.White) }
                        }
                        quarter != null -> {
                            Button(
                                shape = ControlShape,
                                onClick = onStartCloseUp,
                                modifier = Modifier.heightIn(min = 56.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                            ) { Text("Record close-up ${quarter.ordinal + 1} of 4") }
                            TextButton(onClick = onSkipCloseUps, modifier = Modifier.background(scrim, RoundedCornerShape(50))) {
                                Text("Skip close-ups", color = Color.White)
                            }
                        }
                        recording && progress.tilt != null -> {
                            TiltDialPanel(progress.tilt, progress.coverage.takeIf { live })
                            if (!progress.tilt.allDone) {
                                OutlinedButton(
                                    shape = ControlShape,
                                    onClick = onStop,
                                    modifier = Modifier.heightIn(min = 48.dp).background(scrim, RoundedCornerShape(50)),
                                ) { Text("Stop", color = Color.White) }
                            }
                        }
                        recording && live -> {
                            CoverageChecklist(progress.coverage)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                ProgressRing(progress.coverage.progress, "${(progress.coverage.progress * 100).toInt()}%")
                                OutlinedButton(
                                    shape = ControlShape,
                                    onClick = onStop,
                                    modifier = Modifier.heightIn(min = 48.dp).background(scrim, RoundedCornerShape(50)),
                                ) { Text("Stop", color = Color.White) }
                            }
                        }
                        recording -> ProgressRing(progress.msLeft.toFloat() / RECORD_MS, "${((progress.msLeft + 999) / 1000).toInt()}")
                        else -> {
                            if (side == CardSide.FRONT) {
                                Row(
                                    Modifier
                                        .background(scrim, RoundedCornerShape(12.dp))
                                        .toggleable(value = detailed, role = Role.Switch, onValueChange = onDetailed)
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Column(Modifier.weight(1f, fill = false)) { // leaves the switch its room
                                        Text("Detailed check", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                        Text("Also close-ups of each quarter, ~30 s more per side", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(
                                        checked = detailed, onCheckedChange = null,
                                        colors = SwitchDefaults.colors(checkedTrackColor = colors.primary, checkedThumbColor = colors.onPrimary),
                                    )
                                }
                            }
                            Button(
                                shape = ControlShape,
                                onClick = onStart,
                                modifier = Modifier.heightIn(min = 56.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                            ) { Text("Record ${side.label}") }
                        }
                    }
                }
            }
            }
        }
        is PreGradeFlowState.Analyzing -> Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Analysing the ${state.side.label}…", style = MaterialTheme.typography.titleLarge, color = colors.text)
            LinearProgressIndicator(
                progress = { state.progress },
                color = colors.accent, trackColor = colors.border,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Finding the sharpest frames, flattening the card and measuring the borders. The video is deleted when this finishes.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center,
            )
        }
        is PreGradeFlowState.CardNotFound -> Message(
            "Couldn't find the card",
            "Make sure the whole card is in the frame, on a plain dark surface, with nothing else around it. Then try the ${state.side.label} again.",
            "Try again", onRetry,
        )
        is PreGradeFlowState.Failed -> Message("Something went wrong", state.message, "Try again", onRetry)
        PreGradeFlowState.AskBack -> Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Front done", style = MaterialTheme.typography.titleLarge, color = colors.text)
            Text(
                "Graders look at the back too. Record the back for a more complete estimate, or skip it.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center,
            )
            Button(
                shape = ControlShape,
                onClick = onRecordBack,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Record the back") }
            OutlinedButton(shape = ControlShape, onClick = onSkipBack, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text("Skip, front only", color = colors.text)
            }
        }
        PreGradeFlowState.Saving, is PreGradeFlowState.Done -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
    }
}

@Composable
private fun Message(title: String, body: String, action: String, onAction: () -> Unit, alternative: @Composable () -> Unit = {}) {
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
            shape = ControlShape,
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text(action) }
        alternative()
    }
}

/** The front's Ready instructions with tilt guidance (approved mockup, Dec 2026). */
const val FRONT_READY_TEXT = "Front: card face up on a plain, dark surface, filling the outline. Press Record and tilt slowly in a circle."

/**
 * The flow's top bar (approved mockup, Dec 2026): Close, the title and, while the camera shows, How to scan (help icon)
 * and the torch, where camera apps keep the flash. They used to sit below the card outline, where with the Detailed check
 * switch and Record they covered its bottom edge on an S26-size screen. Both are greyed out while recording.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreGradeTopBar(
    cameraShown: Boolean,
    recording: Boolean,
    torch: Boolean,
    onTorch: (Boolean) -> Unit,
    onHowTo: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = SlablessTheme.colors
    TopAppBar(
        windowInsets = WindowInsets(0),
        title = { Text("New pre-grade", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
        actions = {
            if (cameraShown) {
                IconButton(onClick = onHowTo, enabled = !recording) {
                    Icon(SlablessIcons.Help, contentDescription = "How to scan", tint = if (recording) colors.mutedText else colors.text)
                }
                IconToggleButton(checked = torch, onCheckedChange = onTorch, enabled = !recording) {
                    Icon(
                        SlablessIcons.Flash, contentDescription = if (torch) "Turn light off" else "Turn light on",
                        tint = when {
                            recording -> colors.mutedText
                            torch -> colors.accent
                            else -> colors.text
                        },
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
        ),
    )
}

/** How far text over the live camera grows with the phone's text-size setting (see the camera Box). */
private const val OVERLAY_MAX_FONT_SCALE = 1.15f

@Composable
private fun ProgressRing(fraction: Float, label: String) {
    val colors = SlablessTheme.colors
    Box(Modifier.size(84.dp).background(Color.Black.copy(alpha = 0.72f), CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(76.dp)) {
            val stroke = 6.dp.toPx()
            drawArc(Color.White.copy(alpha = 0.3f), 0f, 360f, false, style = Stroke(stroke))
            drawArc(colors.primary, -90f, 360f * fraction.coerceIn(0f, 1f), false, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(label, style = MaterialTheme.typography.titleMedium, color = Color.White)
    }
}

/** Card found, edges seen and tilt directions covered, on a dark scrim over the camera. */
@Composable
private fun CoverageChecklist(c: Coverage) {
    val colors = SlablessTheme.colors
    val done = colors.primary
    val todo = Color.White.copy(alpha = 0.45f)
    val tiltsDone = c.tiltsDone
    val missing = Tilt.entries.filter { it !in tiltsDone }
    Row(
        Modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Card ${minOf(c.framesWithCard, c.needFrames)} of ${c.needFrames}, edges ${c.edgesDone} of 4, " +
                    if (missing.isEmpty()) "tilted every way" else "still tilt toward " + missing.joinToString(", ") { it.name.lowercase() }
            },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (c.framesDone) "Card ✓" else "Card ${c.framesWithCard}/${c.needFrames}", color = Color.White, style = MaterialTheme.typography.labelLarge)
        Text("Edges ${c.edgesDone}/4", color = Color.White, style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tilt", color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(4.dp))
            listOf(
                Tilt.LEFT to Icons.AutoMirrored.Filled.KeyboardArrowLeft, Tilt.TOP to Icons.Filled.KeyboardArrowUp,
                Tilt.BOTTOM to Icons.Filled.KeyboardArrowDown, Tilt.RIGHT to Icons.AutoMirrored.Filled.KeyboardArrowRight,
            ).forEach { (tilt, icon) -> Icon(icon, contentDescription = null, tint = if (tilt in tiltsDone) done else todo) }
        }
    }
}

/**
 * Guide for a quarter close-up: the frame shows a card twice the usual size, placed so that
 * [quarter]'s corner sits in the matching corner of the frame and the rest runs off-screen.
 */
@Composable
private fun QuarterGuide(quarter: CardCorner, modifier: Modifier) {
    val outline = SlablessTheme.colors.primary
    Canvas(modifier) {
        val h = minOf(size.height * 0.68f, size.width * 0.8f * 88f / 63f)
        val w = h * 63f / 88f
        val frame = Offset((size.width - w) / 2, (size.height - h) / 2)
        drawRect(Color.Black.copy(alpha = 0.35f), size = Size(size.width, frame.y))
        drawRect(Color.Black.copy(alpha = 0.35f), topLeft = Offset(0f, frame.y + h), size = Size(size.width, size.height - frame.y - h))
        drawRect(Color.White.copy(alpha = 0.5f), frame, Size(w, h), style = Stroke(1.dp.toPx()))
        val inset = 0.12f
        val big = Size(w * 2, h * 2)
        val left = if (quarter == CardCorner.TOP_LEFT || quarter == CardCorner.BOTTOM_LEFT) frame.x + w * inset else frame.x + w * (1 - inset) - big.width
        val top = if (quarter == CardCorner.TOP_LEFT || quarter == CardCorner.TOP_RIGHT) frame.y + h * inset else frame.y + h * (1 - inset) - big.height
        clipRect(frame.x, frame.y, frame.x + w, frame.y + h) {
            drawRoundRect(outline, Offset(left, top), big, CornerRadius(big.width * 0.045f), style = Stroke(3.dp.toPx()))
        }
    }
}

/** Card-shaped guide with the outside darkened. */
@Composable
private fun CardGuide(modifier: Modifier) {
    val outline = SlablessTheme.colors.primary
    Canvas(modifier) {
        val h = minOf(size.height * 0.68f, size.width * 0.8f * 88f / 63f)
        val w = h * 63f / 88f
        val topLeft = Offset((size.width - w) / 2, (size.height - h) / 2)
        drawRect(Color.Black.copy(alpha = 0.35f), size = Size(size.width, topLeft.y))
        drawRect(Color.Black.copy(alpha = 0.35f), topLeft = Offset(0f, topLeft.y + h), size = Size(size.width, size.height - topLeft.y - h))
        drawRoundRect(outline, topLeft, Size(w, h), CornerRadius(w * 0.045f), style = Stroke(3.dp.toPx()))
    }
}
