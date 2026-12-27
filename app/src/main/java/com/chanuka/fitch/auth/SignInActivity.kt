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
        // A bar at the top that says what went wrong, instead of a blank page.
        problem = android.widget.TextView(this).apply {
            setBackgroundColor(0xFFFBEFD0.toInt()); setTextColor(0xFF8A5A12.toInt()); textSize = 14f
            setPadding(36, 28, 36, 28); visibility = android.view.View.GONE
            setOnClickListener {
                visibility = android.view.View.GONE
                if (passkeyBlocked) { passkeyBlocked = false; clearBrowser(); web.loadUrl(if (site == Site.INSTAGRAM) "https://www.instagram.com/accounts/login/" else "https://m.facebook.com/login/") }
                else web.reload()
            }
            setOnLongClickListener {
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Fitch sign-in log", pageLog.joinToString("\n")))
                android.widget.Toast.makeText(this@SignInActivity, "Page log copied. Paste it in your message.", android.widget.Toast.LENGTH_LONG).show()
                true
            }
        }
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 12))
            addView(problem, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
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
            // Look like the phone's normal browser: some sites treat in-app browsers ("; wv") differently.
            userAgentString = SignInUa.browserLike(userAgentString)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        log("Web engine: " + (runCatching { WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" } }.getOrNull() ?: "unknown") +
            ", early script: " + androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
        web.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.message().contains("Refused to frame 'https://accounts.meta.com")) runOnUiThread { passkeyHelp() }
                if (m.messageLevel() != android.webkit.ConsoleMessage.MessageLevel.LOG || m.message().startsWith("[fitch]"))
                    log("${m.messageLevel()}: ${m.message().take(160)} (${SignInUa.safeUrl(m.sourceId())}:${m.lineNumber()})")
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (!(url.scheme == "https" && allowed(url.host ?: ""))) log("Blocked opening: ${url.scheme}://${url.host ?: ""}")
                // Stay on Instagram / Facebook pages only, over HTTPS.
                return !(url.scheme == "https" && allowed(url.host ?: ""))
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                bar.visibility = android.view.View.VISIBLE
                if (noPasskeysLate) view.evaluateJavascript(SignInUa.NO_PASSKEYS, null)
            }

            override fun onPageCommitVisible(view: WebView, url: String) { view.evaluateJavascript(SignInUa.NO_PASSKEYS, null) }

            override fun onPageFinished(view: WebView, url: String) {
                log("Page: ${SignInUa.safeUrl(url)}")
                view.evaluateJavascript(SignInUa.NO_PASSKEYS, null)
                bar.visibility = android.view.View.GONE
                checkSignedIn()
            }

            // Instagram and Facebook often finish signing in without loading a new page.
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { checkSignedIn() }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                log("Load failed: ${SignInUa.safeUrl(request.url.toString())} - ${error.description}")
                if (SignInUa.isPasskeyStep(request.url.toString())) passkeyHelp()
                if (request.isForMainFrame) show("The page didn't load (${error.description}). Check your internet, then tap here to try again.")
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                log("HTTP ${response.statusCode}: ${SignInUa.safeUrl(request.url.toString())}")
                if (request.isForMainFrame && response.statusCode >= 400) show("${site.label} answered with error ${response.statusCode}. Tap here to try again.")
            }

            override fun onReceivedSslError(view: WebView, handler: android.webkit.SslErrorHandler, error: android.net.http.SslError) {
                // Never sign in over a connection that isn't safe.
                handler.cancel()
                show("This connection isn't secure, so Fitch stopped it. Check the phone's date and time, and avoid public Wi-Fi.")
            }
        }
        // No passkeys here: an in-app browser can't use them (and on phones without Google services
        // they can't work at all), so Instagram and Facebook would stop at "confirm that it's you".
        // Hiding passkey support makes them show the normal password sign-in instead.
        val origins = setOf("https://*.instagram.com", "https://instagram.com", "https://*.facebook.com", "https://facebook.com", "https://*.meta.com", "https://meta.com")
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, SignInUa.NO_PASSKEYS, origins)
        } else noPasskeysLate = true
        // Also check every second while this screen is open.
        poll = object : Runnable {
            override fun run() {
                checkSignedIn()
                if (saved) return
                web.evaluateJavascript(SignInUa.NO_PASSKEYS, null)
                // Same page for 15 seconds while loading: offer a reload.
                val now = web.url
                if (now != lastUrl) { lastUrl = now; sameSince = System.currentTimeMillis() }
                else if (web.progress < 100 && System.currentTimeMillis() - sameSince > 15_000 && problem.visibility != android.view.View.VISIBLE && !passkeyBlocked) {
                    show("Stuck on this page? Tap here to reload it. Long-press to copy a page log.")
                }
                web.postDelayed(this, 1000)
            }
        }
        web.postDelayed(poll!!, 1000)
        web.loadUrl(if (site == Site.INSTAGRAM) "https://www.instagram.com/accounts/login/" else "https://m.facebook.com/login/")
    }

    private lateinit var problem: android.widget.TextView
    private var poll: Runnable? = null
    private var noPasskeysLate = false
    private var lastUrl: String? = null
    /** What happened on the sign-in pages (no passwords or cookies; addresses without their codes). */
    private val pageLog = ArrayDeque<String>()
    private fun log(line: String) { if (pageLog.size >= 60) pageLog.removeFirst(); pageLog.addLast(line) }
    private var sameSince = System.currentTimeMillis()

    /** Instagram wants a passkey as the second step, which this phone's web engine can't open. */
    private fun passkeyHelp() {
        passkeyBlocked = true
        show("${site.label} is asking for your passkey as the second sign-in step, and this phone's browser can't open passkeys. " +
            "On another phone: Instagram → Accounts Center → Password and security → Two-factor authentication → choose SMS, WhatsApp or an " +
            "authentication app, and remove the passkey from there. Then tap here to sign in again.")
    }

    private var passkeyBlocked = false

    private fun show(text: String) { problem.text = text; problem.visibility = android.view.View.VISIBLE }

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
        if (::web.isInitialized) { poll?.let { web.removeCallbacks(it) }; web.stopLoading(); web.destroy() }
        super.onDestroy()
    }

    companion object {
        private const val SITE = "site"
        fun intent(context: Context, site: Site) = Intent(context, SignInActivity::class.java).putExtra(SITE, site.name)
    }
}

