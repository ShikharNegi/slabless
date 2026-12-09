package app.slabless.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import app.slabless.ui.components.SlablessIcons
import kotlinx.serialization.Serializable

/** Type-safe navigation routes: serializable objects instead of URL strings. */
@Serializable data object HomeRoute
@Serializable data object CollectionRoute
@Serializable data object GradesRoute
@Serializable data object SettingsRoute
@Serializable data object ScanRoute
/** Pick the right card for a scan that was saved while offline. */
@Serializable data class PendingScanRoute(val pendingId: Long)
/** One card with all its variants: owned copies, quick add, prices. */
@Serializable data class CardPageRoute(val cardId: String)
/** Record and analyse a card (front, optionally back); [cardId]: started from that card's page, so linked to it. */
@Serializable data class PreGradeFlowRoute(val cardId: String? = null)
/** Check a photo: centering from gallery photos (no video). */
/** Check a photo; [cardId]: started from that card (via the pre-grade camera opened from its card page), linked to it. */
@Serializable data class PhotoCheckRoute(val cardId: String? = null)
/** Find the card a pre-grade is of ([query]: what was read on it), or remove its link. */
@Serializable data class LinkCardRoute(val preGradeId: Long, val query: String = "")
/** One pre-grade's results. */
@Serializable data class PreGradeResultRoute(val id: Long)
/** A detailed check being analysed in the background: its progress (opens the result when done). */
@Serializable data class PreGradeAnalysingRoute(val id: Long)

/** Hand-correcting the centering lines of one side of a pre-grade. */
@Serializable data class PreGradeAdjustRoute(val id: Long, val back: Boolean)

@Serializable data class PreGradeAddFlawRoute(val id: Long)
/** Settings → Your data → the card-back spots the user called Not a flaw. */
@Serializable data object RememberedSpotsRoute
/** Create, rename, recolour, reorder and delete binders. */
@Serializable data object ManageBindersRoute
/** Pick the card shown on a binder's tile ("Choose cover card"). */
@Serializable data class BinderCoverRoute(val binderId: Long)
/**
 * The sets list ("Sets" on Collection): progress per set, opened with Collection's binder filter ([binderId], or
 * [unsorted]; neither = All).
 */
@Serializable data class SetsRoute(val binderId: Long? = null, val unsorted: Boolean = false)
/**
 * Find a card by name or number to add it manually; [query] is searched for straight away. [forTrade]: from the trade
 * sheet, a tap puts the card on its "Looking for" list.
 */
@Serializable data class SearchRoute(val query: String = "", val forTrade: Boolean = false)
/** The trade sheet: cards for trade and cards looked for, shared as a picture. */
@Serializable data object TradeSheetRoute
/** The collection's value over time. */
@Serializable data object ValueRoute
/** One set: how complete it is, every card by number (set progress). */
@Serializable data class SetPageRoute(val setId: String)
/** Check the scan batch, set details for all cards and add them. */
@Serializable data object ScanReviewRoute

enum class TopLevelDestination(val route: Any, val label: String, val icon: ImageVector) {
    HOME(HomeRoute, "Home", Icons.Filled.Home),
    COLLECTION(CollectionRoute, "Collection", SlablessIcons.Collection),
    GRADES(GradesRoute, "Grades", SlablessIcons.Grade),
    SETTINGS(SettingsRoute, "Settings", Icons.Filled.Settings),
}
