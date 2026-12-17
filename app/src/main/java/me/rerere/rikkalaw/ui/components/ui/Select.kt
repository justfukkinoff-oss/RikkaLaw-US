package me.rerere.rikkalaw.ui.components.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.data.datastore.PopupMenuStyle
import me.rerere.rikkalaw.ui.context.LocalSettings

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> Select(
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionToString: @Composable (T) -> String = { it.toString() },
    optionLeading: @Composable ((T) -> Unit)? = null,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
    /**
     * Box colour. Null (default) keeps the tinted pill used across settings; pass the surrounding
     * card's container colour to let the box blend in (usually together with a subtle [border]).
     */
    containerColor: Color? = null,
    border: BorderStroke? = null,
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        modifier = modifier,
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        Surface(
            color = containerColor ?: MaterialTheme.colorScheme.surface,
            tonalElevation = if (containerColor == null) 4.dp else 0.dp,
            border = border,
            shape = RoundedCornerShape(50),
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { expanded = true }
                    .padding(vertical = 8.dp, horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                leading()
                Text(
                    text = optionToString(selectedOption),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                trailing()
                Icon(
                    imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                    contentDescription = stringResource(R.string.accessibility_expand_options)
                )
            }
        }
        // LocalSettings.current is @Composable — cannot wrap in runCatching.
        val popupStyle = LocalSettings.current.displaySetting.popupMenuStyle
        val expressive = popupStyle == PopupMenuStyle.EXPRESSIVE
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = if (expressive) {
                MaterialTheme.shapes.large
            } else {
                MaterialTheme.shapes.extraSmall
            },
            containerColor = if (expressive) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MenuDefaults.containerColor
            },
            shadowElevation = if (expressive) 3.dp else MenuDefaults.ShadowElevation,
        ) {
            val count = options.size
            options.forEachIndexed { index, option ->
                val itemShape = if (expressive) {
                    when {
                        count == 1 -> MenuDefaults.standaloneItemShape
                        index == 0 -> MenuDefaults.leadingItemShape
                        index == count - 1 -> MenuDefaults.trailingItemShape
                        else -> MenuDefaults.middleItemShape
                    }
                } else {
                    null
                }
                if (itemShape != null) {
                    DropdownMenuItem(
                        onClick = {
                            onOptionSelected(option)
                            expanded = false
                        },
                        text = { Text(text = optionToString(option), maxLines = 1) },
                        shape = itemShape,
                        leadingIcon = optionLeading?.let { { it(option) } },
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(text = optionToString(option), maxLines = 1) },
                        onClick = {
                            onOptionSelected(option)
                            expanded = false
                        },
                        leadingIcon = optionLeading?.let { { it(option) } },
                    )
                }
            }
        }
    }
}

/**
 * Text box + drop-down menu of default options
 *
 * Deliberately not using ExposedDropdownMenuBox: its ExposedDropdownMenuPositionProvider is in
 * When "menu height > visible window height - 96dp", coerceIn(min > max) will directly throw an exception (issue #1549),
 * On small-screen devices, clicking the editable input box at the bottom will pop up the input method at the same time, which is very easy to trigger.
 * The positioning logic of ordinary DropdownMenu has protection against this situation and will not crash.
 */
@Composable
fun <T> SelectTextField(
    value: String,
    options: List<T>,
    onOptionSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit = {},
    readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    optionToString: @Composable (T) -> String = { it.toString() },
) {
    var expanded by remember { mutableStateOf(false) }
    var anchorWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            readOnly = readOnly,
            label = label,
            placeholder = placeholder,
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { anchorWidth = it.size.width },
            trailingIcon = {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = stringResource(R.string.accessibility_expand_options)
                    )
                }
            }
        )

        // When read-only, the entire input box can be clicked to expand, and the input method will not grab focus and pop up.
        if (readOnly) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { expanded = !expanded }
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .width(with(density) { anchorWidth.toDp() })
                .heightIn(max = 240.dp)
        ) {
            options.fastForEach { option ->
                DropdownMenuItem(
                    text = { Text(text = optionToString(option), maxLines = 1) },
                    onClick = {
                        expanded = false
                        onOptionSelected(option)
                    }
                )
            }
        }
    }
}
