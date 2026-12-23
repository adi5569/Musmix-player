package ro.adi.nota

import android.content.Context
import androidx.media3.common.Player
import java.io.File
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** O piesă în statistici: cât a fost ascultată și de câte ori. */
data class StatRow(val uri: String, val title: String, val artist: String, val album: String, val ms: Long, val plays: Int)

/** Totaluri pentru un interval, plus ce s-a ascultat pe zile. */
class StatsSummary(
    val totalMs: Long,
    val totalPlays: Int,
    val distinctTracks: Int,
    val tracks: List<StatRow>,
    val artists: List<Triple<String, Long, Int>>,
    val albums: List<Triple<String, Long, Int>>,
    val perDay: Map<Long, Long>,
)

/**
 * Statistici de ascultare, păstrate doar pe telefon. Timpul se adună cât timp piesa chiar redă; o redare
 * se numără după 30 de secunde ascultate (sau jumătate din piesă, dacă e mai scurtă).
 */
object Stats {
    private class Agg(var ms: Long = 0, var plays: Int = 0)

    private val days = HashMap<String, Agg>() // "zi|uri" -> total
    private val meta = HashMap<String, Triple<String, String, String>>() // uri -> titlu, artist, album
    private var loaded = false
    private var dirty = false

    // Starea piesei curente, ca să numărăm o redare o singură dată.
    private var currentId: String? = null
    private var accumulated = 0L
    private var counted = false
    private var lastPosition = 0L

    fun today(): Long = LocalDate.now().toEpochDay()

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val file = File(context.filesDir, "stats.json")
            if (!file.exists()) return
            val root = JSONObject(file.readText())
            root.optJSONArray("days")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    days["${o.getLong("d")}|${o.getString("u")}"] = Agg(o.getLong("ms"), o.getInt("p"))
                }
            }
            root.optJSONObject("meta")?.let { m ->
                m.keys().forEach { uri ->
                    val a = m.getJSONArray(uri)
                    meta[uri] = Triple(a.optString(0), a.optString(1), a.optString(2))
                }
            }
        }
    }

    /** Apelat la fiecare câteva secunde cât timp se redă; adună timpul și numără redările. */
    @Synchronized
    fun record(context: Context, player: Player, elapsedMs: Long) {
        load(context)
        val item = player.currentMediaItem ?: return
        val uri = item.mediaId
        val position = player.currentPosition
        if (uri != currentId) {
            currentId = uri
            accumulated = 0
            counted = false
        } else if (counted && position + 10_000 < lastPosition) {
            // Aceeași piesă redată din nou (repetare): o numărăm iar.
            accumulated = 0
            counted = false
        }
        lastPosition = position
        val day = today()
        val key = "$day|$uri"
        val agg = days.getOrPut(key) { Agg() }
        agg.ms += elapsedMs
        accumulated += elapsedMs
        if (uri !in meta) {
            val m = item.mediaMetadata
            meta[uri] = Triple(m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(), m.albumTitle?.toString().orEmpty())
        }
        val duration = player.duration.takeIf { it > 0 } ?: 0L
        val threshold = if (duration > 0) minOf(30_000L, duration / 2) else 30_000L
        if (!counted && accumulated >= threshold) {
            counted = true
            agg.plays += 1
        }
        dirty = true
    }

    @Synchronized
    fun flush(context: Context) {
        if (!dirty) return
        runCatching {
            val arr = JSONArray()
            days.forEach { (key, agg) ->
                val split = key.indexOf('|')
                arr.put(JSONObject().put("d", key.substring(0, split).toLong()).put("u", key.substring(split + 1)).put("ms", agg.ms).put("p", agg.plays))
            }
            val m = JSONObject()
            meta.forEach { (uri, t) -> m.put(uri, JSONArray().put(t.first).put(t.second).put(t.third)) }
            val tmp = File(context.filesDir, "stats.json.tmp")
            tmp.writeText(JSONObject().put("days", arr).put("meta", m).toString())
            tmp.renameTo(File(context.filesDir, "stats.json"))
            dirty = false
        }
    }

    @Synchronized
    fun reset(context: Context) {
        load(context)
        days.clear()
        meta.clear()
        dirty = true
        flush(context)
    }

    /** Totaluri pentru zilele de la [sinceDay] încoace (null = tot). */
    @Synchronized
    fun summary(context: Context, sinceDay: Long?): StatsSummary {
        load(context)
        val perTrack = HashMap<String, Agg>()
        val perDay = HashMap<Long, Long>()
        days.forEach { (key, agg) ->
            val split = key.indexOf('|')
            val day = key.substring(0, split).toLong()
            if (sinceDay != null && day < sinceDay) return@forEach
            val uri = key.substring(split + 1)
            val t = perTrack.getOrPut(uri) { Agg() }
            t.ms += agg.ms
            t.plays += agg.plays
            perDay[day] = (perDay[day] ?: 0L) + agg.ms
        }
        val rows = perTrack.map { (uri, a) ->
            val m = meta[uri] ?: Triple("", "", "")
            StatRow(uri, m.first.ifBlank { "Fără titlu" }, m.second, m.third, a.ms, a.plays)
        }
        fun group(name: (StatRow) -> String?) = rows.mapNotNull { r -> name(r)?.let { it to r } }
            .groupBy({ it.first }, { it.second })
            .map { (k, v) -> Triple(k, v.sumOf { it.ms }, v.sumOf { it.plays }) }
            .sortedWith(compareByDescending<Triple<String, Long, Int>> { it.third }.thenByDescending { it.second })
        return StatsSummary(
            totalMs = rows.sumOf { it.ms },
            totalPlays = rows.sumOf { it.plays },
            distinctTracks = rows.count { it.plays > 0 },
            tracks = rows.filter { it.plays > 0 || it.ms > 30_000 }
                .sortedWith(compareByDescending<StatRow> { it.plays }.thenByDescending { it.ms }),
            artists = group { it.artist.takeIf { a -> a.isNotBlank() } },
            albums = group { r -> r.album.takeIf { a -> a.isNotBlank() }?.let { a -> if (r.artist.isNotBlank()) "$a • ${r.artist}" else a } },
            perDay = perDay,
        )
    }
}
