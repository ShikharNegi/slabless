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

    /**
     * Saved result pictures include 8 mm of the table around the card, so the card's own
     * edge is visible and can be corrected by hand even if detection was several mm off.
     */
    const val MARGIN_PX = 80
    const val FRAMED_WIDTH_PX = WIDTH_PX + 2 * MARGIN_PX
    const val FRAMED_HEIGHT_PX = HEIGHT_PX + 2 * MARGIN_PX
}
