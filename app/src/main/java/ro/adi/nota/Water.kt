package ro.adi.nota

import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.sin

private class WaveLayer(val level: Float, val amp: Float, val length: Float, val speed: Float, val phase: Float, val color: Int)

/**
 * Apă în mișcare: straturi de valuri care urcă dintr-un fund adânc, în culorile copertei (din tema curentă),
 * cu pete de lumină care plutesc la suprafață. Valurile cresc și merg mai repede când muzica redă.
 */
@Composable
fun WaterBackground(playing: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val animationsOff = remember {
        AndroidSettings.Global.getFloat(context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val speed by animateFloatAsState(if (playing) 1f else 0.35f, label = "waterSpeed")
    val energy by animateFloatAsState(if (playing) 1f else 0.55f, label = "waterEnergy")
    val currentSpeed by rememberUpdatedState(speed)
    val time = remember { mutableFloatStateOf(5f) }
    LaunchedEffect(animationsOff) {
        if (animationsOff) return@LaunchedEffect
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (last != 0L) time.floatValue += (now - last) / 1_000_000_000f * currentSpeed
                last = now
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val layers = remember(scheme.primary, scheme.tertiary, scheme.secondary, dark) {
        fun shade(c: Color, lightness: Float): Int {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(c.toArgbInt(), hsl)
            hsl[1] = hsl[1].coerceIn(0.45f, 0.9f)
            hsl[2] = lightness
            return ColorUtils.HSLToColor(hsl)
        }
        val l = if (dark) 1f else 1.25f
        listOf(
            WaveLayer(0.50f, 0.030f, 1.6f, 0.55f, 0.0f, shade(scheme.tertiary, 0.55f * l / 1.25f + 0.05f)),
            WaveLayer(0.58f, 0.036f, 1.2f, -0.42f, 1.7f, shade(scheme.secondary, 0.48f)),
            WaveLayer(0.67f, 0.042f, 0.9f, 0.34f, 3.1f, shade(scheme.primary, 0.42f)),
            WaveLayer(0.78f, 0.048f, 0.7f, -0.28f, 4.6f, shade(scheme.primary, 0.30f)),
        )
    }
    val glow = scheme.primary
    val alphaBase = if (dark) 0.34f else 0.30f

    Box(
        modifier.fillMaxSize().drawBehind {
            val t = time.floatValue
            val w = size.width
            val h = size.height
            // Lumină difuză care plutește sub suprafață.
            for (i in 0 until 3) {
                val cx = w * (0.2f + 0.3f * i + 0.12f * sin(t * (0.21f + 0.07f * i) + i))
                val cy = h * (0.52f + 0.08f * sin(t * (0.17f + 0.05f * i) + 2f * i))
                val r = w * (0.45f + 0.08f * sin(t * 0.3f + i))
                drawCircle(
                    Brush.radialGradient(
                        0f to glow.copy(alpha = 0.20f * energy),
                        1f to glow.copy(alpha = 0f),
                        center = Offset(cx, cy), radius = r,
                    ),
                    radius = r, center = Offset(cx, cy),
                )
            }
            val step = 14f
            for (layer in layers) {
                val path = Path()
                val base = h * layer.level
                val amp = h * layer.amp * (0.6f + 0.7f * energy)
                val k = (2f * PI.toFloat()) / (w * layer.length)
                var x = 0f
                path.moveTo(0f, h)
                while (x <= w + step) {
                    val y = base +
                        amp * sin(x * k + t * layer.speed * 2.2f + layer.phase) +
                        amp * 0.45f * sin(x * k * 2.3f - t * layer.speed * 1.6f + layer.phase * 1.7f)
                    path.lineTo(x, y)
                    x += step
                }
                path.lineTo(w + step, h)
                path.close()
                val c = Color(layer.color)
                drawPath(
                    path,
                    Brush.verticalGradient(
                        0f to c.copy(alpha = alphaBase),
                        1f to c.copy(alpha = alphaBase * 1.9f),
                        startY = base - amp, endY = h,
                    ),
                )
            }
        }
    )
}

private fun Color.toArgbInt(): Int = androidx.compose.ui.graphics.toArgb(this)
