package app.farman.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class MicMode { READY, BUSY, LISTENING }

private const val PETALS = 8

/** An eight-petalled rosette, as in Persian tilework. [depth] is how far the petals reach out of the circle. */
private fun Path.rosette(center: Offset, radius: Float, depth: Float, turn: Float) {
    rewind()
    val points = 180
    for (i in 0..points) {
        val angle = 2f * PI.toFloat() * i / points
        val r = radius * (1f + depth * cos(PETALS * angle))
        val x = center.x + r * cos(angle + turn)
        val y = center.y + r * sin(angle + turn)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** The one big button. The petals open with the voice; [level] is read only in here, so the rest of the screen stays still. */
@Composable
fun MicRosette(
    mode: MicMode,
    level: () -> Float,
    size: Dp,
    label: String,
    state: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val listening = mode == MicMode.LISTENING
    val fill by animateColorAsState(
        when {
            listening -> colors.tertiary
            mode == MicMode.BUSY || !enabled -> colors.surfaceContainerHighest
            else -> colors.primary
        },
        tween(260), label = "fill",
    )
    val glyph by animateColorAsState(
        when {
            listening -> colors.onTertiary
            mode == MicMode.BUSY || !enabled -> colors.onSurfaceVariant
            else -> colors.onPrimary
        },
        tween(260), label = "glyph",
    )
    val voice = animateFloatAsState(if (listening) level() else 0f, spring(0.6f, Spring.StiffnessMediumLow), label = "voice")
    val press = animateFloatAsState(if (pressed) 0.95f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
    val turning = rememberInfiniteTransition(label = "turn")
    val turn = turning.animateFloat(
        0f, 2f * PI.toFloat() / PETALS,
        infiniteRepeatable(tween(if (mode == MicMode.READY) 24_000 else 5_000, easing = LinearEasing), RepeatMode.Restart),
        label = "turn",
    )
    val path = remember { Path() }

    Box(
        modifier
            .size(size)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size)) {
            val half = this.size.minDimension / 2f
            val center = Offset(half, half)
            val v = voice.value
            val base = half * 0.66f * press.value
            val angle = turn.value
            if (listening) {
                path.rosette(center, base * (1.16f + 0.28f * v), 0.05f + 0.03f * v, -angle)
                drawPath(path, fill, alpha = 0.18f)
                path.rosette(center, base * (1.07f + 0.15f * v), 0.05f + 0.03f * v, angle + 0.2f)
                drawPath(path, fill, alpha = 0.32f)
            } else {
                path.rosette(center, base * 1.2f, 0.05f, -angle)
                drawPath(path, fill, alpha = 0.35f, style = Stroke(1.5.dp.toPx()))
            }
            path.rosette(center, base, 0.05f + 0.025f * v, angle)
            drawPath(path, fill)
            path.rosette(center, base * 0.86f, 0.05f + 0.025f * v, angle)
            drawPath(path, glyph, alpha = 0.28f, style = Stroke(1.dp.toPx()))
            if (focused) {
                path.rosette(center, base * 1.32f, 0.05f, 0f)
                drawPath(path, colors.onBackground, style = Stroke(3.dp.toPx()))
            }
        }
        Icon(
            if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
            contentDescription = null,
            tint = glyph,
            modifier = Modifier.size(size * 0.24f),
        )
    }
}
