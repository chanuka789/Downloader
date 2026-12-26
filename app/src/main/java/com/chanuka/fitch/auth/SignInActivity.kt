package com.chanuka.fitch.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.Session
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.engine.social.Facebook
import com.chanuka.fitch.engine.social.Instagram
import com.chanuka.fitch.engine.social.SocialHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shows the official Instagram or Facebook sign-in page. You type your password on their page;
 * Fitch never reads or saves it. When sign-in finishes, Fitch keeps only the session cookies,
 * encrypted, and clears everything the in-app browser stored.
 */
class SignInActivity : ComponentActivity() {
    private lateinit var site: Site
    private lateinit var web: WebView
    private var saved = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No screenshots, and a blank card in recent apps.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        site = Site.valueOf(intent.getStringExtra(SITE) ?: Site.INSTAGRAM.name)
        clearBrowser()

        web = WebView(this)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        setContentView(FrameLayout(this).apply {
            addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 12))
        })
        web.settings.apply {
            javaScriptEnabled = true          // Instagram's and Facebook's pages need it.
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            safeBrowsingEnabled = true
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                // Stay on Instagram / Facebook pages only, over HTTPS.
                return !(url.scheme == "https" && allowed(url.host ?: ""))
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { bar.visibility = android.view.View.VISIBLE }

            override fun onPageFinished(view: WebView, url: String) {
                bar.visibility = android.view.View.GONE
                checkSignedIn()
            }
        }
        web.loadUrl(if (site == Site.INSTAGRAM) "https://www.instagram.com/accounts/login/" else "https://m.facebook.com/login/")
    }

    private fun allowed(host: String): Boolean {
        val h = host.lowercase()
        return listOf("instagram.com", "facebook.com", "fb.com", "meta.com", "fbcdn.net", "cdninstagram.com", "messenger.com")
            .any { h == it || h.endsWith(".$it") }
    }

    private fun checkSignedIn() {
        if (saved) return
        val cm = CookieManager.getInstance()
        val cookies = if (site == Site.INSTAGRAM) cm.getCookie("https://www.instagram.com") else cm.getCookie("https://www.facebook.com")
        val ok = cookies != null && if (site == Site.INSTAGRAM) "sessionid=" in cookies else "c_user=" in cookies && "xs=" in cookies
        if (!ok) return
        saved = true
        val ua = web.settings.userAgentString
        val repo = Repo.get(this)
        lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) {
                val http = SocialHttp(site, cookies, ua)
                if (site == Site.INSTAGRAM) Instagram(http).whoAmI() else Facebook(http).whoAmI()
            }
            repo.sessions.save(site, Session(cookies!!, ua, name))
            repo.accounts.signedIn(site)
            clearBrowser()
            setResult(Activity.RESULT_OK)
            finish()
        }
    }

    /** Removes every cookie, cache and page storage of the in-app browser. */
    private fun clearBrowser() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        if (::web.isInitialized) { web.clearCache(true); web.clearHistory(); web.clearFormData() }
    }

    override fun onDestroy() {
        if (!saved) clearBrowser()
        if (::web.isInitialized) { web.stopLoading(); web.destroy() }
        super.onDestroy()
    }

    companion object {
        private const val SITE = "site"
        fun intent(context: Context, site: Site) = Intent(context, SignInActivity::class.java).putExtra(SITE, site.name)
    }
}
