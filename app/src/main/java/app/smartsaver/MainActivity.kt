package app.smartsaver

import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.*
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL

private val modes = listOf("best" to "Best", "1080" to "1080p", "720" to "720p", "480" to "480p",
    "mp3" to "MP3", "m4a" to "M4A", "photo" to "Photo")

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf("")
    private var wantPaste = false
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        if (state == null) handle(intent)
        setContent {
            val dark = isSystemInDarkTheme()
            val ctx = LocalContext.current
            val colors = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colors) { Surface(Modifier.fillMaxSize()) { Screen() } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(i: Intent) {
        if (i.getBooleanExtra("paste", false)) wantPaste = true
        if (i.action == Intent.ACTION_SEND) accept(i.getStringExtra(Intent.EXTRA_TEXT), false)
    }

    // Android only allows reading the clipboard once the window has focus
    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has && wantPaste) { wantPaste = false; paste(false) }
    }

    private fun paste(manual: Boolean) = accept(
        getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString(), manual)

    private fun accept(text: String?, manual: Boolean) {
        val found = Regex("""https?://\S+""").find(text ?: "")?.value
        if (found == null) { toast("No link found. Copy a link first."); return }
        link = found
        if (!manual && prefs.getBoolean("auto", false)) download(prefs.getString("mode", "best")!!)
    }

    private fun download(mode: String) {
        if (!link.startsWith("http")) { toast("Paste a link first"); return }
        WorkManager.getInstance(this).enqueue(OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf("url" to link.trim(), "mode" to mode)).addTag("dl").build())
        toast("Download started")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Screen() {
        var mode by remember { mutableStateOf(prefs.getString("mode", "best")!!) }
        var auto by remember { mutableStateOf(prefs.getBoolean("auto", false)) }
        val scope = rememberCoroutineScope()
        val jobs by remember { WorkManager.getInstance(this).getWorkInfosByTagFlow("dl") }.collectAsState(emptyList())
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("SmartSaver", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), label = { Text("Link") }, maxLines = 3)
            FilledTonalButton({ paste(true) }, Modifier.fillMaxWidth()) { Text("Paste link") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEach { (key, name) ->
                    FilterChip(mode == key, { mode = key; prefs.edit().putString("mode", key).apply() }, { Text(name) })
                }
            }
            Button({ download(mode) }, Modifier.fillMaxWidth().height(56.dp)) { Text("Download") }
            jobs.forEach { j ->
                if (!j.state.isFinished) {
                    LinearProgressIndicator({ j.progress.getInt("p", 0) / 100f }, Modifier.fillMaxWidth())
                    TextButton({
                        YoutubeDL.getInstance().destroyProcessById(j.id.toString())
                        WorkManager.getInstance(this@MainActivity).cancelWorkById(j.id)
                    }) { Text("Cancel") }
                } else j.outputData.getString("msg")?.let { Text(it) }
            }
            HorizontalDivider()
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Row {
                Text("Download shared and tile links right away", Modifier.weight(1f))
                Switch(auto, { auto = it; prefs.edit().putBoolean("auto", it).apply() })
            }
            OutlinedButton({ scope.launch {
                toast("Updating download engine…")
                val ok = withContext(Dispatchers.IO) { runCatching {
                    initEngine(this@MainActivity)
                    YoutubeDL.getInstance().updateYoutubeDL(this@MainActivity, YoutubeDL.UpdateChannel.STABLE)
                }.isSuccess }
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
        }.getOrNull() } ?: return toast("Could not check for updates")
        if (latest.getString("tag_name").removePrefix("v") == BuildConfig.VERSION_NAME) toast("You have the latest version")
        else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(latest.getString("html_url"))))
    }
}
