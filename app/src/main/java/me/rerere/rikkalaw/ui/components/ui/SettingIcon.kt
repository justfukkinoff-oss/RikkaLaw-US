package me.rerere.rikkalaw.ui.components.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.rikkalaw.ui.theme.Radius

/**
 * The icon block in front of the setting item.
 *
 * All previous settings row icons were a bare `Icon`, standing in a 56dp high row at the default size of 24dp:
 * The visual weight is too light. Twenty lines on one screen look like a bunch of floating small symbols, and there is only one color on the whole page.
 * Can't tell which rows belong to the same category.
 *
 * Here, the icon is covered with a 34dp light-colored rounded corner block (rounded corner 10dp, the same family as [Radius.chip]),
 * The background color is 12% transparency of the main color, and the icon itself uses the main color. Hue is given by the caller: Set the home page and press "Group"
 * Assign primary color/secondary color/tertiary color, so that the four groups of appearance, model, equipment, and connection can be separated by hue during scanning.
 * without reading the title.
 *
 * @param tint The hue of the icon and background color. Default main color.
 * @param size The side length of the icon block. Default 34dp - slightly smaller than ListItem's icon slot (40dp),
 * This way it reads as a "badge" rather than a button.
 */
@Composable
fun SettingIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 34.dp,
    iconSize: Dp = 18.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(Radius.chip + 2.dp))
            .background(tint.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = tint,
        )
    }
}
