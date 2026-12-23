package com.tirthshreya.marriage

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

data class PhotoPageResult(
    val eventId: String,
    val total: Int,
    val offset: Int,
    val albums: List<String>,
    val photos: List<PhotoItem>,
    val fromCache: Boolean = false
)

object PhotoApiClient {
    const val BASE_URL = "https://tirthshreya.onrender.com"
    const val DEFAULT_EVENT_ID = "wedding_2026"
    const val PAGE_LIMIT = 120

    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun fetchPhotosPage(
        context: Context,
        eventId: String = DEFAULT_EVENT_ID,
        album: String = "ALL",
        offset: Int = 0,
        limit: Int = PAGE_LIMIT,
        callback: (PhotoPageResult?) -> Unit
    ) {
        val appContext = context.applicationContext
        val encodedAlbum = encodeQuerySegment(album)
        val url = "$BASE_URL/api/v1/events/$eventId/photos?album=$encodedAlbum&offset=$offset&limit=$limit"

        executor.execute {
            val result = try {
                val jsonText = httpGet(url)
                if (!jsonText.isNullOrBlank()) {
                    if (offset == 0) {
                        saveCache(appContext, cacheKey(eventId, album), jsonText)
                    }
                    parseResponse(jsonText)
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
            mainHandler.post { callback(result) }
        }
    }

    fun getCachedFirstPage(
        context: Context,
        eventId: String = DEFAULT_EVENT_ID,
        album: String = "ALL"
    ): PhotoPageResult? {
        return try {
            val file = File(File(context.applicationContext.cacheDir, "api_cache"), cacheKey(eventId, album))
            if (!file.exists()) return null
            val text = file.readText()
            parseResponse(text)?.copy(fromCache = true)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseResponse(jsonText: String): PhotoPageResult? {
        val root = JSONObject(jsonText)
        val eventId = root.optString("event_id", DEFAULT_EVENT_ID)
        val total = root.optInt("total", 0)
        val offset = root.optInt("offset", 0)

        val albumsArr = root.optJSONArray("albums")
        val albums = mutableListOf<String>()
        if (albumsArr != null) {
            for (i in 0 until albumsArr.length()) {
                val name = albumsArr.optString(i)
                if (name.isNotEmpty()) albums.add(name)
            }
        }

        val photosArr = root.optJSONArray("photos")
        val photos = mutableListOf<PhotoItem>()
        if (photosArr != null) {
            for (i in 0 until photosArr.length()) {
                val obj = photosArr.optJSONObject(i) ?: continue
                val preview = obj.optString("preview_url")
                if (preview.isBlank()) continue
                val rawDownload = obj.optString("download_url")
                val download = when {
                    rawDownload.startsWith("http") -> rawDownload
                    rawDownload.startsWith("/") -> "$BASE_URL$rawDownload"
                    rawDownload.isNotBlank() -> "$BASE_URL/$rawDownload"
                    else -> preview
                }
                val fileName = obj.optString("file_name").ifBlank { "TS_${offset + i + 1}.jpg" }
                val albumName = obj.optString("album_name")
                photos.add(
                    PhotoItem(
                        previewUrl = preview,
                        downloadUrl = download,
                        fileName = fileName,
                        albumName = albumName,
                        thumbUrl = PhotoItem.toThumbUrl(preview)
                    )
                )
            }
        }

        return PhotoPageResult(
            eventId = eventId,
            total = total,
            offset = offset,
            albums = albums,
            photos = photos
        )
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 45000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun saveCache(context: Context, key: String, text: String) {
        try {
            val dir = File(context.cacheDir, "api_cache")
            if (!dir.exists()) dir.mkdirs()
            File(dir, key).writeText(text)
        } catch (_: Exception) {
            // Ignore cache write errors
        }
    }

    private fun cacheKey(eventId: String, album: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${eventId}__${album}".toByteArray())
        return digest.joinToString("") { "%02x".format(it) } + ".json"
    }

    // Preserve exact double spaces as %20 (FastAPI/Python expects %20 for path/query spaces cleanly)
    private fun encodeQuerySegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
