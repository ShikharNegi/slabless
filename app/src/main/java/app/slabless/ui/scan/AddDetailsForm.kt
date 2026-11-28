package app.slabless.ui.scan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.slabless.data.db.entity.CardCondition
import app.slabless.ui.binders.BinderSlot
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.parseMoneyInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.slabless.ui.components.ControlShape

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

/**
 * Quantity, condition and price paid. The state lives outside the form ("hoisted") so the
 * pinned Add button can read it; [rememberAddDetails] keeps it across rotation.
 */
@Stable
class AddDetailsState(
    quantity: Int = 1,
    condition: CardCondition = CardCondition.NEAR_MINT,
    priceText: String = "",
    binderId: Long? = null,
) {
    var quantity by mutableIntStateOf(quantity)
    var condition by mutableStateOf(condition)
    var priceText by mutableStateOf(priceText)
    /** null = Unsorted (the default for new cards). */
    var binderId by mutableStateOf(binderId)

    private val parsedPrice get() = runCatching { parseMoneyInput(priceText) }
    val priceError: Boolean get() = parsedPrice.isFailure
    val purchasePriceCents: Long? get() = parsedPrice.getOrNull()

    companion object {
        val Saver: Saver<AddDetailsState, Any> = Saver(
            save = { listOf(it.quantity, it.condition.name, it.priceText, it.binderId ?: -1L) },
            restore = {
                (it as List<*>).let { v ->
                    AddDetailsState(v[0] as Int, CardCondition.valueOf(v[1] as String), v[2] as String, (v[3] as Long).takeIf { id -> id >= 0 })
                }
            },
        )
    }
}

@Composable
fun rememberAddDetails(key: Any?, initial: () -> AddDetailsState = { AddDetailsState() }): AddDetailsState =
    rememberSaveable(key, saver = AddDetailsState.Saver, init = initial)

@Composable
fun AddDetailsForm(state: AddDetailsState, modifier: Modifier = Modifier, binderSlot: BinderSlot? = null) {
    val colors = SlablessTheme.colors
    var conditionMenuOpen by rememberSaveable { mutableStateOf(false) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Quantity", style = MaterialTheme.typography.bodyLarge, color = colors.text, modifier = Modifier.weight(1f))
            val stepperColors = IconButtonDefaults.outlinedIconButtonColors(contentColor = colors.text)
            val stepperBorder = BorderStroke(1.dp, colors.mutedText)
            OutlinedIconButton(
                onClick = { if (state.quantity > 1) state.quantity-- },
                enabled = state.quantity > 1,
                colors = stepperColors,
                border = if (state.quantity > 1) stepperBorder else BorderStroke(1.dp, colors.border),
            ) { Icon(SlablessIcons.Minus, contentDescription = "Decrease quantity") }
            Text(
                "${state.quantity}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                modifier = Modifier.padding(horizontal = 16.dp).semantics {
                    contentDescription = "Quantity ${state.quantity}"
                    liveRegion = LiveRegionMode.Polite
                },
            )
            OutlinedIconButton(
                onClick = { if (state.quantity < 99) state.quantity++ },
                colors = stepperColors,
                border = stepperBorder,
            ) { Icon(Icons.Filled.Add, contentDescription = "Increase quantity") }
        }

        Box {
            OutlinedButton(
                shape = ControlShape,
                onClick = { conditionMenuOpen = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                border = BorderStroke(1.dp, colors.mutedText),
            ) {
                Text("Condition: ${state.condition.label}", color = colors.text, modifier = Modifier.weight(1f))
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
                        onClick = { state.condition = option; conditionMenuOpen = false },
                    )
                }
            }
        }

        binderSlot?.invoke(state.binderId) { state.binderId = it }

        OutlinedTextField(
            value = state.priceText,
            onValueChange = { state.priceText = it },
            label = { Text("Price paid per card (€, optional)") },
            isError = state.priceError,
            supportingText = if (state.priceError) {
                { Text("Enter an amount like 4.50") }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
