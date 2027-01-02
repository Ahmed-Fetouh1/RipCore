package app.ripcore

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

private const val DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36"

class DownloadWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val url = inputData.getString("url") ?: return Result.failure()
        val mode = inputData.getString("mode") ?: "auto"
        val dir = File(applicationContext.cacheDir, id.toString()).apply { mkdirs() }
        return try {
            setForeground(info(0))
            Engine.ready(applicationContext)
            try { fetch(url, mode, dir) } catch (e: Exception) {
                val last = applicationContext.getSharedPreferences("s", Context.MODE_PRIVATE).getLong("updated", 0)
                if (isStopped || "instagram.com" in url || "t.me/" in url || friendly(e.message ?: "").startsWith("This post") || System.currentTimeMillis() - last < 3_600_000L) throw e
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
            Report.log(applicationContext, "$url [$mode] ${e.message}")
            val msg = friendly(e.message ?: "")
            done(msg, null)
            Result.failure(workDataOf("msg" to msg))
        } finally { dir.deleteRecursively() }
    }

    private fun friendly(e: String) = when {
        e.startsWith("Telegram") -> e
        listOf("login", "sign in", "cookies", "401", "403").any { e.contains(it, true) } ->
            "This post needs sign-in, or the site blocked the request. Open RipCore, sign in and try again."
        e.contains("Unsupported URL", true) -> "This kind of link isn't supported. Share the post or reel itself."
        e.contains("resolve host", true) || e.contains("timed out", true) -> "No connection. Check your internet."
        else -> "Download failed: " + (e.lines().lastOrNull { it.startsWith("ERROR") } ?: e).take(140)
    }

    private fun find(pattern: String, s: String) = Regex(pattern).find(s)?.groupValues

    private fun fetch(link: String, mode: String, dir: File) {
        var url = link
        if ("instagram.com/share" in url || "facebook.com/share" in url || "fb.watch" in url) url = resolve(url)
        val audio = find("""instagram\.com/reels/audio/(\d+)""", url)
        val highlight = find("""instagram\.com/stories/highlights/(\d+)""", url)
        val story = find("""instagram\.com/stories/([\w.]+)(?:/(\d+))?""", url)
        val code = find("""instagram\.com/(?:[^/]+/)?(?:p|reel|reels|tv)/(?!audio)([\w-]+)""", url)?.get(1)
        val signedIn = Engine.instagramSignedIn()
        if (Regex("""t\.me/(?!(?:c/)?[\w]+/\d+$)""").containsMatchIn(url)) error("Telegram stories and profiles are not supported yet. Public channel post links work.")
        if ((audio != null || highlight != null || story != null) && !signedIn) error("login required")
        if (code != null && "/p/" in url && !signedIn) error("login required")
        when {
            audio != null -> sound(audio[1], mode, dir)
            highlight != null -> reel("highlight:${highlight[1]}", mode, dir)
            story != null && story[2].isNotEmpty() -> items(api("media/${story[2]}/info/"), mode, dir)
            story != null -> reel(api("users/web_profile_info/?username=${story[1]}").getJSONObject("data").getJSONObject("user").getString("id"), mode, dir)
            code != null && signedIn -> {
                val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
                val pk = code.take(11).fold(java.math.BigInteger.ZERO) { n, ch -> n.shiftLeft(6) + abc.indexOf(ch).toBigInteger() }
                try { items(api("media/$pk/info/"), mode, dir) } catch (e: Exception) {
                    // Second route for videos and reels
                    dir.listFiles()?.forEach { it.delete() }
                    try { media(url, mode, dir, "instagram_$code") } catch (_: Exception) { throw e }
                }
            }
            mode == "photo" -> if ("facebook.com" in url) facebookPhotos(url, dir) else photo(url, dir)
            else -> try { media(url, mode, dir, "%(title).80B [%(id)s]") } catch (e: Exception) {
                val noVideo = listOf("no video", "Unsupported URL", "No video formats", "Cannot parse").any { e.message.orEmpty().contains(it, true) }
                if (mode != "auto" || !noVideo || code != null) throw e
                if ("facebook.com" in url) facebookPhotos(url, dir) else photo(url, dir)
            }
        }
    }

    private fun resolve(u: String) = open(u).let { it.responseCode; it.url.toString() }

    private fun api(path: String, body: String? = null): JSONObject {
        val cookie = CookieManager.getInstance().getCookie("https://www.instagram.com") ?: error("login required")
        val c = open("https://i.instagram.com/api/v1/$path")
        c.instanceFollowRedirects = false
        mapOf("User-Agent" to DESKTOP, "Cookie" to cookie, "Accept" to "*/*", "X-IG-App-ID" to "936619743392459",
            "X-ASBD-ID" to "198387", "X-IG-WWW-Claim" to "0", "Origin" to "https://www.instagram.com",
            "X-CSRFToken" to (find("""csrftoken=([^;]+)""", cookie)?.get(1) ?: "")
        ).forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        check(status == 200 && text.startsWith("{")) { "Instagram sign in refused ($status) ${path.substringBefore('?')} ${text.take(150)}" }
        return JSONObject(text)
    }

    private fun reel(id: String, mode: String, dir: File) =
        items(api("feed/reels_media/?reel_ids=$id").getJSONObject("reels").getJSONObject(id), mode, dir)

    private fun items(json: JSONObject, mode: String, dir: File) {
        val top = json.getJSONArray("items")
        val all = (0 until top.length()).flatMap { i ->
            val item = top.getJSONObject(i)
            val more = item.optJSONArray("carousel_media")
            if (more == null) listOf(item) else (0 until more.length()).map { more.getJSONObject(it) }
        }
        val audio = mode == "mp3" || mode == "m4a"
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val tasks = mutableListOf<java.util.concurrent.Future<*>>()
        all.forEachIndexed { i, m ->
            val video = m.optJSONArray("video_versions")
            val name = "instagram_${m.optString("pk")}_${i + 1}"
            if (video != null) {
                val v = video.getJSONObject(0).getString("url")
                if (audio) media(v, mode, dir, name) else tasks.add(pool.submit { save(v, File(dir, "$name.mp4")) })
            } else if (!audio) {
                val u = m.getJSONObject("image_versions2").getJSONArray("candidates").getJSONObject(0).getString("url")
                tasks.add(pool.submit { save(u, File(dir, "$name.jpg")) })
            }
        }
        try { tasks.forEach { it.get() } } finally { pool.shutdown() }
    }

    private fun sound(id: String, mode: String, dir: File) {
        val meta = api("clips/music/", "audio_cluster_id=$id&original_sound_audio_asset_id=$id&tab_type=clips&max_id=").getJSONObject("metadata")
        val info = meta.optJSONObject("original_sound_info") ?: meta.optJSONObject("music_info")?.optJSONObject("music_asset_info")
        val u = info?.optString("progressive_download_url").orEmpty()
        check(u.startsWith("http")) { "Instagram does not provide a file for this sound" }
        if (mode == "mp3") media(u, mode, dir, "sound_$id") else save(u, File(dir, "sound_$id.m4a"))
    }

    private fun facebookPhotos(url: String, dir: File) {
        val c = open(url)
        c.setRequestProperty("User-Agent", DESKTOP)
        c.setRequestProperty("Accept", "text/html")
        c.setRequestProperty("Sec-Fetch-Mode", "navigate")
        CookieManager.getInstance().getCookie("https://www.facebook.com")?.let { c.setRequestProperty("Cookie", it) }
        val html = c.inputStream.bufferedReader().use { it.readText() }
        val start = html.indexOf("all_subattachments")
        val part = if (start < 0) html else html.substring(start, minOf(html.length, start + 300_000))
        var found = Regex(""""(?:viewer_image|photo_image)":\{[^{}]*?"uri":"([^"]+)"""").findAll(part)
            .map { it.groupValues[1].replace("\\/", "/").replace("\\u0025", "%").replace("\\u0026", "&") }
            .distinctBy { it.substringBefore('?').substringAfterLast('/') }.toList()
        if (start < 0) found = found.take(1)
        if (found.isEmpty()) return photo(url, dir)
        found.forEachIndexed { i, u -> save(u, File(dir, "facebook_${System.currentTimeMillis()}_${i + 1}.jpg")) }
    }

    private fun media(url: String, mode: String, dir: File, name: String) {
        val r = YoutubeDLRequest(url)
        r.addOption("-o", "${dir.absolutePath}/$name.%(ext)s")
        r.addOption("--no-playlist")
        r.addOption("--no-mtime")
        r.addOption("--concurrent-fragments", "8")
        r.addOption("--downloader", "libaria2c.so")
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

    private fun save(u: String, f: File) { open(u).inputStream.use { i -> f.outputStream().use { i.copyTo(it, 262_144) } } }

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
        c.inputStream.use { i -> File(dir, "photo_${System.currentTimeMillis()}.$ext").outputStream().use { i.copyTo(it, 262_144) } }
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
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/RipCore")
        }
        val cr = applicationContext.contentResolver
        val uri = cr.insert(store, v) ?: error("Cannot save file")
        cr.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        return uri to type
    }

    private fun done(msg: String, file: Pair<Uri, String>?) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("done2", "Finished", NotificationManager.IMPORTANCE_HIGH).apply { setShowBadge(false) })
        val n = NotificationCompat.Builder(applicationContext, "done2").setSmallIcon(R.drawable.ic_save)
            .setContentTitle(if (file != null) "Download complete" else "Download failed")
            .setContentText(msg).setStyle(NotificationCompat.BigTextStyle().bigText(msg)).setAutoCancel(true)
        if (file != null) n.setContentIntent(PendingIntent.getActivity(applicationContext, id.hashCode(),
            Intent(Intent.ACTION_VIEW).setDataAndType(file.first, file.second).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            PendingIntent.FLAG_IMMUTABLE))
        nm.notify(id.hashCode() + 1, n.build())
    }

    private fun info(p: Int): ForegroundInfo {
        applicationContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl2", "Downloads", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val n = NotificationCompat.Builder(applicationContext, "dl2").setSmallIcon(R.drawable.ic_save)
            .setContentTitle("Downloading").setProgress(100, p, true).setOngoing(true).build()
        return ForegroundInfo(id.hashCode(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }
}
