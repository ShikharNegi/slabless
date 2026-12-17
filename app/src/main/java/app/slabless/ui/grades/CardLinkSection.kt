package app.slabless.ui.grades

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.CardLink
import app.slabless.data.grading.OwnedCopy
import app.slabless.grading.CardGeometry
import app.slabless.theme.SlablessTheme
import app.slabless.ui.binders.UNSORTED_LABEL
import app.slabless.ui.components.CardPicture
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.formatMoney
import app.slabless.ui.scan.label
import coil3.compose.AsyncImage
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import app.slabless.ui.components.ControlShape

/** What the Card section can ask for (kept apart so it can be shown in tests without a ViewModel). */
class LinkActions(
    /** A card picked from several that fit the number. */
    val onPick: (cardId: String) -> Unit = {},
    /** Find the card by name or number (also "Not this card? Change"). */
    val onFind: () -> Unit = {},
    val onOpenCard: (cardId: String) -> Unit = {},
    val onAddToCollection: () -> Unit = {},
    /** Which copy it is; null = "not one of these, or not sure". */
    val onChooseCopy: (itemId: Long?) -> Unit = {},
)

/**
 * The result page's Card section: the card the pre-grade is of (found from the number read on it, or
 * picked), several to pick from, or a way to find it. Linking never adds the card to the collection.
 */
@Composable
fun CardLinkSection(
    link: CardLink,
    actions: LinkActions,
    modifier: Modifier = Modifier,
    /** A full-art front's centering is measured again once its card is picked, so picking it matters for the grade. */
    sharpensCentering: Boolean = false,
    /** The saved front picture of a pre-grade, shown small next to its copy. */
    photoOf: (PreGradeEntity) -> File? = { null },
) {
    val colors = SlablessTheme.colors
    var choosingCopy by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Card", style = MaterialTheme.typography.titleLarge, color = colors.text,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
        )
        val card = link.card
        when {
            card != null -> LinkedCard(link, card, actions) { choosingCopy = true }
            link.status == CardLinkStatus.PICK && link.candidates.isNotEmpty() -> PickCard(link, actions, sharpensCentering)
            link.status == CardLinkStatus.WAITING -> NotLinked(
                "Read ${link.readingText()}, not looked up yet",
                "You were offline. It's looked up by itself when you're back online, and linked if only one card fits.",
                "Find it now instead", primary = false, onFind = actions.onFind,
            )
            link.status == CardLinkStatus.NOT_FOUND -> NotLinked(
                "Not linked to a card",
                "It read ${link.readingText()} on the card, but no card fits that. Find it by name or number.",
                "Find the card", primary = true, onFind = actions.onFind, sharpensCentering,
            )
            link.status == CardLinkStatus.UNREAD -> NotLinked(
                "Not linked to a card",
                "The number in the card's bottom corner couldn't be read (glare, or a card without one). Find it by name or number.",
                "Find the card", primary = true, onFind = actions.onFind, sharpensCentering,
            )
            else -> NotLinked(
                "Not linked to a card", "Find it by name or number to see this pre-grade on the card's page.",
                "Find the card", primary = true, onFind = actions.onFind,
            )
        }
    }
    if (choosingCopy && link.card != null) {
        CopySheet(link, photoOf, onDismiss = { choosingCopy = false }) { itemId ->
            choosingCopy = false
            actions.onChooseCopy(itemId)
        }
    }
}

/** "7/100", or the name read when no number was. */
private fun CardLink.readingText(): String =
    reading?.collectorNumber?.toString() ?: reading?.name?.let { "\"${app.slabless.scan.CardNameGuesser.tidy(it)}\"" } ?: "something"

/** "Set One · 7/100". */
fun CardEntity.setAndNumber(): String =
    listOfNotNull(setName.takeIf { it.isNotBlank() }, number + (setPrintedTotal?.let { "/$it" } ?: "")).joinToString(" · ")

