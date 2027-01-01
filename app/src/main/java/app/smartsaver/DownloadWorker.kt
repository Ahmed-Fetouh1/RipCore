package app.smartsaver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

fun initEngine(c: Context) {
    YoutubeDL.getInstance().init(c.applicationContext)
    FFmpeg.getInstance().init(c.applicationContext)
}

class DownloadWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val url = inputData.getString("url") ?: return Result.failure()
        val mode = inputData.getString("mode") ?: "best"
        val dir = File(applicationContext.cacheDir, id.toString()).apply { mkdirs() }
        return try {
            setForeground(info(0))
            if (mode == "photo") photo(url, dir) else media(url, mode, dir)
            val files = dir.listFiles().orEmpty().filter { it.isFile }
            check(files.isNotEmpty()) { "Nothing was downloaded" }
            files.forEach(::publish)
            Result.success(workDataOf("msg" to "Saved ${files.size} file(s) to Downloads/SmartSaver"))
        } catch (e: Exception) {
            Result.failure(workDataOf("msg" to (e.message ?: "Download failed").takeLast(300)))
        } finally { dir.deleteRecursively() }
    }

    private fun media(url: String, mode: String, dir: File) {
        initEngine(applicationContext)
        val r = YoutubeDLRequest(url)
        r.addOption("-o", "${dir.absolutePath}/%(title).80B [%(id)s].%(ext)s")
        r.addOption("--no-playlist")
        r.addOption("--no-mtime")
        when (mode) {
            "mp3", "m4a" -> { r.addOption("-x"); r.addOption("--audio-format", mode) }
            else -> {
                val h = mode.toIntOrNull()?.let { "[height<=$it]" } ?: ""
                r.addOption("-f", "bv*$h+ba/b$h/b")
                r.addOption("-S", "res,ext:mp4:m4a")
                r.addOption("--merge-output-format", "mp4")
            }
        }
        YoutubeDL.getInstance().execute(r, id.toString()) { p, _, _ ->
            setProgressAsync(workDataOf("p" to p.toInt()))
        }
    }

    // Direct image link, or the page's preview image (public posts only)
    private fun photo(url: String, dir: File) {
        fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "Mozilla/5.0"); connectTimeout = 15000; readTimeout = 30000
        }
        var c = open(url)
        if (c.contentType?.startsWith("image/") != true) {
            val html = c.inputStream.bufferedReader().use { it.readText() }
            val img = Regex("""property="og:image"\s+content="([^"]+)"""").find(html)
                ?.groupValues?.get(1)?.replace("&amp;", "&") ?: error("No public photo found on this page")
            c = open(img)
        }
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(c.contentType?.substringBefore(';')) ?: "jpg"
        c.inputStream.use { i -> File(dir, "photo_${System.currentTimeMillis()}.$ext").outputStream().use { i.copyTo(it) } }
    }

    private fun publish(f: File) {
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, f.name)
            put(MediaStore.Downloads.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SmartSaver")
        }
        val cr = applicationContext.contentResolver
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("Cannot save file")
        cr.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
    }

    private fun info(p: Int): ForegroundInfo {
        applicationContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, "dl").setSmallIcon(R.drawable.ic_save)
            .setContentTitle("Downloading").setProgress(100, p, true).setOngoing(true).build()
        return ForegroundInfo(id.hashCode(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }
}
