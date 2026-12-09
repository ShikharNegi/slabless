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

    val Minus: ImageVector = icon("Minus", "M5,11h14v2h-14z")
    /** A crescent moon: a theme that only comes in dark. */
    val DarkOnly: ImageVector = icon("DarkOnly", "M12,3a9,9 0 1 0 9,9a7,7 0 0 1 -9,-9z")
    val Keyboard: ImageVector = icon(
        "Keyboard",
        "M4,5h16a2,2 0 0 1 2,2v10a2,2 0 0 1 -2,2h-16a2,2 0 0 1 -2,-2v-10a2,2 0 0 1 2,-2z" +
            "M4,7v10h16v-10z" +
            "M6,9h2v2h-2zM10,9h2v2h-2zM14,9h2v2h-2zM6,13h2v2h-2zM16,13h2v2h-2zM10,13h4v2h-4zM18,9h2v2h-2z",
    )
    val Flash: ImageVector = icon("Flash", "M7,2v11h3v9l7,-12h-4l4,-8z")
    /** A light bulb (outline): tips. */
    val Lamp: ImageVector = icon(
        "Lamp",
        "M12,2a7,7 0 0 0 -4,12.7v2.3a1,1 0 0 0 1,1h6a1,1 0 0 0 1,-1v-2.3a7,7 0 0 0 -4,-12.7z " +
            "M12,4a5,5 0 0 1 2.9,9.1l-0.9,0.6v2.3h-4v-2.3l-0.9,-0.6a5,5 0 0 1 2.9,-9.1z M9,19h6v2h-6z",
    )
    /** A box with an arrow out of its corner: opens a web page. */
    val OpenInNew: ImageVector = icon(
        "OpenInNew",
        "M14,3h7v7h-2v-3.6l-8.3,8.3l-1.4,-1.4l8.3,-8.3h-3.6z" +
            "M5,5h6v2h-6v12h12v-6h2v6a2,2 0 0 1 -2,2h-12a2,2 0 0 1 -2,-2v-12a2,2 0 0 1 2,-2z",
    )
    val Stop: ImageVector = icon("Stop", "M6,6h12v12h-12z")
    /** A question mark in a circle: How to scan. */
    val Help: ImageVector = icon(
        "Help",
        "M2,12a10,10 0 1,0 20,0a10,10 0 1,0 -20,0z M4,12a8,8 0 1,0 16,0a8,8 0 1,0 -16,0z " +
            "M12,6a3.5,3.5 0 0 0 -3.5,3.5h2a1.5,1.5 0 1 1 2.2,1.3c-1,0.6 -1.7,1.3 -1.7,2.7v0.5h2v-0.4c0,-0.6 0.3,-0.9 0.9,-1.3a3.5,3.5 0 0 0 -1.9,-6.3z " +
            "M11,16h2v2h-2z",
    )
    /** List and grid views of the collection. */
    val ListView: ImageVector = icon("ListView", "M4,5h2v2h-2z M9,5h11v2h-11z M4,11h2v2h-2z M9,11h11v2h-11z M4,17h2v2h-2z M9,17h11v2h-11z")
    val GridView: ImageVector = icon(
        "GridView",
        "M4,4h7v8h-7z M6,6v4h3v-4z M13,4h7v8h-7z M15,6v4h3v-4z M4,14h7v7h-7z M6,16v3h3v-3z M13,14h7v7h-7z M15,16v3h3v-3z",
    )
    /** Two cards stacked: Collection's "By set" view. */
    val Sets: ImageVector = icon("Sets", "M8,3h12v14h-2v-12h-10z M4,7h12v14h-12z M6,9v10h8v-10z")
    /** Two arrows, one each way: the trade sheet. */
    val Trade: ImageVector = icon(
        "Trade",
        "M3,6h14.2l-2.6,-2.6l1.4,-1.4l5,5l-5,5l-1.4,-1.4l2.6,-2.6h-14.2z M21,16h-14.2l2.6,-2.6l-1.4,-1.4l-5,5l5,5l1.4,-1.4l-2.6,-2.6h14.2z",
    )
    /** A photo (frame, sun, hills): "Use photos instead". */
    val Photo: ImageVector = icon(
        "Photo",
        "M3,5h18v14h-18z M5,7v10h14v-10z M7.5,9.5a1.5,1.5 0 1 0 3,0a1.5,1.5 0 1 0 -3,0z M6,16l4,-4.5l3,3l2,-2l3,3.5z",
    )
    val Clock: ImageVector = icon(
        "Clock",
        "M2,12a10,10 0 1,0 20,0a10,10 0 1,0 -20,0z M4,12a8,8 0 1,0 16,0a8,8 0 1,0 -16,0z " +
            "M11,7h2v4.42l3.4,1.96l-1,1.73l-4.4,-2.54z",
    )

    private fun icon(name: String, path: String) = ImageVector.Builder(
        name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd).build()
}
