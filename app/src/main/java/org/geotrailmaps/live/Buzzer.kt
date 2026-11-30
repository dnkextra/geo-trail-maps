package org.geotrailmaps.live

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager

/** Each buzz's timings (ms off, on, off, on…) and how strong each is (0–255, where the phone can vary it). */
private fun Buzz.effect(): VibrationEffect = when (this) {
    Buzz.OFF -> VibrationEffect.createWaveform(longArrayOf(0, 900, 300, 900), intArrayOf(0, 255, 0, 255), -1)
    Buzz.ON -> VibrationEffect.createWaveform(longArrayOf(0, 180), intArrayOf(0, 110), -1)
    Buzz.CHANGED_COURSE -> VibrationEffect.createWaveform(longArrayOf(0, 180, 140, 180, 140, 180), intArrayOf(0, 220, 0, 220, 0, 220), -1)
    Buzz.ARRIVED -> VibrationEffect.createWaveform(longArrayOf(0, 1_400), intArrayOf(0, 120), -1)
}

/**
 * Buzzes, even with the screen off. [onSilent]: as an alarm, which normally gets through silent
 * mode and Do Not Disturb, though the phone's settings can still block it.
 */
fun Context.buzz(buzz: Buzz, onSilent: Boolean) {
    val usage = if (onSilent) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
    getSystemService(VibratorManager::class.java).defaultVibrator
        .vibrate(buzz.effect(), VibrationAttributes.createForUsage(usage))
}
