package app.slabless.grading

/**
 * Standard trading-card size and the resolution cards are flattened to.
 * 10 px per mm keeps measurements in whole tenths of a millimetre.
 */
object CardGeometry {
    const val WIDTH_MM = 63.0
    const val HEIGHT_MM = 88.0
    const val PX_PER_MM = 10.0
    const val WIDTH_PX = 630
    const val HEIGHT_PX = 880
    /** Portrait width/height ratio (≈ 0.716). */
    const val ASPECT = WIDTH_MM / HEIGHT_MM
}
