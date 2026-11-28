package app.slabless.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono

/**
 * The slab label: a framed strip with the estimated range in figures, like the label on a graded card's case.
 * It is the app's one signature detail, so it only appears where a grade is shown. [highlighted] = the theme's
 * accent frame (the newest or chosen result); otherwise a quiet frame.
 */
@Composable
fun GradeSlab(range: String, modifier: Modifier = Modifier, highlighted: Boolean = true) {
    val colors = SlablessTheme.colors
    Surface(
        modifier = modifier.widthIn(min = 64.dp),
        shape = RoundedCornerShape(8.dp),
        color = colors.surface,
        border = BorderStroke(2.dp, if (highlighted) colors.accent else colors.border),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Est.", fontSize = 11.sp, lineHeight = 16.sp, color = if (highlighted) colors.accentText else colors.mutedText)
            Text(
                range,
                style = MaterialTheme.typography.titleLarge.mono().copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
                color = colors.text,
            )
        }
    }
}

/** "New" for a result you haven't opened yet: a small dot and the word, in the theme's success colour. */
@Composable
fun NewMark(modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(colors.success, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text("New", style = MaterialTheme.typography.labelMedium, color = colors.successText)
    }
}
