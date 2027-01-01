package app.smartsaver

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient

// Sign in on the site's own page; the session cookie stays on this phone. Press back when done.
class LoginActivity : Activity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val web = WebView(this).apply {
            fitsSystemWindows = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl(intent.getStringExtra("url")!!)
        }
        setContentView(web)
    }

    override fun onPause() { super.onPause(); CookieManager.getInstance().flush() }
}
