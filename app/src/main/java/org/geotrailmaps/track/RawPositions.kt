package org.geotrailmaps.track

import android.content.Context
import android.location.Location
import org.geotrailmaps.data.gzip
import org.geotrailmaps.data.isGzipped
import org.geotrailmaps.data.readUnzipped
import org.geotrailmaps.data.writeBytesAtomically
import java.io.File
import java.io.RandomAccessFile

/**
 * Every Position GPS reports while a track records, kept in the track or not, with what GPS
 * said about it: accuracy, speed and bearing. A track's points are only the Positions that
 * passed the accuracy setting and the spacing rule; this keeps the rest too, so a track can
 * later be smoothed from all of them (or the file exported to try smoothing elsewhere).
 *
 * One CSV per track, `raw-positions/<track id>.csv`, appended to as it records, kept with the
 * track and removed some time after the track is deleted (see [removeUnused]). A continued
 * track carries on in the same file; one recorded before this existed has only the Positions
 * since. Writing is best effort: a failure here never affects the track.
 */
object RawPositions {
    /**
     * [segment] goes up by one at each start, resume or continue, so time between segments
     * wasn't recorded. [kept] says what the track did with the Position: [KEPT], or skipped as
     * [INACCURATE] (worse than the accuracy setting) or [TOO_CLOSE] (under the spacing rule).
     * Accuracies are Android's: the radius with a 68% chance of holding the true value.
     * Times are milliseconds since 1970 (UTC). A field GPS didn't report is empty.
     */
    const val HEADER = "segment,time,lat,lon,accuracy_m,altitude_m,vertical_accuracy_m," +
        "speed_mps,speed_accuracy_mps,bearing_deg,bearing_accuracy_deg,kept"

    const val KEPT = "yes"
    const val INACCURATE = "inaccurate"
    const val TOO_CLOSE = "too_close"

    private var dir: File? = null
    /** The track whose file [segment] counts in, and whether its next Position starts a new segment. */
    private var openId: String? = null
    private var segment = 0
    private var newSegment = false

    fun init(context: Context) {
        dir = File(context.filesDir, "raw-positions")
    }

    fun file(trackId: String): File? = dir?.let { File(it, "$trackId.csv") }

    /** Whether [trackId] has any raw Positions. */
    fun exists(trackId: String): Boolean = file(trackId)?.let { it.length() > HEADER.length + 1 || it.isGzipped() } == true

    /** Call at each start or resume: the next Position begins a new segment. */
    fun startSegment() {
        newSegment = true
    }

    @Synchronized
    fun append(trackId: String, location: Location, kept: String) {
        val f = file(trackId) ?: return
        runCatching {
            if (openId != trackId) {
                // First Position for this track since the app started, or since another track:
                // carry on after the segments already in its file (unzipped, if it was stopped).
                if (f.isGzipped()) f.writeBytesAtomically(f.readUnzipped())
                openId = trackId
                val tail = tail(f)
                // A line cut short by the app being killed: end it, so the next starts afresh.
                if (tail.isNotEmpty() && !tail.endsWith("\n")) f.appendText("\n")
                segment = tail.trimEnd().substringAfterLast('\n').substringBefore(',').toIntOrNull()?.plus(1) ?: 0
                newSegment = false
            } else if (newSegment) {
                segment++
                newSegment = false
            }
            if (!f.isFile || f.length() == 0L) {
                f.parentFile?.mkdirs()
                f.writeText(HEADER + "\n")
            }
            f.appendText(line(segment, location, kept) + "\n")
        }
    }

    /** Gzips stopped tracks' files (see [gzip]), but [recording]'s; one carried on is unzipped as it records. */
    @Synchronized
    fun compress(recording: String?) {
        for (f in dir?.listFiles().orEmpty()) {
            val id = f.name.removeSuffix(".csv")
            if (!f.name.endsWith(".csv") || id == recording || f.length() <= HEADER.length + 1 || f.isGzipped()) continue
            val modified = f.lastModified() // kept: Android's backup takes the newest first
            runCatching { f.writeBytesAtomically(gzip(f.readBytes())); f.setLastModified(modified) }
            if (openId == id) openId = null
        }
    }

    /** The track was saved under a new id: its raw Positions follow it. */
    fun rename(from: String, to: String) {
        if (from == to) return
        val a = file(from) ?: return
        val b = file(to) ?: return
        if (a.isFile && !b.exists()) a.renameTo(b)
        if (openId == from) openId = to
    }

    fun delete(trackId: String) {
        file(trackId)?.delete()
        if (openId == trackId) openId = null
    }

    /**
     * Deletes the files of tracks that are gone: those [isStored] says aren't anywhere, other
     * than [recording]. Files changed in the last day are left alone, so one whose track is
     * still being written (or moved between layers) is never caught in between. Reads storage.
     */
    fun removeUnused(recording: String?, isStored: (String) -> Boolean) {
        val old = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        dir?.listFiles()?.forEach { f ->
            val id = f.name.removeSuffix(".csv")
            if (f.name.endsWith(".csv") && id != recording && f.lastModified() < old && !isStored(id)) f.delete()
        }
    }

    internal fun line(segment: Int, l: Location, kept: String): String = listOf(
        segment, l.time, l.latitude, l.longitude,
        l.accuracy.takeIf { l.hasAccuracy() },
        l.altitude.takeIf { l.hasAltitude() },
        l.verticalAccuracyMeters.takeIf { l.hasVerticalAccuracy() },
        l.speed.takeIf { l.hasSpeed() },
        l.speedAccuracyMetersPerSecond.takeIf { l.hasSpeedAccuracy() },
        l.bearing.takeIf { l.hasBearing() },
        l.bearingAccuracyDegrees.takeIf { l.hasBearingAccuracy() },
        kept,
    ).joinToString(",") { it?.toString() ?: "" }

    /** The end of [f], so its last line can be read without reading a long file whole. */
    private fun tail(f: File): String {
        if (!f.isFile) return ""
        return RandomAccessFile(f, "r").use { r ->
            val n = minOf(r.length(), 1024L).toInt()
            r.seek(r.length() - n)
            String(ByteArray(n).also { r.readFully(it) }, Charsets.UTF_8)
        }
    }
}
