// systemUiVisibility je zastaralé až od Androidu 11, na Androidu 6 jiná možnost není.
@file:Suppress("DEPRECATION")

package com.example.geckobrowser

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.util.Base64
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.Toast
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

class MainActivity : Activity() {

    private lateinit var topBar: View
    private lateinit var address: EditText
    private lateinit var backButton: ImageButton
    private lateinit var forwardButton: ImageButton
    private lateinit var reloadButton: ImageButton
    private lateinit var progress: ProgressBar
    private lateinit var geckoView: GeckoView

    private val session = GeckoSession()

    private var currentUrl = ""
    private var savedState: GeckoSession.SessionState? = null
    private var canGoBack = false
    private var canGoForward = false
    private var isLoading = false
    private var isStarted = false
    private var isFullScreen = false
    private var normalUiVisibility = 0

    // ---------- Životní cyklus ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        topBar = findViewById(R.id.top_bar)
        address = findViewById(R.id.address)
        backButton = findViewById(R.id.button_back)
        forwardButton = findViewById(R.id.button_forward)
        reloadButton = findViewById(R.id.button_reload)
        progress = findViewById(R.id.progress)
        geckoView = findViewById(R.id.gecko_view)

        setUpToolbar()

        session.navigationDelegate = navigationDelegate
        session.progressDelegate = progressDelegate
        session.contentDelegate = contentDelegate
        session.permissionDelegate = permissionDelegate
        session.promptDelegate = PagePrompts(this)
        session.open(runtime(this))

        geckoView.coverUntilFirstPaint(Color.WHITE)
        geckoView.setSession(session)
        geckoView.requestFocus()

