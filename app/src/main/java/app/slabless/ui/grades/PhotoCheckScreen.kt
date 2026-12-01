package app.slabless.ui.grades

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.PhotoCheckResult
import app.slabless.data.grading.PhotoChecker
import app.slabless.grading.CardFace
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.CardShape
import app.slabless.ui.components.ControlShape
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Check a photo (mockup approved): pick a front (and optionally a back) photo, then measure it. */
data class PhotoCheckUi(
    val front: Uri? = null,
    val back: Uri? = null,
    val checking: Boolean = false,
    /** Why the last check didn't work (no card found, photo couldn't be opened). */
    val problem: String? = null,
    /** Saved: the result to open. */
    val doneId: Long? = null,
)

@HiltViewModel
class PhotoCheckViewModel @Inject constructor(private val checker: PhotoChecker, savedState: SavedStateHandle) : ViewModel() {
    /** Started from a card page (via the pre-grade camera): the photo check is of that card. */
    private val cardId: String? = savedState.get<String>(CARD_ID)
    private val _state = MutableStateFlow(PhotoCheckUi())
    val state: StateFlow<PhotoCheckUi> = _state.asStateFlow()

    fun setFront(uri: Uri) { _state.value = _state.value.copy(front = uri, problem = null) }
    fun setBack(uri: Uri) { _state.value = _state.value.copy(back = uri, problem = null) }

    fun check() {
        val s = _state.value
        val front = s.front ?: return
        if (s.checking) return
        _state.value = s.copy(checking = true, problem = null)
        viewModelScope.launch {
            val result = try {
                checker.check(front, s.back, cardId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _state.value = when (result) {
                is PhotoCheckResult.Saved -> _state.value.copy(checking = false, doneId = result.id)
                is PhotoCheckResult.CardNotFound -> _state.value.copy(
                    checking = false,
                    problem = "Couldn't find the card in the ${result.face.word()} photo. Try one taken from straight above, " +
                        "with the whole card in view on a plain surface.",
                )
                is PhotoCheckResult.Unreadable -> _state.value.copy(checking = false, problem = "Couldn't open the ${result.face.word()} photo.")
                null -> _state.value.copy(checking = false, problem = "Something went wrong checking the photo. Try again.")
            }
        }
    }

    private fun CardFace.word() = if (this == CardFace.FRONT) "front" else "back"
}

@Composable
fun PhotoCheckScreen(onClose: () -> Unit, onDone: (Long) -> Unit, viewModel: PhotoCheckViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Android's photo picker: shows only pictures, needs no storage permission, and hands back the chosen one
    val pickFront = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::setFront) }
    val pickBack = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::setBack) }
    val images = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    LaunchedEffect(state.doneId) { state.doneId?.let(onDone) }
    PhotoCheckContent(
        state, onBack = onClose,
        onPickFront = { pickFront.launch(images) }, onPickBack = { pickBack.launch(images) },
        onCheck = viewModel::check,
    )
}

@Composable
fun PhotoCheckContent(state: PhotoCheckUi, onBack: () -> Unit, onPickFront: () -> Unit, onPickBack: () -> Unit, onCheck: () -> Unit) {
    val colors = SlablessTheme.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.padding(end = 4.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.text)
            }
            Text("Check a photo", style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() })
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(
                "Pick a photo from your gallery. From a photo the app measures centering and finds which card it is. " +
                    "Corners and edges are shown for you to look at; grading them, and the surface, needs a video check.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PhotoSlot("Front", null, state.front, "Choose the front photo", onPickFront, Modifier.weight(1f))
                PhotoSlot("Back", "(optional)", state.back, "Choose the back photo", onPickBack, Modifier.weight(1f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("For a good measurement", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                listOf(
                    "Taken from straight above, the whole card in view",
                    "On a plain surface that isn't the card's colour",
                    "No glare on the borders; out of a sleeve or case",
                ).forEachIndexed { i, tip ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${i + 1}", style = MaterialTheme.typography.bodyMedium.mono(), color = colors.mutedText)
                        Text(tip, style = MaterialTheme.typography.bodyMedium, color = colors.text)
                    }
                }
            }
            state.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.warningText) }
        }
        Button(
            onClick = onCheck,
            enabled = state.front != null && !state.checking,
            shape = ControlShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary, contentColor = colors.onPrimary,
                disabledContainerColor = colors.surface, disabledContentColor = colors.mutedText,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            if (state.checking) {
                CircularProgressIndicator(color = colors.mutedText, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(12.dp))
                Text("Checking…")
            } else {
                Text(
                    when {
                        state.front == null -> "Choose a front photo first"
                        state.back != null -> "Check both sides"
                        else -> "Check the front"
                    },
                )
            }
        }
    }
}

@Composable
private fun PhotoSlot(label: String, note: String?, uri: Uri?, chooseLabel: String, onPick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            note?.let { Text(" $it", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText) }
        }
        Surface(
            onClick = onPick,
            shape = CardShape,
            color = Color.Transparent,
            border = BorderStroke(1.5.dp, colors.border),
            modifier = Modifier.fillMaxWidth().aspectRatio(63f / 88f),
        ) {
            if (uri != null) {
                coil3.compose.AsyncImage(
                    uri, contentDescription = "$label photo chosen. Tap to choose another", contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Text(chooseLabel, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.mutedText, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}
