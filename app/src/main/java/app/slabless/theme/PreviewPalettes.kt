package app.slabless.theme

/**
 * Classic palettes duplicated in code for Compose @Preview only (previews can't read assets
 * through Hilt). The real app always uses assets/themes.json.
 */
object PreviewPalettes {
    val ClassicLight: ThemePalette = ThemeCatalogParser.parse(
        """{"schemaVersion":1,"themes":[{"id":"classic","name":"Classic","tier":"base","variants":{
        "light":{"background":"#F6F5F1","surface":"#FFFFFF","border":"#E4E2DC","text":"#17181C",
        "mutedText":"#5F6168","primary":"#F2C14E","onPrimary":"#15130D","accent":"#8A5A00",
        "success":"#15803D","warning":"#B42318"},
        "dark":{"background":"#0F1115","surface":"#1A1D24","border":"#2A2E37","text":"#F4F4F5",
        "mutedText":"#A1A1AA","primary":"#F2C14E","onPrimary":"#15130D","accent":"#F2C14E",
        "success":"#6EE7A8","warning":"#FF8A80"}}}]}""",
    ).default.light!!

    val ClassicDark: ThemePalette get() = ThemeCatalogParser.parse(
        """{"schemaVersion":1,"themes":[{"id":"classic","name":"Classic","tier":"base","variants":{
        "dark":{"background":"#0F1115","surface":"#1A1D24","border":"#2A2E37","text":"#F4F4F5",
        "mutedText":"#A1A1AA","primary":"#F2C14E","onPrimary":"#15130D","accent":"#F2C14E",
        "success":"#6EE7A8","warning":"#FF8A80"}}}]}""",
    ).default.dark!!
}
