package app.ripcore

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.UUID

// Small floating panel used by the control center tile and the share menu
class SheetActivity : ComponentActivity() {
    private var link by mutableStateOf<String?>(null)
    private var job by mutableStateOf<UUID?>(null)
    private var read = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (intent.action == Intent.ACTION_SEND) { read = true; accept(intent.getStringExtra(Intent.EXTRA_TEXT)) }
        setContent { SaverTheme { Sheet() } }
    }

    // The clipboard is readable only after the window gets focus
    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has && !read) {
            read = true
            accept(getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString())
        }
    }

    private fun accept(text: String?) {
        link = findLink(text)
        val l = link ?: return
        if (getSharedPreferences("s", MODE_PRIVATE).getBoolean("auto", false)) job = startDownload(this, l, "auto")
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Sheet() {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable { finish() }, Alignment.BottomCenter) {
            Surface(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).clickable {}, RoundedCornerShape(28.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val l = link
                    val id = job
                    if (l != null && "instagram.com" in l && !Engine.instagramSignedIn()) {
                        Text("Instagram is not connected. Stories, sounds and photo posts need sign-in.")
                        Button({
                            startActivity(Intent(this@SheetActivity, LoginActivity::class.java).putExtra("url", "https://www.instagram.com/accounts/login/"))
                            finish()
                        }) { Text("Sign in to Instagram") }
                    }
                    if (l == null) Text("Copy a link first, then tap RipCore again.")
                    else if (id == null) {
                        val kind = when {
                            "/stories/" in l -> "Story"
                            "/audio/" in l -> "Audio"
                            "/reel" in l || "/shorts/" in l -> "Reel"
                            "youtu" in l || "/watch" in l || "/videos/" in l -> "Video"
                            "/p/" in l -> "Post"
                            else -> "Link"
                        }
                        Text("$kind found", style = MaterialTheme.typography.titleLarge)
                        Text(l, maxLines = 1)
                        Button({ job = startDownload(this@SheetActivity, l, "auto") }, Modifier.fillMaxWidth().height(52.dp)) { Text("Download") }
                        val chosen = getSharedPreferences("s", MODE_PRIVATE).getStringSet("panel", defaultPanel) ?: defaultPanel
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            panelModes.filter { it.first in chosen }.forEach { (m, name) ->
                                OutlinedButton({ job = startDownload(this@SheetActivity, l, m) }) { Text(name) }
                            }
                        }
                    } else {
                        Progress(id)
                        TextButton({
                            WorkManager.getInstance(this@SheetActivity).cancelWorkById(id)
                            com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(id.toString())
                            job = null
                        }) { Text("Other quality or sound only") }
                    }
                }
            }
        }
    }

    @Composable
    private fun Progress(id: UUID) {
        val info: WorkInfo? by remember(id) { WorkManager.getInstance(this).getWorkInfoByIdFlow(id) }.collectAsState(initial = null)
        val j = info
        if (j == null || !j.state.isFinished) {
            val p = j?.progress?.getInt("p", 0) ?: 0
            Text(if (p > 0) "Downloading $p%" else "Preparing… the first time takes longer")
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({ finish() }) { Text("Hide and keep downloading") }
        } else {
            val uri = j.outputData.getString("uri")
            Text((if (uri != null) "✅ " else "⚠️ ") + (j.outputData.getString("msg") ?: "Cancelled"), style = MaterialTheme.typography.titleMedium)
            if (uri != null) Button({
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), j.outputData.getString("type"))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                finish()
            }) { Text("Open") }
            TextButton({ finish() }) { Text("Close") }
        }
    }
}
