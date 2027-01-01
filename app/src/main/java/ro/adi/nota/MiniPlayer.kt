@file:OptIn(ExperimentalMaterial3Api::class)

package ro.adi.nota

import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue

/** Cât spațiu lasă listele liber jos, ca ultimul rând să treacă de pastila plutitoare. */
val LocalBottomInset = compositionLocalOf { 0.dp }

@Composable
fun MiniPlayer(now: NowPlayingState, player: Player, style: MiniPlayerStyle, onOpen: () -> Unit) {
    when (style) {
        MiniPlayerStyle.PILL -> PillMiniPlayer(now, player, onOpen)
        MiniPlayerStyle.BAR -> BarMiniPlayer(now, player, onOpen)
    }
}

/** Capsulă plutitoare; progresul este inelul din jurul butonului de redare. */
@Composable
private fun PillMiniPlayer(now: NowPlayingState, player: Player, onOpen: () -> Unit) {
    val position = rememberPosition(player)
    val progress by animateFloatAsState(
        progressOf(position.value, now.duration),
        animationSpec = tween(900, easing = LinearEasing),
        label = "progress",
    )
    var dragging by remember { mutableStateOf<Float?>(null) }
    val outline = MaterialTheme.colorScheme.onSecondaryContainer
    val thumb by androidx.compose.animation.core.animateDpAsState(if (dragging != null) 8.dp else 5.dp, label = "thumb")
    val shown = dragging ?: progress
    Surface(
        onClick = onOpen,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        shadowElevation = 6.dp,
        modifier = Modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth()
            .pointerInput(Unit) {
                // Tragi orizontal peste pastilă ca să derulezi; o atingere simplă o deschide.
                detectHorizontalDragGestures(
                    onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragging?.let { seekFraction(player, now.duration, it) }
                        dragging = null
                    },
                    onDragCancel = { dragging = null },
                    onHorizontalDrag = { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) },
                )
            }
            .drawWithContent {
                drawContent()
                // Conturul pastilei se umple pe măsură ce înaintează piesa.
                val stroke = 3.dp.toPx()
                val inset = stroke / 2
                val path = Path().apply {
                    addRoundRect(
                        RoundRect(inset, inset, size.width - inset, size.height - inset, CornerRadius(size.height / 2 - inset)),
                    )
                }
                val measure = PathMeasure().apply { setPath(path, false) }
                drawPath(path, outline.copy(alpha = 0.15f), style = Stroke(stroke))
                if (shown > 0f) {
                    val done = Path()
                    measure.getSegment(0f, measure.length * shown, done, true)
                    drawPath(done, outline, style = Stroke(stroke, cap = StrokeCap.Round))
                    drawCircle(outline, thumb.toPx(), measure.getPosition(measure.length * shown))
                }
            },
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(now.uri, Modifier.size(48.dp), shape = CircleShape)
            Titles(now)
            PlayButton(now, player)
            NextButton(player)
        }
    }
}

@Composable
private fun BarMiniPlayer(now: NowPlayingState, player: Player, onOpen: () -> Unit) {
    val position = rememberPosition(player)
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Column(Modifier.navigationBarsPadding()) {
            val barProgress by animateFloatAsState(
                progressOf(position.value, now.duration),
                animationSpec = tween(900, easing = LinearEasing),
                label = "barProgress",
            )
            SeekLine(
                progress = barProgress,
                onSeek = { seekFraction(player, now.duration, it) },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Row(
                Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(now.uri, Modifier.size(48.dp))
                Titles(now)
                PlayButton(now, player)
                NextButton(player)
            }
        }
    }
}

private fun seekFraction(player: Player, duration: Long, fraction: Float) {
    if (duration > 0) player.seekTo((duration * fraction).toLong())
}

/** Bară de derulare subțire: atingi sau tragi ca să sari în piesă. */
@Composable
private fun SeekLine(progress: Float, onSeek: (Float) -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val color = MaterialTheme.colorScheme.onSecondaryContainer
    val shown = dragging ?: progress
    Canvas(
        modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(Unit) {
                detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragging?.let(onSeek)
                        dragging = null
                    },
                    onDragCancel = { dragging = null },
                    onHorizontalDrag = { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) },
                )
            },
    ) {
        val y = size.height / 2
        val stroke = 3.dp.toPx()
        drawLine(color.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
        drawLine(color, Offset(0f, y), Offset(size.width * shown, y), stroke, StrokeCap.Round)
        drawCircle(color, if (dragging != null) 7.dp.toPx() else 5.dp.toPx(), Offset(size.width * shown, y))
    }
}

private fun progressOf(position: Long, duration: Long): Float =
    if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

@Composable
private fun RowScope.Titles(now: NowPlayingState) {
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pictograma de redare/pauză, cu tranziție lină între cele două stări. */
@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Crossfade(targetState = playing, animationSpec = tween(180), label = "play-pause") { isPlaying ->
        Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Redare/pauză", modifier, tint = tint)
    }
}

@Composable
private fun PlayButton(now: NowPlayingState, player: Player) {
    IconButton(onClick = { togglePlayback(player) }) { PlayPauseIcon(now.playing) }
}

@Composable
private fun NextButton(player: Player) {
    IconButton(onClick = { player.seekToNext() }) { Icon(Icons.Rounded.SkipNext, "Următoarea") }
}
