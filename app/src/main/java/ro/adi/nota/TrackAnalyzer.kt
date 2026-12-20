package ro.adi.nota

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Ce am aflat despre o piesă: unde începe și unde se termină sunetul de-adevăratelea (în milisecunde). */
data class TrackAnalysis(val introMs: Long, val outroMs: Long)

/**
 * Analizează capetele pieselor locale: decodează primele și ultimele secunde și caută tăcerea de la
 * început și de la sfârșit. Rezultatul se păstrează pe telefon, deci fiecare piesă se analizează o singură dată.
 */
object TrackAnalyzer {
    private const val WINDOW_MS = 50L
    private const val SCAN_MS = 25_000L

    private val io = Executors.newSingleThreadExecutor { Thread(it, "track-analyzer").apply { priority = Thread.MIN_PRIORITY } }
    private val memory = ConcurrentHashMap<String, TrackAnalysis>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val failed = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var loaded = false

    fun cached(context: Context, uri: String): TrackAnalysis? {
        load(context)
        return memory[uri]
    }

    /** Pornește analiza în fundal, dacă nu e deja făcută. */
    fun prefetch(context: Context, uri: String) {
        load(context)
        if (memory.containsKey(uri) || uri in failed || !pending.add(uri)) return
        val app = context.applicationContext
        io.execute {
            try {
                val result = runCatching { analyze(app, Uri.parse(uri)) }.getOrNull()
                if (result != null) {
                    memory[uri] = result
                    save(app, uri, result)
                } else failed += uri
            } finally {
                pending.remove(uri)
            }
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("track_analysis", Context.MODE_PRIVATE)

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        prefs(context).all.forEach { (key, value) ->
            val parts = (value as? String)?.split(',') ?: return@forEach
            if (parts.size == 2) memory[key] = TrackAnalysis(parts[0].toLongOrNull() ?: 0, parts[1].toLongOrNull() ?: 0)
        }
        loaded = true
    }

    private fun save(context: Context, uri: String, a: TrackAnalysis) {
        prefs(context).edit().putString(uri, "${a.introMs},${a.outroMs}").apply()
    }

    private fun analyze(context: Context, uri: Uri): TrackAnalysis? {
        val durationMs = durationOf(context, uri) ?: return null
        if (durationMs < 20_000 || durationMs > 20 * 60_000) return null
        val head = scan(context, uri, 0L, SCAN_MS) ?: return null
        val tail = scan(context, uri, max(0L, durationMs - SCAN_MS), durationMs + 1000) ?: return null
        val peak = (head.values + tail.values).maxOrNull() ?: return null
        val threshold = (peak - 45.0).coerceIn(-65.0, -38.0)
        val intro = head.entries.firstOrNull { it.value > threshold }?.key ?: return null
        val outro = tail.entries.lastOrNull { it.value > threshold }?.key ?: return null
        val introMs = max(0L, intro * WINDOW_MS - 100)
        val outroMs = (outro + 1) * WINDOW_MS
        if (outroMs <= introMs + 10_000) return null
        return TrackAnalysis(introMs, minOf(outroMs, durationMs))
    }

    private fun durationOf(context: Context, uri: Uri): Long? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val i = audioTrack(extractor) ?: return null
            val format = extractor.getTrackFormat(i)
            if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else null
        } catch (e: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    private fun audioTrack(extractor: MediaExtractor): Int? =
        (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }

    /** Nivelul sonor (dBFS) pe ferestre de 50 ms, între [fromMs] și [toMs]. Cheia e numărul ferestrei. */
    private fun scan(context: Context, uri: Uri, fromMs: Long, toMs: Long): TreeMap<Long, Double>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = audioTrack(extractor) ?: return null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            if (fromMs > 0) extractor.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return null)
            codec.configure(format, null, null, 0)
            codec.start()

            val sums = HashMap<Long, DoubleArray>() // fereastră -> [suma pătratelor, număr de eșantioane]
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            val deadline = System.currentTimeMillis() + 20_000
            while (!outputDone && System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(5_000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        val time = extractor.sampleTime
                        if (size < 0 || time > toMs * 1000) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, time, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 5_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = codec.outputFormat
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    outIndex >= 0 -> {
                        val buffer = codec.getOutputBuffer(outIndex)
                        if (buffer != null && info.size > 0) {
                            val shorts = buffer.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                            val frames = shorts.remaining() / channels.coerceAtLeast(1)
                            for (f in 0 until frames) {
                                var mono = 0.0
                                for (c in 0 until channels) mono += shorts.get(f * channels + c) / 32768.0
                                mono /= channels
                                val timeMs = info.presentationTimeUs / 1000 + f * 1000L / rate
                                val window = timeMs / WINDOW_MS
                                val slot = sums.getOrPut(window) { DoubleArray(2) }
                                slot[0] += mono * mono
                                slot[1] += 1.0
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            val result = TreeMap<Long, Double>()
            sums.forEach { (window, s) ->
                if (window * WINDOW_MS >= fromMs - WINDOW_MS && s[1] > 0) {
                    val rms = sqrt(s[0] / s[1])
                    result[window] = if (rms <= 1e-6) -120.0 else 20 * log10(rms)
                }
            }
            return result.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }
}