        savedState = GeckoSession.SessionState.fromString(savedInstanceState?.getString(KEY_STATE))
        restoreOrLoadHome()
    }

    override fun onStart() {
        super.onStart()
        isStarted = true
        // Systém mohl proces se stránkou na pozadí ukončit kvůli nedostatku paměti.
        if (!session.isOpen) reopen()
    }

    override fun onStop() {
        isStarted = false
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Bundle má omezenou velikost, extrémně dlouhou historii proto neukládáme.
        savedState?.toString()?.takeIf { it.length < 200_000 }?.let { outState.putString(KEY_STATE, it) }
    }

    override fun onDestroy() {
        geckoView.releaseSession()
        session.close()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Dialog nebo oznámení může systémové lišty vrátit, proto je znovu skryjeme.
        if (hasFocus && isFullScreen) hideSystemBars()
    }

    @Deprecated("Na Androidu 6 jde o standardní obsluhu tlačítka Zpět")
    override fun onBackPressed() {
        when {
            isFullScreen -> session.exitFullScreen()
            address.hasFocus() -> geckoView.requestFocus()
            canGoBack -> session.goBack()
            else -> finish()
        }
    }

    // ---------- Horní lišta ----------

    private fun setUpToolbar() {
        backButton.setOnClickListener { session.goBack() }
        forwardButton.setOnClickListener { session.goForward() }
        reloadButton.setOnClickListener {
            when {
                !session.isOpen -> reopen()
                isLoading -> session.stop()
                else -> session.reload()
            }
        }
        findViewById<View>(R.id.button_home).setOnClickListener { load(getString(R.string.home_url)) }

        address.setOnEditorActionListener { _, actionId, _ ->
            // IME_NULL posílá klávesa Enter na hardwarové klávesnici.
            if (actionId != EditorInfo.IME_ACTION_GO && actionId != EditorInfo.IME_NULL) {
                return@setOnEditorActionListener false
            }
            val input = address.text.toString()
            if (input.isNotBlank()) load(AddressParser.toUrl(input, getString(R.string.search_url)))
            true
        }
        address.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                hideKeyboard()
                showCurrentUrl()
            }
        }
        updateNavigationButtons()
    }

    private fun showCurrentUrl() {
        // Rozepsanou adresu uživateli nepřepisujeme.
        if (!address.hasFocus()) address.setText(if (currentUrl == "about:blank") "" else currentUrl)
    }

    private fun updateNavigationButtons() {
        backButton.isEnabled = canGoBack
        backButton.imageAlpha = if (canGoBack) 255 else 80
        forwardButton.isEnabled = canGoForward
        forwardButton.imageAlpha = if (canGoForward) 255 else 80
    }

    private fun setLoading(loading: Boolean) {
        isLoading = loading
        progress.visibility = if (loading) View.VISIBLE else View.INVISIBLE
        reloadButton.setImageResource(if (loading) R.drawable.ic_stop else R.drawable.ic_reload)
        reloadButton.contentDescription = getString(if (loading) R.string.stop else R.string.reload)
    }

    private fun hideKeyboard() {
        val keyboard = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(address.windowToken, 0)
    }

    // ---------- Načítání ----------

    private fun load(url: String) {
        if (!session.isOpen) session.open(runtime(this))
        currentUrl = url
        geckoView.requestFocus()
        showCurrentUrl()
        session.loadUri(url)
    }

    private fun reopen() {
        session.open(runtime(this))
        restoreOrLoadHome()
    }

    private fun restoreOrLoadHome() {
        val state = savedState
        when {
            state != null -> session.restoreState(state)
            currentUrl.isNotEmpty() -> load(currentUrl)
            else -> load(getString(R.string.home_url))
        }
    }

    /** Proces se stránkou skončil a relace je zavřená. Vrátí rozhraní do klidového stavu. */
    private fun onSessionLost() {
        setFullScreen(false)
        setLoading(false)
        canGoBack = false
        canGoForward = false
        updateNavigationButtons()
    }

    // ---------- Celá obrazovka ----------

    private fun setFullScreen(enabled: Boolean) {
        if (enabled == isFullScreen) return
        isFullScreen = enabled
        if (enabled) {
            geckoView.requestFocus()
            normalUiVisibility = window.decorView.systemUiVisibility
            topBar.visibility = View.GONE
            hideSystemBars()
        } else {
            topBar.visibility = View.VISIBLE
            // Původní hodnota obsahuje i tmavé ikony na světlé stavové liště.
            window.decorView.systemUiVisibility = normalUiVisibility
        }
    }

    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    // ---------- Delegáti GeckoView ----------

    private val navigationDelegate = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: List<ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            currentUrl = url.orEmpty()
            showCurrentUrl()
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@MainActivity.canGoBack = canGoBack
            updateNavigationButtons()
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            this@MainActivity.canGoForward = canGoForward
            updateNavigationButtons()
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            // Odkazy do jiných aplikací (intent:, vnd.youtube: apod.) by skončily chybovou stránkou.
            val scheme = Uri.parse(request.uri).scheme?.lowercase()
            return if (scheme in WEB_SCHEMES) GeckoResult.allow() else GeckoResult.deny()
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            // Prohlížeč nemá panely, nové okno se otevře v tom stávajícím.
            // Uvnitř tohoto volání se načítat nesmí, proto post().
            geckoView.post { if (!isDestroyed) load(uri) }
            return null
        }

        override fun onLoadError(
            session: GeckoSession,
            uri: String?,
            error: WebRequestError,
        ): GeckoResult<String>? = GeckoResult.fromValue(errorPage(uri.orEmpty(), error))
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            progress.progress = 0
            setLoading(true)
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            this@MainActivity.progress.progress = progress
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) = setLoading(false)

        override fun onSessionStateChange(session: GeckoSession, state: GeckoSession.SessionState) {
            savedState = state
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) = setFullScreen(fullScreen)

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            response.body?.close()
            toast(R.string.download_unsupported)
        }

        override fun onCrash(session: GeckoSession) {
            // Neobnovujeme sami, aby se padající stránka nenačítala pořád dokola.
            onSessionLost()
            toast(R.string.page_crashed)
        }

        override fun onKill(session: GeckoSession) {
            onSessionLost()
            if (isStarted) reopen() // jinak se stránka obnoví v onStart()
        }
    }

    private val permissionDelegate = object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: ContentPermission,
        ): GeckoResult<Int>? = GeckoResult.fromValue(
            when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                -> ContentPermission.VALUE_ALLOW
                // Poloha, oznámení a další: aplikace k nim nemá oprávnění.
                else -> ContentPermission.VALUE_DENY
            },
        )
    }

    // ---------- Pomocné funkce ----------

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun errorPage(uri: String, error: WebRequestError): String {
        val hint = when (error.category) {
            WebRequestError.ERROR_CATEGORY_SECURITY -> R.string.error_security
            WebRequestError.ERROR_CATEGORY_NETWORK,
            WebRequestError.ERROR_CATEGORY_URI,
            -> R.string.error_network
            else -> R.string.error_other
        }
        val html = """
            <!DOCTYPE html><html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1"></head>
            <body style="font-family:sans-serif;color:#1b1f23;background:#fff;padding:24px;line-height:1.5">
            <h2>${getString(R.string.error_title)}</h2><p>${getString(hint)}</p>
            <p style="color:#5f6871;word-break:break-all">${TextUtils.htmlEncode(uri)}</p></body></html>
        """.trimIndent()
        return "data:text/html;charset=utf-8;base64," +
            Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP)
    }

    companion object {
        private const val KEY_STATE = "session_state"
        private val WEB_SCHEMES = setOf("http", "https", "about", "data", "blob", "javascript")

        private var runtime: GeckoRuntime? = null

        /** GeckoRuntime smí v procesu vzniknout jen jednou, proto přežívá i zánik aktivity. */
        private fun runtime(context: Context): GeckoRuntime = runtime ?: GeckoRuntime.create(
            context.applicationContext,
            GeckoRuntimeSettings.Builder()
                .javaScriptEnabled(true)
                .webFontsEnabled(true)
                .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_LIGHT)
                .aboutConfigEnabled(true)
                .build(),
        ).also { runtime = it }
    }
}
