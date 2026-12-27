package com.amresalehin.emregallery.core.storage

import android.content.Context
import android.os.StatFs
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class StorageCleanupCategory {
    TEMP_AND_PREVIEW_CACHE,
    IMAGE_AND_THUMBNAIL_CACHE,
    WEBVIEW_CACHE
}

data class StorageCategorySummary(
    val category: StorageCleanupCategory,
    val bytes: Long,
    val fileCount: Int
)

data class AppStorageBreakdown(
    val tempAndPreviewCache: StorageCategorySummary,
    val imageAndThumbnailCache: StorageCategorySummary,
    val webViewCache: StorageCategorySummary,
    val deviceAvailableBytes: Long = 0L,
    val deviceTotalBytes: Long = 0L
) {
    val totalClearableBytes: Long
        get() = tempAndPreviewCache.bytes + imageAndThumbnailCache.bytes + webViewCache.bytes

    val totalClearableFiles: Int
        get() = tempAndPreviewCache.fileCount + imageAndThumbnailCache.fileCount + webViewCache.fileCount
}

data class StorageCleanupResult(
    val bytesFreed: Long,
    val filesRemoved: Int
)

object StorageSyncEvents {
    private val _storageVersion = MutableStateFlow(0L)
    val storageVersion: StateFlow<Long> = _storageVersion.asStateFlow()

    fun notifyStorageChanged() {
        _storageVersion.update { it + 1L }
    }
}

object AppStorageCleanupManager {

    private const val COIL_DISK_CACHE_DIR = "image_cache"
    private const val RCLONE_PREVIEW_DIR = "rclone_preview"
    private const val FILE_PREVIEW_DIR = "file_previews"
    private const val WEBVIEW_AUTO_PRUNE_THRESHOLD_BYTES = 32L * 1024L * 1024L
    private const val DEFAULT_ORPHAN_MIN_AGE_MS = 30L * 60L * 1000L

    private val cleanupMutex = Mutex()
    @Volatile
    private var cachedBreakdown: AppStorageBreakdown? = null

    fun getCachedBreakdown(): AppStorageBreakdown? = cachedBreakdown

    fun pruneCrashOrphanedTempFiles(
        context: Context,
        minAgeMillis: Long = DEFAULT_ORPHAN_MIN_AGE_MS
    ): StorageCleanupResult {
        val appContext = context.applicationContext
        val cutoff = if (minAgeMillis <= 0L) Long.MAX_VALUE else System.currentTimeMillis() - minAgeMillis
        var freed = 0L
        var removed = 0
        for (dir in listOf(File(appContext.cacheDir, RCLONE_PREVIEW_DIR), File(appContext.cacheDir, FILE_PREVIEW_DIR))) {
            if (!dir.isDirectory) continue
            dir.listFiles()?.forEach { child ->
                if (child.lastModified() <= cutoff) {
                    val (b, c) = measureFileTree(child)
                    if (runCatching { child.deleteRecursively() }.getOrDefault(false)) {
                        freed += b
                        removed += c
                    }
                }
            }
        }
        return StorageCleanupResult(freed, removed)
    }

    fun pruneWebViewCachesIfOverBudget(
        context: Context,
        maxBytes: Long = WEBVIEW_AUTO_PRUNE_THRESHOLD_BYTES
    ): StorageCleanupResult {
        val dirs = webViewCacheDirs(context.applicationContext)
        val before = sumFileTrees(dirs)
        if (before.first <= maxBytes) return StorageCleanupResult(0L, 0)
        dirs.forEach { d ->
            if (d.isDirectory) d.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
            else if (d.isFile) runCatching { d.delete() }
        }
        val after = sumFileTrees(dirs)
        return StorageCleanupResult(
            bytesFreed = (before.first - after.first).coerceAtLeast(0L),
            filesRemoved = (before.second - after.second).coerceAtLeast(0)
        )
    }

