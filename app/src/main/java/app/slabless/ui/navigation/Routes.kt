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

enum class TopLevelDestination(val route: Any, val label: String, val icon: ImageVector) {
    HOME(HomeRoute, "Home", Icons.Filled.Home),
    COLLECTION(CollectionRoute, "Collection", SlablessIcons.Collection),
    GRADES(GradesRoute, "Grades", SlablessIcons.Grade),
    SETTINGS(SettingsRoute, "Settings", Icons.Filled.Settings),
}
