package app.slabless.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.withTimeoutOrNull

/** How long "Removed … Undo" stays up. Material's Long is 10 s (more with some accessibility settings): too long. */
const val UNDO_SHOWN_MS = 4_000L

/**
 * Shows "[message] · Undo" for [UNDO_SHOWN_MS]. Cancelling `showSnackbar` (the timeout) takes the snackbar down,
 * and that counts as dismissed.
 */
suspend fun SnackbarHostState.showUndo(message: String, actionLabel: String = "Undo"): SnackbarResult =
    withTimeoutOrNull(UNDO_SHOWN_MS) {
        showSnackbar(message, actionLabel = actionLabel, duration = SnackbarDuration.Indefinite)
    } ?: SnackbarResult.Dismissed
