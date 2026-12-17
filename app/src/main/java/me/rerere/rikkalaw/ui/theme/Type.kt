package me.rerere.rikkalaw.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import me.rerere.rikkalaw.R

val base = Typography()

/**
 * Typesetting: Only adjust three things, not the font size ladder.
 *
 * 1. **Large characters should be spaced**. By default, display/headline adjusts tracking according to Western characters. Chinese and mixed typesetting will appear loose.
 * Moreover, the default character spacing of Material is almost "spread out" when it is above 28sp; large font sizes uniformly receive -0.1 ~ -0.5sp.
 * 2. **The text is given line height**. The default bodyLarge is 24sp/16sp = 1.5, and the long answer is too crowded; here mentioned 1.55 ~ 1.6,
 * The breathing feeling between Chinese paragraphs comes out immediately without increasing the height of any control (the control uses title/label).
 * 3. **Label plus micro-spacing**. label* uses +0.1 ~ +0.5sp to make "meta-information" (token number, time, model name) visually
 * Go back to the main text instead of continuing to reduce the contrast to get quiet.
 *
 * The font size ladder itself maintains the original value of Material: this is the most stable level for accessibility and system font size scaling. Changing it will also destroy the layout.
 */
val Typography = base.copy(
    displayLarge = base.displayLarge.copy(
        lineHeight = 62.sp,
        letterSpacing = (-0.5).sp,
    ),
    displayMedium = base.displayMedium.copy(
        lineHeight = 52.sp,
        letterSpacing = (-0.5).sp,
    ),
    displaySmall = base.displaySmall.copy(
        lineHeight = 44.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineLarge = base.headlineLarge.copy(
        lineHeight = 40.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = base.headlineMedium.copy(
        lineHeight = 36.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = base.headlineSmall.copy(
        lineHeight = 32.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleLarge = base.titleLarge.copy(
        lineHeight = 28.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = base.titleMedium.copy(
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = base.titleSmall.copy(
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = base.bodyLarge.copy(
        lineHeight = 25.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = base.bodyMedium.copy(
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    bodySmall = base.bodySmall.copy(
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    labelLarge = base.labelLarge.copy(
        letterSpacing = 0.1.sp,
    ),
    labelMedium = base.labelMedium.copy(
        letterSpacing = 0.3.sp,
    ),
    labelSmall = base.labelSmall.copy(
        letterSpacing = 0.5.sp,
    ),
)

// Set of Material typography styles to start with
//val Typography = Typography(
//    displayLargeEmphasized = base.displayLargeEmphasized.copy(
//        fontFamily = GoogleSansFlex.Display.Emphasized.Large,
//        fontWeight = FontWeight.Bold
//    ),
//    displayMediumEmphasized = base.displayMediumEmphasized.copy(
//        fontFamily = GoogleSansFlex.Display.Emphasized.Medium,
//        fontWeight = FontWeight.Bold
//    ),
//    displaySmallEmphasized = base.displaySmallEmphasized.copy(
//        fontFamily = GoogleSansFlex.Display.Emphasized.Large,
//        fontWeight = FontWeight.Bold
//    ),
//    headlineLargeEmphasized = base.headlineLargeEmphasized.copy(
//        fontFamily = GoogleSansFlex.Headline.Emphasized.Large,
//        fontWeight = FontWeight.Bold
//    ),
//    headlineMediumEmphasized = base.headlineMediumEmphasized.copy(
//        fontFamily = GoogleSansFlex.Headline.Emphasized.Medium,
//        fontWeight = FontWeight.Bold
//    ),
//    headlineSmallEmphasized = base.headlineSmallEmphasized.copy(
//        fontFamily = GoogleSansFlex.Headline.Emphasized.Large,
//        fontWeight = FontWeight.Bold
//    ),
//    titleLargeEmphasized = base.titleLargeEmphasized.copy(
//        fontFamily = GoogleSansFlex.Title.Emphasized.Large,
//        fontWeight = FontWeight.Bold
//    ),
//    titleMediumEmphasized = base.titleMediumEmphasized.copy(
//        fontFamily = GoogleSansFlex.Title.Emphasized.Medium,
//        fontWeight = FontWeight.Bold
//    ),
//    titleSmallEmphasized = base.titleSmallEmphasized.copy(
//        fontFamily = GoogleSansFlex.Title.Emphasized.Small,
//        fontWeight = FontWeight.Bold
//    ),
//    bodyLargeEmphasized = base.bodyLargeEmphasized.copy(
//        fontFamily = GoogleSansFlex.Body.Emphasized.Large,
//        fontWeight = FontWeight.Bold
//    ),
//    bodyMediumEmphasized = base.bodyMediumEmphasized.copy(
//        fontFamily = GoogleSansFlex.Body.Emphasized.Medium,
//        fontWeight = FontWeight.Bold
//    ),
//    bodySmallEmphasized = base.bodySmallEmphasized.copy(
//        fontFamily = GoogleSansFlex.Body.Emphasized.Small,
//        fontWeight = FontWeight.Bold
//    ),
//    labelLargeEmphasized = base.labelLargeEmphasized.copy(
//        fontFamily = GoogleSansFlex.Label.Emphasized.Large,
//        fontWeight = FontWeight.Bold
//    ),
//    labelMediumEmphasized = base.labelMediumEmphasized.copy(
//        fontFamily = GoogleSansFlex.Label.Emphasized.Medium,
//        fontWeight = FontWeight.Bold
//    ),
//    labelSmallEmphasized = base.labelSmallEmphasized.copy(
//        fontFamily = GoogleSansFlex.Label.Emphasized.Small,
//        fontWeight = FontWeight.Bold
//    ),
//)

@OptIn(ExperimentalTextApi::class)
val JetbrainsMono = FontFamily(
    Font(
        resId = R.font.jetbrains_mono,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(FontWeight.Normal.weight),
        )
    )
)
