package app.slabless.ui.grades

import androidx.compose.runtime.Composable
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessIcons

@Composable
fun GradesScreen() {
    EmptyState(
        icon = SlablessIcons.Grade,
        title = "Pre-grades",
        message = "Pre-grade results will appear here. They are estimates, never official grades.",
    )
}
