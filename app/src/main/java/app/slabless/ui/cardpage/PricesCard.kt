package app.slabless.ui.cardpage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.remote.PriceLinks
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.formatMoney

/** One marketplace's line under a printing: its price (if any) and its listing (if TCGdex gives the product). */
data class PriceSourceRow(val site: String, val kind: String, val price: String?, val url: String?)

/** One block of the Prices card: a printing and its marketplaces. */
data class PriceBlock(val label: String, val sources: List<PriceSourceRow>)

/**
 * The Prices card's content (mockup A approved Dec 2026): per printing TCGdex lists, Cardmarket's trend price and
 * TCGplayer's market price, each linking to the listing. A source with neither price nor listing is left out; a
 * printing with none, too.
 */
fun priceBlocks(variants: List<CardVariantEntity>): List<PriceBlock> = variants.mapNotNull { v ->
    val sources = listOfNotNull(
        PriceSourceRow(
            "Cardmarket", "Trend price", v.cardmarketEurCents?.let { formatMoney(it, "EUR") },
            v.cardmarketProductId?.let(PriceLinks::cardmarket),
        ).takeIf { it.price != null || it.url != null },
        PriceSourceRow(
            "TCGplayer", "Market price", v.tcgplayerUsdCents?.let { formatMoney(it, "USD") },
            v.tcgplayerProductId?.let(PriceLinks::tcgplayer),
        ).takeIf { it.price != null || it.url != null },
    )
    sources.takeIf { it.isNotEmpty() }?.let { PriceBlock(v.label, it) }
}

@Composable
fun PricesCard(blocks: List<PriceBlock>, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    val uri = LocalUriHandler.current
    val anyLink = blocks.any { b -> b.sources.any { it.url != null } }
    SlablessCard(modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                Text(
                    "Prices", style = MaterialTheme.typography.titleMedium, color = colors.text,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (anyLink) Text("Tap to see the listings", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            blocks.forEach { block ->
                Text(
                    block.label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = colors.mutedText,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
                )
                block.sources.forEach { s ->
                    HorizontalDivider(color = colors.border)
                    val description = listOfNotNull(s.site, s.price?.let { "${s.kind} $it" } ?: "no price").joinToString(", ") +
                        if (s.url != null) ". Opens the listing in your browser" else ""
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .then(if (s.url != null) Modifier.clickable(role = Role.Button) { runCatching { uri.openUri(s.url) } } else Modifier)
                            .clearAndSetSemantics { contentDescription = description; if (s.url != null) role = Role.Button }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                            Text(s.site, style = MaterialTheme.typography.bodyLarge, color = colors.text)
                            Text(s.kind, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                        }
                        Text(
                            s.price ?: "No price", style = MaterialTheme.typography.bodyLarge.mono(),
                            color = if (s.price != null) colors.text else colors.mutedText,
                        )
                        Spacer(Modifier.width(12.dp))
                        if (s.url != null) {
                            Icon(SlablessIcons.OpenInNew, contentDescription = null, tint = colors.mutedText, modifier = Modifier.size(18.dp))
                        } else {
                            Spacer(Modifier.width(18.dp))
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.border)
            Text(
                if (anyLink) "Opens the marketplace in your browser. Prices are a guide, from TCGdex." else "Prices are a guide, from TCGdex.",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
            )
        }
    }
}
