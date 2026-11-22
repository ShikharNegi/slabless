package app.slabless.ui.components

import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Original icons not in material-icons-core (which keeps the APK smaller than icons-extended). */
object SlablessIcons {
    val Collection: ImageVector = icon(
        "Collection",
        "M8,3h11a2,2 0 0 1 2,2v12a2,2 0 0 1 -2,2h-11a2,2 0 0 1 -2,-2v-12a2,2 0 0 1 2,-2z" +
            "M8,5v12h11v-12z" +
            "M3,7h2v14h11v2h-11a2,2 0 0 1 -2,-2z",
    )
    val Grade: ImageVector = icon(
        "Grade",
        "M12,2a7,7 0 1 1 0,14a7,7 0 1 1 0,-14z" +
            "M12,4a5,5 0 1 0 0,10a5,5 0 1 0 0,-10z" +
            "M7.6,15.2l-1.6,6.8l6,-2.6l6,2.6l-1.6,-6.8l-1.9,1l0.8,3l-3.3,-1.4l-3.3,1.4l0.8,-3z",
    )
    val Camera: ImageVector = icon(
        "Camera",
        "M9,3l-1.8,2h-3.2a2,2 0 0 0 -2,2v12a2,2 0 0 0 2,2h16a2,2 0 0 0 2,-2v-12a2,2 0 0 0 -2,-2h-3.2l-1.8,-2z" +
            "M12,8a5,5 0 1 1 0,10a5,5 0 1 1 0,-10z" +
            "M12,10a3,3 0 1 0 0,6a3,3 0 1 0 0,-6z",
    )
    val Tilt: ImageVector = icon(
        "Tilt",
        "M7.5,4.2l9.7,-1.7a2,2 0 0 1 2.3,1.6l2.1,12a2,2 0 0 1 -1.6,2.3l-9.7,1.7a2,2 0 0 1 -2.3,-1.6l-2.1,-12a2,2 0 0 1 1.6,-2.3z" +
            "M7.9,6.1l2.1,12l9.7,-1.7l-2.1,-12z" +
            "M2,9h2v9a2,2 0 0 0 2,2h2v2h-2a4,4 0 0 1 -4,-4z",
    )

    private fun icon(name: String, path: String) = ImageVector.Builder(
        name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd).build()
}
