package me.rerere.rikkalaw.ui.components.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkalaw.ui.theme.Radius
import me.rerere.rikkalaw.ui.theme.Spacing

/**
 * Full application of the only bottom elastic layer skeleton.
 *
 * Previously, each `ModalBottomSheet` was written separately: the rounded corners were by default, the color was by default, and the title was by `titleLarge`
 * Hard-written at the top of the column, padding 16dp / 24dp random, drag handles available or not. So in the same App
 * The four pop-up layers of "Model Selection", "Thinking Depth", "Search Service" and "Attachment" are like four different interfaces. From the input bar on the chat page
 * Clicking in is like jumping to another product.
 *
 * Here, collect the "shell" of the elastic layer into one place:
 * - Shape: upper corner [Radius.sheet] (28dp), lower corner attached to the bottom of the screen;
 * - Surface: `surfaceContainerLow` - half a level higher than `surface`, floating above the content, but not dazzling;
 * - Stroke: a hairline at the top (see [RikkaLawSheetHeader] and then added by the caller as needed);
 * - Mask: `scrim` 32%, the dark and light themes have the same intensity, and the elastic layer will always "suppress" the content;
 * - Handle: a uniform 36×4dp short rounded bar ([RikkaLawSheetHandle]) instead of the slightly thicker one by default on M3;
 * - Title: [RikkaLawSheetHeader] unified as titleMedium + bodySmall, left aligned, 24dp starting margin.
 *
 * The content is still given by the caller, so any shell can be replaced with this shell without changing the behavior.
 *
 * @param sheetState is passed in to retain the caller's own opening and closing state (for example, it needs to `hide()` before submitting).
 * When omitted, the standard state is used: it can be dragged away, or it can be `hide()` in code.
 */
@Composable
fun RikkaLawSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    ),
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    /**
     * Drag handle. The default is unified [RikkaLawSheetHandle]; passing `null` means that this elastic layer does not have a handle
     * (When the content itself has its own title bar, or the pop-up layer is too short), if you pass your own composable, it will be completely replaced.
     */
    dragHandle: (@Composable (() -> Unit)?)? = { RikkaLawSheetHandle() },
    /**
     * Whether to allow sliding to close. Allowed by default.
     *
     * Some pop-up content itself can be scrolled (such as code editor, tool details), and sliding down will be misjudged as "turn off the pop-up".
     * So those places explicitly turn it off.
     */
    sheetGesturesEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        containerColor = containerColor,
        tonalElevation = 0.dp,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f),
        dragHandle = dragHandle,
        sheetGesturesEnabled = sheetGesturesEnabled,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (title != null || subtitle != null || trailing != null) {
                RikkaLawSheetHeader(title = title, subtitle = subtitle, trailing = trailing)
            }
            content()
        }
    }
}

/**
 * Stretch handle.
 *
 * The default handle of M3 is 32×4dp but uses the high opacity of `onSurfaceVariant`, which looks like a white line in the dark theme;
 * Here it's down to 32%, and the width is a little off from 36dp (4dp high, 28dp wide) to make it a "hint"
 * Instead of "control" - the user does not need to click on it, they just know that it can be dragged down.
 */
@Composable
fun RikkaLawSheetHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(top = Spacing.md, bottom = Spacing.xs)
            .size(width = 36.dp, height = 4.dp)
            .background(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f),
                shape = RoundedCornerShape(2.dp),
            )
    )
}

/**
 * Pop-up layer title area.
 *
 * Previously, the title of each pop-up layer was `Text(titleLarge)` at the top of the column, and the content was directly below; the title and the first item
 * There is no separation between the content. At a glance, you can’t tell whether “this is the title” or “this is the first item.” Here the title is fixed as
 * titleMedium (one level quieter than titleLarge), the subtitle is hung below with bodySmall, leaving 12dp breathing at the bottom.
 */
@Composable
fun RikkaLawSheetHeader(
    title: String? = null,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.sm, bottom = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (leading != null) {
            leading()
        }
        Column(modifier = Modifier.weight(1f)) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (subtitle != null) {
                if (title != null) {
                    Spacer(modifier = Modifier.height(Spacing.xxs))
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * A row in the pop-up layer: icon + title + subtitle + tail.
 *
 * Selector type pop-up layers (assistant, model, depth of thinking, search service, MCP, workspace) originally drew their own rows: some
 * `ListItem`, some are `Card`, some are `Button`. The same action of "changing a model" under different entrances
 *Two sets of vision are used. Here is a unified line: titleSmall is used for the title, bodySmall is used for the subtitle, and bodySmall is used for the selected state.
 * `primaryContainer` is used instead of changing the icon color - changing the color is almost invisible in dark themes.
 */
@Composable
fun RikkaLawSheetRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.field),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (leading != null) {
                leading()
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(modifier = Modifier.height(Spacing.xxs))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            }
        }
    }
}

/**
 * The dividing line in the elastic layer.
 *
 * `HorizontalDivider()` is commonly used inside elastic layers. The default color is `outlineVariant` with full opacity in dark themes.
 * is a hard edge. Here is a lighter one: it can be seen that "there is a disconnect here", but it will not cut the list into tables.
 */
@Composable
fun RikkaLawSheetDivider(modifier: Modifier = Modifier) {
    androidx.compose.material3.HorizontalDivider(
        modifier = modifier,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

/** Leave uniform white space on the left and right sides of the bullet layer (24dp, the same baseline as the title area). */
val RikkaLawSheetPadding = 24.dp

/** Uniform line spacing between list items in the pop-up layer. */
val RikkaLawSheetItemSpacing = 4.dp
