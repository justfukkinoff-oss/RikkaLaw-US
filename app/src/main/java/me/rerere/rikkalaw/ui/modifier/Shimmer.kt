package me.rerere.rikkalaw.ui.modifier

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize

/**
 * Add Shimmer loading effect Modifier to Composable.
 *
 * @param isLoading Whether to display the Shimmer effect.
 * @param shimmerColor The bright part of the shimmer.
 * @param backgroundColor Shimmer The background color of the gradient (usually semi-transparent to blend with the original content).
 * @param durationMillis The duration (in milliseconds) for the animation to complete a scan.
 * @param angle The angle of the flash effect (degrees). 0 degrees is from left to right and 90 degrees is from top to bottom.
 * @param gradientWidthRatio The ratio of the flash gradient width to the component size. For example, 0.5f means the flash width is half the width of the component.
 */
@Composable
fun Modifier.shimmer(
    isLoading: Boolean,
    shimmerColor: Color = LocalContentColor.current.copy(alpha = 0.3f), // Brighter glitter colors
    backgroundColor: Color = LocalContentColor.current.copy(alpha = 0.9f), // Darker background/base color
    durationMillis: Int = 1200,
    angle: Float = 20f, // slightly tilted angle
    gradientWidthRatio: Float = 0.5f // Flash width is half the component width
): Modifier {
    if (!isLoading) {
        // If not loading, no effect is applied
        return this
    } else {
        // Remember the dimensions of the component in order to calculate the gradient
        var size by remember { mutableStateOf(IntSize.Zero) }
        // Create infinite loop animation
        val transition = rememberInfiniteTransition(label = "ShimmerTransition")
        val translateAnimation = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f, // Animates values ​​from 0 to 1
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = durationMillis, easing = LinearEasing),
                repeatMode = RepeatMode.Restart // Start from scratch every time
            ),
            label = "ShimmerTranslate"
        )
        // Convert angles to radians
        val angleRad = Math.toRadians(angle.toDouble()).toFloat()
        // Calculate a list of gradient colors
        val colors = remember(shimmerColor, backgroundColor) {
            listOf(
                backgroundColor, // Starting background color
                shimmerColor,    // Bright color in the middle
                backgroundColor  // end background color
            )
        }
        // Apply paint effects
        return this
            .onGloballyPositioned { layoutCoordinates ->
                // Get the actual size of the component
                size = layoutCoordinates.size
            }
            .graphicsLayer { alpha = 0.99f } // Turn on mixing
            .drawWithContent { // Use drawWithContent to get the drawing context
                if (size == IntSize.Zero) {
                    // If dimensions are unknown, draw original content first
                    drawContent()
                    return@drawWithContent
                }
                val width = size.width.toFloat()
                val height = size.height.toFloat()
                // Calculate the actual width of the gradient in pixels
                // We need to consider the diagonal length to ensure full coverage when tilted
                val diagonal = kotlin.math.sqrt(width * width + height * height)
                val gradientWidth = diagonal * gradientWidthRatio
                // Calculate the offset of the current position of the animation
                // Animation values ​​from 0 to 1, mapped to movement distance
                // The total movement distance needs to cover the component plus the gradient width to ensure complete sweep
                // We make it start completely on the left/top side of the component and move to completely on the right/bottom side of the component
                val totalDistance = diagonal + gradientWidth
                val currentOffset = translateAnimation.value * totalDistance - gradientWidth
                // Calculate the start and end points of the gradient, taking into account angles
                val startX = currentOffset * kotlin.math.cos(angleRad)
                val startY = currentOffset * kotlin.math.sin(angleRad)
                val endX = (currentOffset + gradientWidth) * kotlin.math.cos(angleRad)
                val endY = (currentOffset + gradientWidth) * kotlin.math.sin(angleRad)
                // Create a linear gradient Brush
                val shimmerBrush = Brush.linearGradient(
                    colors = colors,
                    start = Offset(startX, startY),
                    end = Offset(endX, endY),
                    tileMode = TileMode.Clamp // Clamp mode ensures that the gradient color is fixed at the edges
                )
                // 1. Draw the original content first
                drawContent()
                // 2. Draw a rectangle on top of the original content, using Shimmer Brush and DstIn blending modes
                // BlendMode.DstIn: Only keep the overlap between the target (original content) and the source (Shimmer gradient),
                // And uses the alpha value of the source. This causes the bright parts of the gradient to show content and the dark (transparent) parts to hide content.
                drawRect(
                    brush = shimmerBrush,
                    blendMode = BlendMode.DstIn
                )
            }
    }
}
