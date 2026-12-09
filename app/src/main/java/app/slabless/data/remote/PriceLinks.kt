package app.slabless.data.remote

/**
 * Links from a printing's price to the marketplace's own listing, by the product numbers TCGdex gives
 * ([TcgdexVariants.cardmarketProductId], [TcgdexVariants.tcgplayerProductId]). They open in the phone's browser,
 * or the marketplace's app when it handles the address; the app itself sends nothing.
 */
object PriceLinks {
    /**
     * Cardmarket's product address by number (tried on the owner's phone, Dec 2026: opens the product). It needs the
     * site's game folder, which Cardmarket names after the game; it's part of the address only, never shown (without
     * it: page not found). Keep this the only place it's written.
     */
    fun cardmarket(productId: Long): String = "https://www.cardmarket.com/en/$CARDMARKET_GAME/Products?idProduct=$productId"

    private const val CARDMARKET_GAME = "Pokemon"

    /** TCGplayer's product page (checked: opens the product). */
    fun tcgplayer(productId: Long): String = "https://www.tcgplayer.com/product/$productId"
}
