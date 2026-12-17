package me.rerere.rikkalaw.ui.pages.chat

import me.rerere.rikkalaw.ui.components.ui.FrostedPlateSpec
import me.rerere.rikkalaw.ui.components.ui.frostedPlateSpec

/*
 * Frosted cards in drawer (top identity/search card, bottom assistant card, backup reminder).
 *
 * The drawer panel itself is already a whole piece of matte (HazeBlurStyle.Material3, surface background color, almost no color overlap),
 * If the card is stacked by the global FROSTED_PLATE_TINT_ALPHA (0.70) surfaceContainerHigh,
 * The light color is white and the dark color is black, looking like two solid blocks of color. Use a lighter surface layer color in the drawer.
 * Let the card and panel blend together, mainly relying on a thin stroke to distinguish the layers. Global constants are unchanged, and other scrubs such as title capsules are not affected.
 */

/** Overlay transparency of drawer cards in dark theme. */
internal const val DRAWER_FROST_TINT_ALPHA_DARK = 0.40f

/** Overlay transparency of drawer cards in light theme. */
internal const val DRAWER_FROST_TINT_ALPHA_LIGHT = 0.45f

/** The transparency of the frosted card stroke (outlineVariant). */
internal const val DRAWER_FROST_OUTLINE_ALPHA = 0.5f

/** Frosted parameters of drawer cards: The determination rules are the same as [frostedPlateSpec], except that the overlay color is lighter; it is null when not frosted. */
internal fun drawerFrostedPlateSpec(photoShown: Boolean, sdkInt: Int, darkTheme: Boolean): FrostedPlateSpec? =
    frostedPlateSpec(photoShown = photoShown, sdkInt = sdkInt)?.copy(
        tintAlpha = if (darkTheme) DRAWER_FROST_TINT_ALPHA_DARK else DRAWER_FROST_TINT_ALPHA_LIGHT,
    )
