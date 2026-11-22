package app.slabless.ui.scan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.slabless.data.cards.CardMatch
import app.slabless.data.db.entity.CardCondition
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.parseMoneyInput

val CardCondition.label: String
    get() = when (this) {
        CardCondition.MINT -> "Mint"
        CardCondition.NEAR_MINT -> "Near mint"
        CardCondition.EXCELLENT -> "Excellent"
        CardCondition.GOOD -> "Good"
        CardCondition.LIGHT_PLAYED -> "Light played"
        CardCondition.PLAYED -> "Played"
        CardCondition.POOR -> "Poor"
    }

/** Bottom sheet that confirms quantity, condition and purchase price before adding. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToCollectionSheet(
    match: CardMatch,
    onDismiss: () -> Unit,
    onAdd: (quantity: Int, condition: CardCondition, purchasePriceCents: Long?) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SlablessTheme.colors.surface) {
        AddToCollectionForm(match, onAdd, Modifier.navigationBarsPadding())
    }
}

@Composable
fun AddToCollectionForm(
    match: CardMatch,
    onAdd: (quantity: Int, condition: CardCondition, purchasePriceCents: Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    // rememberSaveable keeps typed values across rotation (unlike plain remember).
    var quantity by rememberSaveable { mutableIntStateOf(1) }
    var condition by rememberSaveable { mutableStateOf(CardCondition.NEAR_MINT) }
    var priceText by rememberSaveable { mutableStateOf("") }
    var conditionMenuOpen by rememberSaveable { mutableStateOf(false) }
    val priceCents = runCatching { parseMoneyInput(priceText) }
    val priceError = priceCents.isFailure

    Column(modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(match.card.name, style = MaterialTheme.typography.titleLarge, color = colors.text)
        PriceLine(match)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Quantity", style = MaterialTheme.typography.bodyLarge, color = colors.text, modifier = Modifier.weight(1f))
            val stepperColors = IconButtonDefaults.outlinedIconButtonColors(contentColor = colors.text)
            val stepperBorder = BorderStroke(1.dp, colors.mutedText)
            OutlinedIconButton(
                onClick = { if (quantity > 1) quantity-- },
                enabled = quantity > 1,
                colors = stepperColors,
                border = if (quantity > 1) stepperBorder else BorderStroke(1.dp, colors.border),
            ) {
                Icon(SlablessIcons.Minus, contentDescription = "Decrease quantity")
            }
            Text(
                "$quantity",
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                modifier = Modifier.padding(horizontal = 16.dp).semantics {
                    contentDescription = "Quantity $quantity"
                    liveRegion = LiveRegionMode.Polite
                },
            )
            OutlinedIconButton(onClick = { if (quantity < 99) quantity++ }, colors = stepperColors, border = stepperBorder) {
                Icon(Icons.Filled.Add, contentDescription = "Increase quantity")
            }
        }

        Box {
            OutlinedButton(
                onClick = { conditionMenuOpen = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                border = BorderStroke(1.dp, colors.mutedText),
            ) {
                Text("Condition: ${condition.label}", color = colors.text, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.text)
            }
            DropdownMenu(
                expanded = conditionMenuOpen,
                onDismissRequest = { conditionMenuOpen = false },
                containerColor = colors.surface,
            ) {
                CardCondition.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label, color = colors.text) },
                        onClick = { condition = option; conditionMenuOpen = false },
                    )
                }
            }
        }

        OutlinedTextField(
            value = priceText,
            onValueChange = { priceText = it },
            label = { Text("Price paid per card (€, optional)") },
            isError = priceError,
            supportingText = if (priceError) {
                { Text("Enter an amount like 4.50") }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { onAdd(quantity, condition, priceCents.getOrNull()) },
            enabled = !priceError,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add to collection")
        }
    }
}
