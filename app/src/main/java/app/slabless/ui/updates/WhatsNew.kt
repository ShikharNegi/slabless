package app.slabless.ui.updates

/** One version's changes, as "What's new" lists them. */
class Release(
    val versionCode: Int,
    val versionName: String,
    val new: List<String> = emptyList(),
    val better: List<String> = emptyList(),
    val fixed: List<String> = emptyList(),
) {
    /** The same list as Play's release notes (paste it into Play Console; at most 500 characters). */
    val playNotes: String
        get() = listOf("New" to new, "Better" to better, "Fixed" to fixed).filter { it.second.isNotEmpty() }
            .joinToString("\n\n") { (title, lines) -> "$title\n" + lines.joinToString("\n") { "• $it" } }
}

/** Newest first. Every version uploaded to Play gets an entry (`WhatsNewTest` checks the current one has). */
val RELEASES = listOf(
    Release(
        5, "0.4.0",
        new = listOf(
            "Scanning checks the card's picture to pick the right printing.",
            "Anniversary reprints are recognised by their stamp while scanning.",
            "Binder widget: a binder's cards on your home screen.",
        ),
        better = listOf("Screens slide in and out, and tabs fade between each other."),
    ),
    Release(
        4, "0.3.0",
        new = listOf(
            "Full-art cards: centering is measured against the official picture.",
            "Card pages link to their Cardmarket and TCGplayer listings.",
        ),
        better = listOf(
            "Pre-grade reports explain a low corner or edge right where its grade is.",
            "Reports ask which card it is at the top if it wasn't recognised.",
        ),
        fixed = listOf("Anniversary reprints show a picture."),
    ),
)

/** What to show after an update. A fresh install ([seen] unknown) has nothing new; an update from before this existed does. */
fun unseenReleases(seen: Int?, freshInstall: Boolean, releases: List<Release> = RELEASES): List<Release> =
    if (seen == null && freshInstall) emptyList() else releases.filter { it.versionCode > (seen ?: 0) }
