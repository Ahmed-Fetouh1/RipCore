package app.smartsaver

import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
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
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        setContent { SaverTheme { Surface(Modifier.fillMaxSize()) { Screen() } } }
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
            Text("SmartSaver", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), label = { Text("Link") }, maxLines = 3)
            FilledTonalButton({ paste() }, Modifier.fillMaxWidth()) { Text("Paste link") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEach { (key, name) ->
                    FilterChip(mode == key, { mode = key }, { Text(name) })
                }
            }
            Button({ download(mode) }, Modifier.fillMaxWidth().height(56.dp)) { Text("Download") }
            jobs.takeLast(5).forEach { j ->
                if (!j.state.isFinished) {
                    LinearProgressIndicator({ j.progress.getInt("p", 0) / 100f }, Modifier.fillMaxWidth())
                    TextButton({
                        YoutubeDL.getInstance().destroyProcessById(j.id.toString())
                        WorkManager.getInstance(this@MainActivity).cancelWorkById(j.id)
                    }) { Text("Cancel") }
                } else j.outputData.getString("msg")?.let { Text(it) }
            }
            HorizontalDivider()
            Text("Sign in (needed for most Instagram posts)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ signIn("https://www.instagram.com/accounts/login/") }) { Text("Instagram") }
                OutlinedButton({ signIn("https://m.facebook.com/login/") }) { Text("Facebook") }
            }
            TextButton({ WorkManager.getInstance(this@MainActivity).pruneWork() }) { Text("Clear download list") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Row {
                Text("Download shared and tile links right away", Modifier.weight(1f))
                Switch(auto, { auto = it; prefs.edit().putBoolean("auto", it).apply() })
            }
            OutlinedButton({ scope.launch {
                toast("Updating download engine…")
                val ok = withContext(Dispatchers.IO) { runCatching { Engine.ready(this@MainActivity, true) }.isSuccess }
                toast(if (ok) "Engine is up to date" else "Engine update failed")
            } }) { Text("Update download engine") }
            OutlinedButton({ scope.launch { checkApp() } }) { Text("Check for app update") }
            Text("Version ${BuildConfig.VERSION_NAME}")
        }
    }

    private suspend fun checkApp() {
        if (BuildConfig.REPO.isEmpty()) return toast("This build has no GitHub project set")
        val latest = withContext(Dispatchers.IO) { runCatching {
            JSONObject(URL("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest").readText())
        }.getOrNull() } ?: return toast("No published release found yet")
        if (latest.getString("tag_name").removePrefix("v") == BuildConfig.VERSION_NAME) toast("You have the latest version")
        else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(latest.getString("html_url"))))
    }
}
