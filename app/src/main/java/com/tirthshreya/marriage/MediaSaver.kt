package com.tirthshreya.marriage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.CookieManager
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object MediaSaver {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val GALLERY_FOLDER = "TirthShreya"

    fun saveToGallery(context: Context, url: String, rawFileName: String) {
        val appContext = context.applicationContext
        val fileName = sanitizeFileName(rawFileName)
        toast(appContext, appContext.getString(R.string.saving_photo))

        executor.execute {
            val bytes = downloadWithCookies(url)
            if (bytes == null || bytes.isEmpty()) {
                toast(appContext, appContext.getString(R.string.save_failed))
                return@execute
            }

            val ok = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, guessMimeType(fileName))
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            "${Environment.DIRECTORY_PICTURES}/$GALLERY_FOLDER"
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = appContext.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@execute toast(appContext, appContext.getString(R.string.save_failed))
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: return@execute toast(appContext, appContext.getString(R.string.save_failed))
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    true
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        GALLERY_FOLDER
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val out = File(dir, fileName)
                    FileOutputStream(out).use { it.write(bytes) }
                    MediaScannerConnection.scanFile(
                        appContext,
                        arrayOf(out.absolutePath),
                        arrayOf(guessMimeType(fileName)),
                        null
                    )
                    true
                }
            } catch (_: Exception) {
                false
            }

            if (ok) {
                toast(appContext, appContext.getString(R.string.saved_to_gallery))
            } else {
                toast(appContext, appContext.getString(R.string.save_failed))
            }
        }
    }

    fun sharePhoto(context: Context, photo: PhotoItem) {
        val appContext = context.applicationContext
        toast(appContext, appContext.getString(R.string.preparing_share))

        executor.execute {
            val fileName = sanitizeFileName(photo.fileName)
            val sharedDir = File(appContext.cacheDir, "shared")
            if (!sharedDir.exists()) sharedDir.mkdirs()
            val outFile = File(sharedDir, fileName)

            val saved = try {
                // Prefer already cached preview for instant share; fall back to download URL
                val cachedFile = ImageLoader.getOrDownloadDiskFile(appContext, photo.previewUrl)
                if (cachedFile != null && cachedFile.exists() && cachedFile.length() > 0L) {
                    cachedFile.copyTo(outFile, overwrite = true)
                    true
                } else {
                    val bytes = downloadWithCookies(photo.downloadUrl)
                    if (bytes != null && bytes.isNotEmpty()) {
                        FileOutputStream(outFile).use { it.write(bytes) }
                        true
                    } else {
                        false
                    }
                }
            } catch (_: Exception) {
                false
            }

            if (!saved) {
                toast(appContext, appContext.getString(R.string.save_failed))
                return@execute
            }

            mainHandler.post {
                try {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        outFile
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = guessMimeType(fileName)
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TEXT, "Tirth & Shreya Marriage")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share Wedding Photo"))
                } catch (_: Exception) {
                    toast(appContext, appContext.getString(R.string.save_failed))
                }
            }
        }
    }

    private fun downloadWithCookies(initialUrl: String): ByteArray? {
        var currentUrl = initialUrl
        var redirects = 0
        val cookie = try {
            CookieManager.getInstance().getCookie(initialUrl)
        } catch (_: Exception) {
            null
        }
        while (redirects < 7) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20000
                    readTimeout = 45000
                    requestMethod = "GET"
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                    )
                    if (!cookie.isNullOrBlank()) {
                        setRequestProperty("Cookie", cookie)
                    }
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: return null
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) return null
                return conn.inputStream.use { it.readBytes() }
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return when {
            cleaned.isBlank() -> "TS_${System.currentTimeMillis()}.jpg"
            !cleaned.contains('.') -> "$cleaned.jpg"
            else -> cleaned
        }
    }

    private fun guessMimeType(fileName: String): String = when {
        fileName.endsWith(".png", true) -> "image/png"
        fileName.endsWith(".webp", true) -> "image/webp"
        else -> "image/jpeg"
    }

    private fun toast(context: Context, message: String) {
        mainHandler.post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}
