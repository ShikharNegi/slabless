package app.slabless.ui.cardpage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.ControlShape
import app.slabless.ui.components.SlablessIcons
import coil3.compose.AsyncImage
import java.io.File

/** Where adding the user's own card picture stands (null: nothing open). */
sealed interface PictureStep {
    /** The "A picture for …" sheet. */
    data object Choosing : PictureStep
    /** Finding and straightening the card in a photo. */
    data object Working : PictureStep
    /** Straightened, waiting for "Use this picture". */
    data class Ready(val file: File) : PictureStep
    data object CardNotFound : PictureStep
    data object Unreadable : PictureStep
}

/** The pre-grade picture the sheet offers: the newest pre-grade of the card that has one. */
data class PreGradePicture(val preGradeId: Long, val file: File, val label: String)

/**
 * Adding the user's own picture of a card TCGdex has none for (mockup approved Dec 2026): the sheet (a pre-grade's
 * picture, a photo, the gallery; Remove when there is one), then for photos "Use this picture?".
 */
@Composable
fun OwnPictureFlow(
    step: PictureStep?,
    cardName: String,
    preGrade: PreGradePicture?,
    hasOwn: Boolean,
    onPhoto: (Uri) -> Unit,
    onPreGrade: (Long) -> Unit,
    onRemove: () -> Unit,
    onUse: () -> Unit,
    onChooseAgain: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    // The camera app writes the photo into the app's cache (shared through the FileProvider, cache/camera/)
    var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = cameraUri
        if (saved && uri != null) onPhoto(uri) else onChooseAgain()
    }
    fun launchCamera() {
        val uri = cameraFileUri(context)
        cameraUri = uri
        takePhoto.launch(uri)
    }
    // Slabless declares the camera permission (for scanning), so Android lets it start the camera app only once
    // that permission is granted
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera()
    }
    // Android's photo picker: pictures only, no storage permission
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPhoto(uri) else onChooseAgain()
    }

    when (step) {
        null -> Unit
        PictureStep.Choosing -> PictureSheet(
            cardName, preGrade, hasOwn,
            onPreGrade = onPreGrade,
            onTakePhoto = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                else askCamera.launch(Manifest.permission.CAMERA)
            },
            onChoosePhoto = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onRemove = onRemove,
            onDismiss = onClose,
        )
        else -> Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            PictureCheckContent(step, onUse = onUse, onTryAnother = onChooseAgain, onClose = onClose)
        }
    }
}

private fun cameraFileUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { deleteRecursively(); mkdirs() }
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(dir, "card-${System.currentTimeMillis()}.jpg"))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PictureSheet(
    cardName: String,
    preGrade: PreGradePicture?,
    hasOwn: Boolean,
    onPreGrade: (Long) -> Unit,
    onTakePhoto: () -> Unit,
    onChoosePhoto: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SlablessTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Text("A picture for $cardName", style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.size(6.dp))
            Text(
                "Shown wherever this card appears: card page, Collection and Home.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
            Spacer(Modifier.size(8.dp))
            if (preGrade != null) {
                SheetRow(
                    "Use your pre-grade picture", "${preGrade.label} · already straightened",
                    onClick = { onPreGrade(preGrade.preGradeId) },
                ) {
                    AsyncImage(
                        preGrade.file, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(44.dp).aspectRatio(63f / 88f).background(colors.background, RoundedCornerShape(4.dp)),
                    )
                }
                HorizontalDivider(color = colors.border)
            }
            SheetRow("Take a photo", "From straight above, on a plain surface", onTakePhoto) { SheetIcon(SlablessIcons.Camera) }
            HorizontalDivider(color = colors.border)
            SheetRow("Choose from your photos", "The card is found and straightened", onChoosePhoto) { SheetIcon(SlablessIcons.Photo) }
            if (hasOwn) {
                HorizontalDivider(color = colors.border)
                SheetRow("Remove your picture", "Back to “No picture yet”", onRemove) { SheetIcon(Icons.Default.Delete) }
            }
            Spacer(Modifier.size(12.dp))
            Text(
                "Kept on this phone and in backups with pictures. When the card database adds its own picture, that one is shown instead.",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
    }
}

@Composable
private fun SheetRow(title: String, detail: String, onClick: () -> Unit, leading: @Composable () -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        leading()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.text)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        }
    }
}

@Composable
private fun SheetIcon(icon: ImageVector) {
    val colors = SlablessTheme.colors
    Box(Modifier.size(44.dp).background(colors.background, ControlShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = colors.text, modifier = Modifier.size(20.dp))
    }
}

/** "Use this picture?" after a photo: working, the straightened card, or why it didn't work. */
@Composable
fun PictureCheckContent(step: PictureStep, onUse: () -> Unit, onTryAnother: () -> Unit, onClose: () -> Unit) {
    val colors = SlablessTheme.colors
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.text) }
                Text(
                    if (step is PictureStep.Ready || step == PictureStep.Working) "Use this picture?" else "Try another picture",
                    style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() },
                )
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                when (step) {
                    PictureStep.Working -> {
                        CircularProgressIndicator(color = colors.accent)
                        Text("Finding the card…", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                    }
                    is PictureStep.Ready -> {
                        AsyncImage(
                            step.file, contentDescription = "Your picture of the card, straightened", contentScale = ContentScale.Fit,
                            modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(63f / 88f),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = colors.successText, modifier = Modifier.size(18.dp))
                            Text("Card found and straightened", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                        }
                    }
                    else -> {
                        Text(
                            if (step == PictureStep.Unreadable) "Couldn't open that photo." else "Couldn't find the card's edges.",
                            style = MaterialTheme.typography.bodyLarge, color = colors.text, textAlign = TextAlign.Center,
                        )
                        Text(
                            "Take it from straight above, with the whole card in the picture and a plain surface around it.",
                            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step is PictureStep.Ready) {
                    Button(
                        onClick = onUse, shape = ControlShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) { Text("Use this picture") }
                }
                if (step != PictureStep.Working) {
                    OutlinedButton(onClick = onTryAnother, shape = ControlShape, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text("Try another", color = colors.text)
                    }
                }
            }
        }
    }
}
