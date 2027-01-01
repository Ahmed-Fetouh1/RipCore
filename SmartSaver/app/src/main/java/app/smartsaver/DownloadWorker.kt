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
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class DownloadWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val url = inputData.getString("url") ?: return Result.failure()
        val mode = inputData.getString("mode") ?: "auto"
        val dir = File(applicationContext.cacheDir, id.toString()).apply { mkdirs() }
        return try {
            setForeground(info(0))
            Engine.ready(applicationContext)
            try { fetch(url, mode, dir) } catch (e: Exception) {
                if (isStopped) throw e
                dir.listFiles()?.forEach { it.delete() }
                Engine.ready(applicationContext, force = true)
                fetch(url, mode, dir)
            }
            val files = dir.listFiles().orEmpty().filter { it.isFile && it.extension !in listOf("part", "ytdl") }
            check(files.isNotEmpty()) { "Nothing was downloaded" }
            val saved = files.map(::publish)
            val msg = "Saved ${files.size} file(s)"
            done(msg, saved.first())
            Result.success(workDataOf("msg" to msg, "uri" to saved.first().first.toString(), "type" to saved.first().second))
        } catch (e: Exception) {
            val msg = friendly(e.message ?: "")
            done(msg, null)
            Result.failure(workDataOf("msg" to msg))
        } finally { dir.deleteRecursively() }
    }

    private fun friendly(e: String) = when {
        listOf("login", "sign in", "cookies", "401", "403").any { e.contains(it, true) } ->
            "This post needs sign-in, or the site blocked the request. Open SmartSaver, sign in and try again."
        e.contains("Unsupported URL", true) -> "This kind of link isn't supported. Share the post or reel itself."
        e.contains("resolve host", true) || e.contains("timed out", true) -> "No connection. Check your internet."
        else -> "Download failed: " + (e.lines().lastOrNull { it.startsWith("ERROR") } ?: e).take(140)
    }

    private fun fetch(link: String, mode: String, dir: File) {
        var url = link
        if ("instagram.com/share" in url) url = open(url).let { it.responseCode; it.url.toString() }
        val code = Regex("""instagram\.com/(?:[^/]+/)?(?:p|reel|reels|tv)/(?!audio)([\w-]+)""").find(url)?.groupValues?.get(1)
        if (code != null && Engine.cookies(applicationContext) != null) instagram(code, mode, dir)
        else if (mode == "photo") photo(url, dir)
        else try { media(url, mode, dir, "%(title).80B [%(id)s]") } catch (e: Exception) {
            val noVideo = listOf("no video", "Unsupported URL", "No video formats").any { e.message.orEmpty().contains(it, true) }
            if (mode == "auto" && noVideo) photo(url, dir) else throw e
        }
    }

    // Signed-in Instagram: every photo and video of a post at the largest size
    private fun instagram(code: String, mode: String, dir: File) {
        val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val pk = code.take(11).fold(java.math.BigInteger.ZERO) { n, ch -> n.shiftLeft(6) + abc.indexOf(ch).toBigInteger() }
        val c = open("https://www.instagram.com/api/v1/media/$pk/info/")
        c.setRequestProperty("Cookie", CookieManager.getInstance().getCookie("https://www.instagram.com"))
        c.setRequestProperty("X-IG-App-ID", "936619743392459")
        check(c.responseCode == 200) { "login required (${c.responseCode})" }
        val item = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONArray("items").getJSONObject(0)
        val list = item.optJSONArray("carousel_media")
        val all = if (list == null) listOf(item) else (0 until list.length()).map { list.getJSONObject(it) }
        val audio = mode == "mp3" || mode == "m4a"
        all.forEachIndexed { i, m ->
            val video = m.optJSONArray("video_versions")
            val name = "instagram_${code}_${i + 1}"
            if (video != null) {
                val v = video.getJSONObject(0).getString("url")
                if (audio) media(v, mode, dir, name) else save(v, File(dir, "$name.mp4"))
            } else if (!audio) save(m.getJSONObject("image_versions2").getJSONArray("candidates").getJSONObject(0).getString("url"), File(dir, "$name.jpg"))
        }
    }

    private fun media(url: String, mode: String, dir: File, name: String) {
        val r = YoutubeDLRequest(url)
        r.addOption("-o", "${dir.absolutePath}/$name.%(ext)s")
        r.addOption("--no-playlist")
        r.addOption("--no-mtime")
        Engine.cookies(applicationContext)?.let { r.addOption("--cookies", it.absolutePath) }
        if (mode == "mp3" || mode == "m4a") { r.addOption("-x"); r.addOption("--audio-format", mode) }
        else {
            val h = mode.toIntOrNull()?.let { "[height<=$it]" } ?: ""
            r.addOption("-f", "bv*$h+ba/b$h/b")
            r.addOption("-S", "res,ext:mp4:m4a")
            r.addOption("--merge-output-format", "mp4")
        }
        YoutubeDL.getInstance().execute(r, id.toString()) { p, _, _ -> setProgressAsync(workDataOf("p" to p.toInt())) }
    }

    private fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply {
        setRequestProperty("User-Agent", "Mozilla/5.0"); connectTimeout = 15000; readTimeout = 30000
    }

    private fun save(u: String, f: File) { open(u).inputStream.use { i -> f.outputStream().use { i.copyTo(it) } } }

    // Direct image link, or the page's preview image (public posts only)
    private fun photo(url: String, dir: File) {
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

    private fun publish(f: File): Pair<Uri, String> {
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
        val (store, folder) = when (type.substringBefore('/')) {
            "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
            "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
            "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
            else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
        }
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/SmartSaver")
        }
        val cr = applicationContext.contentResolver
        val uri = cr.insert(store, v) ?: error("Cannot save file")
        cr.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        return uri to type
    }

    private fun done(msg: String, file: Pair<Uri, String>?) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("done", "Finished", NotificationManager.IMPORTANCE_HIGH))
        val n = NotificationCompat.Builder(applicationContext, "done").setSmallIcon(R.drawable.ic_save)
            .setContentTitle(if (file != null) "Download complete" else "Download failed")
            .setContentText(msg).setStyle(NotificationCompat.BigTextStyle().bigText(msg)).setAutoCancel(true)
        if (file != null) n.setContentIntent(PendingIntent.getActivity(applicationContext, id.hashCode(),
            Intent(Intent.ACTION_VIEW).setDataAndType(file.first, file.second).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            PendingIntent.FLAG_IMMUTABLE))
        nm.notify(id.hashCode() + 1, n.build())
    }

    private fun info(p: Int): ForegroundInfo {
        applicationContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, "dl").setSmallIcon(R.drawable.ic_save)
            .setContentTitle("Downloading").setProgress(100, p, true).setOngoing(true).build()
        return ForegroundInfo(id.hashCode(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }
}
