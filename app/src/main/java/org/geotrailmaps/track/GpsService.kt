package org.geotrailmaps.track

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.PowerManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.IBinder
import android.os.SystemClock
import org.geotrailmaps.App
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.live.BuzzSound
import org.geotrailmaps.live.CHECK_TRY_MS
import org.geotrailmaps.live.CheckedPosition
import org.geotrailmaps.live.LOST_MS
import org.geotrailmaps.live.LiveChecks

/**
 * Foreground service that keeps getting Positions, including with the screen off, while a track
 * records, there's a Live Route, or an Alert could fire. All state lives in [TrackRecorder] and [LiveChecks]: this
 * passes them Positions, and turns GPS off between checks when [LiveChecks] says it can be.
 */
class GpsService : Service(), LocationListener {
    private val locationManager by lazy { getSystemService(LocationManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private var lastNotified = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        gpsChannel()
        startForeground(NOTIFICATION_ID, ongoingNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        if (!screenReceiverRegistered) {
            registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            })
            screenReceiverRegistered = true
        }
        starting = false
        if (needed()) {
            running = this
            refresh()
        } else {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** What it's running for has changed: checks straight away, whatever slow check was planned. */
    private fun refresh() {
        notifications.notify(NOTIFICATION_ID, ongoingNotification())
        checkStill()
        if (!gpsOn) return turnOn(scheduled = false)
        // No longer just a scheduled check, so not limited to its time.
        scheduledCheck = false
        if (checking) requestUpdates(batched = false)
        planGps()
    }

    /** Nothing but Alerts needs GPS, so if a check finds nothing it's turned off until the next. */
    private val alertsAlone get() = !LiveChecks.navigating && TrackRecorder.state.value.status != TrackRecorder.Status.RECORDING

    /** How long without a usable Position means GPS is lost. */
    private val lostLimit get() = if (shortCheck) CHECK_TRY_MS else LOST_MS

    private val shortCheck get() = alertsAlone && checking && scheduledCheck

    private var screenReceiverRegistered = false
    private var batched = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!gpsOn || checking) return
            val off = intent.action == Intent.ACTION_SCREEN_OFF
            if (!off && batched) {
                // removeUpdates would drop fixes still held in the batch: deliver them first,
                // then switch (onFlushComplete), with a fallback in case the flush never reports.
                TrackRecorder.flushPending.value = true
                locationManager.requestFlush(provider, this@GpsService, FLUSH_SCREEN_ON)
                handler.postDelayed(flushFallback, 5_000)
            } else {
                requestUpdates(batched = off)
            }
        }
    }
    private val handler by lazy { android.os.Handler(mainLooper) }
    private val flushFallback = Runnable { if (batched) requestUpdates(batched = false) }

    override fun onFlushComplete(requestCode: Int) {
        if (requestCode == FLUSH_SCREEN_ON && batched) {
            handler.removeCallbacks(flushFallback)
            requestUpdates(batched = false)
        }
    }

    private val provider: String
        get() = if (locationManager.hasProvider(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER

    private val screenOn get() = getSystemService(PowerManager::class.java).isInteractive

    /**
     * GPS stays on either way (that's most of the battery cost). With the screen off, fixes are
     * delivered in batches (each keeps its own time), so the CPU isn't woken every 2 s; with it
     * on they arrive immediately for the live track.
     */
    @SuppressLint("MissingPermission")
    private fun requestUpdates(batched: Boolean) {
        this.batched = batched
        if (!batched) TrackRecorder.flushPending.value = false
        val request = LocationRequest.Builder(2_000)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setMaxUpdateDelayMillis(if (batched) 30_000 else 0)
            // The alarm that would turn GPS off can be late.
            .apply { if (shortCheck) setDurationMillis(CHECK_TRY_MS) }
            .build()
        try {
            locationManager.removeUpdates(this)
            locationManager.requestLocationUpdates(provider, request, mainExecutor, this)
        } catch (e: SecurityException) {
            stopSelf()
        }
    }

    private var gpsOn = false
    private var gpsOnAt = 0L
    /** GPS has just come on, and there's no usable Position yet: not batched, so it's off again (or not) sooner. */
    private var checking = false
    /** GPS came on for a scheduled check, rather than because what it's for changed (when it may need longer). */
    private var scheduledCheck = false
    /** While GPS is off, when the next check is. */
    private var checkAt = 0L
    /** The last check found nothing, so [checkAt] isn't worked out from the last usable Position. */
    private var checkFailed = false

    private fun turnOn(scheduled: Boolean) {
        scheduledCheck = scheduled
        checkFailed = false
        sensors.cancelTriggerSensor(motionListener, motionSensor)
        gpsOn = true
        gpsOnAt = SystemClock.elapsedRealtime()
        checking = true
        LiveChecks.gpsTurnedOn()
        requestUpdates(batched = false)
        setAlarm()
    }

    /** Turns GPS off until the next check if it can be, or back on if it should be. */
    private fun planGps() {
        val usableAt = LiveChecks.lastUsableAt ?: 0
        val wait = LiveChecks.slowCheck(TrackRecorder.state.value.status == TrackRecorder.Status.RECORDING)
        if (!gpsOn) {
            if (!checkFailed) checkAt = usableAt + (wait ?: 0)
            if (checkAt <= SystemClock.elapsedRealtime()) return turnOn(scheduled = true)
        } else if (usableAt < gpsOnAt) {
            return setAlarm() // nothing to go on yet
        } else if (wait != null) {
            turnOff(until = usableAt + wait)
        } else if (checking) {
            checking = false
            requestUpdates(batched = !screenOn)
        }
        setAlarm()
    }

    private fun turnOff(until: Long) {
        locationManager.removeUpdates(this)
        handler.removeCallbacks(flushFallback)
        TrackRecorder.flushPending.value = false
        gpsOn = false
        checking = false
        batched = false
        checkAt = until
        alarmAt = null // replaces the one for GPS being lost
        LiveChecks.gpsTurnedOff()
        motionSensor?.let { sensors.requestTriggerSensor(motionListener, it) }
    }

    /** Wakes the phone when someone starts walking (or driving). Not every phone has one. */
    private val motionSensor by lazy { sensors.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION) }
    private val motionListener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            if (gpsOn || running !== this@GpsService) return
            LiveChecks.moved()
            planGps()
            // It only triggers once each time it's asked to.
            if (!gpsOn) motionSensor?.let { sensors.requestTriggerSensor(this, it) }
        }
    }

    private var alarmAt: Long? = null
    private val alarmIntent by lazy {
        PendingIntent.getBroadcast(this, 0, Intent(this, GpsAlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * For the next slow check, or to check whether GPS is lost: wakes the phone, though Android
     * can be minutes late. Left alone if one is already set for sooner, as it sets the next.
     */
    private fun setAlarm() {
        val at = if (gpsOn) LiveChecks.gpsLostCheckAt(lostLimit, alertsAlone) else checkAt
        val set = alarmAt
        if (at == null || set != null && set <= at) return
        alarmAt = at
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarmIntent)
    }

    private fun onAlarm() {
        alarmAt = null
        if (!needed()) return update(this) // e.g. the last Alert's time is up
        if (gpsOn) {
            if (LiveChecks.checkGpsLost(lostLimit) && alertsAlone) {
                turnOff(until = SystemClock.elapsedRealtime() + LiveChecks.failedCheckWait())
                checkFailed = true
            }
            setAlarm()
        } else {
            planGps()
        }
    }

    override fun onLocationChanged(location: Location) = onLocationChanged(listOf(location))

    override fun onLocationChanged(locations: List<Location>) {
        for (l in locations) TrackRecorder.onLocation(l, (application as App).settings.trackAccuracy.value.maxMeters)
        val positions = locations.map {
            CheckedPosition(LatLon(it.latitude, it.longitude), if (it.hasAccuracy()) it.accuracy.toDouble() else null, it.elapsedRealtimeMillis)
        }
        LiveChecks.onPositions(positions)
        StillReminder.onPositions(positions)
        if (!needed()) return update(this) // e.g. the last Alert has fired
        checkStill()
        if (gpsOn) planGps()
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotified > 15_000) {
            lastNotified = now
            notifications.notify(NOTIFICATION_ID, ongoingNotification())
        }
    }

    private var stillAlarmAt: Long? = null
    private val stillAlarmIntent by lazy {
        PendingIntent.getBroadcast(this, 1, Intent(this, GpsAlarmReceiver::class.java).setAction(STILL_ALARM), PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * Asks whether what's running is still wanted, if it's time to. Its own alarm, as positions
     * may not come: GPS can be lost indoors, which is where one is most likely forgotten.
     */
    private fun checkStill() {
        val at = StillReminder.check(this)
        if (at == stillAlarmAt) return
        stillAlarmAt = at
        if (at == null) alarms.cancel(stillAlarmIntent)
        else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, stillAlarmIntent)
    }

    override fun onDestroy() {
        if (running === this) running = null
        alarms.cancel(stillAlarmIntent)
        StillReminder.cancel(this)
        handler.removeCallbacks(flushFallback)
        TrackRecorder.flushPending.value = false
        locationManager.removeUpdates(this)
        LiveChecks.gpsTurnedOff()
        sensors.cancelTriggerSensor(motionListener, motionSensor)
        alarms.cancel(alarmIntent)
        if (screenReceiverRegistered) unregisterReceiver(screenReceiver)
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val FLUSH_SCREEN_ON = 1

        private var running: GpsService? = null
        /** Asked to start, but hasn't yet. Stopping it before it's in the foreground would crash the app. */
        private var starting = false

        private fun needed() = TrackRecorder.state.value.status == TrackRecorder.Status.RECORDING || LiveChecks.active

        /**
         * Starts, updates or stops the service for what needs it now. Android only lets it start
         * while the app is open, so this is also called each time it's opened. Main thread only.
         */
        fun update(context: Context) {
            val service = running
            when {
                starting -> {} // it checks what it's needed for once it has
                // Stopping would cut off a sound, e.g. the last Alert's.
                !needed() && service != null && BuzzSound.endsAt > SystemClock.elapsedRealtime() ->
                    service.handler.postDelayed({ update(service) }, BuzzSound.endsAt - SystemClock.elapsedRealtime())
                !needed() -> {
                    running = null
                    context.stopService(Intent(context, GpsService::class.java))
                }
                service != null -> service.refresh()
                context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED -> {}
                else -> try {
                    context.startForegroundService(Intent(context, GpsService::class.java))
                    starting = true
                } catch (e: IllegalStateException) {
                    // The app isn't open: it starts next time it is.
                }
            }
        }

        internal fun onAlarm() {
            running?.onAlarm()
        }

        internal const val STILL_ALARM = "org.geotrailmaps.STILL_ALARM"

        internal fun onStillAlarm() {
            running?.let { it.stillAlarmAt = null; it.checkStill() }
        }

        /** Continue was pressed in the reminder. */
        internal fun stillChanged() {
            running?.checkStill()
        }
    }
}

/** The service's alarm went off. If the service has stopped since, there's nothing to do. */
class GpsAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) =
        if (intent.action == GpsService.STILL_ALARM) GpsService.onStillAlarm() else GpsService.onAlarm()
}