    suspend fun inspectStorage(context: Context): AppStorageBreakdown = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        coroutineScope {
            val tempTask = async { sumFileTrees(listOf(File(appCtx.cacheDir, RCLONE_PREVIEW_DIR), File(appCtx.cacheDir, FILE_PREVIEW_DIR))) }
            val imgTask = async { measureFileTree(File(appCtx.cacheDir, COIL_DISK_CACHE_DIR)) }
            val webTask = async { sumFileTrees(webViewCacheDirs(appCtx)) }
            val diskTask = async {
                runCatching {
                    val stat = StatFs(appCtx.filesDir.absolutePath)
                    stat.availableBytes.coerceAtLeast(0L) to stat.totalBytes.coerceAtLeast(0L)
                }.getOrDefault(0L to 0L)
            }
            val temp = tempTask.await()
            val img = imgTask.await()
            val web = webTask.await()
            val (avail, total) = diskTask.await()
            AppStorageBreakdown(
                tempAndPreviewCache = StorageCategorySummary(StorageCleanupCategory.TEMP_AND_PREVIEW_CACHE, temp.first, temp.second),
                imageAndThumbnailCache = StorageCategorySummary(StorageCleanupCategory.IMAGE_AND_THUMBNAIL_CACHE, img.first, img.second),
                webViewCache = StorageCategorySummary(StorageCleanupCategory.WEBVIEW_CACHE, web.first, web.second),
                deviceAvailableBytes = avail,
                deviceTotalBytes = total
            ).also { cachedBreakdown = it }
        }
    }

    suspend fun clearAllCaches(context: Context): StorageCleanupResult = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        cleanupMutex.withLock {
            val parts = coroutineScope {
                listOf(
                    async { pruneCrashOrphanedTempFiles(appCtx, 0L) },
                    async { clearCoilCache(appCtx) },
                    async { pruneWebViewCachesIfOverBudget(appCtx, 0L) }
                ).awaitAll()
            }
            StorageSyncEvents.notifyStorageChanged()
            StorageCleanupResult(parts.sumOf { it.bytesFreed }, parts.sumOf { it.filesRemoved })
        }
    }

    suspend fun clearCategory(context: Context, category: StorageCleanupCategory): StorageCleanupResult = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        cleanupMutex.withLock {
            val res = when (category) {
                StorageCleanupCategory.TEMP_AND_PREVIEW_CACHE -> pruneCrashOrphanedTempFiles(appCtx, 0L)
                StorageCleanupCategory.IMAGE_AND_THUMBNAIL_CACHE -> clearCoilCache(appCtx)
                StorageCleanupCategory.WEBVIEW_CACHE -> pruneWebViewCachesIfOverBudget(appCtx, 0L)
            }
            StorageSyncEvents.notifyStorageChanged()
            res
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    private fun clearCoilCache(context: Context): StorageCleanupResult {
        val dir = File(context.cacheDir, COIL_DISK_CACHE_DIR)
        val before = measureFileTree(dir)
        val ok = runCatching {
            val loader = Coil.imageLoader(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
            true
        }.getOrDefault(false)
        if (!ok && dir.isDirectory) dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        val after = measureFileTree(dir)
        return StorageCleanupResult((before.first - after.first).coerceAtLeast(0L), (before.second - after.second).coerceAtLeast(0))
    }

    private fun webViewCacheDirs(context: Context): List<File> {
        val out = LinkedHashSet<File>()
        out += File(context.cacheDir, "WebView")
        out += File(context.cacheDir, "org.chromium.android_webview")
        context.filesDir.parentFile?.let { dataDir ->
            val wv = File(dataDir, "app_webview/Default")
            out += File(wv, "Cache")
            out += File(wv, "Code Cache")
            out += File(wv, "GPUCache")
            out += File(wv, "GrShaderCache")
        }
        return out.toList()
    }

    private fun sumFileTrees(paths: Collection<File>): Pair<Long, Int> {
        var bytes = 0L
        var count = 0
        for (p in paths) {
            val (b, c) = measureFileTree(p)
            bytes += b
            count += c
        }
        return bytes to count
    }

    private fun measureFileTree(root: File): Pair<Long, Int> {
        if (!root.exists()) return 0L to 0
        if (root.isFile) return root.length().coerceAtLeast(0L) to 1
        var bytes = 0L
        var count = 0
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (c in children) {
                if (c.isFile) {
                    bytes += c.length().coerceAtLeast(0L)
                    count++
                } else if (c.isDirectory) {
                    stack.addLast(c)
                }
            }
        }
        return bytes to count
    }
}
