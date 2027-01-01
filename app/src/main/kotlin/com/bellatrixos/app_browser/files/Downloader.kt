package com.bellatrixos.app_browser.files

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.view.View
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.bellatrixos.R
import com.bellatrixos.app_browser.widgets.dialogs.UIDownloads
import com.bellatrixos.app_browser.widgets.dialogs.ChromeDownloadCard
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Unduhan berkas dari halaman: respons yang diserahkan mesin Firefox ([handle]) dan alamat dari menu tekan-tahan ([saveUrl]).
 *
 * Every download is written to a temporary file first, then moved into the public Downloads folder through MediaStore
 * (no storage permission needed, works under scoped storage) with the plain File API as a second try and Android's
 * DownloadManager as the last one. Whatever happens, the person is told: the browser's popup, a toast and a system
 * notification. Errors are logged under the tag "Downloader" instead of being swallowed.
 */
object Downloader {
    internal const val TAG = "Downloader"
    internal const val CHANNEL = "browser_downloads"
    internal const val LOADING = 0
    internal const val FAILED = 1
    internal const val DONE = 2
    internal val main = Handler(Looper.getMainLooper())

    /** A file that is in Downloads: the name it ended up with, where it can be opened from (null for a plain file) and its size. */
    internal class Saved(
        val name: String,
        val uri: Uri?,
        val size: Long,
    )

    /** A download Firefox's engine handed over. Its [WebResponse] body is saved as it is, whatever the address. */
    @JvmStatic
    fun handle(
        context: Context,
        response: WebResponse,
        downloads: UIDownloads?,
        view: View?,
        owner: LifecycleOwner,
    ) {
        val disposition = response.headers.entries.firstOrNull { it.key.equals("Content-Disposition", true) }?.value
        val mime = response.headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
        val guessed = try {
            URLUtil.guessFileName(response.uri, disposition, mime)
        } catch (_: Exception) {
            ""
        }
        val name = withMimeExtension(FileManager.a(context, "", guessed), mime)
        val web = response.uri.startsWith("http://") || response.uri.startsWith("https://")
        val body = response.body
        if (body == null) {
            if (web) enqueue(context, response.uri, mime, name, downloads, view, owner) else report(context, downloads, view, name, FAILED)
            return
        }
        val host = hostOf(response.uri)
        report(context, downloads, view, name, LOADING, host)
        Thread {
            var temp: File? = null
            try {
                val file = File.createTempFile("dl", ".tmp", context.applicationContext.cacheDir)
                temp = file
                body.use { input -> file.outputStream().use { input.copyTo(it) } }
                val saved = store(context.applicationContext, file, nameByContent(file, name), mime)
                if (saved != null) {
                    report(context, downloads, view, saved.name, DONE, host, saved)
                } else {
                    Log.e(TAG, "Could not store $name")
                    main.post { fallback(context, web, response.uri, mime, name, downloads, view, owner) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Download of $name failed", e)
                main.post { fallback(context, web, response.uri, mime, name, downloads, view, owner) }
            } finally {
                temp?.delete()
            }
        }.start()
    }

    /**
     * Saves what [url] points to: a press-and-hold on an image, a video or a sound. [name] and [mime] may be null.
     * Web addresses are fetched here, data addresses decoded; if the fetch fails the DownloadManager gets it.
     */
    @JvmStatic
    fun saveUrl(
        context: Context,
        url: String,
        mime: String?,
        name: String?,
        downloads: UIDownloads?,
        view: View?,
        owner: LifecycleOwner,
        suggestion: String? = null,
    ) {
        val web = url.startsWith("http://") || url.startsWith("https://")
        val host = hostOf(url)
        val wanted = name?.takeIf { it.isNotBlank() }
            ?: try {
                withMimeExtension(FileManager.a(context, if (url.startsWith("data:")) url else "", URLUtil.guessFileName(url, null, mime)), mime)
            } catch (_: Exception) {
                FileManager.a(context, "", null)
            }
        report(context, downloads, view, wanted, LOADING, host)
        Thread {
            var temp: File? = null
            try {
                val file = File.createTempFile("dl", ".tmp", context.applicationContext.cacheDir)
                temp = file
                var type = mime
                var finalName = wanted
                if (url.startsWith("data:")) {
                    val header = url.substringBefore(',')
                    val payload = url.substringAfter(',', "")
                    val bytes = if (header.contains(";base64", true)) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
                    file.writeBytes(bytes)
                    type = header.removePrefix("data:").substringBefore(';').ifBlank { null }
                    finalName = withMimeExtension(wanted, type)
                } else if (web) {
                    val connection = URL(url).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 15000
                        connection.readTimeout = 30000
                        connection.instanceFollowRedirects = true
                        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:150.0) Gecko/150.0 Firefox/150.0")
                        runCatching { connection.setRequestProperty("Referer", URL(url).let { "${it.protocol}://${it.host}/" }) }
                        val code = connection.responseCode
                        if (code !in 200..299) throw IOException("HTTP $code")
                        type = connection.contentType ?: mime
                        val disposition = connection.getHeaderField("Content-Disposition")
                        if (name.isNullOrBlank()) {
                            val guessed = runCatching { URLUtil.guessFileName(url, disposition, type) }.getOrDefault("")
                            finalName = withMimeExtension(FileManager.a(context, "", guessed), type)
                        }
                        connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                    } finally {
                        connection.disconnect()
                    }
                } else {
                    throw IOException("Unsupported address: ${url.substringBefore(':')}")
                }
                if (file.length() == 0L) throw IOException("Empty response")
                finalName = betterName(nameByContent(file, finalName), suggestion)
                val saved = store(context.applicationContext, file, finalName, type)
                if (saved != null) report(context, downloads, view, saved.name, DONE, host, saved) else throw IOException("Could not store $finalName")
            } catch (e: Exception) {
                Log.e(TAG, "Download of $url failed", e)
                main.post { fallback(context, web, url, mime, wanted, downloads, view, owner) }
            } finally {
                temp?.delete()
            }
        }.start()
    }

}
