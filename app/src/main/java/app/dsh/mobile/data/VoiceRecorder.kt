package app.dsh.mobile.data

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import kotlin.math.log10

/**
 * One dictation take at a time: AAC in MP4, mono, 16 kHz, 32 kbit/s, about
 * 4 KB a second. Speech engines resample to 16 kHz anyway, and every
 * dsh-voice provider takes `audio/mp4`.
 */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    val recording: Boolean get() = recorder != null

    fun start() {
        cancel()
        val out = File.createTempFile("take", ".m4a", context.cacheDir)
        val started = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder())
        try {
            started.apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(16_000)
                setAudioEncodingBitRate(32_000)
                setOutputFile(out)
                prepare()
                start()
            }
        } catch (e: Exception) {
            started.release()
            out.delete()
            throw e
        }
        recorder = started
        file = out
    }

    /**
     * Loudness since the last call, 0 for silence to 1 for a shout, on a
     * 50 dB scale so quiet speech still moves the meter.
     */
    fun level(): Float {
        val peak = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        if (peak <= 0) return 0f
        return ((20 * log10(peak / 32767.0) + 50) / 50).toFloat().coerceIn(0f, 1f)
    }

    /** Finish the take; null when it was too short to hold any audio. */
    fun stop(): ByteArray? {
        val active = recorder ?: return null
        val out = file
        recorder = null
        file = null
        // stop() throws when no audio frame was written yet, i.e. a tap-and-release.
        val ok = runCatching { active.stop() }.isSuccess
        active.release()
        return try {
            if (ok) out?.readBytes()?.takeIf { it.isNotEmpty() } else null
        } finally {
            out?.delete()
        }
    }

    fun cancel() {
        recorder?.let { active ->
            runCatching { active.stop() }
            active.release()
        }
        recorder = null
        file?.delete()
        file = null
    }

    companion object {
        const val MIME = "audio/mp4"
    }
}
