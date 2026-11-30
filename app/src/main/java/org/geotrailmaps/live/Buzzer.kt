package org.geotrailmaps.live

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager

/** Each buzz's timings (ms off, on, off, on…) and how strong each is (0–255, where the phone can vary it). */
private fun Buzz.pattern(): Pair<List<Long>, List<Int>> = when (this) {
    Buzz.OFF -> listOf(0L, 900, 300, 900) to listOf(0, 255, 0, 255)
    Buzz.ON -> listOf(0L, 180) to listOf(0, 110)
    Buzz.CHANGED_COURSE -> listOf(0L, 180, 140, 180, 140, 180) to listOf(0, 220, 0, 220, 0, 220)
    Buzz.ARRIVED -> listOf(0L, 1_400) to listOf(0, 120)
}

/**
 * Buzzes, even with the screen off. Several are one vibration with gaps, as a second would cut
 * off the first, and the phone could be asleep by the time it was due. [onSilent]: as an alarm, which normally gets through silent
 * mode and Do Not Disturb, though the phone's settings can still block it.
 */
fun Context.buzz(buzzes: List<Buzz>, onSilent: Boolean) {
    if (buzzes.isEmpty()) return
    val patterns = buzzes.mapIndexed { i, b -> b.pattern().let { (times, strengths) -> (if (i == 0) times else listOf(BETWEEN_MS) + times.drop(1)) to strengths } }
    val effect = VibrationEffect.createWaveform(
        patterns.flatMap { it.first }.toLongArray(),
        patterns.flatMap { it.second }.toIntArray(),
        -1,
    )
    val usage = if (onSilent) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
    getSystemService(VibratorManager::class.java).defaultVibrator
        .vibrate(effect, VibrationAttributes.createForUsage(usage))
}

private const val BETWEEN_MS = 800L
