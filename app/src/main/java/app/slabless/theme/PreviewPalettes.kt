package app.slabless.theme

/**
 * Default ("Slabless", logo colours) palettes duplicated in code for Compose @Preview only (previews can't read assets
 * through Hilt). The real app always uses assets/themes.json.
 */
object PreviewPalettes {
    val ClassicLight: ThemePalette = ThemeCatalogParser.parse(
        """{"schemaVersion":1,"themes":[{"id":"classic","name":"Slabless","tier":"base","variants":{
        "light":{"background":"#D6EBFA","surface":"#F4FAFE","border":"#B3D3EC","text":"#0E1C28",
        "mutedText":"#405A6E","primary":"#2B8FD6","onPrimary":"#0E1C28","accent":"#F28A2E",
        "success":"#127437","warning":"#C8174A"},
        "dark":{"background":"#0A1420","surface":"#122233","border":"#22384E","text":"#F1F6FA",
        "mutedText":"#AFC1D1","primary":"#2B8FD6","onPrimary":"#0B0F14","accent":"#F28A2E",
        "success":"#6EE7A8","warning":"#EC517A"}}}]}""",
    ).default.light!!

    val ClassicDark: ThemePalette get() = ThemeCatalogParser.parse(
        """{"schemaVersion":1,"themes":[{"id":"classic","name":"Slabless","tier":"base","variants":{
        "dark":{"background":"#0A1420","surface":"#122233","border":"#22384E","text":"#F1F6FA",
        "mutedText":"#AFC1D1","primary":"#2B8FD6","onPrimary":"#0B0F14","accent":"#F28A2E",
        "success":"#6EE7A8","warning":"#EC517A"}}}]}""",
    ).default.dark!!
}
