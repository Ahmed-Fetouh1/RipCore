package app.ripcore

import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.app.NotificationManager
import android.provider.MediaStore
import android.provider.Settings
import kotlin.concurrent.thread
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.work.*
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL

private val modes = listOf("auto" to "Auto", "1080" to "1080p", "720" to "720p", "480" to "480p",
    "mp3" to "MP3", "m4a" to "M4A", "photo" to "Photo")

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf("")
    private var connected by mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        thread { runCatching { Engine.ready(this, daily = true) } }
        setContent { SaverTheme { Surface(Modifier.fillMaxSize()) { Screen() } } }
    }

    // Opening the app clears notifications, the icon badge and finished entries
    override fun onResume() {
        super.onResume()
        connected = Engine.instagramSignedIn()
        getSystemService(NotificationManager::class.java).cancelAll()
        WorkManager.getInstance(this).pruneWork()
    }

    private fun web(u: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
    private fun enc(s: String) = Uri.encode(s)
    private val repo get() = BuildConfig.REPO.ifEmpty { "Ahmed-Fetouh1/RipCore" }

    private fun exportReport() {
        val text = Report.text(this)
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "ripcore-report.txt")
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
        }
        contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)?.let { u -> contentResolver.openOutputStream(u)?.use { it.write(text.toByteArray()) } }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send report"))
    }

    private fun paste() {
        val found = findLink(getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString())
        if (found == null) toast("Copy a link first") else link = found
    }

    private fun download(mode: String) {
        val l = findLink(link) ?: return toast("Paste a link first")
        startDownload(this, l, mode)
        toast("Download started")
    }

    private fun signIn(url: String) = startActivity(Intent(this, LoginActivity::class.java).putExtra("url", url))

    private fun toast(s: String) { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Screen() {
        var mode by remember { mutableStateOf("auto") }
        var auto by remember { mutableStateOf(prefs.getBoolean("auto", false)) }
        val scope = rememberCoroutineScope()
        val jobs by remember { WorkManager.getInstance(this).getWorkInfosByTagFlow("dl") }.collectAsState(emptyList())
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("RipCore", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), label = { Text("Link") }, maxLines = 3)
            FilledTonalButton({ paste() }, Modifier.fillMaxWidth()) { Text("Paste link") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEach { (key, name) ->
                    FilterChip(mode == key, { mode = key }, { Text(name) })
                }
            }
            Button({ download(mode) }, Modifier.fillMaxWidth().height(56.dp)) { Text("Download") }
            jobs.filter { !it.state.isFinished }.forEach { j ->
                LinearProgressIndicator({ j.progress.getInt("p", 0) / 100f }, Modifier.fillMaxWidth())
                TextButton({
                    YoutubeDL.getInstance().destroyProcessById(j.id.toString())
                    WorkManager.getInstance(this@MainActivity).cancelWorkById(j.id)
                }) { Text("Cancel") }
            }
            HorizontalDivider()
            Text(if (connected) "✅ Instagram connected" else "⚠️ Instagram not connected. Sign in to get stories, sounds and all photos.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ signIn("https://www.instagram.com/accounts/login/") }) { Text("Instagram") }
                OutlinedButton({ signIn("https://m.facebook.com/login/") }) { Text("Facebook") }
            }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Row {
                Text("Start best quality as soon as the panel opens", Modifier.weight(1f))
                Switch(auto, { auto = it; prefs.edit().putBoolean("auto", it).apply() })
            }
            var panel by remember { mutableStateOf(prefs.getStringSet("panel", defaultPanel) ?: defaultPanel) }
            Text("Buttons in the quick panel")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                panelModes.forEach { (key, name) ->
                    FilterChip(key in panel, {
                        panel = if (key in panel) panel - key else panel + key
                        prefs.edit().putStringSet("panel", panel).apply()
                    }, { Text(name) })
                }
            }
            OutlinedButton({ scope.launch {
                toast("Updating download engine…")
                val ok = withContext(Dispatchers.IO) { runCatching { Engine.ready(this@MainActivity, true) }.isSuccess }
                toast(if (ok) "Engine is up to date" else "Engine update failed")
            } }) { Text("Update download engine") }
            OutlinedButton({ scope.launch { checkApp() } }) { Text("Check for app update") }
            HorizontalDivider()
            Text("Help and ideas", style = MaterialTheme.typography.titleLarge)
            OutlinedButton({ exportReport() }) { Text("Export problem report") }
            OutlinedButton({ web("https://github.com/$repo/issues/new?title=Problem&body=" + enc(Report.text(this@MainActivity).takeLast(3000))) }) { Text("Report a problem on GitHub") }
            OutlinedButton({ web("https://github.com/$repo/issues/new?labels=enhancement&title=" + enc("Idea: ") + "&body=" + enc("What should RipCore do?\n\n")) }) { Text("💡 Suggest a feature") }
            HorizontalDivider()
            Text("Developed by Ahmed Fetouh · BatMan.EG", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Instagram" to "https://www.instagram.com/core.f80/", "LinkedIn" to "https://www.linkedin.com/in/ahmed-fetouh/",
                    "GitHub" to "https://github.com/Ahmed-Fetouh1").forEach { (n, u) -> FilledTonalButton({ web(u) }) { Text(n) } }
            }
            Text("Version ${BuildConfig.VERSION_NAME}")
        }
    }

    private suspend fun checkApp() {
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Allow RipCore to install updates, then tap again")
            return startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }
        toast("Checking for updates…")
        val result = withContext(Dispatchers.IO) { runCatching {
            val j = JSONObject(URL("https://api.github.com/repos/$repo/releases/latest").readText())
            if (!newer(j.getString("tag_name").removePrefix("v"), BuildConfig.VERSION_NAME)) return@runCatching null
            val assets = j.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.first { it.getString("name").endsWith(".apk") }
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "RipCore-update.apk")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
            }
            val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            contentResolver.openOutputStream(u)!!.use { o -> URL(apk.getString("browser_download_url")).openStream().use { it.copyTo(o) } }
            u
        } }
        if (result.isFailure) { Report.log(this, "Update: ${result.exceptionOrNull()}"); return toast("Update failed. Is there a published release?") }
        val u = result.getOrNull() ?: return toast("You have the latest version")
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
