package org.geotrailmaps

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The app showing over the phone's lock screen, for [org.geotrailmaps.data.Settings.useWhileLocked].
 * Things can be looked at and added there, but changing or deleting them needs the phone unlocked
 * ([unlocked]), so buttons pressed by accident (in a pocket, say) can't; except what was only [justAdded]. Main thread only.
 */
class ScreenLock(private val activity: Activity) {
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)

    /** The phone is locked, and the app is showing over its lock screen (or will once it's opened). */
    var locked by mutableStateOf(keyguard.isKeyguardLocked)
        private set

    /** The setting is on, and there's a track or route to go on with. */
    private var wanted = false
    private var showing = false
    /** How to close each screen open that's all about changing things: see [HiddenWhileLocked]. */
    private val hidden = mutableListOf<() -> Unit>()

    /** Locked or unlocked, or may have been. */
    fun check() {
        locked = keyguard.isKeyguardLocked
        apply()
    }

    fun want(on: Boolean) {
        wanted = on
        check()
    }

    /** The screen went off, or something else was opened. */
    fun stopped() = apply(leaving = true)

    /**
     * Over the lock screen or not, from now on. What's running being stopped there
     * doesn't put it away under someone's finger: only once they've left it.
     */
    private fun apply(leaving: Boolean = false) {
        val show = hidden.isEmpty() && (wanted || showing && locked && !leaving)
        if (show == showing) return
        showing = show
        activity.setShowWhenLocked(show)
    }

    fun hide(close: () -> Unit) {
        hidden += close
        check()
    }

    fun unhide(close: () -> Unit) {
        hidden -= close
        check()
    }

    /** Opened from the ongoing notification: Android hasn't asked to unlock the phone, so that's asked here if the app can't show over the lock screen now. */
    fun openedFromNotification() {
        check()
        if (locked && wanted && hidden.isNotEmpty()) {
            // Back to the map (or My Maps), which can. Not left to their being disposed of, as that waits until the app is on screen.
            val open = hidden.toList()
            hidden.clear()
            open.forEach { it() }
            check()
        }
        if (locked && !showing) unlock()
    }

    /** Just asks Android to unlock the phone. */
    fun unlock() = keyguard.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
        override fun onDismissSucceeded() = check()
    })

    /** The same, but at once if [added] is the time something [justAdded] was. */
    fun unlockedUnlessNew(added: Long?, action: () -> Unit) = if (added != null && justAdded(added)) action() else unlocked(action)

    /** Does [action], once the phone is unlocked if it's locked: Android asks for that. */
    fun unlocked(action: () -> Unit) {
        check()
        if (!locked) return action()
        // With no PIN or the like to give (none set, or a trusted device nearby), a press unlocks it at once.
        val asks = keyguard.isDeviceLocked
        if (asks) Toast.makeText(activity, "Unlock your phone to do that.", Toast.LENGTH_SHORT).show()
        keyguard.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                check()
                // So that one isn't enough by itself.
                if (asks) action() else Toast.makeText(activity, "Unlocked. Try that again.", Toast.LENGTH_SHORT).show()
            }
        })
    }
}

/** Whether something added at [time] (epoch milliseconds) is new enough to be changed or deleted while the phone is locked, to put a mistake right. */
fun justAdded(time: Long, now: Long = System.currentTimeMillis()) = now - time in 0..JUST_ADDED_MS

private const val JUST_ADDED_MS = 30_000L

val LocalScreenLock = staticCompositionLocalOf<ScreenLock> { error("No ScreenLock") }

/** For a screen that's all about changing things: while it's open, the app stays behind the lock screen. Open it with [ScreenLock.unlocked]. [onClose] closes it. */
@Composable
fun HiddenWhileLocked(onClose: () -> Unit) {
    val lock = LocalScreenLock.current
    val currentOnClose by rememberUpdatedState(onClose)
    DisposableEffect(lock) {
        val close = { currentOnClose() }
        lock.hide(close)
        onDispose { lock.unhide(close) }
    }
}

/**
 * Opens [MainActivity] from the ongoing notification while [org.geotrailmaps.data.Settings.useWhileLocked]
 * is on. Android asks to unlock the phone first unless the manifest says what's opened shows over the
 * lock screen, which [MainActivity] only does at times.
 */
class LockScreenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_WHILE_LOCKED).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
