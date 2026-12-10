package org.geotrailmaps.live

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.sin

/** Each buzz's timings (ms off, on, off, on…) and how strong each is (0–255, where the phone can vary it). */
private fun Buzz.pattern(): Pair<List<Long>, List<Int>> = when (this) {
    Buzz.NOTE -> listOf(0L, 400) to listOf(0, 255)
    Buzz.ALERT -> listOf(0L, 180, 140, 180) to listOf(0, 220, 0, 220)
    Buzz.CHECK -> listOf(0L, 600, 250, 600, 250, 600) to listOf(0, 255, 0, 255, 0, 255)
    Buzz.ARRIVED -> listOf(0L, 180, 140, 180, 200, 900) to listOf(0, 220, 0, 220, 0, 255)
}

/**
 * Buzzes, even with the screen off. Several are one vibration with gaps, as a second would cut
 * off the first, and the phone could be asleep by the time it was due. [onSilent]: as an alarm,
 * which normally gets through silent mode and Do Not Disturb, though the phone's settings can
 * still block it. [sound]: with sounds in the same rhythm, but never in those modes. Without
 * [vibrate], it's only the sounds. Main thread only.
 */
fun Context.buzz(buzzes: List<Buzz>, vibrate: Boolean, onSilent: Boolean, sound: Boolean) {
    if (buzzes.isEmpty()) return
    val patterns = buzzes.mapIndexed { i, b -> b.pattern().let { (times, strengths) -> (if (i == 0) times else listOf(BETWEEN_MS) + times.drop(1)) to strengths } }
    val effect = VibrationEffect.createWaveform(
        patterns.flatMap { it.first }.toLongArray(),
        patterns.flatMap { it.second }.toIntArray(),
        -1,
    )
    val usage = if (onSilent) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
    if (vibrate) getSystemService(VibratorManager::class.java).defaultVibrator
        .vibrate(effect, VibrationAttributes.createForUsage(usage))
    if (sound && soundsAllowed()) BuzzSound.play(patterns.map { it.first }, buzzes.map { it.pitch })
}

private fun Context.soundsAllowed() =
    getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL &&
        getSystemService(NotificationManager::class.java).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL

/** Hz: high enough for a phone's speaker, with Check lowest and Arrived highest. */
private val Buzz.pitch: Double
    get() = when (this) {
        Buzz.CHECK -> 600.0
        Buzz.NOTE -> 900.0
        Buzz.ALERT -> 1_200.0
        Buzz.ARRIVED -> 1_500.0
    }

/** Plays the sounds as one clip, for the same reason the buzzes are one vibration. */
internal object BuzzSound {
    private var playing: AudioTrack? = null

    /** When the last one ends, in elapsedRealtime. Android silences it if [org.geotrailmaps.track.GpsService] stops sooner. */
    var endsAt = 0L
        private set

    /** [timings] are each buzz's (ms off, on, off, on…), and [pitches] each one's pitch. */
    fun play(timings: List<List<Long>>, pitches: List<Double>) {
        stop()
        val tones = timings.zip(pitches).flatMap { (times, pitch) -> times.mapIndexed { i, ms -> tone(ms, if (i % 2 == 1) pitch else null) } }
        val length = tones.sumOf { it.size }
        // Silence at the end, so it isn't released before the last tone has been heard.
        val clip = ShortArray(length + samples(END_MS))
        tones.fold(0) { at, tone -> tone.copyInto(clip, at); at + tone.size }
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(clip.size * Short.SIZE_BYTES)
                .build()
            playing = track
            track.write(clip, 0, clip.size)
            track.notificationMarkerPosition = length + samples(END_MS) / 2
            track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(t: AudioTrack) {
                    if (t === playing) stop()
                }

                override fun onPeriodicNotification(t: AudioTrack) {}
            })
            track.play()
            endsAt = SystemClock.elapsedRealtime() + clip.size * 1000L / SAMPLE_RATE
        } catch (e: RuntimeException) {
            stop() // e.g. too many sounds at once: it has still buzzed
        }
    }

    private fun stop() {
        playing?.release()
        playing = null
    }

    /** Fades in and out, as it would click otherwise. Silence if [pitch] is null. */
    private fun tone(ms: Long, pitch: Double?): ShortArray {
        val size = samples(ms)
        if (pitch == null) return ShortArray(size)
        val fade = samples(FADE_MS)
        return ShortArray(size) {
            val volume = (minOf(it, size - 1 - it).toDouble() / fade).coerceAtMost(1.0) * VOLUME
            (sin(2 * PI * pitch * it / SAMPLE_RATE) * volume * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun samples(ms: Long) = (ms * SAMPLE_RATE / 1000).toInt()

    private const val SAMPLE_RATE = 22_050
    private const val VOLUME = 0.8
    private const val FADE_MS = 10L
    private const val END_MS = 400L
}

private const val BETWEEN_MS = 800L
