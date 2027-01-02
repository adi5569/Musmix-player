package ro.adi.nota

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/** Ritmul unei piese, la 20 de valori pe secundă: cât de puternic e basul și cât de tare „lovește" fiecare bătaie (0..1). */
class Envelope(val bass: FloatArray, val kick: FloatArray) {
    fun at(positionMs: Long, values: FloatArray): Float {
        if (values.isEmpty() || positionMs < 0) return 0f
        return values.getOrElse((positionMs / WINDOW_MS).toInt()) { 0f }
    }

    companion object { const val WINDOW_MS = 50L }
}

/**
 * Decodează o piesă locală o singură dată și păstrează basul (sub ~140 Hz) și loviturile pe ferestre de 50 ms.
 * Animația de apă citește de aici în ritmul redării. Rezultatul rămâne în cache pe telefon.
 */
object BeatEnvelope {
    private val memory = object : LinkedHashMap<String, Envelope>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Envelope>?) = size > 4
    }
    private val failed = HashSet<String>()

    suspend fun get(context: Context, uri: String): Envelope? = withContext(Dispatchers.IO) {
        synchronized(memory) { memory[uri] }?.let { return@withContext it }
        if (synchronized(failed) { uri in failed } || isRemoteUri(uri)) return@withContext null
        val app = context.applicationContext
        val file = File(File(app.cacheDir, "beat").apply { mkdirs() }, uri.hashCode().toUInt().toString(16) + ".bin")
        val env = readCache(file) ?: runCatching { analyze(app, Uri.parse(uri)) }.getOrNull()?.also { writeCache(file, it) }
        if (env == null) synchronized(failed) { failed += uri } else synchronized(memory) { memory[uri] = env }
        env
    }

    private fun readCache(file: File): Envelope? = runCatching {
        if (!file.exists()) return null
        val bytes = file.readBytes()
        val n = bytes.size / 2
        Envelope(
            FloatArray(n) { (bytes[it].toInt() and 0xFF) / 255f },
            FloatArray(n) { (bytes[n + it].toInt() and 0xFF) / 255f },
        )
    }.getOrNull()

    private fun writeCache(file: File, e: Envelope) {
        runCatching {
            val n = e.bass.size
            val out = ByteArray(n * 2)
            for (i in 0 until n) {
                out[i] = (e.bass[i] * 255f).toInt().coerceIn(0, 255).toByte()
                out[n + i] = (e.kick[i] * 255f).toInt().coerceIn(0, 255).toByte()
            }
            file.writeBytes(out)
        }
    }

    private fun analyze(context: Context, uri: Uri): Envelope? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0
            if (durationMs > 20 * 60_000) return null
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return null)
            codec.configure(format, null, null, 0)
            codec.start()

            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var floatPcm = false
            val bass = ArrayList<Float>()
            var sumBass = 0.0
            var count = 0
            var perWindow = (rate * Envelope.WINDOW_MS / 1000).toInt()
            var alpha = 1f - exp(-2f * Math.PI.toFloat() * 140f / rate)
            var lp1 = 0f
            var lp2 = 0f
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            val deadline = System.currentTimeMillis() + 60_000
            while (!outputDone && System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val buffer = codec.getInputBuffer(i)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    perWindow = (rate * Envelope.WINDOW_MS / 1000).toInt()
                    alpha = 1f - exp(-2f * Math.PI.toFloat() * 140f / rate)
                } else if (o >= 0) {
                    val buffer = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val frameBytes = channels * if (floatPcm) 4 else 2
                    while (buffer.remaining() >= frameBytes) {
                        var mono = 0f
                        repeat(channels) { mono += if (floatPcm) buffer.getFloat() else buffer.getShort() / 32768f }
                        mono /= channels
                        lp1 += alpha * (mono - lp1)
                        lp2 += alpha * (lp1 - lp2)
                        sumBass += lp2 * lp2
                        if (++count >= perWindow) {
                            bass += sqrt(sumBass / count).toFloat()
                            sumBass = 0.0
                            count = 0
                        }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            if (bass.size < 40) return null
            val raw = bass.toFloatArray()
            val kickRaw = FloatArray(raw.size) { i ->
                if (i < 6) 0f else max(0f, raw[i] - (1 until 7).map { raw[i - it] }.average().toFloat())
            }
            return Envelope(normalize(raw), normalize(kickRaw))
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** Aduce valorile în 0..1 după percentila 95, ca piesele încete și cele tari să miște apa la fel. */
    private fun normalize(values: FloatArray): FloatArray {
        val sorted = values.sortedArray()
        val p95 = max(sorted[(sorted.size * 0.95f).toInt().coerceAtMost(sorted.size - 1)], 1e-5f)
        return FloatArray(values.size) { (values[it] / p95).coerceIn(0f, 1f) }
    }
}