/** The in-app browser's name, made to look like the phone's normal Chrome-based browser. */
object SignInUa {
    fun isPasskeyStep(url: String): Boolean = url.contains("accounts.meta.com/passkey") || url.contains("/passkey/iframe/")

    /** An address without its query or fragment, so no codes or tokens end up in the log. */
    fun safeUrl(u: String?): String = (u ?: "").substringBefore('?').substringBefore('#').take(120)

    /** Runs before the page's own scripts: the page sees no passkey (WebAuthn) support. */
    const val NO_PASSKEYS = """(function(){if(window.__fitchNoPk)return;window.__fitchNoPk=true;console.log('[fitch] passkey fix on '+location.host+(window.PublicKeyCredential?'':' (no passkey support in this engine)'));
var no=function(){console.log('[fitch] passkey request answered: not available');return Promise.reject(new DOMException('The operation either timed out or was not allowed.','NotAllowedError'));};
var f=function(){return Promise.resolve(false);};
try{var P=window.PublicKeyCredential;if(P){P.isUserVerifyingPlatformAuthenticatorAvailable=f;P.isConditionalMediationAvailable=f;if(P.getClientCapabilities)P.getClientCapabilities=function(){return Promise.resolve({});};}}catch(e){}
try{var c=navigator.credentials;if(c){var g=c.get.bind(c),k=c.create.bind(c);
Object.defineProperty(c,'get',{configurable:true,value:function(o){return (o&&o.publicKey)?no():g(o);}});
Object.defineProperty(c,'create',{configurable:true,value:function(o){return (o&&o.publicKey)?no():k(o);}});}}catch(e){}})();"""

    fun browserLike(ua: String): String = ua.replace("; wv)", ")").replace(Regex("""Version/\d+(\.\d+)*\s"""), "")
}