@Composable
private fun LinkedCard(link: CardLink, card: CardEntity, actions: LinkActions, onChooseCopy: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CardPicture(
                    card.smallPicture, RoundedCornerShape(6.dp), Modifier.width(72.dp).heightIn(min = 100.dp),
                    contentDescription = "Card picture",
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(card.name, style = MaterialTheme.typography.titleMedium, color = colors.text)
                    Text(
                        listOfNotNull(card.setAndNumber(), card.rarity).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                    )
                    if (link.status == CardLinkStatus.FOUND) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = colors.successText, modifier = Modifier.size(16.dp))
                            Text("Found from the number on the card", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                        }
                    }
                    Text(
                        when (val n = link.ownedCount) {
                            0 -> "Not in your collection"
                            1 -> "In your collection: 1 copy"
                            else -> "In your collection: $n copies"
                        },
                        style = MaterialTheme.typography.bodyMedium, color = colors.text,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    shape = ControlShape,
                    onClick = { actions.onOpenCard(card.id) }, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) { Text("Open card page") }
                OutlinedButton(shape = ControlShape, onClick = actions.onFind, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Not this card? Change", color = colors.text)
                }
            }
            when {
                link.ownedCount == 0 -> {
                    HorizontalDivider(color = colors.border)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Not in your collection", style = MaterialTheme.typography.bodyMedium, color = colors.text, modifier = Modifier.weight(1f))
                        OutlinedButton(shape = ControlShape, onClick = actions.onAddToCollection, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Add to collection", color = colors.text)
                        }
                    }
                }
                // one copy is picked by itself; with several, the user says which (or changes it)
                link.ownedCount >= 2 || link.copy != null -> {
                    HorizontalDivider(color = colors.border)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val copy = link.copy
                            Text(
                                if (copy == null) "Which copy? Not chosen" else "Your copy: ${copy.title()}",
                                style = MaterialTheme.typography.titleSmall, color = colors.text,
                            )
                            Text(
                                copy?.detail() ?: "You have ${link.ownedCount} copies of this card",
                                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                            )
                        }
                        OutlinedButton(shape = ControlShape, onClick = onChooseCopy, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (link.copy == null) "Choose" else "Change", color = colors.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickCard(link: CardLink, actions: LinkActions, sharpensCentering: Boolean) {
    val colors = SlablessTheme.colors
    var all by rememberSaveable { mutableStateOf(false) }
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Which card is it?", style = MaterialTheme.typography.titleMedium, color = colors.text)
            Text(
                if (link.reading?.collectorNumber != null) "The number on it, ${link.readingText()}, is on more than one card. Pick yours:"
                else "Several cards have the name read on it, ${link.readingText()}. Pick yours:",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
            if (sharpensCentering) WhyPick()
            (if (all) link.candidates else link.candidates.take(CANDIDATES_SHOWN)).forEach { c ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Link this card") { actions.onPick(c.id) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CardPicture(c.smallPicture, RoundedCornerShape(4.dp), Modifier.width(40.dp).heightIn(min = 56.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.titleSmall, color = colors.text)
                        Text(c.setAndNumber(), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                        if (c.id in link.ownedCandidates) Text("In your collection", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.accentText)
                }
            }
            if (!all && link.candidates.size > CANDIDATES_SHOWN) {
                TextButton(onClick = { all = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Show all ${link.candidates.size}", color = colors.accentText)
                }
            }
            TextButton(onClick = actions.onFind, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("None of these? Search for it", color = colors.accentText)
            }
        }
    }
}

/** Picking sits above the estimate, so a long list doesn't push it off the screen. */
private const val CANDIDATES_SHOWN = 3

@Composable
private fun WhyPick() {
    val colors = SlablessTheme.colors
    Text(
        "Why it matters: full-art cards have no clear border, so their centering is measured against the card's official " +
            "picture. If yours is one, the centering and grade below may be off until you pick it.",
        style = MaterialTheme.typography.bodyMedium, color = colors.warningText,
    )
}

@Composable
private fun NotLinked(title: String, detail: String, button: String, primary: Boolean, onFind: () -> Unit, sharpensCentering: Boolean = false) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            if (sharpensCentering) WhyPick()
            if (primary) {
                Button(
                    shape = ControlShape,
                    onClick = onFind, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(button)
                }
            } else {
                OutlinedButton(shape = ControlShape, onClick = onFind, modifier = Modifier.heightIn(min = 48.dp)) { Text(button, color = colors.text) }
            }
        }
    }
}

