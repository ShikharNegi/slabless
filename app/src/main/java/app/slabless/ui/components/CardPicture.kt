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
import app.slabless.theme.SlablessTheme
import coil3.compose.AsyncImage

/**
 * A card's picture from TCGdex, or a plain placeholder when there is none: some sets (new promos)
 * have no pictures on TCGdex yet, and one appears by itself once added, because card details are
 * re-read with every price refresh. Also shown when the picture can't be loaded (offline).
 * [modifier] sets the size; [label] adds "No picture yet" for large pictures.
 */
@Composable
fun CardPicture(
    url: String?,
    shape: Shape,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    label: Boolean = false,
) {
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        val colors = SlablessTheme.colors
        Box(
            modifier.clip(shape).background(colors.surface).border(1.dp, colors.border, shape),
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
            }
        }
    } else {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onError = { failed = true },
            modifier = modifier.clip(shape),
        )
    }
}
