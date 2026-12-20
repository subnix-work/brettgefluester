package de.subnix.brettgefluester

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.PopupMenu
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import org.json.JSONObject
import java.io.File

/**
 * Brettgeflüster as an app: the web interface of https://boardgame.subnix.de in a WebView,
 * framed by a native top bar, bottom navigation, snackbars, splash screen and offline screen.
 * The web header is hidden by an injected script (assets/bridge.js), which also reports the
 * page state (path, title, theme, signed in, notices) back to the app.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        /** https://boardgame.subnix.de (debug builds may point elsewhere, see app/build.gradle.kts). */
        val ORIGIN: String = BuildConfig.BASE_URL.trimEnd('/')
        private val ORIGIN_URI: Uri = Uri.parse(ORIGIN)

        fun isOwn(uri: Uri): Boolean =
            uri.scheme == ORIGIN_URI.scheme && uri.host == ORIGIN_URI.host && uri.port == ORIGIN_URI.port
        private const val SPLASH_MAX_MS = 6000L
        private const val RECONNECT_BANNER_DELAY_MS = 1500L
    }

    private enum class Section(val path: String, val itemId: Int) {
        HOME("/", R.id.nav_home),
        GAMES("/spiele", R.id.nav_games),
        PLAYERS("/spieler", R.id.nav_players),
        GROUPS("/gruppen", R.id.nav_groups),
        SUGGEST("/vorschlaege", R.id.nav_suggest);

        companion object {
            fun of(path: String): Section? = when {
                path == "/" -> HOME
                path.startsWith("/spieler") -> PLAYERS   // before "/spiele"
                path.startsWith("/spiele") -> GAMES
                path.startsWith("/gruppen") -> GROUPS
                path.startsWith("/vorschlaege") -> SUGGEST
                else -> null
            }

            fun byItem(id: Int): Section? = entries.firstOrNull { it.itemId == id }
            fun isRoot(path: String): Boolean = entries.any { it.path == path }
        }
    }

    private data class Palette(
        val base: Int, val surface: Int, val container: Int, val text: Int, val text2: Int,
        val primary: Int, val primaryText: Int, val primary10: Int, val border: Int, val error: Int,
        val dark: Boolean,
    )

    private data class PageState(
        val path: String, val title: String, val heading: String, val theme: String, val signedIn: Boolean,
        val admin: Boolean, val user: String, val status: String, val ready: Boolean, val modal: Boolean,
        val loginPage: Boolean,
        val notes: List<Pair<String, String>>,
    )

    private lateinit var root: LinearLayout
    private lateinit var appBar: AppBarLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var web: WebView
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var offline: View
    private lateinit var bioButton: MaterialButton
    private lateinit var bio: BiometricLogin

    /** Sign-in just submitted in the web form; kept in memory only until it succeeds or fails. */
    private var submittedLogin: BiometricLogin.Credentials? = null
    private var bioAttempt = false
    private var loggedOutHere = false
    private var bioAutoPrompted = false

    private var page: PageState? = null
    private var palette: Palette? = null
    private var systemBars: WindowInsetsCompat = WindowInsetsCompat.CONSUMED
    private var imeVisible = false
    private var imeBottom = 0

    /** Native back stack of page paths (the web app replaces history entries instead of pushing). */
    private val stack = ArrayList<String>()
    private var expectedPath: String? = null
    private var selectingTab = false
    private var shownNotes = emptySet<String>()
    private var mainFrameFailed = false
    private var firstStateAt = 0L
    private val startedAt = SystemClock.elapsedRealtime()
    private var pausedAt = 0L

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var cameraUri: Uri? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = fileCallback ?: return@registerForActivityResult
        fileCallback = null
        // The chooser of the page always gets "nothing" back: while the camera or picker was open,
        // Android may have cut the live connection and the page will be rebuilt, so the original
        // upload field may no longer exist. The app delivers the image itself once the page is live.
        callback.onReceiveValue(null)
        val picked = result.data?.data
        val uri: Uri? = when {
            result.resultCode != RESULT_OK -> null
            picked != null -> picked
            cameraUri != null && (File(cacheDir, "camera").listFiles()?.any { it.length() > 0 } == true) -> cameraUri
            else -> null
        }
        if (uri != null) prepareUpload(uri)
    }

    /** Image waiting to be handed to the page (base64 JPEG, already shrunk). */
    private var pendingUpload: String? = null
    private var uploadAttempts = 0

    private fun prepareUpload(uri: Uri) {
        Thread {
            val b64 = try { ImageShrinker.jpegBase64(this, uri, 2048) } catch (e: Exception) { null }
            runOnUiThread {
                if (b64 == null) {
                    dialog().setMessage("Das Bild konnte nicht gelesen werden.")
                        .setPositiveButton(android.R.string.ok, null).show()
                } else {
                    pendingUpload = b64
                    uploadAttempts = 0
                    deliverUpload()
                }
            }
        }.start()
    }

    /** Tries to hand the pending image to the page; retried on every state change until it is live. */
    private fun deliverUpload() {
        val b64 = pendingUpload ?: return
        if (uploadAttempts++ > 40) { pendingUpload = null; return }
        web.evaluateJavascript("window.__bgUpload ? window.__bgUpload('$b64','image/jpeg','cover.jpg') : 'wait'") { r ->
            when (r?.trim('"')) {
                "ok", "gone" -> pendingUpload = null
                else -> web.postDelayed({ deliverUpload() }, 700)
            }
        }
    }

    private lateinit var backCallback: OnBackPressedCallback
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val showReconnecting = Runnable {
        if (page?.status == "reconnecting") progress.isVisible = true
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        // Start in the theme the web app had last time (the web theme is independent of the system).
        val savedTheme = getSharedPreferences("app", MODE_PRIVATE).getString("theme", null)
        if (savedTheme != null) AppCompatDelegate.setDefaultNightMode(nightMode(savedTheme == "dark"))
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        splash.setKeepOnScreenCondition {
            val waited = SystemClock.elapsedRealtime() - startedAt
            !(page?.ready == true || mainFrameFailed || waited > SPLASH_MAX_MS)
        }

        root = findViewById(R.id.root)
        appBar = findViewById(R.id.appBar)
        toolbar = findViewById(R.id.toolbar)
        web = findViewById(R.id.web)
        bottomNav = findViewById(R.id.bottomNav)
        progress = findViewById(R.id.progress)
        offline = findViewById(R.id.offline)
        bioButton = findViewById(R.id.bioLogin)
        bio = BiometricLogin(this)
        bioButton.setOnClickListener { startBiometricLogin() }

        setupInsets()
        setupToolbar()
        setupBottomNav()
        setupWebView()
        findViewById<MaterialButton>(R.id.retry).setOnClickListener { retry() }
        // Only enabled while there is somewhere to go back to; otherwise the system handles back
        // (with its predictive back-to-home animation).
        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = goBack()
        }
        onBackPressedDispatcher.addCallback(this, backCallback)
        watchNetwork()

        applyPalette(if (savedTheme?.let { it == "dark" } ?: systemDark()) dark() else light())
        updateChrome()

        val start = intent?.data?.takeIf { isOwn(it) }?.path ?: "/"
        if (savedInstanceState == null || !restoreWeb(savedInstanceState)) {
            web.loadUrl(ORIGIN + start)
        }
    }

    // ---------------------------------------------------------------- web view

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        web.setBackgroundColor(Color.TRANSPARENT)
        web.isVerticalScrollBarEnabled = false
        web.isHapticFeedbackEnabled = false
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = true   // needed to read images picked for upload (content:// URIs)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            textZoom = (resources.configuration.fontScale * 100).toInt().coerceIn(85, 200)
            userAgentString = "$userAgentString BrettgefluesterApp/${BuildConfig.VERSION_NAME}"
        }

        val script = assets.open("bridge.js").bufferedReader().use { it.readText() }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "BgAndroid", setOf(ORIGIN)) { _, message, sourceOrigin, isMainFrame, _ ->
                if (isMainFrame && sourceOrigin.toString() == ORIGIN) message.data?.let { onMessage(it) }
            }
        }
        val documentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (documentStart) WebViewCompat.addDocumentStartJavaScript(web, script, setOf(ORIGIN))

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (isOwn(url)) return false
                openExternal(url)
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (!documentStart && url?.startsWith(ORIGIN) == true) view.evaluateJavascript(script, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (!documentStart && url?.startsWith(ORIGIN) == true) view.evaluateJavascript(script, null)
                view.evaluateJavascript("window.__bgState && window.__bgState()", null)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) showOffline(true)
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            // Native dialogs instead of the browser's "The page at … says".
            override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                dialog().setMessage(message)
                    .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                    .setOnCancelListener { result.confirm() }
                    .show()
                return true
            }

            override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                dialog().setMessage(message)
                    .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onShowFileChooser(
                view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return chooseImage()
            }
        }
    }

    private fun restoreWeb(state: Bundle): Boolean {
        val restored = web.restoreState(state) != null
        state.getStringArrayList("stack")?.let { stack.clear(); stack.addAll(it) }
        return restored
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
        outState.putStringArrayList("stack", ArrayList(stack))
    }

    private fun onMessage(json: String) {
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        if (o.optString("type") == "login") {
            submittedLogin = BiometricLogin.Credentials(o.optString("user").trim(), o.optString("pass"))
            return
        }
        if (o.optString("type") != "state") return
        val notesJson = o.optJSONArray("notes")
        val notes = (0 until (notesJson?.length() ?: 0)).map {
            val n = notesJson!!.getJSONObject(it)
            n.optString("text") to n.optString("kind")
        }
        onState(
            PageState(
                path = o.optString("path", "/"),
                title = o.optString("title"),
                heading = o.optString("heading"),
                theme = o.optString("theme", "light"),
                signedIn = o.optBoolean("signedIn"),
                admin = o.optBoolean("admin"),
                user = o.optString("user"),
                status = o.optString("status"),
                ready = o.optBoolean("ready"),
                modal = o.optBoolean("modal"),
                loginPage = o.optBoolean("loginPage"),
                notes = notes,
            )
        )
    }

    private fun onState(s: PageState) {
        val previous = page
        page = s
        if (firstStateAt == 0L) firstStateAt = SystemClock.elapsedRealtime()
        if (s.ready) showOffline(false)

        if (previous?.path != s.path) onPathChanged(s)
        if (previous?.theme != s.theme) {
            val darkTheme = s.theme == "dark"
            getSharedPreferences("app", MODE_PRIVATE).edit().putString("theme", s.theme).apply()
            // Resources (e.g. the WebView's own <select> dialog) follow the web theme. uiMode is in
            // configChanges, so this does not recreate the activity or reload the page.
            if (AppCompatDelegate.getDefaultNightMode() != nightMode(darkTheme)) {
                AppCompatDelegate.setDefaultNightMode(nightMode(darkTheme))
            }
            applyPalette(if (darkTheme) dark() else light())
        }

        // Connection state: a thin progress bar instead of the web "reconnecting" state.
        progress.removeCallbacks(showReconnecting)
        if (s.status == "reconnecting") progress.postDelayed(showReconnecting, RECONNECT_BANNER_DELAY_MS)
        else progress.isVisible = false

        if (previous?.modal != s.modal) dimBars(s.modal)
        onSignInState(previous, s)
        showNotes(s.notes)
        updateChrome()
    }

    // ---------------------------------------------------------------- navigation

    private fun onPathChanged(s: PageState) {
        val path = s.path
        if (!s.signedIn) {
            stack.clear()
            return
        }
        if (expectedPath == path) {
            expectedPath = null
        } else if (stack.lastOrNull() != path) {
            val top = stack.lastOrNull()
            val earlier = stack.lastIndexOf(path)
            when {
                Section.isRoot(path) -> resetStack(path)
                // Back to a page that is already on the stack (save or cancel in a form): go back to it.
                earlier >= 0 -> while (stack.size > earlier + 1) stack.removeAt(stack.size - 1)
                // After saving a form the web app shows the result page: replace the form.
                top != null && (top.endsWith("/neu") || top.endsWith("/bearbeiten")) -> stack[stack.size - 1] = path
                else -> stack.add(path)
            }
            web.evaluateJavascript("window.scrollTo(0,0)", null)
        }
        if (stack.isEmpty()) resetStack(path)
        Section.of(path)?.let { selectTab(it) }
    }

    private fun resetStack(path: String) {
        stack.clear()
        stack.add("/")
        if (path != "/") stack.add(path)
    }

    private fun navigate(path: String) {
        expectedPath = path
        web.evaluateJavascript("window.__bgNav && window.__bgNav(${JSONObject.quote(path)})", null)
    }

    private fun closeModal() {
        web.evaluateJavascript("window.__bgCloseModal && window.__bgCloseModal()", null)
    }

    /** While a web dialog is open, its scrim also covers the native bars (like a native dialog would). */
    private val scrims = mutableMapOf<View, ColorDrawable>()
    private fun dimBars(dim: Boolean) {
        for (bar in listOf<View>(appBar, bottomNav)) {
            val scrim = scrims.getOrPut(bar) { ColorDrawable(Color.argb(102, 30, 20, 10)).also { it.alpha = 0 } }
            bar.foreground = scrim
            ValueAnimator.ofInt(scrim.alpha, if (dim) 255 else 0).apply {
                duration = 150
                addUpdateListener { scrim.alpha = it.animatedValue as Int; bar.invalidate() }
                start()
            }
        }
    }

    private fun goBack() {
        val s = page
        when {
            s?.modal == true -> closeModal()
            offline.isVisible -> finish()
            s == null || !s.signedIn -> finish()
            stack.size > 1 -> {
                stack.removeAt(stack.size - 1)
                navigate(stack.last())
                Section.of(stack.last())?.let { selectTab(it) }
                updateChrome()
            }
            s.path != "/" -> {
                resetStack("/")
                navigate("/")
                selectTab(Section.HOME)
                updateChrome()
            }
            else -> finish()
        }
    }

    private fun selectTab(section: Section) {
        if (bottomNav.selectedItemId == section.itemId) return
        selectingTab = true
        bottomNav.selectedItemId = section.itemId
        selectingTab = false
    }

    private fun setupBottomNav() {
        bottomNav.setOnItemSelectedListener { item ->
            if (selectingTab) return@setOnItemSelectedListener true
            if (page?.modal == true) { closeModal(); return@setOnItemSelectedListener false }
            Section.byItem(item.itemId)?.let { openSection(it) }
            true
        }
        bottomNav.setOnItemReselectedListener { item ->
            if (page?.modal == true) closeModal() else Section.byItem(item.itemId)?.let { openSection(it) }
        }
    }

    private fun openSection(section: Section) {
        resetStack(section.path)
        navigate(section.path)
        updateChrome()
    }

    // ---------------------------------------------------------------- top bar

    private fun setupToolbar() {
        toolbar.setNavigationOnClickListener { goBack() }
        toolbar.setOnMenuItemClickListener { item ->
            if (page?.modal == true) { closeModal(); return@setOnMenuItemClickListener true }
            when (item.itemId) {
                R.id.action_theme -> click("#bg-btn-secondary-theme")
                R.id.action_more -> showMoreMenu()
            }
            true
        }
    }

    /** Built fresh each time, so it always has the current web theme. */
    private fun showMoreMenu() {
        val s = page ?: return
        val anchor = toolbar.findViewById<View>(R.id.action_more) ?: toolbar
        val style = if (palette?.dark == true) R.style.ThemeOverlay_Brett_Popup_Dark else R.style.ThemeOverlay_Brett_Popup_Light
        val popup = PopupMenu(ContextThemeWrapper(this, style), anchor)
        popup.inflate(R.menu.more)
        popup.menu.findItem(R.id.action_users).isVisible = s.admin
        popup.menu.findItem(R.id.action_bio_off).isVisible = bio.enabled()
        if (s.user.isNotBlank()) popup.menu.findItem(R.id.action_profile).title = "${getString(R.string.menu_profile)} (${s.user})"
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_plays -> openPage("/partien")
                R.id.action_profile -> openPage("/profil")
                R.id.action_users -> openPage("/benutzer")
                R.id.action_bio_off -> { bio.disable(); snack(getString(R.string.bio_disabled)) }
                R.id.action_logout -> { loggedOutHere = true; click("#bg-btn-secondary-logout") }
            }
            true
        }
        popup.show()
    }

    private fun openPage(path: String) {
        if (stack.lastOrNull() != path) stack.add(path)
        navigate(path)
        updateChrome()
    }

    private fun click(selector: String) {
        web.evaluateJavascript("window.__bgClick && window.__bgClick(${JSONObject.quote(selector)})", null)
    }

    private fun updateChrome() {
        val s = page
        val signedIn = s?.signedIn == true && !offline.isVisible
        appBar.isVisible = signedIn
        bioButton.isVisible = s?.loginPage == true && s.signedIn.not() && !offline.isVisible && !imeVisible && bio.enabled()
        bottomNav.isVisible = signedIn && !imeVisible
        if (s != null && signedIn) {
            val path = stack.lastOrNull() ?: s.path
            val title = s.heading.ifBlank { s.title.substringBefore(" · ") }.ifBlank { getString(R.string.app_name) }
            toolbar.title = if (path == "/") getString(R.string.app_name) else title
            toolbar.subtitle = null
            val showBack = !Section.isRoot(path)
            toolbar.navigationIcon = if (showBack) ContextCompat.getDrawable(this, R.drawable.ic_back) else null
            toolbar.navigationContentDescription = if (showBack) getString(R.string.back) else null
            palette?.let { toolbar.setNavigationIconTint(it.text) }
            val menu = toolbar.menu
            val dark = s.theme == "dark"
            menu.findItem(R.id.action_theme)?.apply {
                setIcon(if (dark) R.drawable.ic_sun else R.drawable.ic_moon)
                setTitle(if (dark) R.string.menu_theme_light else R.string.menu_theme_dark)
                palette?.let { setIconTintList(ColorStateList.valueOf(it.text)) }
            }
            menu.findItem(R.id.action_more)?.let { item ->
                palette?.let { item.setIconTintList(ColorStateList.valueOf(it.text)) }
            }
        }
        if (::backCallback.isInitialized) backCallback.isEnabled = signedIn && s != null && (s.modal || stack.size > 1 || (stack.lastOrNull() ?: s.path) != "/")
        applyContentInsets()
    }

    // ---------------------------------------------------------------- insets and colours

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            systemBars = insets
            val wasVisible = imeVisible
            imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (wasVisible != imeVisible) updateChrome() else applyContentInsets()
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun applyContentInsets() {
        val bars = systemBars.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        appBar.updatePadding(top = bars.top, left = bars.left, right = bars.right)
        bottomNav.updatePadding(bottom = bars.bottom, left = bars.left, right = bars.right)
        val content = findViewById<ViewGroup>(R.id.content)
        val top = if (appBar.isVisible) 0 else bars.top
        val bottom = when {
            imeVisible -> imeBottom
            bottomNav.isVisible -> 0
            else -> bars.bottom
        }
        content.updatePadding(top = top, bottom = bottom, left = bars.left, right = bars.right)
    }

    private fun nightMode(dark: Boolean) =
        if (dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO

    private fun systemDark(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun light() = Palette(
        c(R.color.light_base), c(R.color.light_surface), c(R.color.light_container), c(R.color.light_text),
        c(R.color.light_text2), c(R.color.light_primary), c(R.color.light_primary_text), c(R.color.light_primary_10),
        c(R.color.light_border), c(R.color.light_error), dark = false,
    )

    private fun dark() = Palette(
        c(R.color.dark_base), c(R.color.dark_surface), c(R.color.dark_container), c(R.color.dark_text),
        c(R.color.dark_text2), c(R.color.dark_primary), c(R.color.dark_primary_text), c(R.color.dark_primary_10),
        c(R.color.dark_border), c(R.color.dark_error), dark = true,
    )

    private fun c(id: Int) = ContextCompat.getColor(this, id)

    private fun applyPalette(p: Palette) {
        palette = p
        window.decorView.setBackgroundColor(p.base)
        root.setBackgroundColor(p.base)
        appBar.setBackgroundColor(p.base)
        toolbar.setBackgroundColor(p.base)
        toolbar.setTitleTextColor(p.text)
        toolbar.navigationIcon?.setTint(p.text)

        bottomNav.setBackgroundColor(p.surface)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        bottomNav.itemIconTintList = ColorStateList(states, intArrayOf(p.primaryText, p.text2))
        bottomNav.itemTextColor = ColorStateList(states, intArrayOf(p.text, p.text2))
        bottomNav.itemActiveIndicatorColor = ColorStateList.valueOf(p.primary10)
        bottomNav.itemRippleColor = ColorStateList.valueOf(p.primary10)

        progress.setIndicatorColor(p.primary)
        progress.trackColor = p.primary10

        offline.setBackgroundColor(p.base)
        findViewById<TextView>(R.id.offlineTitle).setTextColor(p.text)
        findViewById<TextView>(R.id.offlineText).setTextColor(p.text2)
        findViewById<ImageView>(R.id.offlineIcon).imageTintList = ColorStateList.valueOf(p.text2)
        bioButton.backgroundTintList = ColorStateList.valueOf(p.primary10)
        bioButton.setTextColor(p.primaryText)
        bioButton.iconTint = ColorStateList.valueOf(p.primaryText)
        findViewById<MaterialButton>(R.id.retry).apply {
            backgroundTintList = ColorStateList.valueOf(p.primary)
            setTextColor(if (p.dark) p.base else Color.WHITE)
        }

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !p.dark
            isAppearanceLightNavigationBars = !p.dark
        }
        updateChrome()
    }

    // ---------------------------------------------------------------- biometric sign-in

    private fun onSignInState(previous: PageState?, s: PageState) {
        if (s.signedIn && previous?.signedIn != true) {
            bioAttempt = false
            loggedOutHere = false
            bioAutoPrompted = false
            val login = submittedLogin
            submittedLogin = null
            if (login != null) offerBiometric(login, s)
            return
        }
        if (!s.loginPage) return
        val error = s.notes.any { it.second == "error" }
        if (error && bioAttempt) {
            // The stored password no longer works (changed elsewhere).
            bioAttempt = false
            bio.disable()
            dialog().setMessage(R.string.bio_invalid).setPositiveButton(android.R.string.ok, null).show()
        }
        if (error) submittedLogin = null
        // Show the prompt by itself when the sign-in page comes up, unless the user just signed out.
        if (previous?.loginPage != true && s.ready && !loggedOutHere && !bioAutoPrompted && bio.enabled()) {
            bioAutoPrompted = true
            web.postDelayed({ if (page?.loginPage == true && page?.signedIn == false) startBiometricLogin() }, 350)
        }
    }

    private fun offerBiometric(login: BiometricLogin.Credentials, s: PageState) {
        val user = s.user.ifBlank { login.user }
        if (!bio.available() || login.password.isEmpty() || bio.declined(user)) return
        if (bio.enabled() && bio.user().equals(user, ignoreCase = true)) return
        val credentials = BiometricLogin.Credentials(user, login.password)
        dialog().setTitle(R.string.bio_offer_title)
            .setMessage(R.string.bio_offer_text)
            .setPositiveButton(R.string.bio_offer_yes) { _, _ ->
                bio.enroll(credentials) { ok -> if (ok) snack(getString(R.string.bio_enabled)) }
            }
            .setNegativeButton(R.string.bio_offer_later, null)
            .setNeutralButton(R.string.bio_offer_never) { _, _ -> bio.decline(user) }
            .show()
    }

    private fun startBiometricLogin() {
        if (!bio.enabled()) { updateChrome(); return }
        bio.unlock(
            onCredentials = { c ->
                bioAttempt = true
                web.evaluateJavascript(
                    "window.__bgFillLogin && window.__bgFillLogin(${JSONObject.quote(c.user)}, ${JSONObject.quote(c.password)})",
                    null,
                )
            },
            onInvalid = {
                updateChrome()
                dialog().setMessage(R.string.bio_reset).setPositiveButton(android.R.string.ok, null).show()
            },
            onCancel = {},
        )
    }

    private fun snack(text: String) {
        val p = palette ?: return
        val bar = Snackbar.make(root, text, Snackbar.LENGTH_SHORT)
        if (bottomNav.isVisible) bar.anchorView = bottomNav
        if (bioButton.isVisible) bar.anchorView = bioButton
        bar.setBackgroundTint(p.text)
        bar.setTextColor(p.base)
        bar.show()
    }

    private fun dialog(): MaterialAlertDialogBuilder {
        val style = if (palette?.dark == true) R.style.ThemeOverlay_Brett_Dialog_Dark else R.style.ThemeOverlay_Brett_Dialog_Light
        return MaterialAlertDialogBuilder(this, style)
    }

    // ---------------------------------------------------------------- notices

    private fun showNotes(notes: List<Pair<String, String>>) {
        val texts = notes.map { it.first }.toSet()
        val fresh = notes.firstOrNull { it.first !in shownNotes }
        shownNotes = texts
        if (fresh == null) return
        val p = palette ?: return
        val bar = Snackbar.make(root, fresh.first, if (fresh.second == "error") Snackbar.LENGTH_LONG else Snackbar.LENGTH_SHORT)
        if (bottomNav.isVisible) bar.anchorView = bottomNav
        if (bioButton.isVisible) bar.anchorView = bioButton
        bar.setBackgroundTint(if (fresh.second == "error") p.error else p.text)
        bar.setTextColor(if (fresh.second == "error") (if (p.dark) p.base else Color.WHITE) else p.base)
        bar.setTextMaxLines(4)
        bar.show()
    }

    // ---------------------------------------------------------------- offline

    private fun showOffline(show: Boolean) {
        mainFrameFailed = mainFrameFailed || show
        if (offline.isVisible == show) return
        offline.isVisible = show
        web.isVisible = !show
        updateChrome()
    }

    private fun retry() {
        showOffline(false)
        mainFrameFailed = false
        val path = stack.lastOrNull() ?: page?.path ?: "/"
        web.loadUrl(ORIGIN + path)
    }

    /** Reload by itself when the network comes back while the offline screen is shown. */
    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread { if (offline.isVisible) offline.postDelayed({ if (offline.isVisible) retry() }, 800) }
            }
        }
        cm.registerNetworkCallback(request, callback)
        networkCallback = callback
    }

    override fun onPause() {
        super.onPause()
        pausedAt = SystemClock.elapsedRealtime()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        // After a long pause the live connection may be gone; reconnect at once instead of waiting
        // for the web client's back-off.
        if (pausedAt > 0 && page?.status == "reconnecting") {
            web.loadUrl(ORIGIN + (stack.lastOrNull() ?: "/"))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val path = intent.data?.takeIf { isOwn(it) }?.path ?: return
        if (page?.signedIn == true) {
            resetStack(Section.of(path)?.path ?: "/")
            if (stack.last() != path) stack.add(path)
            navigate(path)
        } else {
            web.loadUrl(ORIGIN + path)
        }
    }

    // ---------------------------------------------------------------- external links and files

    private fun openExternal(uri: Uri) {
        try {
            if (uri.scheme == "http" || uri.scheme == "https") {
                val p = palette
                val colors = CustomTabColorSchemeParams.Builder().apply {
                    if (p != null) setToolbarColor(p.base)
                }.build()
                CustomTabsIntent.Builder()
                    .setDefaultColorSchemeParams(colors)
                    .setShowTitle(true)
                    .build()
                    .launchUrl(this, uri)
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_app_for_link, Toast.LENGTH_SHORT).show()
        }
    }

    /** Gallery (or any image provider) plus "take photo" in one chooser. */
    private fun chooseImage(): Boolean {
        val gallery = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/jpeg", "image/png", "image/webp"))
        }
        val extras = ArrayList<Intent>()
        cameraUri = null
        try {
            val dir = File(cacheDir, "camera").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val file = File(dir, "cover-${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (camera.resolveActivity(packageManager) != null) {
                cameraUri = uri
                extras.add(camera)
            }
        } catch (e: Exception) {
            cameraUri = null
        }
        val chooser = Intent.createChooser(gallery, getString(R.string.pick_image)).apply {
            if (extras.isNotEmpty()) putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
        }
        return try {
            pickImage.launch(chooser)
            true
        } catch (e: ActivityNotFoundException) {
            fileCallback?.onReceiveValue(null)
            fileCallback = null
            false
        }
    }

    override fun onDestroy() {
        progress.removeCallbacks(showReconnecting)
        networkCallback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        web.destroy()
        super.onDestroy()
    }
}
