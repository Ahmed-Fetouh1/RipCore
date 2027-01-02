package app.ripcore

import android.content.Context
import android.webkit.CookieManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.work.*
import com.yausername.ffmpeg.FFmpeg
import com.yausername.aria2c.Aria2c
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File

object Engine {
    private val updating = Any()

    fun instagramSignedIn() = CookieManager.getInstance().getCookie("https://www.instagram.com")?.contains("sessionid=") == true

    @Synchronized private fun init(app: Context) {
        YoutubeDL.getInstance().init(app)
        FFmpeg.getInstance().init(app)
        Aria2c.getInstance().init(app)
    }

    // Downloads wait for an update only the first time or after a failure
    fun ready(c: Context, force: Boolean = false, daily: Boolean = false) {
        val app = c.applicationContext
        init(app)
        val p = app.getSharedPreferences("s", Context.MODE_PRIVATE)
        val age = System.currentTimeMillis() - p.getLong("updated", 0)
        if (force || p.getLong("updated", 0) == 0L || (daily && age > 86_400_000L)) synchronized(updating) {
            runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.NIGHTLY)
                p.edit().putLong("updated", System.currentTimeMillis()).apply()
            }
        }
    }

    // The in-app sign-in cookies, in the format yt-dlp reads
    fun cookies(c: Context): File? {
        val lines = listOf("instagram.com", "facebook.com").flatMap { d ->
            CookieManager.getInstance().getCookie("https://www.$d")?.split(";")?.mapNotNull {
                val k = it.substringBefore('=').trim()
                if (k.isEmpty()) null else ".$d\tTRUE\t/\tTRUE\t2147483647\t$k\t${it.substringAfter('=')}"
            } ?: emptyList()
        }
        if (lines.isEmpty()) return null
        return File(c.filesDir, "cookies.txt").apply { writeText("# Netscape HTTP Cookie File\n" + lines.joinToString("\n") + "\n") }
    }
}

fun startDownload(c: Context, url: String, mode: String): java.util.UUID {
    val r = OneTimeWorkRequestBuilder<DownloadWorker>()
        .setInputData(workDataOf("url" to url, "mode" to mode)).addTag("dl").build()
    WorkManager.getInstance(c).enqueue(r)
    return r.id
}

val panelModes = listOf("1080" to "1080p", "720" to "720p", "480" to "480p", "mp3" to "Sound MP3", "m4a" to "Sound M4A")
val defaultPanel = setOf("720", "480", "mp3")

fun findLink(s: String?) = Regex("""https?://\S+""").find(s ?: "")?.value

@Composable
fun SaverTheme(content: @Composable () -> Unit) {
    val blue = Color(0xFF2F6BFF); val mint = Color(0xFF19C7A0)
    MaterialTheme(
        if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF8AAEFF), secondary = mint, background = Color(0xFF0E1526), surface = Color(0xFF0E1526))
        else lightColorScheme(primary = blue, secondary = mint, background = Color(0xFFF5F8FF), surface = Color(0xFFF5F8FF)),
        content = content
    )
}
