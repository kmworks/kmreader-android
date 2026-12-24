package com.kmworks.kmreader.core.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * `PdfRenderer` wrapper for one PDF (the native reading engine, API 26+).
 *
 * `PdfRenderer` is not thread-safe, so every access is serialized on a lock; after [close] rendering
 * returns null. Rendering paints a white background because PDF content areas are transparent and
 * would otherwise show through as black.
 *
 * The holder can be built from a [File] (a managed local book, a download) or from a
 * [ParcelFileDescriptor] (a linked SAF document read in place). A descriptor-backed holder owns the
 * descriptor and closes it with the renderer.
 */
class PdfDocumentHolder private constructor(descriptor: ParcelFileDescriptor) : Closeable {

    private val lock = ReentrantLock()
    private var fd: ParcelFileDescriptor? = descriptor
    private var renderer: PdfRenderer? = try {
        PdfRenderer(descriptor)
    } catch (error: Throwable) {
        // `constructor(file)` delegates straight here, bypassing `open(descriptor)`; if PdfRenderer
        // rejects an encrypted/corrupt PDF we must close the already-opened descriptor ourselves.
        runCatching { descriptor.close() }
        fd = null
        throw error
    }

    constructor(file: File) : this(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))

    val pageCount: Int
        get() = lock.withLock { renderer?.pageCount ?: 0 }

    /** Page size in PDF points (`width`/`height` reported by `PdfRenderer.Page`) without rendering. */
    fun pageSize(index: Int): Pair<Int, Int>? = lock.withLock {
        val r = renderer ?: return null
        if (index !in 0 until r.pageCount) return null
        val page = runCatching { r.openPage(index) }.getOrNull() ?: return null
        try {
            page.width to page.height
        } finally {
            page.close()
        }
    }

    /**
     * Renders the page at [index] (0-based) into a bitmap [targetWidth] pixels wide; the height follows
     * the page aspect ratio. Returns null when the document is closed or the index is out of range.
     */
    fun renderPage(index: Int, targetWidth: Int): Bitmap? = lock.withLock {
        val r = renderer ?: return null
        if (index !in 0 until r.pageCount) return null
        val page = r.openPage(index)
        try {
            val width = targetWidth.coerceAtLeast(64)
            val height = (width * page.height.toFloat() / page.width)
                .roundToInt()
                .coerceAtLeast(64)
            val bitmap = createBitmap(width, height)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        } finally {
            page.close()
        }
    }

    override fun close() = lock.withLock {
        runCatching { renderer?.close() }
        runCatching { fd?.close() }
        renderer = null
        fd = null
    }

    companion object {
        /**
         * Holder over a caller-provided descriptor (SAF). The descriptor is owned from this call on;
         * a throw from `PdfRenderer` closes it before propagating, so a provider that only hands out
         * a pipe cannot leak one FD per attempt.
         */
        fun open(descriptor: ParcelFileDescriptor): PdfDocumentHolder = try {
            PdfDocumentHolder(descriptor)
        } catch (error: Throwable) {
            runCatching { descriptor.close() }
            throw error
        }
    }
}
