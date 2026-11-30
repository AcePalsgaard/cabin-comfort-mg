package dk.Android.Cpmonster.mgmanager.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

enum class CommandStatus {
    OFF,
    WAITING,
    ON,
}

val StatusGreen = Color(0xFF34C759) // Green circle color

/**
 * Renders a command status icon:
 * - [CommandStatus.ON]: Small green circle around the icon.
 * - [CommandStatus.WAITING]: Small spinning circle with arrow around the icon while waiting for accept.
 * - [CommandStatus.OFF]: Standard icon without any surrounding circle ("nothing when off").
 */
@Composable
fun CommandStatusIcon(
    icon: ImageVector,
    status: CommandStatus,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    iconSize: Dp = 18.dp,
    activeTint: Color = StatusGreen,
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            CommandStatus.WAITING -> {
                val infiniteTransition = rememberInfiniteTransition(label = "waitingSpin")
                val rotation by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1200, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                    label = "rotation",
                )
                // Spinning circle with arrow around the icon
                val primaryColor = MaterialTheme.colorScheme.primary
                Canvas(
                    modifier = Modifier
                        .size(size)
                        .rotate(rotation),
                ) {
                    val strokeWidth = 2.dp.toPx()
                    val diameter = this.size.minDimension - strokeWidth
                    val radius = diameter / 2f
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)

                    // Draw circular track background
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.2f),
                        radius = radius,
                        center = center,
                        style = Stroke(width = strokeWidth),
                    )

                    // Draw 270-degree progress arc
                    val startAngle = -90f
                    val sweepAngle = 270f
                    drawArc(
                        color = primaryColor,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )

                    // Draw small arrowhead at the tip of the arc
                    val tipAngleRad = Math.toRadians((startAngle + sweepAngle).toDouble())
                    val tipX = center.x + radius * cos(tipAngleRad).toFloat()
                    val tipY = center.y + radius * sin(tipAngleRad).toFloat()

                    val arrowSize = strokeWidth * 2.5f
                    val arrowPath = Path().apply {
                        moveTo(tipX, tipY)
                        lineTo(tipX - arrowSize * 0.8f, tipY - arrowSize * 0.6f)
                        lineTo(tipX - arrowSize * 0.3f, tipY + arrowSize * 0.8f)
                        close()
                    }
                    drawPath(arrowPath, color = primaryColor)
                }
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(iconSize),
                )
            }
            CommandStatus.ON -> {
                // Small green circle around the icon if on
                Box(
                    modifier = Modifier
                        .size(size)
                        .clip(CircleShape)
                        .background(activeTint.copy(alpha = 0.15f))
                        .border(2.dp, activeTint, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = contentDescription,
                        tint = activeTint,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
            CommandStatus.OFF -> {
                // Nothing when off (no surrounding circle or background)
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}
