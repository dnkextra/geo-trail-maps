package org.geotrailmaps.render

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.content.PdfPageTextContent
import android.graphics.pdf.models.PageMatchBounds
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.ext.SdkExtensions
import androidx.core.graphics.createBitmap
import java.io.Closeable

/**
 * Renders PDFs in an isolated process (see the manifest): it has no permissions and can't
 * read the app's files, only the PDF it's handed. A crash or exploit in the native renderer
 * stays here, away from maps, tracks, location and recording. One job runs at a time, and
 * one that runs too long ends the process, which [PdfPageRenderer] sees as the worker dying.
 */
class PdfRenderService : Service() {
    private val watchdog = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent): IBinder = object : IPdfRenderService.Stub() {
        override fun openFirstPage(pdf: ParcelFileDescriptor): IPdfPage = job {
            try {
                Page(pdf)
            } catch (e: Exception) {
                pdf.close()
                throw e
            }
        }
    }

    private inner class Page(fd: ParcelFileDescriptor) : IPdfPage.Stub() {
        // The renderer owns fd, and closes it when it likes, so searching has its own.
        private val searchFd = fd.dup()
        private val renderer = try {
            PdfRenderer(fd)
        } catch (e: Exception) {
            searchFd.close()
            throw e
        }
        private val page = try {
            renderer.openPage(0)
        } catch (e: Exception) {
            renderer.close()
            searchFd.close()
            throw e
        }
        /** Kept open between searches: opening a large PDF is the slow part. */
        private var search: PreVSearch? = null
        private var closed = false

        override fun getWidth() = page.width
        override fun getHeight() = page.height

        override fun render(left: Float, top: Float, scale: Float, widthPx: Int, heightPx: Int): Bitmap = job {
            check(!closed) { "Closed" }
            require(widthPx in 1..MAX_SIDE && heightPx in 1..MAX_SIDE && widthPx.toLong() * heightPx <= MAX_PIXELS) {
                "Too large: $widthPx x $heightPx"
            }
            val bitmap = createBitmap(widthPx, heightPx)
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(-left * scale, -top * scale)
            }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            // In shared memory, so the app maps it rather than copying it out.
            bitmap.asShared().also { if (it !== bitmap) bitmap.recycle() }
        }

        override fun findText(query: String): Bundle? = job {
            check(!closed) { "Closed" }
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> found(page.searchText(query), page.textContents, query)
                // Android 13 and 14 got it in a system update, as a class of its own.
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13 ->
                    (search ?: PreVSearch(searchFd.dup()).also { search = it }).page.let { found(it.searchText(query), it.textContents, query) }
                else -> null
            }
        }

        private fun found(matches: List<PageMatchBounds>, contents: List<PdfPageTextContent>, query: String): Bundle {
            val text = contents.joinToString("") { it.text }
            val shown = matches.filter { it.bounds.isNotEmpty() }.take(MapLabels.MAX_MATCHES)
            return Bundle().apply {
                putStringArray("labels", shown.map { MapLabels.lineAt(text, it.textStartIndex, query) }.toTypedArray())
                putFloatArray("places", shown.flatMap { m -> m.bounds.first().let { listOf(it.centerX(), it.centerY()) } }.toFloatArray())
            }
        }

        override fun close() = job {
            if (closed) return@job
            closed = true
            search?.close()
            page.close()
            renderer.close()
            searchFd.close()
        }
    }

    /** Apart from [Page], so phones without these classes never load it. The renderer closes [fd]. */
    private class PreVSearch(fd: ParcelFileDescriptor) : Closeable {
        private val renderer = PdfRendererPreV(fd)
        val page: PdfRendererPreV.Page = renderer.openPage(0)

        override fun close() {
            page.close()
            renderer.close()
        }
    }

    /**
     * Runs [block] alone (PdfRenderer isn't thread safe) and within [JOB_TIME_LIMIT_MS].
     * Its exceptions reach the caller as IllegalStateException: Binder passes on only a few kinds.
     */
    private fun <T> job(block: () -> T): T = synchronized(this) {
        val overdue = Runnable { Process.killProcess(Process.myPid()) }
        watchdog.postDelayed(overdue, JOB_TIME_LIMIT_MS)
        try {
            block()
        } catch (e: Exception) {
            throw IllegalStateException(e.toString())
        } finally {
            watchdog.removeCallbacks(overdue)
        }
    }

    private companion object {
        const val JOB_TIME_LIMIT_MS = 30_000L
        // The largest render the app asks for is the whole-page base image, at most 3000
        // pixels a side and 6 million pixels.
        const val MAX_SIDE = 4096
        const val MAX_PIXELS = 8_000_000L
    }
}
