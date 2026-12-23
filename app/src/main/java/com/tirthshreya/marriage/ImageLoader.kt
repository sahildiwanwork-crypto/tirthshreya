package com.tirthshreya.marriage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

object ImageLoader {
    private const val MAX_DISK_BYTES = 250L * 1024L * 1024L // 250 MB for smooth 8,558 browsing
    const val MAX_DIM_THUMB = 512
    const val MAX_DIM_FULL = 1920
    private const val CONNECT_TIMEOUT_MS = 15000
    private const val READ_TIMEOUT_MS = 25000
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(6)
    private val inFlight = ConcurrentHashMap<String, MutableList<(Bitmap?) -> Unit>>()

    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
    private val cacheSizeKb = (maxMemoryKb / 4).coerceAtLeast(24 * 1024)

    private val memoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    @Volatile
    private var diskCacheDir: File? = null

    fun init(context: Context) {
        if (diskCacheDir == null) {
            val dir = File(context.applicationContext.cacheDir, "img_cache")
            if (!dir.exists()) dir.mkdirs()
            diskCacheDir = dir
            executor.execute { trimDiskCacheIfNeeded(dir) }
        }
    }

    private fun memKey(url: String, maxDim: Int): String = "$maxDim|$url"

    fun getCachedBitmap(url: String, maxDim: Int = MAX_DIM_FULL): Bitmap? {
        val exact = memoryCache.get(memKey(url, maxDim))
        if (exact != null && !exact.isRecycled) return exact
        if (maxDim == MAX_DIM_THUMB) {
            val larger = memoryCache.get(memKey(url, MAX_DIM_FULL))
            if (larger != null && !larger.isRecycled) return larger
        }
        return null
    }

    fun load(
        context: Context,
        url: String,
        maxDim: Int = MAX_DIM_FULL,
        callback: (Bitmap?) -> Unit
    ) {
        init(context)
        val key = memKey(url, maxDim)
        val cached = memoryCache.get(key)
        if (cached != null && !cached.isRecycled) {
            mainHandler.post { callback(cached) }
            return
        }

        val existing = inFlight[key]
        if (existing != null) {
            synchronized(existing) { existing.add(callback) }
            return
        }

        val listeners = mutableListOf(callback)
        if (inFlight.putIfAbsent(key, listeners) != null) {
            inFlight[key]?.let { list -> synchronized(list) { list.add(callback) } }
            return
        }

        executor.execute {
            val bitmap = try {
                fetchAndDecode(url, maxDim)
            } catch (_: Exception) {
                null
            }

            if (bitmap != null) {
                memoryCache.put(key, bitmap)
            }

            val pending = inFlight.remove(key)
            mainHandler.post {
                pending?.let { list ->
                    val copy = synchronized(list) { list.toList() }
                    copy.forEach { it(bitmap) }
                }
            }
        }
    }

    fun prefetch(context: Context, url: String, maxDim: Int = MAX_DIM_FULL) {
        if (url.isBlank()) return
        init(context)
        val key = memKey(url, maxDim)
        if (memoryCache.get(key) != null || inFlight.containsKey(key)) return
        load(context, url, maxDim) { }
    }

    fun getOrDownloadDiskFile(context: Context, url: String): File? {
        init(context)
        val dir = diskCacheDir ?: return null
        val file = File(dir, sha256(url))
        if (file.exists() && file.length() > 0L) {
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        val bytes = downloadBytes(url) ?: return null
        return try {
            val tmp = File(dir, "${file.name}.tmp")
            FileOutputStream(tmp).use { it.write(bytes) }
            if (tmp.renameTo(file)) file else tmp
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchAndDecode(url: String, maxDim: Int): Bitmap? {
        val dir = diskCacheDir
        val diskFile = dir?.let { File(it, sha256(url)) }

        val bytes: ByteArray? = if (diskFile != null && diskFile.exists() && diskFile.length() > 0L) {
            diskFile.setLastModified(System.currentTimeMillis())
            try {
                diskFile.readBytes()
            } catch (_: Exception) {
                null
            }
        } else {
            val downloaded = downloadBytes(url)
            if (downloaded != null && diskFile != null) {
                try {
                    val tmp = File(dir, "${diskFile.name}.tmp")
                    FileOutputStream(tmp).use { it.write(downloaded) }
                    tmp.renameTo(diskFile)
                } catch (_: Exception) {
                    // Ignore cache write errors
                }
            }
            downloaded
        }

        if (bytes == null || bytes.isEmpty()) return null
        return decodeSampledWithExif(bytes, maxDim)
    }

    fun downloadBytes(initialUrl: String): ByteArray? {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < 7) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: return null
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) return null
                return connection.inputStream.use { it.readBytes() }
            } catch (_: Exception) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun decodeSampledWithExif(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = if (maxDim <= MAX_DIM_THUMB) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null

        val orientation = try {
            ByteArrayInputStream(bytes).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return raw
        }

        return try {
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated != raw) raw.recycle()
            rotated
        } catch (_: Exception) {
            raw
        }
    }

    private fun trimDiskCacheIfNeeded(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total <= MAX_DISK_BYTES * 0.75) return
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
