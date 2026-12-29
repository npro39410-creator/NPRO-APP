package com.npro.youtubedownloader.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.npro.youtubedownloader.model.DlState
import com.npro.youtubedownloader.model.HistoryItem
import com.npro.youtubedownloader.model.SearchVideo
import com.npro.youtubedownloader.repository.DirectRepository
import com.npro.youtubedownloader.repository.YouTubeRepository
import com.npro.youtubedownloader.ui.components.IconView
import com.npro.youtubedownloader.ui.components.RingProgress
import com.npro.youtubedownloader.utils.Format
import com.npro.youtubedownloader.utils.Http
import com.npro.youtubedownloader.viewmodel.DownloadController
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * NPRO V7.13 - clean YouTube-inspired all-in-one: Home, Explore (real
 * YouTube search), official embed player, quality download screen,
 * downloading dashboard, Downloads, History, Profile/Settings.
 * TikTok/Facebook/direct links: public-link extraction only.
 */
class MainActivity : Activity() {

    private lateinit var controller: DownloadController
    private var tab = "home"
    private var overlayScreen = "" // "", "player", "download", "downloading"
    private var platform = "youtube"
    private var quality = "best"
    private var format = "mp4"
    private var exploreCategory = "All"
    private var exploreQuery = ""
    private var dlCategory = "all"
    private var dlSearch = ""
    private var dlSort = "newest"
    private var historyTab = "watched"

    private var trending: List<SearchVideo> = emptyList()
    private var trendingLoading = false
    private var trendingGen = 0
    private var exploreGen = 0
    private var trendingError = ""
    private var exploreResults: List<SearchVideo> = emptyList()
    private var exploreLoading = false
    private var exploreError = ""
    private var related: List<SearchVideo> = emptyList()

    private var playerVideo: SearchVideo? = null
    private var downloadLink = ""
    private var downloadBuiltForId = ""
    private var webView: WebView? = null
    private var customView: View? = null

    private var statusView: TextView? = null
    private var ring: RingProgress? = null
    private var speedView: TextView? = null
    private var etaView: TextView? = null
    private var sizeView: TextView? = null
    private var pauseBtn: LinearLayout? = null
    private var dlButtons: LinearLayout? = null
    private var graphView: SpeedGraphView? = null
    private var doneActions: LinearLayout? = null
    private var relatedContainer: LinearLayout? = null
    private var platformWatchLink = ""
    private var platformPreview: DirectRepository.DirectMedia? = null
    private var platformPreviewLink = ""
    private var platformChecking = false
    private var queueStatus = ""
    private var queueRunning = false
    private var platformCheckError = ""
    private var platformWebView: WebView? = null
    private var browserUrl = ""
    private var browserTitle = ""
    private var browserWebView: WebView? = null
    private var browserProgress: ProgressBar? = null
    private var browserUrlView: TextView? = null

