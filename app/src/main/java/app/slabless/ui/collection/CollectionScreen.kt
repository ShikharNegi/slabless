package app.slabless.ui.collection

import androidx.compose.runtime.Composable
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessIcons

@Composable
fun CollectionScreen() {
    EmptyState(
        icon = SlablessIcons.Collection,
        title = "Your collection",
        message = "Cards you scan will appear here.",
    )
}
