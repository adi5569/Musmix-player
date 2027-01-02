package ro.adi.nota

import androidx.media3.common.Player
import kotlin.random.Random

/**
 * Autoplay: când coada se apropie de sfârșit, se adaugă piese din bibliotecă, de preferat ale aceluiași
 * artist sau de pe același album, apoi altele la întâmplare. Nu se repetă piese deja din coadă.
 */
object Autoplay {
    private const val BATCH = 8

    fun pick(library: List<Track>, player: Player): List<Track> {
        val queued = HashSet<String>()
        for (i in 0 until player.mediaItemCount) queued += player.getMediaItemAt(i).mediaId
        val current = library.firstOrNull { it.uri == player.currentMediaItem?.mediaId }
        val last = library.firstOrNull { it.uri == player.getMediaItemAt(player.mediaItemCount - 1).mediaId } ?: current
        val pool = library.filter { it.uri !in queued }.ifEmpty { library }
        if (pool.isEmpty()) return emptyList()
        val scored = pool.map { t ->
            var score = Random.nextFloat() * 2.5f
            for (ref in listOfNotNull(last, current)) {
                if (ref.artist.isNotBlank() && t.artist.equals(ref.artist, ignoreCase = true)) score += 3f
                if (ref.albumKey.isNotBlank() && t.albumKey == ref.albumKey) score += 1.5f
            }
            t to score
        }
        return scored.sortedByDescending { it.second }.take(BATCH).map { it.first }.shuffled()
    }

    /** Adaugă piese dacă au mai rămas cel mult două în coadă. Întoarce cât a adăugat. */
    fun topUp(library: List<Track>, player: Player): Int {
        if (player.mediaItemCount == 0 || player.repeatMode != Player.REPEAT_MODE_OFF) return 0
        if (player.mediaItemCount - 1 - player.currentMediaItemIndex > 2) return 0
        val more = pick(library, player)
        more.forEach { player.addMediaItem(it.toMediaItem()) }
        return more.size
    }
}
