package com.kmworks.kmreader.core.image.upscale

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import coil3.disk.DiskCache
import com.kmworks.kmreader.core.data.ImageCachePaths
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.ui.reader.DenoiseLevel
import com.kmworks.kmreader.ui.reader.UpscalePrecision
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath

/**
 * Disk cache for waifu2x-upscaled page images.
 *
 * Kept separate from Coil's page cache because the key is not a plain URL: it is
 * [pageKey] (page URL + [UpscaleConfig.MODEL_SIGNATURE]) with denoise and precision *variant*
 * suffixes, so changing the model architecture, the scale, the bundled-model version or the native
 * output implementation automatically misses every old entry — no manual purge is ever needed.
 * Stored as PNG to stay lossless; capped at [MAX_SIZE_BYTES] (LRU eviction inside Coil's
 * DiskCache). A small in-memory LRU keeps the last pages' enhanced bitmaps decoded, so paging back
 * does not pay a large-PNG decode every time.
 *
 * The denoise level and precision are variant axes, not part of the page identity:
 *
 * - a switch reads the requested variant, and on a miss falls back to the nearest cached one at the
 *   *same precision* ([readNearest]) so changing denoise never waits for a full re-run of the book;
 * - the requested variant is then regenerated in the background and the reader swaps it in;
 * - [MAX_VARIANTS_PER_PAGE] variants per page are kept, so toggling levels back and forth stays a
 *   cache hit without letting the disk footprint grow unbounded. Precision is never mixed: serving
 *   FP16 pixels to an FP32 request would defeat the escape hatch for a broken driver.
 *
 * Namespaced per server instance exactly like the page cache, and rebuilt when the session
 * changes (the previous cache is shut down first — two DiskCaches must never share a journal).
 */
