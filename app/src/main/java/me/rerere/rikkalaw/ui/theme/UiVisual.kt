package me.rerere.rikkalaw.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Visual primitives (tokens) - the spacing, rounded corners, and border strength of the entire interface are only taken from here.
 *
 * Why is there this layer: the workbench, task details, and main chat scripts all have their own `12.dp / 16.dp / 8.dp`,
 * The spacing of cards at the same level can differ by 6dp, and the rounded corners are mixed from 12 to 20, which reads like three different products.
 * Here we only unify the "scale" and do not touch the color: the color will be `MaterialTheme.colorScheme`, so that the user's
 *Dynamic color selection and custom themes will not be overwritten.
 *
 
 */
object Spacing {

    /** 2dp — The seam between the icon and text when they are pasted together. */
    val xxs = 2.dp

    /** 4dp — Spacing between elements within the same line. */
    val xs = 4.dp

    /** 8dp — Internal line spacing within cards, between list items. */
    val sm = 8.dp

    /** 12dp — The compact size of the card's padding. */
    val md = 12.dp

    /** 16dp — Standard card padding, white space on the left and right sides of the page. */
    val lg = 16.dp

    /** 24dp — Places like voids and elastic layers that need to breathe. */
    val xl = 24.dp

    /**
     * Spacing between groups.
     *
     
     * There is only one equidistant card left on the screen. 20dp is 2.5 times that of 8dp, and the layering is visible to the naked eye.
     */
    val sectionGap = 20.dp
}

/**
 * Rounded corner scale. Only three levels are reserved to avoid the four "similar rounded corners" of 12/14/16/18 appearing on the same screen.
 */
object Radius {

    /** 8dp — small labels, inline blocks, avatar strokes. */
    val chip = 8.dp

    /** 14dp — "Bordered controls" such as input boxes and drop-down panels. Aligned with M3's small/medium. */
    val field = 14.dp

    /** 16dp — cards, heroes, stat bars. */
    val card = 16.dp

    /** 28dp — Bottom spring layer. One level larger than the card, it can be seen with the naked eye that it "floats above the content". */
    val sheet = 28.dp
}

/**
 * Line strength.
 *
 
 * Automatically adapts to user-defined themes. Cards are no longer differentiated by the shadow of `tonalElevation`
 * (The shadow is almost invisible in light themes, and looks like dirt in dark themes), use a very light stroke instead.
 */
object Hairline {

    /** Card stroke: The border can be seen, but the card will not be framed into a table. */
    const val BORDER_ALPHA = 0.45f

    /** Divider line: One level lighter than the card stroke, just a reminder of "it's broken here". */
    const val DIVIDER_ALPHA = 0.6f
}

/**
 * Unified grouped card container.
 *
 * Each page previously had its own `Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp)`,
 * Result: The border is almost invisible under the light theme, and a layer of gray fog appears under the dark theme. This is fixed as
 * `surfaceContainerLow` background color + very light stroke, the level difference depends on the color scale rather than the shadow, and the dark and light themes are stable.
 *
 * @param onClick If passed, it will become a clickable card (with water ripples), otherwise it will be a pure display container.
 */
@Composable
fun GroupCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(Radius.card),
    content: @Composable ColumnScope.() -> Unit,
) {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    val border = BorderStroke(
        1.dp,
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = Hairline.BORDER_ALPHA),
    )
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = color,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = border,
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = border,
        ) {
            Column(content = content)
        }
    }
}

/**
 * Group title.
 *
 * Defined as components instead of handwriting `Text(style = titleSmall)` everywhere, in order to make "group title" and "card title"
 * There is a fixed one-stop gap: the group title uses `titleSmall` + `onSurfaceVariant` (quiet, but heavier than the main text),
 * Only use `onSurface` for card titles. Previously, both were titleSmall + onSurface, and the title and content competed with each other.
 *
 * @param topGap The space above the group title. Default [Spacing.md]; the first title of the same screen can be passed as 0.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    topGap: Dp = Spacing.md,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = title,
            // The group title uses labelLarge (14sp/kerning 0.1sp) instead of titleSmall: the latter is the same as the card title.
            // When titleSmall is set, only the colors are different, and the two sets of text will compete with each other when scanning. The label file is naturally more "labeled".
            // In Chinese, it won’t appear heavier than the main text.
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        trailing?.invoke()
    }
}
