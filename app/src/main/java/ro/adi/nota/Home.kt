package ro.adi.nota

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** O acțiune din meniul rapid (apăsare lungă). */
class QuickAction(val label: String, val run: () -> Unit)

/** Atingere = [onClick]; apăsare lungă = meniu cu [actions]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickMenuBox(
    onClick: () -> Unit,
    actions: List<QuickAction>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    Box(
        modifier.combinedClickable(
            onClick = onClick,
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                open = true
            },
        )
    ) {
        content()
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { a ->
                DropdownMenuItem(text = { Text(a.label) }, onClick = { open = false; a.run() })
            }
        }
    }
}

fun trackQuickActions(track: Track, list: List<Track>, index: Int, onPlay: (List<Track>, Int) -> Unit, actions: SongActions) = listOf(
    QuickAction("Redă") { onPlay(list, index) },
    QuickAction("Redă următorul") { actions.playNext(track) },
    QuickAction("Adaugă în coadă") { actions.enqueue(track) },
    QuickAction("Adaugă într-o listă") { actions.addToPlaylist(track) },
)

fun albumQuickActions(album: Album, onPlay: (List<Track>, Int) -> Unit, onShuffle: (List<Track>) -> Unit, actions: SongActions) = listOf(
    QuickAction("Redă") { onPlay(album.tracks, 0) },
    QuickAction("Amestecă") { onShuffle(album.tracks) },
    QuickAction("Redă următorul") { album.tracks.asReversed().forEach(actions.playNext) },
    QuickAction("Adaugă în coadă") { album.tracks.forEach(actions.enqueue) },
)

/** Fila „Acasă": continuă, surprinde-mă și rafturi din statistici și din biblioteca recentă. */
@Composable
fun HomeScreen(
    tracks: List<Track>,
    albums: List<Album>,
    now: NowPlayingState,
    player: Player?,
    onOpenPlayer: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onShuffle: (List<Track>) -> Unit,
    onAlbum: (Album) -> Unit,
    actions: SongActions,
) {
    val context = LocalContext.current
    val byUri = remember(tracks) { tracks.associateBy { it.uri } }
    val stats by produceState<Pair<List<Track>, List<Track>>?>(null, tracks) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val all = Stats.summary(context, null).tracks.mapNotNull { byUri[it.uri] }.take(15)
                val week = Stats.summary(context, Stats.today() - 7).tracks.mapNotNull { byUri[it.uri] }.take(15)
                all to week
            }.getOrDefault(emptyList<Track>() to emptyList())
        }
    }
    val recentAlbums = remember(albums) { albums.sortedByDescending { a -> a.tracks.maxOf { it.dateAdded } }.take(15) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp + LocalBottomInset.current)) {
        if (now.uri != null && player != null) item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable(onClick = onOpenPlayer).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Artwork(now.uri, Modifier.size(64.dp), shape = RoundedCornerShape(18.dp))
                Column(Modifier.weight(1f)) {
                    Text("Continuă", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f))
                    Text(now.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text(now.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f))
                }
                Box(
                    Modifier.size(width = 64.dp, height = 48.dp).clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.primary).clickable { togglePlayback(player) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (now.playing) "Pauză" else "Redă",
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
                    .clickable(enabled = tracks.isNotEmpty()) { onShuffle(tracks) }.padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Shuffle, null, Modifier.size(22.dp))
                Text("Surprinde-mă", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleSmall)
            }
        }
        stats?.let { (often, week) ->
            if (week.isNotEmpty()) item { TrackShelf("Ascultate recent", week, onPlay, actions) }
            if (often.isNotEmpty()) item { TrackShelf("Redate des", often, onPlay, actions) }
        }
        if (recentAlbums.isNotEmpty()) item {
            Shelf("Adăugate recent") {
                itemsIndexed(recentAlbums, key = { _, a -> a.key }) { _, album ->
                    ShelfCard(
                        album.tracks.first().uri, album.title, album.artist,
                        onClick = { onAlbum(album) },
                        actions = albumQuickActions(album, onPlay, onShuffle, actions),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackShelf(title: String, list: List<Track>, onPlay: (List<Track>, Int) -> Unit, actions: SongActions) {
    Shelf(title) {
        itemsIndexed(list, key = { _, t -> t.uri }) { i, track ->
            ShelfCard(
                track.uri, track.title, track.artist,
                onClick = { onPlay(list, i) },
                actions = trackQuickActions(track, list, i, onPlay, actions),
            )
        }
    }
}

@Composable
private fun Shelf(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun ShelfCard(uri: String, title: String, subtitle: String, onClick: () -> Unit, actions: List<QuickAction>) {
    QuickMenuBox(onClick, actions, Modifier.width(132.dp).clip(RoundedCornerShape(16.dp))) {
        Column {
            Artwork(uri, Modifier.size(132.dp), sizePx = 256, shape = RoundedCornerShape(20.dp))
            Text(
                title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
