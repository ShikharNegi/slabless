package app.slabless.ui.grades

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessIcons

const val RECORD_MS = 10_000L

/** Prompts shown while recording, each for a quarter of the time. */
val TILT_PROMPTS = listOf("Slowly tilt left", "Now tilt right", "Tilt forward", "Tilt back")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreGradeFlowScreen(onClose: () -> Unit, onDone: (Long) -> Unit, viewModel: PreGradeFlowViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val colors = SlablessTheme.colors
    val recorder = remember { TiltRecorder() }
    var torch by rememberSaveable { mutableStateOf(true) }
    var msLeft by remember { mutableLongStateOf(RECORD_MS) }

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) permission.launch(Manifest.permission.CAMERA) }

    // Recording is driven here because CameraX lives in the UI layer (bound to the screen).
    val current = state
    LaunchedEffect(current) {
        if (current is PreGradeFlowState.Recording) {
            val ok = recorder.record(context, current.file, RECORD_MS) { msLeft = it }
            viewModel.onRecorded(ok)
        }
        if (current is PreGradeFlowState.Done) onDone(current.id)
    }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("New pre-grade") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            PreGradeFlowContent(
                state = state,
                hasCamera = hasCamera,
                msLeft = msLeft,
                torch = torch,
                onTorch = { torch = it },
                onRequestCamera = { permission.launch(Manifest.permission.CAMERA) },
                onStart = { msLeft = RECORD_MS; viewModel.startRecording() },
                onRecordBack = viewModel::recordBack,
                onSkipBack = viewModel::skipBack,
                onRetry = viewModel::retry,
                camera = { TiltCameraPreview(recorder, torch, Modifier.fillMaxSize()) },
            )
        }
    }
}

/** Stateless content; the camera is a slot so tests can render every step. */
@Composable
fun PreGradeFlowContent(
    state: PreGradeFlowState,
    hasCamera: Boolean,
    msLeft: Long,
    torch: Boolean,
    onTorch: (Boolean) -> Unit,
    onRequestCamera: () -> Unit,
    onStart: () -> Unit,
    onRecordBack: () -> Unit,
    onSkipBack: () -> Unit,
    onRetry: () -> Unit,
    camera: @Composable () -> Unit,
) {
    val colors = SlablessTheme.colors
    when (state) {
        is PreGradeFlowState.Ready, is PreGradeFlowState.Recording -> {
            val side = if (state is PreGradeFlowState.Ready) state.side else (state as PreGradeFlowState.Recording).side
            val recording = state is PreGradeFlowState.Recording
            if (!hasCamera) {
                Message(
                    "Camera access needed",
                    "Pre-grading records a short video of the card. It's analysed on your phone and deleted straight after.",
                    "Allow camera", onRequestCamera,
                )
                return
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                camera()
                CardGuide(Modifier.fillMaxSize())
                val scrim = Color.Black.copy(alpha = 0.72f)
                Text(
                    if (recording) {
                        TILT_PROMPTS[((RECORD_MS - msLeft) * TILT_PROMPTS.size / RECORD_MS).toInt().coerceIn(0, TILT_PROMPTS.lastIndex)]
                    } else {
                        "${side.label.replaceFirstChar { it.uppercase() }}: lay the card ${if (side == CardSide.FRONT) "face up" else "face down"} on a plain, " +
                            "dark surface and fit it in the frame. Then press Record and slowly tilt the phone for 10 seconds."
                    },
                    color = Color.White,
                    style = if (recording) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(16.dp)
                        .background(scrim, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (recording) {
                        CountdownRing(msLeft)
                    } else {
                        Button(
                            onClick = onStart,
                            modifier = Modifier.heightIn(min = 56.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                        ) { Text("Record ${side.label}") }
                    }
                }
                IconToggleButton(
                    checked = torch,
                    onCheckedChange = onTorch,
                    enabled = !recording,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp).background(scrim, CircleShape),
                ) {
                    Icon(SlablessIcons.Flash, contentDescription = if (torch) "Turn light off" else "Turn light on", tint = if (torch) colors.primary else Color.White)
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
                onClick = onRecordBack,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Record the back") }
            OutlinedButton(onClick = onSkipBack, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text("Skip, front only", color = colors.text)
            }
        }
        PreGradeFlowState.Saving, is PreGradeFlowState.Done -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
    }
}

@Composable
private fun Message(title: String, body: String, action: String, onAction: () -> Unit) {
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
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text(action) }
    }
}

@Composable
private fun CountdownRing(msLeft: Long) {
    val colors = SlablessTheme.colors
    val seconds = ((msLeft + 999) / 1000).toInt()
    Box(Modifier.size(84.dp).background(Color.Black.copy(alpha = 0.72f), CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(76.dp)) {
            val stroke = 6.dp.toPx()
            drawArc(Color.White.copy(alpha = 0.3f), 0f, 360f, false, style = Stroke(stroke))
            drawArc(colors.primary, -90f, 360f * msLeft / RECORD_MS, false, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text("$seconds", style = MaterialTheme.typography.headlineSmall, color = Color.White)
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
