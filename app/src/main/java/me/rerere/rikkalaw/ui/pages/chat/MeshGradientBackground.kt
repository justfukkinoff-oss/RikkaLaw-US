package me.rerere.rikkalaw.ui.pages.chat

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import me.rerere.rikkalaw.ui.theme.LocalDarkMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Gemini style dynamic gradient background.
 *
 *Principle:
 * 1. A linear gradient at the bottom (blue at the top and white at the bottom).
 * 2. Stack a few radialGradient light spots on top (colored in the center → transparent at the edges), which is naturally soft.
 * 3. Each light spot uses an independent period of phase and slowly drifts along the sine/cosine trajectory.
 *
 * Does not rely on Modifier.blur, full API level available, and better performance.
 *
 * Clock throttling: phase no longer uses rememberInfiniteTransition (vsync for each display refresh rate is recalculated,
 * The 120Hz screen is also 120fps when idle), but is advanced by a time source limited by [FRAME_INTERVAL_MS],
 * Only read in the drawing lambda of Canvas, so that status updates only trigger redrawing, not reorganization. Life cycle is less than
 * The loop hangs when STARTED (cutting to the background, locking the screen), and no longer consumes CPU.
 */
private const val FRAME_INTERVAL_MS = 33L // Approximately 30fps cap; drift is so slow that the naked eye cannot see the difference from higher frame rates

@Composable
fun MeshGradientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val elapsedMillis = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Continue from where you last paused, and will not jump back to the initial screen when you return to the foreground.
            val start = withInfiniteAnimationFrameMillis { it } - elapsedMillis.floatValue.toLong()
            while (isActive) {
                val now = withInfiniteAnimationFrameMillis { it }
                elapsedMillis.floatValue = (now - start).toFloat()
                delay(FRAME_INTERVAL_MS)
            }
        }
    }

    val dark = LocalDarkMode.current
    val baseGradient = if (dark) {
        // Dark color: dark blue at the top, fading downward to almost pure black
        arrayOf(
            0.0f to Color(0xFF1B2A45),
            0.22f to Color(0xFF15223A),
            0.45f to Color(0xFF0D1626),
            0.65f to Color(0xFF0A0F18),
            1.0f to Color(0xFF080B12),
        )
    } else {
        // Bright color: blue at the top, fading to white downwards
        arrayOf(
            0.0f to Color(0xFFAFD0F2),
            0.22f to Color(0xFFCBE0F6),
            0.45f to Color(0xFFF1F7FD),
            0.65f to Color(0xFFFFFFFF),
            1.0f to Color(0xFFFFFFFF),
        )
    }

    // Spot color (blue / cyan / light blue / warm color) and concentration, one set of light and dark
    val blobBlue = if (dark) Color(0xFF3E6FB0) else Color(0xFF9EC5F0)
    val blobTeal = if (dark) Color(0xFF2E7D74) else Color(0xFFA8E6E0)
    val blobLightBlue = if (dark) Color(0xFF4A6E96) else Color(0xFFB6D7F2)
    val blobWarm = if (dark) Color(0xFF7C5F9E) else Color(0xFFFFC8D2)
    val alphaBlue = if (dark) 0.56f else 0.72f
    val alphaTeal = if (dark) 0.44f else 0.56f
    val alphaLightBlue = if (dark) 0.48f else 0.62f
    val alphaWarm = if (dark) 0.32f else 0.42f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colorStops = baseGradient)),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Only read the time status during the drawing phase to avoid triggering reorganization for each speed limit update
            val t = elapsedMillis.floatValue
            val p1 = phaseAtElapsed(t, 5_500, loops = 20) // 1.15 corresponds to 20 laps (110 seconds total)
            val p2 = phaseAtElapsed(t, 7_000, loops = 1) // 1.0 corresponds to 1 revolution
            val p3 = phaseAtElapsed(t, 8_500, loops = 10) // 0.9 corresponds to 10 laps (total length 85 seconds)
            val p4 = phaseAtElapsed(t, 6_200, loops = 10) // 1.1 corresponds to 10 laps (total length 62 seconds)

            val w = size.width
            val h = size.height
            // The spot radius is the ratio of the longer side of the screen. Only when it is large enough can it be soft.
            val r = maxOf(w, h)

            // All the light spots are concentrated at the top and fade downwards, leaving the lower half of the screen blank.
            // Top blue (main color, drifting slowly horizontally)
            drawBlob(
                center = Offset(
                    w * 0.48f + sin(p1) * w * 0.38f,
                    h * 0.08f + cos(p1 * 1.15f) * h * 0.18f,
                ),
                radius = r * 0.36f,
                color = blobBlue,
                centerAlpha = alphaBlue,
            )
            // Green embellishment on the upper left
            drawBlob(
                center = Offset(
                    w * 0.18f + sin(p2 + PI.toFloat() * 0.55f) * w * 0.30f,
                    h * 0.24f + cos(p2) * h * 0.20f,
                ),
                radius = r * 0.28f,
                color = blobTeal,
                centerAlpha = alphaTeal,
            )
            // Upper right light blue
            drawBlob(
                center = Offset(
                    w * 0.82f + sin(p3 + PI.toFloat() * 0.9f) * w * -0.34f,
                    h * 0.12f + cos(p3 * 0.9f) * h * 0.18f,
                ),
                radius = r * 0.30f,
                color = blobLightBlue,
                centerAlpha = alphaLightBlue,
            )
            // Warm light spots provide more obvious color reference for sports
            drawBlob(
                center = Offset(
                    w * 0.58f + sin(p4 + PI.toFloat() * 1.25f) * w * 0.28f,
                    h * 0.34f + cos(p4 * 1.1f) * h * 0.16f,
                ),
                radius = r * 0.26f,
                color = blobWarm,
                centerAlpha = alphaWarm,
            )
        }

        content()
    }
}

/**
 * Calculate the angle of a certain phase at [elapsedMillis], mathematically equivalent to the old version
 * `infiniteRepeatable(tween(durationMillis * loops, easing = LinearEasing))`
 * (Grow linearly from 0 to 2π * loops, then restart, i.e. RepeatMode.Restart):
 * Because 2π * loops are exactly an integer multiple of 2π, the value of sin/cos at the moment of restart is continuous with the previous frame and will not jump;
 * When multiplied by non-integer coefficients (such as 1.15, 0.9), it will be aligned back to 0 at the end of the entire cycle, and there will be no visible jitter.
 */
internal fun phaseAtElapsed(elapsedMillis: Float, durationMillis: Int, loops: Int): Float {
    val totalMillis = durationMillis.toFloat() * loops
    val t = elapsedMillis.mod(totalMillis)
    return (t / durationMillis) * (2f * PI.toFloat())
}

/** Draw a soft light spot: colored in the center, fading outward to transparent. */
private fun DrawScope.drawBlob(
    center: Offset,
    radius: Float,
    color: Color,
    centerAlpha: Float = 0.75f,
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = centerAlpha), Color.Transparent),
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}
