package app.smartsaver

import android.content.Context
import android.os.Build
import java.io.File
import java.util.Date

// Local error log. Nothing leaves the phone unless the user shares it.
object Report {
    private fun file(c: Context) = File(c.filesDir, "log.txt")
    @Synchronized fun log(c: Context, text: String) {
        val clean = text.replace(Regex("""(https?://[^\s?]+)\?\S*"""), "$1").take(1500)
        val old = if (file(c).exists()) file(c).readText() else ""
        file(c).writeText((old + "\n[${Date()}] $clean\n").takeLast(12000))
    }
    fun text(c: Context) = "RipCore ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MODEL}\n" +
        if (file(c).exists()) file(c).readText() else "No errors recorded."
}
