package io.github.leoemaxie.revenant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.leoemaxie.revenant.ui.theme.Palette

/**
 * Whether decorative animation runs. Tests turn it off so the UI becomes idle, and a platform can
 * turn it off when the user asks for reduced motion.
 */
object Motion {
    /** False stops decorative animation, such as the floating ghost. */
    var enabled: Boolean by mutableStateOf(true)
}

/**
 * Revenant's mascot, drawn with vector paths so no image assets are needed.
 *
 * The ghost floats gently. When [haunted] is true it turns red and its eyes widen, so the app's
 * state is visible at a glance.
 */
@Composable
fun Ghost(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    haunted: Boolean = false,
) {
    val bob = if (Motion.enabled) floating() else 0f
    val body = if (haunted) Palette.Blood else Palette.Ectoplasm
    val eyes = Palette.Background

    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val lift = bob * h * BOB_SHARE

        drawCircle(
            brush = Brush.radialGradient(listOf(body.copy(alpha = GLOW_ALPHA), Color.Transparent)),
            radius = w * GLOW_RADIUS_SHARE,
            center = Offset(w / 2, h / 2 - lift),
        )

        val top = h * TOP_SHARE - lift
        val bottom = h * BOTTOM_SHARE - lift
        val left = w * SIDE_SHARE
        val right = w * (1 - SIDE_SHARE)
        val shape =
            Path().apply {
                moveTo(left, bottom)
                lineTo(left, top + (right - left) / 2)
                arcTo(Rect(left, top, right, top + (right - left)), 180f, 180f, false)
                lineTo(right, bottom)
                val waves = WAVES
                val step = (right - left) / waves
                for (i in 0 until waves) {
                    val x0 = right - i * step
                    val dip = if (i % 2 == 0) h * WAVE_SHARE else -h * WAVE_SHARE / 2
                    quadraticTo(x0 - step / 2, bottom + dip, x0 - step, bottom)
                }
                close()
            }
        drawPath(shape, body.copy(alpha = BODY_ALPHA))

        val eyeY = top + (right - left) * EYE_HEIGHT_SHARE
        val eyeRadius = w * if (haunted) WIDE_EYE_SHARE else EYE_SHARE
        drawCircle(eyes, eyeRadius, Offset(w * LEFT_EYE_SHARE, eyeY))
        drawCircle(eyes, eyeRadius, Offset(w * (1 - LEFT_EYE_SHARE), eyeY))
    }
}

@Composable
private fun floating(): Float {
    val transition = rememberInfiniteTransition(label = "ghost")
    val bob by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                tween(durationMillis = 1_800, easing = FastOutSlowInEasing),
                RepeatMode.Reverse,
            ),
        label = "bob",
    )
    return bob
}

private const val BOB_SHARE = 0.06f
private const val GLOW_ALPHA = 0.35f
private const val GLOW_RADIUS_SHARE = 0.55f
private const val TOP_SHARE = 0.14f
private const val BOTTOM_SHARE = 0.86f
private const val SIDE_SHARE = 0.2f
private const val WAVES = 4
private const val WAVE_SHARE = 0.06f
private const val BODY_ALPHA = 0.92f
private const val EYE_HEIGHT_SHARE = 0.55f
private const val EYE_SHARE = 0.055f
private const val WIDE_EYE_SHARE = 0.08f
private const val LEFT_EYE_SHARE = 0.38f