@Singleton
class EnhancementCache @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionManager: SessionManager,
    private val scope: CoroutineScope,
) {

    /** One decoded denoise variant plus the level it was produced at. */
    class Hit(val bitmap: Bitmap, val denoise: DenoiseLevel)

    companion object {
        private const val TAG = "EnhancementCache"

        /** Upscaled pages are ~4x the source pixels; 512 MB holds roughly one long series. */
        const val MAX_SIZE_BYTES = 512L * 1024 * 1024

        /** Decoded enhanced bitmaps kept for paging back; deliberately small enough for 2 GB devices. */
        private const val MAX_MEMORY_BYTES = 64L * 1024 * 1024

        /**
         * Denoise variants kept for one page: the level in use plus the previous one, so A→B→A stays
         * a hit. Bounded because each variant is a full 2x page (~4x the source pixels) and the disk
         * budget has to cover whole series.
         */
        const val MAX_VARIANTS_PER_PAGE = 2

        /**
         * Layout marker for [cacheKey]'s shape. Bumping it clears the enhanced cache once, so a key
         * scheme change never leaves unreachable entries occupying the 512 MB budget until LRU
         * happens to evict them.
         */
        private const val PREFS = "enhancement-cache"
        private const val KEY_LAYOUT = "layout"
        // 3: precision became part of the variant key and the native output version was bumped.
        private const val LAYOUT = 3

        /**
         * Stable per-page part of the cache key: page URL + model signature (architecture, scale,
         * bundled-model version, native output implementation). Deliberately excludes denoise and
         * precision — every variant of a page shares this key, which is what lets a denoise switch
         * fall back to a cached variant without changing the page identity.
         */
        fun pageKey(pageUrl: String): String =
            sha256(pageUrl, UpscaleConfig.MODEL_SIGNATURE)

        /** One denoise + precision variant of [pageKey]. */
        fun variantKey(
            pageKey: String,
            denoise: DenoiseLevel,
            precision: UpscalePrecision,
        ): String = "$pageKey#${denoise.name}@${precision.name}"

        /** Full cache key for [pageUrl] — what [EnhancementDecoder] looks up and writes. */
        fun cacheKey(
            pageUrl: String,
            denoise: DenoiseLevel,
            precision: UpscalePrecision,
        ): String = variantKey(pageKey(pageUrl), denoise, precision)

        /**
         * sha256 over the parts, NUL-separated so no two distinct inputs can collide in the framing.
         * Never reversible to the URL, consistent with Coil's page keys.
         */
        private fun sha256(vararg parts: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            parts.forEachIndexed { index, part ->
                if (index > 0) digest.update(0)
                digest.update(part.toByteArray(Charsets.UTF_8))
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private val diskCache = MutableStateFlow<DiskCache?>(null)

    // Access-ordered LRU. Bitmaps are immutable and may still be painted elsewhere, so eviction drops
    // the reference and lets GC reclaim it instead of recycling a bitmap Compose might be drawing.
    private val memory = LinkedHashMap<String, Bitmap>(4, 0.75f, true)
    private var memoryBytes = 0L

    init {
        scope.launch {
            // Local Mode has no ApiClients, but it is still a signed-in instance with its own
            // durable namespace. contentSession publishes it immediately and Komga only when its
            // matching client is ready, so both instances get isolated enhancement caches.
            sessionManager.contentSession
                .distinctUntilChanged { old, new -> old.cacheNamespace == new.cacheNamespace }
                .collect { session ->
                    val previous = diskCache.value
                    diskCache.value = null
                    clearMemory()
                    runCatching { previous?.shutdown() }
                    val namespace = session.cacheNamespace
                    if (namespace != null) {
                        val dir = ImageCachePaths.directory(
                            context.cacheDir,
                            ImageCachePaths.instanceKey(namespace),
                            ImageCachePaths.KIND_ENHANCED,
                        ).apply { mkdirs() }
                        val cache = DiskCache.Builder()
                            .directory(dir.toOkioPath())
                            .maxSizeBytes(MAX_SIZE_BYTES)
                            .build()
                        // Purge entries written under an earlier key layout (they are unreachable).
                        withContext(Dispatchers.IO) { migrateLayout(cache, namespace) }
                        diskCache.value = cache
                    }
                }
        }
    }

    private fun migrateLayout(cache: DiskCache, namespace: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "$KEY_LAYOUT:$namespace"
        if (prefs.getInt(key, 0) >= LAYOUT) return
        Log.i(TAG, "layout migration: clearing enhanced cache of $namespace (layout < $LAYOUT)")
        runCatching { cache.clear() }
            .onFailure { Log.w(TAG, "layout migration: clear failed", it) }
        prefs.edit().putInt(key, LAYOUT).apply()
    }

    /** The cached bitmap for [cacheKey], or null on a miss / unreadable entry. */
    suspend fun read(cacheKey: String): Bitmap? = withContext(Dispatchers.IO) {
        readMemory(cacheKey) ?: readKey(cacheKey)?.also { putMemory(cacheKey, it) }
    }

    /** Exact-variant hit for [pageUrl] at [denoise] and [precision]. */
    suspend fun read(
        pageUrl: String,
        denoise: DenoiseLevel,
        precision: UpscalePrecision,
    ): Bitmap? = read(cacheKey(pageUrl, denoise, precision))

    /**
     * Nearest cached variant when [denoise] itself is not cached, ordered by distance in
     * [DenoiseLevel] so the closest look wins. Only variants produced at [precision] are eligible:
     * falling back to the other precision would reintroduce the FP16 artifacts FP32 is meant to
     * escape. Null means the page has no variant at this precision.
     *
     * Reading a handful of keys costs a journal lookup each; only a hit is decoded.
     */
    suspend fun readNearest(
        pageUrl: String,
        denoise: DenoiseLevel,
        precision: UpscalePrecision,
    ): Hit? = withContext(Dispatchers.IO) {
        val page = pageKey(pageUrl)
        val candidates = DenoiseLevel.entries.sortedBy { abs(it.ordinal - denoise.ordinal) }
        for (candidate in candidates) {
            if (candidate == denoise) continue
            val key = variantKey(page, candidate, precision)
            val bitmap = readMemory(key) ?: readKey(key)?.also { putMemory(key, it) } ?: continue
            return@withContext Hit(bitmap, candidate)
        }
        null
    }

    suspend fun write(cacheKey: String, bitmap: Bitmap): Unit = withContext(Dispatchers.IO) {
        putMemory(cacheKey, bitmap)
        val cache = diskCache.value ?: return@withContext
        runCatching {
            val editor = cache.openEditor(cacheKey) ?: return@runCatching
            try {
                FileOutputStream(editor.data.toFile()).use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                editor.commit()
            } catch (e: Throwable) {
                runCatching { editor.abort() }
                throw e
            }
        }.onFailure { Log.w(TAG, "write failed: $cacheKey", it) }
    }

    /**
     * Drops every variant of [pageUrl] except [keep] at [precision], bounding the per-page footprint
     * to [MAX_VARIANTS_PER_PAGE]. Variants of the other precision are always removed: they are not
     * interchangeable and keeping them only extends the life of a bad driver result. Called right
     * after a variant is written; entries in use by another decode are left alone by the disk cache
     * until that snapshot closes.
     */
    suspend fun pruneVariants(
        pageUrl: String,
        precision: UpscalePrecision,
        keep: Set<DenoiseLevel>,
    ): Unit = withContext(Dispatchers.IO) {
        val page = pageKey(pageUrl)
        val keepKeys = keep.mapTo(HashSet()) { variantKey(page, it, precision) }
        for (denoise in DenoiseLevel.entries) {
            for (variantPrecision in UpscalePrecision.entries) {
                val key = variantKey(page, denoise, variantPrecision)
                if (key in keepKeys) continue
                removeMemory(key)
                runCatching { diskCache.value?.remove(key) }
                    .onFailure { Log.w(TAG, "prune failed: $key", it) }
            }
        }
    }

    suspend fun clear(): Unit = withContext(Dispatchers.IO) {
        clearMemory()
        runCatching { diskCache.value?.clear() }
    }

    /** Evict every variant of the given page URLs (used before a book is deleted). */
    suspend fun evictPages(pageUrls: List<String>): Unit = withContext(Dispatchers.IO) {
        val cache = diskCache.value
        for (url in pageUrls) {
            val page = pageKey(url)
            for (denoise in DenoiseLevel.entries) {
                for (precision in UpscalePrecision.entries) {
                    val key = variantKey(page, denoise, precision)
                    removeMemory(key)
                    runCatching { cache?.remove(key) }
                }
            }
        }
    }

    private fun readKey(cacheKey: String): Bitmap? {
        val cache = diskCache.value ?: return null
        return runCatching {
            cache.openSnapshot(cacheKey)?.use { snapshot ->
                BitmapFactory.decodeFile(snapshot.data.toFile().absolutePath)
            }
        }.onFailure { Log.w(TAG, "read failed: $cacheKey", it) }.getOrNull()
    }

    private fun readMemory(key: String): Bitmap? = synchronized(memory) { memory[key] }

    private fun putMemory(key: String, bitmap: Bitmap) {
        val bytes = bitmap.allocationByteCount.toLong()
        synchronized(memory) {
            memory.remove(key)?.let { memoryBytes -= it.allocationByteCount }
            if (bytes > MAX_MEMORY_BYTES) return
            memory[key] = bitmap
            memoryBytes += bytes
            val iterator = memory.entries.iterator()
            while (memoryBytes > MAX_MEMORY_BYTES && iterator.hasNext()) {
                val eldest = iterator.next()
                iterator.remove()
                memoryBytes -= eldest.value.allocationByteCount
            }
        }
    }

    private fun removeMemory(key: String) {
        synchronized(memory) {
            memory.remove(key)?.let { memoryBytes -= it.allocationByteCount }
        }
    }

    private fun clearMemory() {
        synchronized(memory) {
            memory.clear()
            memoryBytes = 0L
        }
    }
}
