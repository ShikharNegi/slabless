package app.slabless.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import app.slabless.data.cards.OwnCardPictures
import app.slabless.data.db.entity.OwnPictureRef
import java.io.File
import app.slabless.theme.SlablessTheme
import coil3.compose.AsyncImage

/**
 * A card's picture from TCGdex, the user's own (an [OwnPictureRef], a file on the phone), or a plain placeholder
 * when there is none: some sets (new promos) have no pictures on TCGdex yet, and one appears by itself once added,
 * because card details are re-read with every price refresh. Also shown when the picture can't be loaded
 * (offline). [modifier] sets the size; [label] adds "No picture yet" for large pictures, and [onAdd] an
 * "Add a picture" button under it (the card page).
 */
@Composable
fun CardPicture(
    url: String?,
    shape: Shape,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    label: Boolean = false,
    onAdd: (() -> Unit)? = null,
) {
    var failed by remember(url) { mutableStateOf(false) }
    val context = LocalContext.current
    val model: Any? = url?.let { ref -> OwnPictureRef.fileName(ref)?.let { File(File(context.filesDir, OwnCardPictures.DIR), it) } ?: ref }
    if (url == null || failed) {
        val colors = SlablessTheme.colors
        Box(
            modifier.clip(shape).background(colors.surface).border(1.dp, colors.border, shape)
                .then(if (onAdd != null) Modifier.clickable(role = Role.Button, onClick = onAdd) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(SlablessIcons.Collection, contentDescription = null, tint = colors.mutedText, modifier = Modifier.size(if (label) 32.dp else 20.dp))
                if (label) {
                    Text(
                        "No picture yet", style = MaterialTheme.typography.labelMedium, color = colors.mutedText,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                if (onAdd != null) {
                    Row(Modifier.padding(top = 6.dp, start = 6.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = colors.text, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add a picture", style = MaterialTheme.typography.labelLarge, color = colors.text, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    } else {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onError = { failed = true },
            modifier = modifier.clip(shape),
        )
    }
}