/** "Holo · Near mint" (with "×2" for a row of several copies). */
fun OwnedCopy.title(): String =
    listOfNotNull(variantLabel, item.condition.label, item.language.takeIf { it.chip != null }?.label).joinToString(" · ") + if (item.quantity > 1) " · ×${item.quantity}" else ""

/** "Trades · paid €12.00". */
fun OwnedCopy.detail(): String =
    listOfNotNull(
        binder?.name ?: UNSORTED_LABEL,
        item.purchasePriceCents?.let { "paid ${formatMoney(it, item.purchaseCurrency)}" } ?: "no price paid",
    ).joinToString(" · ")

/** "Pre-graded 7–8 on 2 Oct" for a copy's latest other pre-grade. */
fun PreGradeEntity.shortSummary(): String {
    val range = when {
        gradeLow == null || gradeHigh == null -> null
        gradeLow == gradeHigh -> "$gradeLow"
        else -> "$gradeLow–$gradeHigh"
    }
    val day = Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM"))
    return listOfNotNull("Pre-graded", range, "on $day").joinToString(" ")
}

/** "Which of your copies is it?": the user's copies of the card, plus "not one of these". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CopySheet(link: CardLink, photoOf: (PreGradeEntity) -> File?, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    val colors = SlablessTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surface) {
        CopyChoices(link, onPick, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), photoOf)
    }
}

/** The sheet's content (public so screen tests can show it without the sheet). */
@Composable
fun CopyChoices(link: CardLink, onPick: (Long?) -> Unit, modifier: Modifier = Modifier, photoOf: (PreGradeEntity) -> File? = { null }) {
    val colors = SlablessTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Which of your copies is it?", style = MaterialTheme.typography.titleLarge, color = colors.text)
        Text(
            "You have ${link.ownedCount} ${if (link.ownedCount == 1) "copy" else "copies"} of ${link.card?.name ?: "this card"}. " +
                "Pick the one you recorded, and its grade shows next to that copy on the card's page.",
            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
        )
        link.copies.forEach { copy ->
            val photo = copy.preGrades.firstOrNull()?.let(photoOf)
            CopyRow(selected = copy.item.id == link.copyId, onClick = { onPick(copy.item.id) }, photo = photo) {
                Text(copy.title(), style = MaterialTheme.typography.titleSmall, color = colors.text)
                Text(copy.detail(), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                copy.preGrades.firstOrNull()?.let { Text(it.shortSummary(), style = MaterialTheme.typography.bodySmall, color = colors.text) }
                if (copy.item.quantity > 1) {
                    Text("One of the ${copy.item.quantity} gets a row of its own", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                }
            }
        }
        CopyRow(selected = false, onClick = { onPick(null) }) {
            Text("Not one of these, or not sure", style = MaterialTheme.typography.titleSmall, color = colors.text)
            Text("It stays linked to the card only", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
        Text(
            "Tip: keep a card you pre-graded apart from your other copies, for example in a binder called \"To grade\", " +
                "so you can tell which one it was later.",
            style = MaterialTheme.typography.bodySmall, color = colors.text, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun CopyRow(selected: Boolean, onClick: () -> Unit, photo: File? = null, content: @Composable () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            Modifier.heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            photo?.let { PreGradePhoto(it, Modifier.width(40.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
            if (selected) Icon(Icons.Filled.Check, contentDescription = "Chosen", tint = colors.accentText)
            else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.accentText)
        }
    }
}

/** A pre-grade's own photo of the card (the saved front picture, with a little of the table around it). */
@Composable
fun PreGradePhoto(file: File, modifier: Modifier = Modifier) {
    AsyncImage(
        file, contentDescription = "Your photo from this pre-grade", contentScale = ContentScale.Fit,
        modifier = modifier.aspectRatio(CardGeometry.FRAMED_WIDTH_PX.toFloat() / CardGeometry.FRAMED_HEIGHT_PX).clip(RoundedCornerShape(4.dp)),
    )
}
