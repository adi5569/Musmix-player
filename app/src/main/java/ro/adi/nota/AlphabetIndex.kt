package ro.adi.nota

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer

/** Litera sub care se grupează un nume: fără diacritice, majusculă; orice altceva devine „#". */
fun letterKey(text: String): Char {
    val c = Normalizer.normalize(text.trim(), Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: return '#'
    return if (c in 'A'..'Z') c else '#'
}

/** Primul rând al fiecărei litere dintr-o listă, în ordinea afișării (# întâi). */
fun <T> letterPositions(items: List<T>, name: (T) -> String): Map<Char, Int> {
    val first = HashMap<Char, Int>()
    items.forEachIndexed { i, item -> first.putIfAbsent(letterKey(name(item)), i) }
    return first.toSortedMap(compareBy { if (it == '#') ' ' else it })
}

/** Bară de litere pe marginea dreaptă: atingi sau tragi ca să sari în listă. */
@Composable
fun AlphabetIndex(letters: List<Char>, onJump: (Char) -> Unit, modifier: Modifier = Modifier) {
    if (letters.size < 4) return
    val haptic = LocalHapticFeedback.current
    var active by remember { mutableStateOf<Char?>(null) }
    var height by remember { mutableIntStateOf(1) }
    fun pick(y: Float) {
        val letter = letters[(y / height * letters.size).toInt().coerceIn(0, letters.size - 1)]
        if (letter != active) {
            active = letter
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onJump(letter)
        }
    }
    Box(modifier) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 2.dp)
                .fillMaxHeight(0.9f)
                .width(22.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (active != null) 0.8f else 0.35f))
                .onSizeChanged { height = it.height.coerceAtLeast(1) }
                .pointerInput(letters) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        pick(down.position.y)
                        drag(down.id) {
                            pick(it.position.y)
                            it.consume()
                        }
                        active = null
                    }
                },
        ) {
            letters.forEach { letter ->
                Box(Modifier.weight(1f).width(22.dp), contentAlignment = Alignment.Center) {
                    Text(
                        letter.toString(),
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        color = if (letter == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = active != null,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn() + scaleIn(initialScale = 0.8f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
        ) {
            Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
                Text(
                    (active ?: ' ').toString(),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}