    private val thumbCache = ConcurrentHashMap<String, Bitmap>()
    private val accent: Int get() = Theme.accent(controller.settings.theme)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setWindowAnimations(0)
        controller = DownloadController(this)
        Theme.applyMode(controller.settings.themeMode)
        quality = controller.settings.quality
        format = controller.settings.format
        controller.listener = { runOnUiThread { onControllerUpdate() } }
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        handleIntent(intent)
        loadTrending()
        maybeAutoUpdateCheck()
        buildAll()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        buildAll()
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            customView != null -> hideCustomView()
            overlayScreen == "player" -> {
                webView?.destroy(); webView = null
                overlayScreen = ""; buildAll()
            }
            overlayScreen == "platform" -> {
                platformWebView?.destroy(); platformWebView = null
                overlayScreen = ""; buildAll()
            }
            overlayScreen == "queue" -> {
                overlayScreen = ""; buildAll()
            }
            overlayScreen == "browser" -> {
                val wv = browserWebView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    browserWebView?.destroy(); browserWebView = null
                    overlayScreen = ""; buildAll()
                }
            }
            overlayScreen.isNotEmpty() -> {
                overlayScreen = ""; buildAll()
            }
            tab != "home" -> {
                tab = "home"; buildAll()
            }
            else -> super.onBackPressed()
        }
    }

    private fun handleIntent(intent: Intent?) {
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        val link = text.trim()
        if (Format.youtubeIdFromLink(link) != null) {
            openDownload(link)
        } else if (link.startsWith("http")) {
            startDirectDownload(link)
        }
    }

    private fun onControllerUpdate() {
        if (overlayScreen == "download" && controller.state == DlState.READY &&
            controller.video?.id != downloadBuiltForId
        ) {
            buildAll()
            return
        }
        refreshDynamic()
    }

    // ---------- small view helpers ----------

    private fun dp(v: Int): Int = Theme.dp(this, v)

    private fun tv(
        text: String, size: Float, color: Int,
        bold: Boolean = false, italic: Boolean = false
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        if (italic) setTypeface(typeface, android.graphics.Typeface.ITALIC)
        includeFontPadding = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun row(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun column(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun spacer(h: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(h))
    }

    private fun icon(type: String, sizeDp: Int, color: Int): IconView =
        IconView(this, type, color).apply {
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            contentDescription = type
        }

    private fun iconButton(type: String, desc: String, onTap: () -> Unit): FrameLayout {
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            isClickable = true
            contentDescription = desc
            setOnClickListener { onTap() }
        }
        frame.addView(icon(type, 24, Theme.TEXT).apply {
            layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
        })
        return frame
    }

    private fun primaryButton(
        iconType: String?, label: String, heightDp: Int = 54, onTap: () -> Unit
    ): LinearLayout {
        val btn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.gradientButton(this@MainActivity, controller.settings.theme, 999)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
            )
            isClickable = true
            contentDescription = label
            setOnClickListener {
                animate().scaleX(0.98f).scaleY(0.98f).setDuration(80)
                    .withEndAction {
                        scaleX = 1f; scaleY = 1f
                        onTap()
                    }.start()
            }
        }
        if (iconType != null) btn.addView(icon(iconType, 22, Color.WHITE))
        btn.addView(tv(" $label", 16f, Color.WHITE, bold = true))
        return btn
    }

    private fun secondaryButton(label: String, onTap: () -> Unit): LinearLayout {
        val btn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.rounded(this@MainActivity, Theme.CARD2, 999, Theme.BORDER, 1)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
            )
            isClickable = true
            setOnClickListener { onTap() }
        }
        btn.addView(tv(label, 15f, Theme.TEXT, bold = true))
        return btn
    }

    private fun chip(label: String, selected: Boolean, onTap: () -> Unit): TextView {
        return tv(label, 14f, if (selected) Color.WHITE else Theme.TEXT, bold = selected)
            .apply {
                background = if (selected) {
                    Theme.rounded(this@MainActivity, accent, 999)
                } else {
                    Theme.rounded(this@MainActivity, Theme.CARD2, 999)
                }
                setPadding(dp(16), dp(9), dp(16), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(8) }
                isClickable = true
                setOnClickListener { onTap() }
            }
    }

    private fun sectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null): LinearLayout {
        val r = row()
        r.addView(tv(title, 18f, Theme.TEXT, bold = true))
        val sp = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        r.addView(sp)
        if (action != null) {
            r.addView(tv(action, 13f, Theme.MUTED, bold = true).apply {
                isClickable = true
                setPadding(dp(8), dp(6), dp(2), dp(6))
                setOnClickListener { onAction?.invoke() }
            })
        }
        return r
    }

    private var activeToast: Toast? = null

    private fun toast(msg: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, msg, Toast.LENGTH_SHORT)
        activeToast?.show()
    }

    private fun scrollScreen(col: LinearLayout): ScrollView {
        return ScrollView(this).apply {
            setBackgroundColor(Theme.BG)
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(col)
        }
    }

    private fun screenColumn(): LinearLayout = column().apply {
        val widthDp = resources.displayMetrics.widthPixels /
            resources.displayMetrics.density
        val side = if (widthDp > 760) ((widthDp - 720) / 2).toInt() else 16
        setPadding(dp(side), dp(14), dp(side), dp(20))
    }

    private fun topBar(title: String, onBack: () -> Unit): LinearLayout {
        val r = row()
        r.addView(iconButton("back", "Back", onBack))
        r.addView(tv(title, 20f, Theme.TEXT, bold = true))
        return r
    }

    private fun loadThumb(imageView: ImageView, url: String) {
        val cached = thumbCache[url]
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }
        Thread {
            try {
                var bytes = try {
                    Http.getBytes(url)
                } catch (_: Exception) {
                    // maxresdefault missing on some videos: fall back to hq
                    Http.getBytes(url.replace("maxresdefault", "hqdefault"))
                }
                var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                // YouTube serves a tiny 120x90 placeholder when maxres is absent
                if (bmp != null && bmp.width <= 120 && url.contains("maxresdefault")) {
                    bytes = Http.getBytes(url.replace("maxresdefault", "hqdefault"))
                    bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                if (bmp != null) {
                    thumbCache[url] = bmp
                    runOnUiThread { imageView.setImageBitmap(bmp) }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    // ---------- root / navigation ----------

    private fun buildAll() {
        Theme.applyMode(controller.settings.themeMode)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.BG)
        }
        val screen: View = when (overlayScreen) {
            "player" -> buildPlayerScreen()
            "download" -> buildDownloadScreen()
            "downloading" -> buildDownloadingScreen()
            "platform" -> buildPlatformScreen()
            "browser" -> buildBrowserScreen()
            "queue" -> buildQueueScreen()
            else -> when (tab) {
                "explore" -> buildExploreScreen()
                "downloads" -> buildDownloadsScreen()
                "history" -> buildHistoryScreen()
                "profile" -> buildProfileScreen()
                else -> buildHomeScreen()
            }
        }
        root.addView(screen)
        if (overlayScreen.isEmpty()) root.addView(buildBottomNav())
        setContentView(root)
        refreshDynamic()
    }

    private fun buildBottomNav(): LinearLayout {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Theme.BG)
            setPadding(dp(4), dp(6), dp(4), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val tabs = listOf(
            Triple("home", "Home", "home"),
            Triple("explore", "Explore", "compass"),
            Triple("downloads", "Downloads", "download"),
            Triple("history", "History", "clock"),
            Triple("profile", "Profile", "user")
        )
        for ((key, label, iconType) in tabs) {
            val selected = key == tab
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                contentDescription = label
                setPadding(0, dp(4), 0, dp(2))
                setOnClickListener {
                    tab = key
                    if (key == "explore" && exploreResults.isEmpty() && !exploreLoading) {
                        loadExplore(
                            exploreQuery.ifEmpty { categoryQuery(exploreCategory) }
                        )
                    }
                    buildAll()
                }
            }
            item.addView(icon(iconType, 24, if (selected) accent else Theme.MUTED))
            item.addView(
                tv(label, 11f, if (selected) accent else Theme.MUTED, bold = selected)
                    .apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(3), 0, 0)
                    }
            )
            nav.addView(item)
        }
        return nav
    }

    private fun categoryQuery(category: String): String = when (category) {
        "Music" -> "official music video"
        "Live" -> "live stream"
        "Gaming" -> "gaming"
        else -> "Khmer"
    }

    private fun loadTrending() {
        val gen = ++trendingGen
        trendingLoading = true
        trendingError = ""
        Thread {
            try {
                val results = YouTubeRepository.search("Khmer")
                runOnUiThread {
                    if (gen != trendingGen) return@runOnUiThread
                    trending = results
                    trendingLoading = false
                    trendingError = ""
                    if (overlayScreen.isEmpty() && tab == "home") buildAll()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen != trendingGen) return@runOnUiThread
                    trendingLoading = false
                    trendingError = e.message ?: "Could not load trending."
                    if (overlayScreen.isEmpty() && tab == "home") buildAll()
                }
            }
        }.start()
    }

    private fun loadExplore(query: String) {
        val gen = ++exploreGen
        exploreLoading = true
        exploreError = ""
        Thread {
            try {
                val results = YouTubeRepository.search(query)
                runOnUiThread {
                    if (gen != exploreGen) return@runOnUiThread
                    exploreResults = results
                    exploreLoading = false
                    if (overlayScreen.isEmpty() && tab == "explore") buildAll()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen != exploreGen) return@runOnUiThread
                    exploreLoading = false
                    exploreError = e.message ?: "Search failed."
                    if (overlayScreen.isEmpty() && tab == "explore") buildAll()
                }
            }
        }.start()
    }

    private fun handleSearchInput(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) {
            toast("Type a search or paste a link bro.")
            return
        }
        when {
            Format.youtubeIdFromLink(text) != null -> openDownload(text)
            text.contains("tiktok.com") ||
                text.contains("facebook.com") || text.contains("fb.watch") ->
                startDirectDownload(text)
            text.startsWith("http") -> {
                platform = "more"
                platformWatchLink = text
                overlayScreen = "platform"
                buildAll()
            }
            else -> {
                exploreQuery = text
                tab = "explore"
                exploreResults = emptyList()
                loadExplore(text)
                buildAll()
            }
        }
    }

    private fun openDownload(link: String) {
        downloadLink = link
        downloadBuiltForId = ""
        overlayScreen = "download"
        if (controller.video?.let { Format.youtubeIdFromLink(link) == it.id } != true) {
            controller.check(link)
        }
    }

    private fun startDirectDownload(link: String) {
        overlayScreen = "downloading"
        controller.downloadDirect(link)
    }

    private fun maybeAutoUpdateCheck() {
        val repo = controller.settings.updateRepo
        if (repo.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - controller.settings.lastUpdateCheck < 6 * 3600_000L) return
        controller.settings.lastUpdateCheck = now
        checkForUpdate(manual = false)
    }

    private fun checkForUpdate(manual: Boolean) {
        val repo = controller.settings.updateRepo
        if (repo.isBlank()) {
            if (manual) toast("Enter GitHub repo owner/name first bro.")
            return
        }
        if (manual) toast("Checking for updates...")
        Thread {
            val release = try {
                com.npro.youtubedownloader.utils.Updater.latestRelease(repo)
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                when {
                    release == null ->
                        if (manual) toast("No release found on GitHub bro.")
                    com.npro.youtubedownloader.utils.Updater.compareVersions(
                        release.version,
                        com.npro.youtubedownloader.utils.Updater.CURRENT_VERSION
                    ) > 0 -> showUpdateDialog(release)
                    manual -> toast("You have the latest version bro.")
                }
            }
        }.start()
    }

    private fun showUpdateDialog(
        release: com.npro.youtubedownloader.utils.Updater.Release
    ) {
        val notes = release.notes.ifBlank { "Bug fixes and improvements." }
        android.app.AlertDialog.Builder(this)
            .setTitle("Update available: V${release.version}")
            .setMessage(notes.take(600))
            .setPositiveButton("DOWNLOAD NOW") { _, _ ->
                downloadAndInstallUpdate(release)
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun downloadAndInstallUpdate(
        release: com.npro.youtubedownloader.utils.Updater.Release
    ) {
        toast("Downloading update...")
        Thread {
            val dest = java.io.File(
                java.io.File(cacheDir, "updates"), release.apkName
            )
            var lastPct = -10
            val ok = com.npro.youtubedownloader.utils.Updater.downloadApk(
                release.apkUrl, dest
            ) { pct ->
                if (pct - lastPct >= 25) {
                    lastPct = pct
                    runOnUiThread { toast("Update downloading $pct%") }
                }
            }
            runOnUiThread {
                if (!ok) {
                    toast("Update download failed bro. Check internet.")
                } else {
                    installApk(dest)
                }
            }
        }.start()
    }

    private fun installApk(file: java.io.File) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26 &&
                !packageManager.canRequestPackageInstalls()
            ) {
                toast("Allow install from NPRO, then tap update again.")
                startActivity(
                    Intent(
                        android.provider.Settings
                            .ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
                return
            }
            val uri = Uri.parse(
                "content://$packageName.fileprovider/${file.name}"
            )
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            toast("Install failed: ${e.message}")
        }
    }

    private fun clipboardLink(): String? {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)
                ?.coerceToText(this)?.toString()?.trim() ?: return null
            if (text.startsWith("http") &&
                (text.contains("youtube.com") || text.contains("youtu.be") ||
                    text.contains("tiktok.com") || text.contains("facebook.com") ||
                    text.contains("fb.watch"))
            ) text else null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildQueueScreen(): ScrollView {
        val col = screenColumn()
        col.addView(topBar("Download Queue") {
            overlayScreen = ""; buildAll()
        })
        col.addView(spacer(12))
        col.addView(
            tv(
                "Paste many links, one per line. YouTube, TikTok, " +
                    "Facebook and direct files download one by one " +
                    "at your default quality.",
                14f, Theme.MUTED
            )
        )
        col.addView(spacer(14))
        val input = EditText(this).apply {
            hint = "https://youtube.com/watch?v=...\nhttps://tiktok.com/@.../video/...\nhttps://facebook.com/share/v/..."
            setHintTextColor(Theme.MUTED)
            setTextColor(Theme.TEXT)
            textSize = 14f
            gravity = Gravity.TOP
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220)
            )
        }
        col.addView(input)
        col.addView(spacer(14))
        col.addView(primaryButton("download", "START QUEUE", 58) {
            val links = input.text.toString().lines()
                .map { it.trim() }.filter { it.startsWith("http") }
            if (links.isEmpty()) {
                toast("Paste at least one link bro.")
            } else if (queueRunning) {
                toast("Queue already running bro.")
            } else {
                runQueue(links)
            }
        })
        if (queueStatus.isNotEmpty()) {
            col.addView(spacer(14))
            col.addView(emptyCard("Queue", queueStatus, "download"))
        }
        return scrollScreen(col)
    }

    private fun runQueue(links: List<String>) {
        queueRunning = true
        queueStatus = "Starting ${links.size} downloads..."
        overlayScreen = "downloading"
        buildAll()
        Thread {
            var done = 0
            var failed = 0
            for ((index, link) in links.withIndex()) {
                queueStatus = "Downloading ${index + 1} of ${links.size}"
                runOnUiThread { toast(queueStatus) }
                if (Format.youtubeIdFromLink(link) != null) {
                    controller.download(
                        link, controller.settings.quality, controller.settings.format
                    )
                } else {
                    controller.downloadDirect(link)
                }
                Thread.sleep(600)
                while (controller.isBusy) Thread.sleep(800)
                if (controller.state == DlState.DONE) done++ else failed++
            }
            queueRunning = false
            queueStatus = "Queue finished: $done done, $failed failed."
            runOnUiThread {
                toast(queueStatus)
                overlayScreen = ""
                tab = "downloads"
                buildAll()
            }
        }.start()
    }

    // ---------- Home ----------

    private fun buildHomeScreen(): ScrollView {
        val col = screenColumn()
        val header = row()
        val logoBox = FrameLayout(this).apply {
            background = Theme.rounded(this@MainActivity, accent, 10)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(32))
        }
        logoBox.addView(icon("play", 18, Color.WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        })
        header.addView(logoBox)
        val titleCol = column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(10), 0, 0, 0)
        }
        titleCol.addView(tv("NPRO", 24f, Theme.TEXT, bold = true))
        titleCol.addView(tv("YouTube • TikTok • Facebook", 12f, Theme.MUTED))
        header.addView(titleCol)
        header.addView(iconButton("download", "Download queue") {
            overlayScreen = "queue"; buildAll()
        })
        header.addView(iconButton("bell", "Notifications") {
            tab = "profile"; buildAll()
            toast("Notification settings are in Profile bro.")
        })
        header.addView(iconButton("gear", "Settings") {
            tab = "profile"; buildAll()
        })
        col.addView(header)
        col.addView(spacer(16))

        col.addView(searchBar("Search or paste link..."))
        col.addView(spacer(12))
        clipboardLink()?.let { clip ->
            val banner = row().apply {
                background = Theme.rounded(
                    this@MainActivity, Theme.CARD, 16, accent, 1
                )
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isClickable = true
                setOnClickListener { handleSearchInput(clip) }
            }
            banner.addView(icon("link", 22, accent))
            val bt = column().apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
                setPadding(dp(10), 0, 0, 0)
            }
            bt.addView(tv("Link copied - tap to download", 15f, Theme.TEXT, bold = true))
            bt.addView(tv(clip, 12f, Theme.MUTED).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            banner.addView(bt)
            col.addView(banner)
            col.addView(spacer(12))
        }

        val grid1 = row()
        grid1.addView(platformCard("youtube", "YouTube", "Watch & Download", accent, "play"))
        grid1.addView(platformCard("tiktok", "TikTok", "Paste public link", Theme.CARD, "music"))
        col.addView(grid1)
        col.addView(spacer(10))
        val grid2 = row()
        grid2.addView(platformCard("facebook", "Facebook", "Paste public link", Theme.CARD, "user"))
        grid2.addView(platformCard("more", "More", "Direct file link", Theme.CARD, "dots"))
        col.addView(grid2)
        col.addView(spacer(8))
        col.addView(
            tv(
                when (platform) {
                    "tiktok" -> "TikTok: paste a public video link above, then tap search."
                    "facebook" -> "Facebook: paste a public video link above, then tap search."
                    "more" -> "More: paste a direct MP4 / WebM / MP3 file link above."
                    else -> "YouTube: search videos or paste a link. Only download videos you own or have permission to save."
                },
                12f, Theme.MUTED
            )
        )
        col.addView(spacer(20))

        col.addView(sectionTitle("Khmer Recommended", "See All >") {
            tab = "explore"
            exploreCategory = "All"
            exploreQuery = ""
            if (exploreResults.isEmpty() && !exploreLoading) {
                loadExplore(categoryQuery("All"))
            }
            buildAll()
        })
        col.addView(spacer(10))
        when {
            trendingLoading && trending.isEmpty() -> col.addView(loadingRow("Loading Khmer videos..."))
            trendingError.isNotEmpty() && trending.isEmpty() -> {
                col.addView(emptyCard("Khmer videos could not load.", trendingError, "search"))
                col.addView(spacer(8))
                col.addView(secondaryButton("RETRY") { loadTrending(); buildAll() })
            }
            trending.isEmpty() -> col.addView(emptyCard("No Khmer videos yet.", "Tap RETRY or search above."))
            else -> for (video in trending.take(5)) col.addView(videoCard(video))
        }
        col.addView(spacer(16))

        val recent = controller.db.downloads().take(3)
        col.addView(sectionTitle("Recently Downloaded", "See All >") {
            tab = "downloads"; buildAll()
        })
        col.addView(spacer(10))
        if (recent.isEmpty()) {
            col.addView(emptyCard("Nothing downloaded yet.", "Your saved files will show here."))
        } else {
            for (item in recent) col.addView(fileRow(item, showDelete = false))
        }
        col.addView(spacer(16))
        col.addView(tv("NPRO V7.13 ANDROID  •  Developer: NPRO", 12f, Theme.MUTED, bold = true))
        return scrollScreen(col)
    }

    private fun searchBar(hint: String, initialText: String = ""): LinearLayout {
        val bar = row()
        val input = EditText(this).apply {
            this.hint = hint
            setHintTextColor(Theme.MUTED)
            setTextColor(Theme.TEXT)
            textSize = 15f
            setSingleLine(true)
            background = Theme.rounded(this@MainActivity, Theme.CARD, 999, Theme.BORDER, 1)
            setPadding(dp(18), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
            if (initialText.isNotEmpty()) setText(initialText)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, _, _ ->
                handleSearchInput(text.toString())
                true
            }
        }
        bar.addView(input)
        val paste = tv("PASTE", 12f, Theme.TEXT, bold = true).apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD2, 999)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) }
            isClickable = true
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip: ClipData? = cm.primaryClip
                val text = clip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
                if (text.isNullOrBlank()) toast("Clipboard is empty bro.")
                else input.setText(text.trim())
            }
        }
        bar.addView(paste)
        val searchBtn = FrameLayout(this).apply {
            background = Theme.rounded(this@MainActivity, accent, 999)
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply {
                leftMargin = dp(8)
            }
            isClickable = true
            contentDescription = "Search"
            setOnClickListener { handleSearchInput(input.text.toString()) }
        }
        searchBtn.addView(icon("search", 24, Color.WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
        })
        bar.addView(searchBtn)
        return bar
    }

    private fun platformCard(
        key: String, name: String, sub: String, fill: Int, iconType: String
    ): LinearLayout {
        val selected = platform == key
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Theme.rounded(
                this@MainActivity, fill, 16,
                if (selected) accent else Theme.BORDER, if (selected) 2 else 1
            )
            layoutParams = LinearLayout.LayoutParams(0, dp(96), 1f).apply {
                leftMargin = dp(4); rightMargin = dp(4)
            }
            isClickable = true
            contentDescription = name
            setOnClickListener {
                platform = key
                if (key == "youtube") {
                    tab = "explore"
                    if (exploreResults.isEmpty() && !exploreLoading) {
                        loadExplore(categoryQuery(exploreCategory))
                    }
                    buildAll()
                } else {
                    platformWatchLink = ""
                    platformPreview = null
                    platformPreviewLink = ""
                    platformCheckError = ""
                    overlayScreen = "platform"
                    buildAll()
                }
            }
        }
        if (key == "facebook") {
            card.addView(tv("f", 34f, Color.rgb(24, 119, 242), bold = true).apply {
                gravity = Gravity.CENTER
            })
        } else {
            card.addView(icon(iconType, 30, if (fill == accent) Color.WHITE else Theme.TEXT))
        }
        card.addView(tv(name, 17f, if (fill == accent) Color.WHITE else Theme.TEXT, bold = true)
            .apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
        card.addView(tv(sub, 11f, if (fill == accent) Color.WHITE else Theme.MUTED)
            .apply { gravity = Gravity.CENTER })
        return card
    }

    private fun loadingRow(text: String): LinearLayout {
        val r = row().apply { gravity = Gravity.CENTER }
        r.addView(ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(accent)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
        })
        r.addView(tv("  $text", 14f, Theme.MUTED))
        return r
    }

    private fun emptyCard(title: String, sub: String, iconType: String = "download"): LinearLayout {
        val card = column().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(18), dp(20), dp(18), dp(20))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        card.addView(icon(iconType, 40, Theme.MUTED))
        card.addView(tv(title, 16f, Theme.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        card.addView(tv(sub, 13f, Theme.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        })
        return card
    }

    private fun videoCard(video: SearchVideo): LinearLayout {
        val card = column().apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(18) }
            isClickable = true
            setOnClickListener { openPlayer(video) }
        }
        val metrics = resources.displayMetrics
        val contentWidthDp = minOf(metrics.widthPixels / metrics.density, 720f) - 32f
        val thumbHeight = (contentWidthDp * 9f / 16f).toInt().coerceAtLeast(160)
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(thumbHeight)
            )
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setBackgroundColor(Theme.CARD2)
            background = Theme.rounded(this@MainActivity, Theme.CARD2, 14)
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        frame.addView(thumb)
        loadThumb(thumb, video.thumbnailUrl)
        if (video.durationText.isNotEmpty()) {
            frame.addView(tv(video.durationText, 12f, Color.WHITE, bold = true).apply {
                background = Theme.rounded(
                    this@MainActivity, Color.argb(210, 0, 0, 0), 6
                )
                setPadding(dp(7), dp(3), dp(7), dp(3))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    rightMargin = dp(8); bottomMargin = dp(8)
                }
            })
        }
        card.addView(frame)
        val meta = row().apply { setPadding(dp(2), dp(10), 0, 0) }
        val texts = column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(tv(video.title, 16f, Theme.TEXT, bold = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        texts.addView(
            tv(
                listOf(video.channel, video.viewsText).filter { it.isNotEmpty() }
                    .joinToString("  •  "),
                13f, Theme.MUTED
            ).apply { setPadding(0, dp(4), 0, 0) }
        )
        meta.addView(texts)
        val dots = iconButton("dots", "More actions") {}
        dots.setOnClickListener { showVideoMenu(dots, video) }
        meta.addView(dots)
        card.addView(meta)
        return card
    }

    private fun showVideoMenu(anchor: View, video: SearchVideo) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add("Download")
        menu.menu.add("Share")
        menu.menu.add("Open in YouTube")
        menu.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "Download" -> openDownload("https://www.youtube.com/watch?v=${video.id}")
                "Share" -> shareText("https://www.youtube.com/watch?v=${video.id}")
                else -> openUrl("https://www.youtube.com/watch?v=${video.id}")
            }
            true
        }
        menu.show()
    }

    private fun shareText(text: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(intent, "Share"))
        } catch (_: Exception) {
            toast("Cannot share bro.")
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            toast("No app can open this link bro.")
        }
    }

    // ---------- Explore ----------

    private fun buildExploreScreen(): ScrollView {
        val col = screenColumn()
        val header = row()
        val logoBox = FrameLayout(this).apply {
            background = Theme.rounded(this@MainActivity, accent, 8)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(28))
        }
        logoBox.addView(icon("play", 15, Color.WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER)
        })
        header.addView(logoBox)
        header.addView(tv("  YouTube", 22f, Theme.TEXT, bold = true))
        val sp = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        header.addView(sp)
        header.addView(iconButton("search", "Search") {
            tab = "home"; buildAll()
        })
        col.addView(header)
        col.addView(spacer(12))
        col.addView(searchBar("Search YouTube or paste link...", exploreQuery))
        col.addView(spacer(14))
        val chips = row()
        for (cat in listOf("All", "Music", "Live", "Gaming")) {
            chips.addView(chip(cat, exploreCategory == cat && exploreQuery.isEmpty()) {
                exploreCategory = cat
                exploreQuery = ""
                exploreResults = emptyList()
                loadExplore(categoryQuery(cat))
                buildAll()
            })
        }
        col.addView(chips)
        col.addView(spacer(16))
        if (exploreQuery.isNotEmpty()) {
            col.addView(tv("Results for \"$exploreQuery\"", 16f, Theme.TEXT, bold = true))
            col.addView(spacer(10))
        }
        when {
            exploreLoading && exploreResults.isEmpty() ->
                col.addView(loadingRow("Searching YouTube..."))
            exploreError.isNotEmpty() && exploreResults.isEmpty() -> {
                col.addView(emptyCard("Search could not load.", exploreError, "search"))
                col.addView(spacer(8))
                col.addView(secondaryButton("RETRY") {
                    loadExplore(exploreQuery.ifEmpty { categoryQuery(exploreCategory) })
                    buildAll()
                })
            }
            exploreResults.isEmpty() ->
                col.addView(emptyCard("No videos yet.", "Search above or pick a category."))
            else -> for (video in exploreResults) col.addView(videoCard(video))
        }
        return scrollScreen(col)
    }

    // ---------- Player (official YouTube embed) ----------

    private fun openPlayer(video: SearchVideo) {
        playerVideo = video
        controller.recordWatched(
            "https://www.youtube.com/watch?v=${video.id}", video.id, video.title
        )
        openBrowser(
            "YouTube",
            "https://m.youtube.com/watch?v=${video.id}"
        )
    }

    private fun openBrowser(title: String, url: String) {
        browserTitle = title
        browserUrl = url
        overlayScreen = "browser"
        buildAll()
    }

    private fun buildBrowserScreen(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.BG)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val toolbar = row().apply {
            setPadding(dp(4), dp(6), dp(8), dp(2))
        }
        toolbar.addView(iconButton("back", "Back") {
            val wv = browserWebView
            if (wv != null && wv.canGoBack()) wv.goBack()
            else {
                browserWebView?.destroy(); browserWebView = null
                overlayScreen = ""; buildAll()
            }
        })
        val titleCol = column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(tv(browserTitle, 18f, Theme.TEXT, bold = true))
        browserUrlView = tv(browserUrl, 11f, Theme.MUTED).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        titleCol.addView(browserUrlView)
        toolbar.addView(titleCol)
        toolbar.addView(iconButton("search", "Reload") {
            browserWebView?.reload()
        })
        val dlBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.gradientButton(this@MainActivity, controller.settings.theme, 999)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)
            ).apply { leftMargin = dp(4) }
            setPadding(dp(14), 0, dp(16), 0)
            isClickable = true
            contentDescription = "Download current video"
            setOnClickListener { downloadCurrentBrowserVideo() }
        }
        dlBtn.addView(icon("download", 20, Color.WHITE))
        dlBtn.addView(tv(" DOWNLOAD", 14f, Color.WHITE, bold = true))
        toolbar.addView(dlBtn)
        root.addView(toolbar)

        browserProgress = ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)
            )
        }
        root.addView(browserProgress)

        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mixedContentMode =
                android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 13; SM-S918B) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
            val cookieManager = android.webkit.CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView, request: android.webkit.WebResourceRequest
                ): Boolean {
                    val scheme = request.url.scheme?.lowercase()
                    // Block TikTok/Facebook app deep links (snssdk://, fb://,
                    // intent://) that crash the page with ERR_UNKNOWN_URL_SCHEME.
                    return scheme != "http" && scheme != "https"
                }

                override fun onPageFinished(view: WebView, url: String) {
                    browserUrlView?.text = url
                    browserProgress?.visibility = View.GONE
                }

                override fun doUpdateVisitedHistory(
                    view: WebView, url: String, isReload: Boolean
                ) {
                    browserUrlView?.text = url
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    browserProgress?.progress = newProgress
                    browserProgress?.visibility =
                        if (newProgress >= 100) View.GONE else View.VISIBLE
                }

                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    customView = view
                    (window.decorView as FrameLayout).addView(
                        view,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                }

                override fun onHideCustomView() {
                    hideCustomView()
                }
            }
            loadUrl(browserUrl)
        }
        browserWebView = wv
        root.addView(wv)
        return root
    }

    private fun downloadCurrentBrowserVideo() {
        val url = browserWebView?.url ?: browserUrl
        when {
            Format.youtubeIdFromLink(url) != null -> {
                browserWebView?.destroy(); browserWebView = null
                openDownload(url)
                buildAll()
            }
            url.contains("tiktok.com") && url.contains("/video/") -> {
                browserWebView?.destroy(); browserWebView = null
                overlayScreen = "downloading"
                controller.downloadDirect(url)
                buildAll()
            }
            url.contains("facebook.com") &&
                (url.contains("/watch") || url.contains("/videos/") ||
                    url.contains("fb.watch")) -> {
                browserWebView?.destroy(); browserWebView = null
                overlayScreen = "downloading"
                controller.downloadDirect(url)
                buildAll()
            }
            else -> toast("Open a video first, then tap DOWNLOAD bro.")
        }
    }

    private fun buildPlayerScreen(): ScrollView {
        val video = playerVideo
        val col = column()
        col.addView(row().apply {
            setPadding(dp(8), dp(8), dp(16), dp(4))
            addView(iconButton("back", "Back") {
                webView?.destroy(); webView = null
                overlayScreen = ""; buildAll()
            })
            addView(tv("Now Playing", 18f, Theme.TEXT, bold = true))
        })
        if (video == null) {
            col.addView(emptyCard("No video selected.", "Go back and tap a video."))
            return scrollScreen(col)
        }
        val playerMetrics = resources.displayMetrics
        val playerWidthDp = playerMetrics.widthPixels / playerMetrics.density
        val playerHeight = (playerWidthDp * 9f / 16f).toInt().coerceIn(200, 460)
        val playerFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(playerHeight)
            )
        }
        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    customView = view
                    (window.decorView as FrameLayout).addView(
                        view,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                }

                override fun onHideCustomView() {
                    hideCustomView()
                }
            }
            val embedHtml = """
                <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>html,body{margin:0;padding:0;background:#000;height:100%}
                iframe{width:100%;height:100%;border:0}</style></head>
                <body><iframe src="https://www.youtube-nocookie.com/embed/${video.id}?autoplay=1&rel=0&playsinline=1"
                allow="autoplay; encrypted-media; fullscreen; picture-in-picture"
                allowfullscreen></iframe></body></html>
            """.trimIndent()
            loadDataWithBaseURL(
                "https://www.youtube.com", embedHtml, "text/html", "utf-8", null
            )
        }
        webView = wv
        playerFrame.addView(wv)
        col.addView(playerFrame)

        val body = screenColumn()
        body.addView(tv(video.title, 19f, Theme.TEXT, bold = true))
        body.addView(
            tv(
                listOf(video.channel, video.viewsText).filter { it.isNotEmpty() }
                    .joinToString("  •  "),
                14f, Theme.MUTED
            ).apply { setPadding(0, dp(6), 0, 0) }
        )
        body.addView(spacer(14))
        val actions = row()
        val dlBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.gradientButton(this@MainActivity, controller.settings.theme, 999)
            layoutParams = LinearLayout.LayoutParams(0, dp(50), 1.4f)
            isClickable = true
            setOnClickListener {
                openDownload("https://www.youtube.com/watch?v=${video.id}")
                buildAll()
            }
        }
        dlBtn.addView(icon("download", 20, Color.WHITE))
        dlBtn.addView(tv(" Download", 15f, Color.WHITE, bold = true))
        actions.addView(dlBtn)
        actions.addView(chip("Share", false) {
            shareText("https://www.youtube.com/watch?v=${video.id}")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(50)
            ).apply { leftMargin = dp(8) }
            gravity = Gravity.CENTER
        })
        actions.addView(chip("YouTube", false) {
            openUrl("https://www.youtube.com/watch?v=${video.id}")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(50)
            ).apply { leftMargin = dp(8) }
            gravity = Gravity.CENTER
        })
        body.addView(actions)
        body.addView(spacer(8))
        body.addView(
            tv(
                "Playback uses the official YouTube player (quality, captions " +
                    "and fullscreen are in its menu). Preferred speed: " +
                    "${controller.settings.playerSpeed}x.",
                12f, Theme.MUTED
            )
        )
        body.addView(spacer(18))
        body.addView(sectionTitle("Up Next"))
        body.addView(spacer(10))
        relatedContainer = column()
        body.addView(relatedContainer)
        populateRelated()
        col.addView(body)
        return scrollScreen(col)
    }

    private fun populateRelated() {
        val container = relatedContainer ?: return
        container.removeAllViews()
        if (related.isEmpty()) {
            container.addView(loadingRow("Loading related videos..."))
        } else {
            for (rel in related.take(10)) container.addView(videoCard(rel))
        }
    }

    private fun hideCustomView() {
        customView?.let { (window.decorView as FrameLayout).removeView(it) }
        customView = null
    }

    // ---------- Download quality screen ----------

    private fun buildDownloadScreen(): ScrollView {
        val col = screenColumn()
        col.addView(topBar("Download Video") {
            overlayScreen = ""; buildAll()
        })
        col.addView(spacer(12))
        val info = controller.video?.takeIf {
            Format.youtubeIdFromLink(downloadLink) == it.id
        }
        if (info == null) {
            if (controller.state == DlState.ERROR) {
                col.addView(emptyCard("Could not check this video.", controller.statusText))
                col.addView(spacer(10))
                col.addView(primaryButton("search", "TRY AGAIN") {
                    controller.check(downloadLink)
                    buildAll()
                })
            } else {
                col.addView(loadingRow("Checking video..."))
                statusView = tv(controller.statusText, 14f, Theme.MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, 0)
                }
                col.addView(statusView)
            }
            return scrollScreen(col)
        }
        downloadBuiltForId = info.id
        if (info.videoByQuality[quality] == null && quality != "best") quality = "best"

        val summary = row().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Theme.CARD2)
            background = Theme.rounded(this@MainActivity, Theme.CARD2, 12)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(128), dp(76))
        }
        summary.addView(thumb)
        loadThumb(thumb, info.thumbnailUrl)
        val texts = column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(12), 0, 0, 0)
        }
        texts.addView(tv(info.title, 16f, Theme.TEXT, bold = true).apply {
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val best = info.videoByQuality["best"]
        texts.addView(
            tv(
                "${Format.duration(info.durationSec)}" +
                    (if (best != null) "  •  ${best.height}p Available" else "") +
                    (if (info.author.isNotEmpty()) "\n${info.author}" else ""),
                13f, Theme.MUTED
            ).apply { setPadding(0, dp(5), 0, 0) }
        )
        summary.addView(texts)
        col.addView(summary)
        col.addView(spacer(18))

        col.addView(tv("Quality", 18f, Theme.TEXT, bold = true))
        col.addView(spacer(8))
        val qualityLabels = listOf(
            "best" to "BEST AVAILABLE",
            "4320" to "4320p (8K)",
            "2160" to "2160p (4K)",
            "1440" to "1440p (2K)",
            "1080" to "1080p (Full HD)",
            "720" to "720p (HD)",
            "480" to "480p (SD)",
            "360" to "360p (Low)"
        )
        for ((key, label) in qualityLabels) {
            val stream = info.videoByQuality[key]
            val unavailable = stream == null
            val selected = quality == key && !unavailable
            val option = row().apply {
                background = if (selected) {
                    Theme.rounded(this@MainActivity, Theme.CARD2, 999, accent, 2)
                } else {
                    Theme.rounded(this@MainActivity, Theme.BG, 999)
                }
                setPadding(dp(16), dp(13), dp(16), dp(13))
                alpha = if (unavailable) 0.38f else 1f
                isClickable = true
                setOnClickListener {
                    if (unavailable) {
                        toast("This video has no real $label stream bro.")
                    } else {
                        quality = key
                        controller.settings.quality = key
                        buildAll()
                    }
                }
            }
            val radio = FrameLayout(this).apply {
                background = Theme.rounded(
                    this@MainActivity, Theme.BG, 999,
                    if (selected) accent else Theme.MUTED, 2
                )
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
            }
            if (selected) {
                radio.addView(View(this).apply {
                    background = Theme.rounded(this@MainActivity, accent, 999)
                    layoutParams = FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER)
                })
            }
            option.addView(radio)
            option.addView(tv("   $label", 16f, Theme.TEXT, bold = selected))
            if (stream?.hdr == true) {
                option.addView(tv(" HDR ", 11f, Color.BLACK, bold = true).apply {
                    background = Theme.rounded(this@MainActivity, Theme.GOLD, 6)
                    setPadding(dp(6), dp(2), dp(6), dp(2))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(10) }
                })
            }
            val sp = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
            option.addView(sp)
            option.addView(
                tv(
                    when {
                        unavailable -> "Not available"
                        stream != null -> "${stream.resolutionLabel} ${stream.codec}"
                        else -> ""
                    },
                    12f, if (unavailable) Theme.MUTED else Theme.GREEN, bold = true
                )
            )
            col.addView(option)
        }
        col.addView(spacer(16))

        col.addView(tv("Format", 18f, Theme.TEXT, bold = true))
        col.addView(spacer(8))
        val formatRow = row()
        formatRow.addView(formatCard("mp4", "MP4", "Video", "video"))
        formatRow.addView(formatCard("mp3", "MP3", "Audio", "music"))
        col.addView(formatRow)
        col.addView(spacer(12))
        val size = info.estimateBytes(quality, format)
        if (size > 0) {
            col.addView(
                tv("Size about ${Format.bytes(size)}", 14f, Theme.MUTED, bold = true)
                    .apply { gravity = Gravity.CENTER }
            )
            col.addView(spacer(10))
        }
        col.addView(primaryButton("download", "Download Now", 58) {
            controller.settings.quality = quality
            controller.settings.format = format
            overlayScreen = "downloading"
            controller.download(downloadLink, quality, format)
            buildAll()
        })
        col.addView(spacer(10))
        statusView = tv(controller.statusText, 13f, Theme.MUTED).apply {
            gravity = Gravity.CENTER
        }
        col.addView(statusView)
        return scrollScreen(col)
    }

    private fun formatCard(key: String, label: String, sub: String, iconType: String): LinearLayout {
        val selected = format == key
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = if (selected) {
                Theme.gradientButton(this@MainActivity, controller.settings.theme, 16)
            } else {
                Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                leftMargin = dp(4); rightMargin = dp(4)
            }
            isClickable = true
            setOnClickListener {
                format = key
                controller.settings.format = key
                buildAll()
            }
        }
        card.addView(icon(iconType, 26, if (selected) Color.WHITE else Theme.TEXT))
        val texts = column().apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(10), 0, 0, 0)
        }
        texts.addView(tv(label, 17f, if (selected) Color.WHITE else Theme.TEXT, bold = true))
        texts.addView(tv(sub, 12f, if (selected) Color.WHITE else Theme.MUTED))
        card.addView(texts)
        return card
    }

    // ---------- Downloading dashboard ----------

    private fun buildDownloadingScreen(): ScrollView {
        val col = screenColumn()
        col.addView(topBar("Downloading...") {
            overlayScreen = ""; buildAll()
        })
        col.addView(spacer(10))
        val ringBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(230)
            )
        }
        ring = RingProgress(this, accent).apply {
            layoutParams = FrameLayout.LayoutParams(dp(220), dp(220), Gravity.CENTER)
        }
        ringBox.addView(ring)
        speedView = tv("", 15f, Theme.MUTED, bold = true).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { topMargin = dp(64) }
        }
        ringBox.addView(speedView)
        col.addView(ringBox)
        col.addView(spacer(12))

        val summary = row().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val texts = column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(
            tv(
                controller.activeTitle.ifEmpty { controller.video?.title ?: "Preparing..." },
                16f, Theme.TEXT, bold = true
            ).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        )
        sizeView = tv("", 14f, Theme.MUTED).apply { setPadding(0, dp(5), 0, 0) }
        texts.addView(sizeView)
        summary.addView(texts)
        col.addView(summary)
        col.addView(spacer(16))

        val stats = row()
        stats.addView(icon("bolt", 22, Theme.GOLD))
        etaView = tv("", 16f, Theme.TEXT, bold = true)
        stats.addView(etaView)
        col.addView(stats)
        col.addView(spacer(8))
        graphView = SpeedGraphView(this, accent, controller).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)
            )
        }
        col.addView(graphView)
        col.addView(spacer(16))

        val buttons = row()
        dlButtons = buttons
        pauseBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.gradientButton(this@MainActivity, controller.settings.theme, 999)
            layoutParams = LinearLayout.LayoutParams(0, dp(56), 1.2f)
            isClickable = true
            setOnClickListener {
                if (controller.state == DlState.PAUSED) controller.resume()
                else controller.pause()
                refreshDynamic()
            }
        }
        buttons.addView(pauseBtn)
        val cancelBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.rounded(this@MainActivity, Theme.CARD, 999, accent, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                leftMargin = dp(10)
            }
            isClickable = true
            setOnClickListener {
                controller.stop()
                refreshDynamic()
            }
        }
        cancelBtn.addView(icon("x", 20, accent))
        cancelBtn.addView(tv(" Cancel", 16f, accent, bold = true))
        buttons.addView(cancelBtn)
        col.addView(buttons)
        col.addView(spacer(16))

        val details = column().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        details.addView(tv("Download Details", 16f, Theme.TEXT, bold = true))
        details.addView(spacer(8))
        details.addView(detailRow("Format", controller.activeFormatLabel))
        details.addView(detailRow("Quality", controller.activeLabel))
        details.addView(detailRow("Save to", "/${controller.activeSavePath}"))
        col.addView(details)
        col.addView(spacer(14))
        statusView = tv(controller.statusText, 14f, Theme.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
        }
        col.addView(statusView)
        col.addView(spacer(12))
        doneActions = column()
        col.addView(doneActions)
        return scrollScreen(col)
    }

    private fun detailRow(label: String, value: String): LinearLayout {
        val r = row().apply { setPadding(0, dp(4), 0, dp(4)) }
        r.addView(tv(label, 14f, Theme.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(dp(90), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        r.addView(tv(":  $value", 14f, Theme.TEXT, bold = true))
        return r
    }

    private fun refreshDynamic() {
        statusView?.text = controller.statusText
        ring?.percent = controller.percent
        ring?.accent = accent
        speedView?.text = if (controller.speedBps > 0) {
            "${Format.speed(controller.speedBps)}"
        } else ""
        etaView?.text = buildString {
            if (controller.speedBps > 0) append(" ${Format.speed(controller.speedBps)}")
            if (controller.etaSec >= 0) append("     ${Format.eta(controller.etaSec)} left")
        }
        sizeView?.text = if (controller.totalBytes > 0) {
            "${Format.bytes(controller.downloadedBytes)} / ${Format.bytes(controller.totalBytes)}"
        } else if (controller.downloadedBytes > 0) {
            Format.bytes(controller.downloadedBytes)
        } else ""
        graphView?.invalidate()
        dlButtons?.visibility =
            if (controller.isBusy) View.VISIBLE else View.GONE
        pauseBtn?.let { btn ->
            btn.removeAllViews()
            val paused = controller.state == DlState.PAUSED
            val busy = controller.isBusy
            btn.alpha = if (busy) 1f else 0.45f
            btn.addView(icon(if (paused) "play" else "pause", 20, Color.WHITE))
            btn.addView(tv(if (paused) " Resume" else " Pause", 16f, Color.WHITE, bold = true))
        }
        doneActions?.let { container ->
            container.removeAllViews()
            if (controller.state == DlState.DONE) {
                container.addView(primaryButton("folder", "OPEN DOWNLOADS") {
                    overlayScreen = ""
                    tab = "downloads"
                    buildAll()
                })
            } else if (controller.state == DlState.ERROR ||
                controller.state == DlState.CANCELLED
            ) {
                container.addView(secondaryButton("BACK") {
                    overlayScreen = ""
                    buildAll()
                })
            }
        }
    }


    // ---------- TikTok / Facebook / More watch screen ----------

    private fun platformName(): String = when (platform) {
        "tiktok" -> "TikTok"
        "facebook" -> "Facebook"
        else -> "Direct Link"
    }

    private fun checkPlatformLink(link: String) {
        platformWatchLink = link
        platformChecking = true
        platformCheckError = ""
        platformPreview = null
        buildAll()
        Thread {
            try {
                val media = DirectRepository.resolve(link)
                runOnUiThread {
                    platformChecking = false
                    platformPreview = media
                    platformPreviewLink = link
                    buildAll()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    platformChecking = false
                    platformCheckError = e.message ?: "Check failed."
                    buildAll()
                }
            }
        }.start()
    }

    private fun buildPlatformScreen(): ScrollView {
        val col = screenColumn()
        col.addView(topBar(platformName()) {
            platformWebView?.destroy(); platformWebView = null
            overlayScreen = ""; buildAll()
        })
        col.addView(spacer(12))
        col.addView(
            tv(
                when (platform) {
                    "tiktok" -> "Paste a public TikTok video link, then tap CHECK VIDEO."
                    "facebook" -> "Paste a public Facebook video link, then tap CHECK VIDEO."
                    else -> "Paste a direct MP4 / WebM / MP3 file link, then tap DOWNLOAD NOW."
                },
                14f, Theme.MUTED
            )
        )
        col.addView(spacer(12))
        val input = EditText(this).apply {
            hint = "Paste ${platformName()} link..."
            setHintTextColor(Theme.MUTED)
            setTextColor(Theme.TEXT)
            textSize = 15f
            setSingleLine(true)
            background = Theme.rounded(this@MainActivity, Theme.CARD, 999, Theme.BORDER, 1)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)
            )
            if (platformWatchLink.isNotEmpty()) setText(platformWatchLink)
        }
        col.addView(input)
        col.addView(spacer(10))
        val actions = row()
        val checkBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.gradientButton(this@MainActivity, controller.settings.theme, 999)
            layoutParams = LinearLayout.LayoutParams(0, dp(54), 1.2f)
            isClickable = true
            setOnClickListener {
                val link = input.text.toString().trim()
                if (link.isEmpty()) {
                    toast("Paste a ${platformName()} link first bro.")
                } else {
                    checkPlatformLink(link)
                }
            }
        }
        checkBtn.addView(icon("search", 20, Color.WHITE))
        checkBtn.addView(
            tv(
                if (platformChecking) " CHECKING..." else " CHECK VIDEO",
                15f, Color.WHITE, bold = true
            )
        )
        actions.addView(checkBtn)
        val pasteBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.rounded(this@MainActivity, Theme.CARD2, 999, Theme.BORDER, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                leftMargin = dp(10)
            }
            isClickable = true
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.getItemAt(0)
                    ?.coerceToText(this@MainActivity)?.toString()
                if (text.isNullOrBlank()) toast("Clipboard is empty bro.")
                else input.setText(text.trim())
            }
        }
        pasteBtn.addView(icon("link", 20, Theme.TEXT))
        pasteBtn.addView(tv(" PASTE", 15f, Theme.TEXT, bold = true))
        actions.addView(pasteBtn)
        col.addView(actions)
        col.addView(spacer(16))

        val preview = platformPreview
        when {
            platformChecking -> col.addView(
                loadingRow("Checking ${platformName()} video...")
            )
            platformCheckError.isNotEmpty() -> col.addView(
                emptyCard("Could not check this video.", platformCheckError)
            )
            preview != null -> {
                val card = column().apply {
                    background = Theme.rounded(
                        this@MainActivity, Theme.CARD, 18, Theme.BORDER, 1
                    )
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                }
                val metrics = resources.displayMetrics
                val widthDp = minOf(metrics.widthPixels / metrics.density, 720f) - 60f
                val thumbHeight = if (platform == "tiktok") {
                    (widthDp * 4f / 5f).toInt().coerceIn(260, 520)
                } else {
                    (widthDp * 9f / 16f).toInt().coerceAtLeast(180)
                }
                val thumbFrame = FrameLayout(this).apply {
                    background = Theme.rounded(this@MainActivity, Theme.CARD2, 14)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(thumbHeight)
                    )
                }
                val thumb = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                thumbFrame.addView(thumb)
                if (preview.thumbnailUrl.isNotEmpty()) {
                    loadThumb(thumb, preview.thumbnailUrl)
                }
                val badge = tv(
                    " ${platformName().uppercase()} ", 12f, Color.WHITE, bold = true
                ).apply {
                    background = Theme.rounded(this@MainActivity, accent, 8)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.START
                    ).apply { leftMargin = dp(10); topMargin = dp(10) }
                }
                thumbFrame.addView(badge)
                card.addView(thumbFrame)
                card.addView(spacer(12))
                card.addView(tv(preview.title, 17f, Theme.TEXT, bold = true))
                card.addView(spacer(4))
                card.addView(
                    tv(
                        "${platformName()} \u2022 ${preview.ext.uppercase()} \u2022 " +
                            "Best available quality",
                        13f, Theme.MUTED
                    )
                )
                col.addView(card)
                col.addView(spacer(14))
                col.addView(primaryButton("download", "DOWNLOAD NOW", 58) {
                    controller.downloadResolved(preview, platformPreviewLink)
                    overlayScreen = "downloading"
                    buildAll()
                })
            }
            else -> col.addView(
                emptyCard(
                    "Download ${platformName()} videos.",
                    "Paste a public ${platformName()} video link above, " +
                        "tap CHECK VIDEO to see the preview thumbnail, " +
                        "then DOWNLOAD NOW. Private or login-only videos " +
                        "cannot download. Only download videos you own or " +
                        "have permission to save.",
                    "download"
                )
            )
        }
        return scrollScreen(col)
    }

    private fun buildDownloadsScreen(): ScrollView {
        val col = screenColumn()
        col.addView(tv("Downloads", 26f, Theme.TEXT, bold = true))
        col.addView(spacer(14))
        val searchInput = EditText(this).apply {
            hint = "Search downloads..."
            setHintTextColor(Theme.MUTED)
            setTextColor(Theme.TEXT)
            textSize = 15f
            setSingleLine(true)
            background = Theme.rounded(this@MainActivity, Theme.CARD, 999, Theme.BORDER, 1)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
            )
            setText(dlSearch)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {
                    dlSearch = c?.toString().orEmpty()
                }
                override fun afterTextChanged(e: android.text.Editable?) {}
            })
        }
        searchInput.imeOptions =
            android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        searchInput.setOnEditorActionListener { _, _, _ -> buildAll(); true }
        col.addView(searchInput)
        col.addView(spacer(14))

        val all = controller.db.downloads()
        val videos = all.filter { it.format != "mp3" }
        val audios = all.filter { it.format == "mp3" }
        val chips = row()
        chips.addView(chip("All (${all.size})", dlCategory == "all") {
            dlCategory = "all"; buildAll()
        })
        chips.addView(chip("Videos (${videos.size})", dlCategory == "video") {
            dlCategory = "video"; buildAll()
        })
        chips.addView(chip("Audio (${audios.size})", dlCategory == "audio") {
            dlCategory = "audio"; buildAll()
        })
        col.addView(chips)
        col.addView(spacer(10))
        val sortRow = row()
        for ((key, label) in listOf("newest" to "Newest", "size" to "Size", "name" to "Name")) {
            sortRow.addView(chip("Sort: $label", dlSort == key) {
                dlSort = key; buildAll()
            })
        }
        col.addView(sortRow)
        col.addView(spacer(16))

        var files = when (dlCategory) {
            "video" -> videos
            "audio" -> audios
            else -> all
        }
        if (dlSearch.isNotBlank()) {
            files = files.filter { it.fileName.contains(dlSearch, ignoreCase = true) }
        }
        files = when (dlSort) {
            "size" -> files.sortedByDescending { it.sizeBytes }
            "name" -> files.sortedBy { it.fileName.lowercase() }
            else -> files.sortedByDescending { it.createdAt }
        }
        if (controller.isBusy) {
            col.addView(
                emptyCard(
                    "Download in progress: ${controller.percent}%",
                    controller.activeTitle.ifEmpty { controller.statusText }
                ).apply {
                    isClickable = true
                    setOnClickListener {
                        overlayScreen = "downloading"; buildAll()
                    }
                }
            )
            col.addView(spacer(12))
        }
        if (files.isEmpty()) {
            col.addView(
                emptyCard(
                    if (dlSearch.isBlank()) "No downloaded files yet."
                    else "No files match your search.",
                    "Download a video from Home or Explore."
                )
            )
        } else {
            for (item in files) col.addView(fileRow(item, showDelete = true))
        }
        col.addView(spacer(14))
        val bottom = row()
        bottom.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.rounded(this@MainActivity, Theme.CARD, 999, Theme.BORDER, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
            isClickable = true
            setOnClickListener { clearAllDownloads() }
            addView(icon("trash", 20, accent))
            addView(tv(" Clear All", 15f, accent, bold = true))
        })
        bottom.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.rounded(this@MainActivity, Theme.CARD, 999, Theme.BORDER, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                leftMargin = dp(10)
            }
            isClickable = true
            setOnClickListener { openFolder() }
            addView(icon("folder", 20, Theme.GOLD))
            addView(tv(" Open Folder", 15f, Theme.TEXT, bold = true))
        })
        col.addView(bottom)
        col.addView(spacer(8))
        col.addView(
            tv("Video: Movies/NPRO YouTube Downloader\nAudio: Music/NPRO YouTube Downloader", 12f, Theme.MUTED)
        )
        return scrollScreen(col)
    }

    private fun clearAllDownloads() {
        val files = controller.db.downloads()
        if (files.isEmpty()) {
            toast("No files to clear bro.")
            return
        }
        for (item in files) {
            try {
                contentResolver.delete(Uri.parse(item.fileUri), null, null)
            } catch (_: Exception) {
            }
            controller.db.delete(item.rowId)
        }
        toast("Cleared ${files.size} downloaded files.")
        buildAll()
    }

    private fun fileRow(item: HistoryItem, showDelete: Boolean): LinearLayout {
        val isAudio = item.format == "mp3" ||
            item.fileName.endsWith(".mp3") || item.fileName.endsWith(".m4a")
        val r = row().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(12), dp(12), dp(8), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            isClickable = true
            setOnClickListener { openFile(item) }
        }
        val thumbBox = FrameLayout(this).apply {
            background = Theme.rounded(
                this@MainActivity, if (isAudio) accent else Theme.CARD2, 12
            )
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(54))
        }
        thumbBox.addView(icon(if (isAudio) "music" else "play", 26, Color.WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        })
        if (!isAudio && item.videoId.isNotEmpty()) {
            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            thumbBox.addView(thumb)
            loadThumb(
                thumb,
                "https://i.ytimg.com/vi/${item.videoId}/maxresdefault.jpg"
            )
        }
        r.addView(thumbBox)
        val texts = column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(12), 0, dp(4), 0)
        }
        texts.addView(tv(item.fileName.ifEmpty { item.title }, 15f, Theme.TEXT, bold = true)
            .apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        texts.addView(
            tv(
                "${Format.bytes(item.sizeBytes)}  •  ${item.quality.uppercase()} " +
                    "${item.format.uppercase()}  •  ${Format.date(item.createdAt)}",
                12f, Theme.MUTED
            ).apply { setPadding(0, dp(4), 0, 0) }
        )
        r.addView(texts)
        if (showDelete) {
            r.addView(iconButton("share", "Share file") { shareFile(item) })
            r.addView(iconButton("trash", "Delete file") { deleteFile(item) })
        }
        return r
    }

    private fun mimeOf(item: HistoryItem): String = when {
        item.fileName.endsWith(".mp3") -> "audio/mpeg"
        item.fileName.endsWith(".m4a") -> "audio/mp4"
        item.fileName.endsWith(".webm") -> "video/webm"
        else -> "video/mp4"
    }

    private fun openFile(item: HistoryItem) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(item.fileUri), mimeOf(item))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (_: Exception) {
            toast("Cannot open this file. Find it in Movies/NPRO YouTube Downloader.")
        }
    }

    private fun shareFile(item: HistoryItem) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeOf(item)
                putExtra(Intent.EXTRA_STREAM, Uri.parse(item.fileUri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share file"))
        } catch (_: Exception) {
            toast("Cannot share this file bro.")
        }
    }

    private fun deleteFile(item: HistoryItem) {
        try {
            contentResolver.delete(Uri.parse(item.fileUri), null, null)
        } catch (_: Exception) {
        }
        controller.db.delete(item.rowId)
        toast("Deleted ${item.fileName}")
        buildAll()
    }

    private fun openFolder() {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    "video/*"
                )
            }
            startActivity(intent)
        } catch (_: Exception) {
            toast("Open Files app > Movies > NPRO YouTube Downloader bro.")
        }
    }

    // ---------- History ----------

    private fun buildHistoryScreen(): ScrollView {
        val col = screenColumn()
        col.addView(tv("History", 26f, Theme.TEXT, bold = true))
        col.addView(spacer(14))
        val chips = row()
        chips.addView(chip("Watched", historyTab == "watched") {
            historyTab = "watched"; buildAll()
        })
        chips.addView(chip("Downloaded", historyTab == "downloaded") {
            historyTab = "downloaded"; buildAll()
        })
        col.addView(chips)
        col.addView(spacer(16))
        val items = controller.db.list(200).filter {
            if (historyTab == "watched") it.status == "watched"
            else it.status == "done"
        }.distinctBy { it.url + it.status }
        if (items.isEmpty()) {
            col.addView(
                emptyCard(
                    if (historyTab == "watched") "No watched videos yet."
                    else "No downloaded videos yet.",
                    "Videos you watch or download will show here."
                )
            )
        } else {
            for (item in items) {
                val r = row().apply {
                    background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
                    setPadding(dp(12), dp(12), dp(8), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(10) }
                    isClickable = true
                    setOnClickListener {
                        if (historyTab == "watched" && item.videoId.isNotEmpty()) {
                            openPlayer(
                                SearchVideo(
                                    item.videoId, item.title, "", "",
                                    "", "https://i.ytimg.com/vi/${item.videoId}/maxresdefault.jpg"
                                )
                            )
                        } else if (item.fileUri.isNotEmpty()) {
                            openFile(item)
                        }
                    }
                }
                val thumb = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Theme.CARD2)
                    background = Theme.rounded(this@MainActivity, Theme.CARD2, 12)
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(88), dp(54))
                }
                r.addView(thumb)
                if (item.videoId.isNotEmpty()) {
                    loadThumb(thumb, "https://i.ytimg.com/vi/${item.videoId}/maxresdefault.jpg")
                }
                val texts = column().apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    )
                    setPadding(dp(12), 0, dp(4), 0)
                }
                texts.addView(tv(item.title, 15f, Theme.TEXT, bold = true).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                texts.addView(tv(Format.date(item.createdAt), 12f, Theme.MUTED)
                    .apply { setPadding(0, dp(4), 0, 0) })
                r.addView(texts)
                r.addView(iconButton("x", "Remove from history") {
                    controller.db.delete(item.rowId)
                    buildAll()
                })
                col.addView(r)
            }
        }
        col.addView(spacer(12))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Theme.rounded(this@MainActivity, Theme.CARD, 999, Theme.BORDER, 1)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
            )
            isClickable = true
            setOnClickListener {
                controller.db.clearAll()
                toast("History cleared.")
                buildAll()
            }
            addView(icon("trash", 20, accent))
            addView(tv(" Clear History", 15f, accent, bold = true))
        })
        return scrollScreen(col)
    }

    // ---------- Profile / Settings ----------

    private fun buildProfileScreen(): ScrollView {
        val col = screenColumn()
        col.addView(tv("Settings", 26f, Theme.TEXT, bold = true))
        col.addView(spacer(14))

        val profile = row().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val logoBox = FrameLayout(this).apply {
            background = Theme.rounded(this@MainActivity, accent, 14)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }
        logoBox.addView(icon("play", 26, Color.WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        })
        profile.addView(logoBox)
        val pTexts = column().apply { setPadding(dp(14), 0, 0, 0) }
        pTexts.addView(tv("NPRO", 20f, Theme.TEXT, bold = true))
        pTexts.addView(tv("V7.13 ANDROID  •  Developer: NPRO", 13f, Theme.MUTED))
        profile.addView(pTexts)
        col.addView(profile)
        col.addView(spacer(18))

        val downloads = controller.db.downloads()
        val totalSize = downloads.sumOf { it.sizeBytes }
        col.addView(sectionTitle("Storage"))
        col.addView(spacer(8))
        col.addView(
            settingsCard(
                listOf(
                    "Downloaded files" to "${downloads.size} files  •  ${Format.bytes(totalSize)}",
                    "Video folder" to "Movies/NPRO YouTube Downloader",
                    "Audio folder" to "Music/NPRO YouTube Downloader"
                )
            )
        )
        col.addView(spacer(8))
        col.addView(secondaryButton("CLEAR CACHE") {
            val cache = File(cacheDir, "npro_dl")
            var freed = 0L
            cache.listFiles()?.forEach {
                freed += it.length()
                it.delete()
            }
            thumbCache.clear()
            toast("Cache cleared: ${Format.bytes(freed)}")
            buildAll()
        })
        col.addView(spacer(18))

        col.addView(sectionTitle("Download Settings"))
        col.addView(spacer(8))
        col.addView(tv("Default quality", 14f, Theme.MUTED, bold = true))
        col.addView(spacer(6))
        val qRow = row()
        for (q in listOf("best", "4320", "2160", "1440", "1080")) {
            qRow.addView(chip(q.uppercase(), controller.settings.quality == q) {
                controller.settings.quality = q
                quality = q
                buildAll()
            })
        }
        col.addView(qRow)
        col.addView(spacer(8))
        val qRow2 = row()
        for (q in listOf("720", "480", "360")) {
            qRow2.addView(chip("${q}p", controller.settings.quality == q) {
                controller.settings.quality = q
                quality = q
                buildAll()
            })
        }
        col.addView(qRow2)
        col.addView(spacer(12))
        col.addView(tv("Default format", 14f, Theme.MUTED, bold = true))
        col.addView(spacer(6))
        val fRow = row()
        fRow.addView(chip("MP4 Video", controller.settings.format == "mp4") {
            controller.settings.format = "mp4"; format = "mp4"; buildAll()
        })
        fRow.addView(chip("MP3 Audio", controller.settings.format == "mp3") {
            controller.settings.format = "mp3"; format = "mp3"; buildAll()
        })
        col.addView(fRow)
        col.addView(spacer(18))

        col.addView(sectionTitle("Player Settings"))
        col.addView(spacer(8))
        col.addView(tv("Preferred playback speed", 14f, Theme.MUTED, bold = true))
        col.addView(spacer(6))
        val sRow = row()
        for (speed in listOf("0.5", "1", "1.5", "2")) {
            sRow.addView(chip("${speed}x", controller.settings.playerSpeed == speed) {
                controller.settings.playerSpeed = speed
                buildAll()
            })
        }
        col.addView(sRow)
        col.addView(spacer(6))
        col.addView(
            tv(
                "Speed, captions and quality are controlled in the official " +
                    "YouTube player menu while watching.",
                12f, Theme.MUTED
            )
        )
        col.addView(spacer(18))

        col.addView(sectionTitle("App Settings"))
        col.addView(spacer(8))
        col.addView(tv("Theme mode", 14f, Theme.MUTED, bold = true))
        col.addView(spacer(6))
        val tRow = row()
        tRow.addView(chip("Light", controller.settings.themeMode == "light") {
            controller.settings.themeMode = "light"
            buildAll()
        })
        tRow.addView(chip("Dark", controller.settings.themeMode == "dark") {
            controller.settings.themeMode = "dark"
            buildAll()
        })
        col.addView(tRow)
        col.addView(spacer(12))
        col.addView(tv("Accent color", 14f, Theme.MUTED, bold = true))
        col.addView(spacer(6))
        val aRow = row()
        for ((key, label) in listOf("neon" to "Red", "gold" to "Gold", "purple" to "Purple")) {
            aRow.addView(chip(label, controller.settings.theme == key) {
                controller.settings.theme = key
                buildAll()
            })
        }
        col.addView(aRow)
        col.addView(spacer(12))
        val notifRow = row().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(16), dp(10), dp(12), dp(10))
        }
        notifRow.addView(icon("bell", 22, Theme.TEXT))
        notifRow.addView(tv("  Notifications", 15f, Theme.TEXT, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        notifRow.addView(Switch(this).apply {
            isChecked = controller.settings.notifications
            setOnCheckedChangeListener { _, checked ->
                controller.settings.notifications = checked
            }
        })
        col.addView(notifRow)
        col.addView(spacer(18))

        col.addView(sectionTitle("Software Update"))
        col.addView(spacer(8))
        val repoInput = EditText(this).apply {
            hint = "GitHub repo: owner/name"
            setText(controller.settings.updateRepo)
            setHintTextColor(Theme.MUTED)
            setTextColor(Theme.TEXT)
            textSize = 14f
            background = Theme.rounded(this@MainActivity, Theme.CARD, 14, Theme.BORDER, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        col.addView(repoInput)
        col.addView(spacer(10))
        col.addView(primaryButton("download", "SAVE + CHECK FOR UPDATES", 52) {
            controller.settings.updateRepo = repoInput.text.toString().trim()
            checkForUpdate(manual = true)
        })
        col.addView(spacer(6))
        col.addView(
            tv(
                "Updates come from GitHub Releases. New version = " +
                    "popup here automatically when app opens.",
                12f, Theme.MUTED
            )
        )
        col.addView(spacer(18))

        col.addView(sectionTitle("About NPRO"))
        col.addView(spacer(8))
        col.addView(
            settingsCard(
                listOf(
                    "Version" to "V7.13 ANDROID",
                    "Developer" to "NPRO",
                    "Sources" to "YouTube search/player/download, TikTok & Facebook public links, direct files"
                )
            )
        )
        col.addView(spacer(10))
        col.addView(
            tv(
                "Privacy: no account, no login, no cookies. History and settings " +
                    "stay on your phone only.\n\n" +
                    "Download only videos you own or have permission to save. " +
                    "4K/2K show only when the source really provides them. " +
                    "Private or login-only links cannot download.",
                13f, Theme.MUTED
            )
        )
        return scrollScreen(col)
    }

    private fun settingsCard(rows: List<Pair<String, String>>): LinearLayout {
        val card = column().apply {
            background = Theme.rounded(this@MainActivity, Theme.CARD, 16, Theme.BORDER, 1)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        for ((label, value) in rows) {
            val r = row().apply { setPadding(0, dp(8), 0, dp(8)) }
            r.addView(tv(label, 14f, Theme.TEXT, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(130), ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
            r.addView(tv(value, 13f, Theme.MUTED).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            })
            card.addView(r)
        }
        return card
    }
}

/** Real speed-history sparkline for the downloading dashboard. */
class SpeedGraphView(
    context: Context,
    private val accent: Int,
    private val controller: DownloadController
) : View(context) {
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val history = synchronized(controller.speedHistory) {
            ArrayList(controller.speedHistory)
        }
        if (history.size < 2) {
            linePaint.color = Theme.BORDER
            canvas.drawLine(0f, height * 0.8f, width.toFloat(), height * 0.8f, linePaint)
            return
        }
        val max = history.max().coerceAtLeast(1).toFloat()
        val stepX = width.toFloat() / (history.size - 1).coerceAtLeast(1)
        val path = Path()
        history.forEachIndexed { i, speed ->
            val x = i * stepX
            val y = height - (speed / max) * height * 0.85f - height * 0.05f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val fillPath = Path(path)
        fillPath.lineTo(width.toFloat(), height.toFloat())
        fillPath.lineTo(0f, height.toFloat())
        fillPath.close()
        fillPaint.color = Color.argb(50, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawPath(fillPath, fillPaint)
        linePaint.color = accent
        canvas.drawPath(path, linePaint)
    }
}
