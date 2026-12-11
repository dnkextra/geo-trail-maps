package org.geotrailmaps.data

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * What goes into Android's backup. Nothing goes to Google unless [Settings.googleBackup] is on;
 * moving straight to a new phone always works. Google holds 25 MB per app and skips one over
 * that whole, without a word. Always: settings, alerts, a recording in progress, the global
 * layers and their tracks, and each map's details and features. Then the raw GPS of tracks,
 * newest first, while it fits. Map files (PDFs) only when moving straight to a new phone; a map
 * restored without one can have it put back ([MapLibrary.reattach]). Never: the backup folder's
 * settings (its permission doesn't carry over), the route being navigated, and page previews.
 */
class AppBackupAgent : BackupAgent() {
    // Only Auto Backup's full backups are used (fullBackupOnly in the manifest).
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: FullBackupDataOutput) {
        val toDevice = data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0
        if (!toDevice && !getSharedPreferences("settings", MODE_PRIVATE).getBoolean(GOOGLE_BACKUP, false)) return
        fun files(dir: File) = dir.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".tmp") }
        val core = files(File(dataDir, "shared_prefs")).filter { it.name != "${FolderBackup.PREFS}.xml" } +
            files(filesDir).filter { it.name in setOf("global-features.json", "alerts.json", "recording.csv") } +
            files(File(filesDir, "tracks")) +
            File(filesDir, "maps").listFiles().orEmpty().flatMap(::files).filter { it.name != "preview.webp" && (toDevice || it.name != "map.pdf") }
        val raw = files(File(filesDir, "raw-positions")).sortedByDescending { it.lastModified() }
        // A margin: sizes are estimates of what the backup's archive adds for each file.
        for (f in fitting(core, raw, data.quota / 100 * 95)) fullBackupFile(f, data)
    }
}

/** [core], then [extra] in order up to the first that would take it all over [limit] bytes. */
internal fun fitting(core: List<File>, extra: List<File>, limit: Long): List<File> {
    fun size(f: File) = 512 + (f.length() + 511) / 512 * 512 // a header, and the contents in blocks
    var left = limit - core.sumOf(::size)
    return core + extra.takeWhile { left -= size(it); left >= 0 }
}
