package com.lk21tv.app

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import com.lk21tv.app.domains.CustomServerManager
import com.lk21tv.app.domains.DomainManager
import com.lk21tv.app.domains.lk21.Lk21Domain
import com.lk21tv.app.domains.watch32.Watch32Domain
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class PlayerActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var rootLayout: FrameLayout
    private lateinit var webView: WebView
    private lateinit var osdContainer: FrameLayout
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var loadingStatusText: TextView
    private lateinit var centerToastView: TextView

    // Elemen Kawalan Pemain (OSD Sleek Minimalist - Tanpa Emoji)
    private lateinit var titleTextView: TextView
    private lateinit var serverBadgeBtn: Button
    private lateinit var episodeListBtn: Button
    private lateinit var playPauseBtn: Button
    private lateinit var timeCurrentView: TextView
    private lateinit var timeTotalView: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var volumeStatusBtn: Button
    private lateinit var speedBtn: Button
    private lateinit var aspectBtn: Button

    private lateinit var audioManager: AudioManager
    private var isPlaying = true
    private var isMuted = false
    private var currentDurationSec = 0
    private var currentPositionSec = 0
    private var isUserSeeking = false
    private var lastSavedSec = 0
    private var isStreamReady = false
    private var fallbackBaseSec = 0
    private var sessionWatchedSec = 0

    private val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    private var speedIndex = 1

    private val fitModes = listOf("contain" to "FIT", "cover" to "ZOOM", "fill" to "FILL")
    private var fitIndex = 0
    private var pendingDpadSeekSec = -1
    private val dpadSeekCommitRunnable = Runnable {
        val target = pendingDpadSeekSec
        isUserSeeking = false
        if (target >= 0) {
            pendingDpadSeekSec = -1
            seekToSeconds(target)
        }
    }

    private var pageUrl = ""
    private var baseUrl = "https://tv12.lk21official.cc"
    private var currentTitle = "CITERALOKA PLAYER"
    private var posterUrl = ""
    private var currentGenre = ""
    private var currentEpisodeLabel = ""
    private var currentServerName = "P2P Direct"
    private var currentEmbedUrl = ""
    private var resumeSec = 0

    private val mirrors = CopyOnWriteArrayList<MirrorItem>()
    private val episodes = CopyOnWriteArrayList<EpisodeItem>()
    private val failedMirrorUrls = Collections.synchronizedSet(HashSet<String>())
    @Volatile private var activeResolutionToken = 0
    @Volatile private var autoFailoverCount = 0
    @Volatile private var isActivityAlive = true
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val autoHideRunnable = Runnable {
        if (!isActivityAlive) return@Runnable
        osdContainer.visibility = View.GONE
        try { webView.requestFocus() } catch (_: Exception) {}
    }

    private val hideToastRunnable = Runnable {
        if (!isActivityAlive) return@Runnable
        centerToastView.visibility = View.GONE
    }

    // Penjejak masa sandaran untuk pelayan Watch32 / iframe merentas-domain supaya Continue Watching sentiasa direkod
    private val sessionProgressTicker = object : Runnable {
        override fun run() {
            if (!isActivityAlive) return
            if (isStreamReady && isPlaying) {
                sessionWatchedSec++
                if (currentDurationSec <= 0) {
                    val estSec = fallbackBaseSec + sessionWatchedSec
                    if (!isUserSeeking) {
                        timeCurrentView.text = formatTime(estSec)
                    }
                    if (sessionWatchedSec >= 3 && sessionWatchedSec % 5 == 0) {
                        saveCurrentProgress()
                    }
                }
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        CustomServerManager.syncTrustedHosts(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        pageUrl = intent.getStringExtra("PAGE_URL") ?: ""
        val initialEmbedUrl = intent.getStringExtra("EMBED_URL") ?: ""
        currentTitle = intent.getStringExtra("TITLE") ?: "CITERALOKA PLAYER"
        baseUrl = intent.getStringExtra("BASE_URL") ?: "https://tv12.lk21official.cc"
        currentServerName = intent.getStringExtra("SERVER_NAME") ?: "P2P Direct"
        posterUrl = intent.getStringExtra("POSTER_URL") ?: ""
        currentGenre = intent.getStringExtra("GENRE") ?: ""
        currentEpisodeLabel = intent.getStringExtra("EPISODE_LABEL") ?: ""
        resumeSec = intent.getIntExtra("RESUME_SEC", 0)
        fallbackBaseSec = resumeSec

        val defaultFitPref = getSharedPreferences("citeraloka_tv_prefs", Context.MODE_PRIVATE)
            .getString("default_aspect_mode", "contain") ?: "contain"
        fitIndex = fitModes.indexOfFirst { it.first == defaultFitPref }.takeIf { it >= 0 } ?: 0

        val mirrorNames = intent.getStringArrayListExtra("MIRROR_NAMES") ?: arrayListOf()
        val mirrorUrls = intent.getStringArrayListExtra("MIRROR_URLS") ?: arrayListOf()
        for (i in 0 until minOf(mirrorNames.size, mirrorUrls.size)) {
            mirrors.add(MirrorItem(mirrorNames[i], mirrorUrls[i]))
        }

        val epLabels = intent.getStringArrayListExtra("EPISODE_LABELS") ?: arrayListOf()
        val epUrls = intent.getStringArrayListExtra("EPISODE_URLS") ?: arrayListOf()
        for (i in 0 until minOf(epLabels.size, epUrls.size)) {
            episodes.add(EpisodeItem(label = epLabels[i], url = epUrls[i]))
        }

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Enjin Video WebView Skrin Penuh
        webView = createFreshWebView()
        rootLayout.addView(webView)

        // 2. Lapisan Loading Minimalis OLED Black
        loadingOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#E6000000"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val spinner = ProgressBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(50)).apply {
                bottomMargin = dp(16)
            }
        }
        loadingStatusText = TextView(this).apply {
            text = "LOADING HD STREAM..."
            setTextColor(Color.parseColor("#00D4B2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        }
        loadingOverlay.addView(spinner)
        loadingOverlay.addView(loadingStatusText)
        rootLayout.addView(loadingOverlay)

        // 3. Toast Penunjuk Tengah (Sleek Minimal Text)
        centerToastView = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            background = createRoundedBg("#E60A0A0A", "#00D4B2", 2, 24)
            setPadding(dp(22), dp(12), dp(22), dp(12))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        rootLayout.addView(centerToastView)

        // 4. Antara Muka Kawalan Pemain (OSD) Sleek Minimalis
        osdContainer = buildMinimalistOsd()
        rootLayout.addView(osdContainer)

        setContentView(rootLayout)

        startStreamResolution(pageUrl, initialEmbedUrl, currentServerName, isAutoFailover = false)
    }

    private fun createFreshWebView(): WebView {
        val wv = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                } catch (_: Exception) {
                }
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        webView = wv
        configureWebView()
        return wv
    }

    private fun buildMinimalistOsd(): FrameLayout {
        // Hanya Bar Atas Minimalis (WRAP_CONTENT di atas) supaya Kawalan Asal Domain Player & Scrolling Timer di bawah berfungsi 100% secara terus!
        val container = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        // BAR ATAS: BACK, Tajuk Cerita, EPISODES, SERVER, ASPECT, HIDE
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#E6000000"), Color.TRANSPARENT)
            )
            setPadding(dp(24), dp(16), dp(24), dp(24))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val backBtn = createOsdButton("", isAccent = false) { finish() }.apply {
            UiIcons.attachIcon(this, UiIcons.Type.BACK, sizeDp = 16, paddingDp = 0)
        }

        titleTextView = TextView(this).apply {
            text = currentTitle.uppercase()
            setTextColor(Color.parseColor("#FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(16), 0, dp(16), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        episodeListBtn = createOsdButton("EPISODES", isAccent = false) {
            showEpisodeSwitchDialog()
        }.apply {
            UiIcons.attachIcon(this, UiIcons.Type.EPISODES, sizeDp = 15, paddingDp = 6)
            visibility = View.GONE
        }

        serverBadgeBtn = createOsdButton("SERVER: P2P", isAccent = true) {
            showServerSwitchDialog()
        }.apply {
            UiIcons.attachIcon(this, UiIcons.Type.SERVER, sizeDp = 15, paddingDp = 6)
        }

        aspectBtn = createOsdButton(fitModes[fitIndex].second, isAccent = false) {
            cycleAspectRatio()
        }.apply {
            UiIcons.attachIcon(this, UiIcons.Type.ASPECT, sizeDp = 15, paddingDp = 6)
        }

        val hideTopBarBtn = createOsdButton("✕", isAccent = false) {
            osdContainer.visibility = View.GONE
            webView.requestFocus()
        }

        topBar.addView(backBtn)
        topBar.addView(titleTextView)
        topBar.addView(episodeListBtn)
        topBar.addView(serverBadgeBtn)
        topBar.addView(aspectBtn)
        topBar.addView(hideTopBarBtn)
        container.addView(topBar)

        // Elemen dalaman disimpan dalam keadaan tersembunyi (GONE) supaya keseluruhan kawalan bawah menggunakan Domain Player secara terus
        val bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        // Timeline SeekBar
        val timelineRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = createRoundedBg("#00000000", "#00000000", 0, 18)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        timeCurrentView = TextView(this).apply {
            text = "00:00"
            setTextColor(Color.parseColor("#00D4B2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }

        seekBar = SeekBar(this).apply {
            id = View.generateViewId()
            max = 1000
            progress = 0
            keyProgressIncrement = 15
            isFocusable = true
            isFocusableInTouchMode = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(14)
                rightMargin = dp(14)
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    timelineRow.background = createRoundedBg("#2600D4B2", "#00D4B2", 2, 18)
                    rescheduleAutoHide()
                } else {
                    timelineRow.background = createRoundedBg("#00000000", "#00000000", 0, 18)
                }
            }
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            isUserSeeking = true
                            val deltaStep = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 15 else -15
                            val nextProg = (progress + deltaStep).coerceIn(0, 1000)
                            progress = nextProg
                            val effDur = if (currentDurationSec > 0) currentDurationSec else 5400
                            val targetSec = (nextProg.toLong() * effDur / 1000L).toInt()
                            timeCurrentView.text = formatTime(targetSec)
                            pendingDpadSeekSec = targetSec
                            mainHandler.removeCallbacks(dpadSeekCommitRunnable)
                            mainHandler.postDelayed(dpadSeekCommitRunnable, 350L)
                            rescheduleAutoHide()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            mainHandler.removeCallbacks(dpadSeekCommitRunnable)
                            isUserSeeking = false
                            val effDur = if (currentDurationSec > 0) currentDurationSec else 5400
                            val targetSec = (progress.toLong() * effDur / 1000L).toInt()
                            pendingDpadSeekSec = -1
                            seekToSeconds(targetSec)
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val effDur = if (currentDurationSec > 0) currentDurationSec else 5400
                        val targetSec = (progress.toLong() * effDur / 1000L).toInt()
                        timeCurrentView.text = formatTime(targetSec)
                        rescheduleAutoHide()
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {
                    isUserSeeking = true
                }

                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isUserSeeking = false
                    if (sb != null) {
                        if (currentDurationSec > 0) {
                            val targetSec = (sb.progress.toLong() * currentDurationSec / 1000L).toInt()
                            seekToSeconds(targetSec)
                        } else {
                            seekToRatio(sb.progress / 1000.0)
                        }
                    }
                }
            })
        }

        timeTotalView = TextView(this).apply {
            text = "--:--"
            setTextColor(Color.parseColor("#D1D5DB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }

        timelineRow.addView(timeCurrentView)
        timelineRow.addView(seekBar)
        timelineRow.addView(timeTotalView)
        bottomPanel.addView(timelineRow)

        val controlsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        playPauseBtn = createOsdButton("PAUSE", isAccent = true) { togglePlayPause() }
        volumeStatusBtn = createOsdButton("VOL ${getCurrentVolumePercent()}%", isAccent = false) { toggleMute() }
        speedBtn = createOsdButton("1.0x", isAccent = false) { cyclePlaybackSpeed() }

        controlsRow.addView(playPauseBtn)
        controlsRow.addView(volumeStatusBtn)
        controlsRow.addView(speedBtn)

        controlsScroll.addView(controlsRow)
        bottomPanel.addView(controlsScroll)

        container.addView(bottomPanel)
        return container
    }

    private fun appendCustomMirrorsIfNeeded(targetPageUrl: String) {
        if (CustomServerManager.getEnabledServers(this).isEmpty()) return
        val isSeriesHint = episodes.isNotEmpty() || currentEpisodeLabel.isNotBlank() ||
            targetPageUrl.contains("/tv/", ignoreCase = true)
        var tmdbId = Watch32Scraper.extractTmdbIdFromUri(targetPageUrl)
        if (tmdbId <= 0) {
            tmdbId = Watch32Scraper.lookupTmdbId(currentTitle, preferSeries = isSeriesHint)
        }
        val (sNum, eNum) = parseSeasonEpisode(targetPageUrl, currentEpisodeLabel)
        val customMirrors = CustomServerManager.buildMirrors(
            context = this,
            tmdbId = tmdbId,
            isSeries = isSeriesHint,
            season = sNum,
            episode = eNum,
            title = currentTitle
        )
        customMirrors.forEach { cm ->
            if (mirrors.none { it.embedUrl == cm.embedUrl }) {
                mirrors.add(cm)
            }
        }
    }

    private fun parseSeasonEpisode(uri: String, label: String): Pair<Int, Int> {
        val uriMatch = Regex("""/tv/\d+/(\d+)/(\d+)""").find(uri)
        if (uriMatch != null) {
            val s = uriMatch.groupValues[1].toIntOrNull() ?: 1
            val e = uriMatch.groupValues[2].toIntOrNull() ?: 1
            return s.coerceAtLeast(1) to e.coerceAtLeast(1)
        }
        val sMatch = Regex("(?i)S(\\d+)").find(label)
        val eMatch = Regex("(?i)(?:E|Episod|Episode|EPS)\\s*(\\d+)").find(label)
        val s = sMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        val e = eMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        return s.coerceAtLeast(1) to e.coerceAtLeast(1)
    }

    private fun tryFailoverToNextUntriedMirror(reason: String) {
        if (!isActivityAlive || isFinishing || isDestroyed) return
        if (currentEmbedUrl.isNotBlank()) {
            failedMirrorUrls.add(currentEmbedUrl)
        }
        if (autoFailoverCount >= 4) {
            loadingOverlay.visibility = View.GONE
            showCenterToast("STREAM ERROR ($reason). PRESS UP → SERVER.")
            return
        }
        val snapshot = mirrors.toList()
        val currentIndex = snapshot.indexOfFirst { it.embedUrl == currentEmbedUrl }.coerceAtLeast(-1)
        var nextMirror: MirrorItem? = null
        if (snapshot.isNotEmpty()) {
            for (offset in 1..snapshot.size) {
                val cand = snapshot[(currentIndex + offset) % snapshot.size]
                if (cand.embedUrl.isNotBlank() && !failedMirrorUrls.contains(cand.embedUrl)) {
                    nextMirror = cand
                    break
                }
            }
        }
        if (nextMirror != null) {
            autoFailoverCount++
            showCenterToast("SWITCHING TO ${nextMirror.name}...")
            startStreamResolution(pageUrl, nextMirror.embedUrl, nextMirror.name, isAutoFailover = true)
        } else {
            loadingOverlay.visibility = View.GONE
            showCenterToast("STREAM ERROR. PRESS UP → SERVER.")
        }
    }

    private fun startStreamResolution(
        targetPageUrl: String,
        targetEmbedUrl: String,
        serverLabel: String,
        isAutoFailover: Boolean = false
    ) {
        if (!isActivityAlive || isFinishing || isDestroyed) return
        if (!isAutoFailover) {
            autoFailoverCount = 0
            failedMirrorUrls.clear()
        }
        val token = ++activeResolutionToken
        loadingOverlay.visibility = View.VISIBLE
        loadingStatusText.text = "LOADING ($serverLabel)..."
        serverBadgeBtn.text = "SERVER: $serverLabel"

        try {
            executor.execute {
                if (!isActivityAlive || token != activeResolutionToken) return@execute
                try {
                    var embedToResolve = targetEmbedUrl
                    var effectiveLabel = serverLabel

                    if (embedToResolve.isBlank() && targetPageUrl.isNotBlank()) {
                        if (Watch32Domain.isWatch32Uri(targetPageUrl)) {
                            val detail = Watch32Domain.fetchDetail(targetPageUrl)
                                ?: throw IllegalStateException("Watch32 detail unavailable")
                            currentTitle = detail.title
                            if (posterUrl.isBlank()) posterUrl = detail.posterUrl
                            if (currentGenre.isBlank()) currentGenre = detail.genre
                            if (mirrors.isEmpty()) {
                                mirrors.addAll(detail.mirrors)
                            }
                            if (episodes.isEmpty()) {
                                episodes.addAll(detail.episodes)
                            }

                            if (detail.mainEmbedUrl.isNullOrBlank() && detail.episodes.isNotEmpty()) {
                                val firstEp = detail.episodes.first()
                                val epDetail = Watch32Domain.fetchDetail(firstEp.url)
                                    ?: throw IllegalStateException("Episode unavailable")
                                pageUrl = firstEp.url
                                currentTitle = epDetail.title
                                currentEpisodeLabel = firstEp.label
                                mirrors.clear()
                                mirrors.addAll(epDetail.mirrors)
                                embedToResolve = epDetail.mainEmbedUrl ?: epDetail.mirrors.firstOrNull()?.embedUrl ?: ""
                            } else {
                                embedToResolve = detail.mainEmbedUrl ?: detail.mirrors.firstOrNull()?.embedUrl ?: ""
                            }
                            effectiveLabel = mirrors.firstOrNull()?.name ?: "W32 • Cinezo (No Ads)"
                        } else {
                            val lkDetail = Lk21Domain.fetchDetail(baseUrl, targetPageUrl, enrichWithTmdb = false)
                            if (lkDetail != null) {
                                currentTitle = lkDetail.title
                                if (posterUrl.isBlank()) posterUrl = lkDetail.posterUrl
                                if (currentGenre.isBlank()) currentGenre = lkDetail.genre
                                if (mirrors.isEmpty()) {
                                    mirrors.addAll(lkDetail.mirrors)
                                }
                                if (episodes.isEmpty()) {
                                    episodes.addAll(lkDetail.episodes)
                                }

                                if (lkDetail.mainEmbedUrl.isNullOrBlank() && lkDetail.episodes.isNotEmpty()) {
                                    val firstEp = lkDetail.episodes.first()
                                    val epDetail = Lk21Domain.fetchDetail(baseUrl, firstEp.url, enrichWithTmdb = false)
                                    if (epDetail != null) {
                                        currentTitle = "${lkDetail.title} • ${firstEp.label}"
                                        currentEpisodeLabel = firstEp.label
                                        mirrors.clear()
                                        mirrors.addAll(epDetail.mirrors)
                                        embedToResolve = epDetail.mainEmbedUrl ?: epDetail.mirrors.firstOrNull()?.embedUrl ?: ""
                                    }
                                } else {
                                    embedToResolve = lkDetail.mainEmbedUrl ?: lkDetail.mirrors.firstOrNull()?.embedUrl ?: ""
                                }

                                if (DomainManager.isWatch32Enabled(this@PlayerActivity)) {
                                    val backupMirrors = Watch32Scraper.findBackupMirrorsForLk21(
                                        rawTitle = currentTitle,
                                        episodeLabel = currentEpisodeLabel,
                                        isSeries = episodes.isNotEmpty() || currentEpisodeLabel.isNotBlank()
                                    )
                                    backupMirrors.forEach { bm ->
                                        if (mirrors.none { it.embedUrl == bm.embedUrl }) {
                                            mirrors.add(bm)
                                        }
                                    }
                                }
                            }

                            if (embedToResolve.isBlank() && DomainManager.isWatch32Enabled(this@PlayerActivity)) {
                                val fbDetail = Watch32Domain.findMatchingDetail(
                                    rawTitle = currentTitle,
                                    episodeLabel = currentEpisodeLabel,
                                    preferSeries = currentEpisodeLabel.isNotBlank()
                                )
                                if (fbDetail != null) {
                                    if (posterUrl.isBlank()) posterUrl = fbDetail.posterUrl
                                    if (currentGenre.isBlank()) currentGenre = fbDetail.genre
                                    mirrors.clear()
                                    mirrors.addAll(fbDetail.mirrors)
                                    if (episodes.isEmpty()) {
                                        episodes.addAll(fbDetail.episodes)
                                    }
                                    embedToResolve = fbDetail.mainEmbedUrl ?: fbDetail.mirrors.firstOrNull()?.embedUrl ?: ""
                                    effectiveLabel = fbDetail.mirrors.firstOrNull()?.name ?: "W32 • Cinezo (No Ads)"
                                }
                            }
                        }
                    }

                    // Tambah pelayan tersuai (Custom Servers) daripada website lain ke senarai pelayan
                    appendCustomMirrorsIfNeeded(targetPageUrl)
                    if (embedToResolve.isBlank()) {
                        val firstCustom = mirrors.firstOrNull()
                        if (firstCustom != null) {
                            embedToResolve = firstCustom.embedUrl
                            effectiveLabel = firstCustom.name
                        }
                    }

                    if (embedToResolve.isBlank()) {
                        throw IllegalStateException("No active stream server found")
                    }

                    currentEmbedUrl = embedToResolve
                    currentServerName = effectiveLabel
                    val resolved = DomainManager.resolveStream(embedToResolve, effectiveLabel, this@PlayerActivity)

                    // Rekod tontonan untuk algoritma cadangan pintar
                    UserRecommendationManager.recordView(this@PlayerActivity, currentGenre, targetPageUrl, weightBoost = 3)

                    mainHandler.post {
                        if (!isActivityAlive || isFinishing || isDestroyed || token != activeResolutionToken) return@post
                        titleTextView.text = currentTitle.uppercase()
                        serverBadgeBtn.text = "SERVER: ${resolved.serverName}"
                        episodeListBtn.visibility = if (episodes.isNotEmpty()) View.VISIBLE else View.GONE

                        try {
                            webView.stopLoading()
                            when {
                                resolved.isDirectHls -> loadDirectHlsPlayer(resolved.streamUrl, resolved.referer)
                                resolved.isDirectWebEmbed -> loadDirectWebEmbedPlayer(resolved.streamUrl, resolved.referer)
                                else -> loadProtectedEmbedPlayer(resolved.streamUrl, resolved.referer)
                            }
                        } catch (_: Throwable) {
                            tryFailoverToNextUntriedMirror("PLAYER")
                            return@post
                        }

                        // Pastikan Continue Watching terus direkod sebaik strim dimuatkan (termasuk Watch32 & iframe)
                        if (sessionWatchedSec < 5) sessionWatchedSec = 5
                        saveCurrentProgress()
                        mainHandler.postDelayed({
                            if (!isActivityAlive || isFinishing || isDestroyed || token != activeResolutionToken) return@postDelayed
                            loadingOverlay.visibility = View.GONE
                            if (!isStreamReady) {
                                isStreamReady = true
                                mainHandler.removeCallbacks(sessionProgressTicker)
                                mainHandler.postDelayed(sessionProgressTicker, 1000L)
                            }
                        }, 3000L)
                        serverBadgeBtn.requestFocus()
                        rescheduleAutoHide()
                    }
                } catch (_: Throwable) {
                    mainHandler.post {
                        if (!isActivityAlive || isFinishing || isDestroyed || token != activeResolutionToken) return@post
                        tryFailoverToNextUntriedMirror("RESOLVE")
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun loadDirectHlsPlayer(m3u8Url: String, refererOrigin: String) {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <style>
                    * { margin: 0; padding: 0; box-sizing: border-box; }
                    html, body {
                        width: 100vw;
                        height: 100vh;
                        background: #000000;
                        overflow: hidden;
                        display: flex;
                        align-items: center;
                        justify-content: center;
                    }
                    video {
                        width: 100vw;
                        height: 100vh;
                        background: #000000;
                        object-fit: contain;
                        outline: none;
                    }
                </style>
                <script src="https://playcdn.de/js/hls-0.14.17.js"></script>
                <script src="https://cdn.jsdelivr.net/npm/hls.js@1.5.15/dist/hls.min.js"></script>
            </head>
            <body>
                <video id="tv-video" controls autoplay playsinline></video>
                <script>
                    var video = document.getElementById('tv-video');
                    var streamUrl = "$m3u8Url";

                    function startPlayback() {
                        if (window.Hls && Hls.isSupported()) {
                            var hls = new Hls({
                                maxBufferLength: 60,
                                maxMaxBufferLength: 120,
                                enableWorker: true
                            });
                            hls.loadSource(streamUrl);
                            hls.attachMedia(video);
                            hls.on(Hls.Events.MANIFEST_PARSED, function() {
                                video.play().catch(function(){});
                                if (window.AndroidPlayer) window.AndroidPlayer.onVideoReady();
                            });
                            hls.on(Hls.Events.ERROR, function(event, data) {
                                if (data.fatal) {
                                    if (data.type === Hls.ErrorTypes.NETWORK_ERROR) {
                                        hls.startLoad();
                                    } else if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
                                        hls.recoverMediaError();
                                    }
                                }
                            });
                        } else if (video.canPlayType('application/vnd.apple.mpegurl')) {
                            video.src = streamUrl;
                            video.addEventListener('loadedmetadata', function() {
                                video.play().catch(function(){});
                                if (window.AndroidPlayer) window.AndroidPlayer.onVideoReady();
                            });
                        }
                    }

                    video.addEventListener('playing', function() {
                        if (window.AndroidPlayer) window.AndroidPlayer.onPlayStateChanged(true);
                    });
                    video.addEventListener('pause', function() {
                        if (window.AndroidPlayer) window.AndroidPlayer.onPlayStateChanged(false);
                    });
                    video.addEventListener('timeupdate', function() {
                        if (window.AndroidPlayer) {
                            window.AndroidPlayer.onTimeUpdate(
                                Math.floor(video.currentTime || 0),
                                Math.floor(video.duration || 0)
                            );
                        }
                    });

                    window.playerControl = {
                        togglePlay: function() {
                            if (video.paused) { video.play(); return true; }
                            else { video.pause(); return false; }
                        },
                        seekBy: function(deltaSec) {
                            video.currentTime = Math.max(0, (video.currentTime || 0) + deltaSec);
                        },
                        seekTo: function(targetSec) {
                            video.currentTime = Math.max(0, targetSec);
                        },
                        setSpeed: function(rate) {
                            video.playbackRate = rate;
                        },
                        setFit: function(mode) {
                            video.style.objectFit = mode;
                        },
                        setMuted: function(mute) {
                            video.muted = mute;
                        }
                    };

                    startPlayback();
                </script>
            </body>
            </html>
        """.trimIndent()

        webView.loadDataWithBaseURL(refererOrigin, html, "text/html", "UTF-8", null)
    }

    private fun loadProtectedEmbedPlayer(embedUrl: String, refererOrigin: String) {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <style>
                    * { margin: 0; padding: 0; box-sizing: border-box; background: #000; overflow: hidden; }
                    html, body, iframe { width: 100vw; height: 100vh; border: 0; display: block; }
                </style>
            </head>
            <body>
                <iframe id="embed-frame" src="$embedUrl" allowfullscreen="true" webkitallowfullscreen="true" mozallowfullscreen="true" allow="autoplay; fullscreen; picture-in-picture; encrypted-media; clipboard-write; gyroscope; accelerometer"></iframe>
                <script>
                    var f = document.getElementById('embed-frame');
                    f.addEventListener('load', function() {
                        if (window.AndroidPlayer) window.AndroidPlayer.onVideoReady();
                    });
                </script>
            </body>
            </html>
        """.trimIndent()

        webView.loadDataWithBaseURL(refererOrigin, html, "text/html", "UTF-8", null)
    }

    private fun loadDirectWebEmbedPlayer(embedUrl: String, refererOrigin: String) {
        val headers = if (refererOrigin.isNotBlank()) {
            mapOf(
                "Referer" to refererOrigin,
                "Origin" to refererOrigin.trimEnd('/')
            )
        } else {
            emptyMap()
        }
        webView.loadUrl(embedUrl, headers)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        } catch (_: Exception) {
        }

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.mediaPlaybackRequiresUserGesture = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.userAgentString =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"

        webView.addJavascriptInterface(PlayerJsBridge(), "AndroidPlayer")

        webView.webViewClient = object : WebViewClient() {
            @TargetApi(Build.VERSION_CODES.O)
            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                if (!isActivityAlive || isFinishing || isDestroyed) return true
                if (view != null && view !== webView) {
                    try { view.destroy() } catch (_: Exception) {}
                    return true
                }
                mainHandler.post {
                    if (!isActivityAlive || isFinishing || isDestroyed) return@post
                    try {
                        hideCustomFullscreenView()
                        rootLayout.removeView(webView)
                        webView.removeJavascriptInterface("AndroidPlayer")
                        webView.destroy()
                    } catch (_: Throwable) {
                    }
                    try {
                        val fresh = createFreshWebView()
                        rootLayout.addView(fresh, 0)
                        mainHandler.postDelayed({
                            if (isActivityAlive && !isFinishing && !isDestroyed) {
                                tryFailoverToNextUntriedMirror("RENDERER")
                            }
                        }, 450L)
                    } catch (_: Throwable) {
                        loadingOverlay.visibility = View.GONE
                        showCenterToast("PLAYER ERROR. PLEASE SWITCH SERVER.")
                    }
                }
                return true
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (request != null && AdBlocker.shouldBlockRequest(request)) {
                    return AdBlocker.createEmptyResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return true
                val isForMainFrame = request.isForMainFrame
                // Allow sub-frame navigation inside the video player iframe
                if (!isForMainFrame) {
                    return false
                }
                if (!AdBlocker.isAllowedPlayerNavigation(url)) {
                    return true
                }
                return false
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (!isActivityAlive || isFinishing || isDestroyed || view !== webView) return
                if (request?.isForMainFrame != true) return
                val failedUrl = request.url?.toString().orEmpty()
                if (failedUrl.isBlank() || failedUrl == "about:blank") return
                val errorCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    error?.errorCode ?: 0
                } else {
                    0
                }
                // Abaikan ralat pembatalan biasa apabila pengguna/failover menukar URL
                if (errorCode == ERROR_UNKNOWN || errorCode == ERROR_REDIRECT_LOOP) return
                val isFatalNetworkError = errorCode == ERROR_HOST_LOOKUP ||
                    errorCode == ERROR_CONNECT ||
                    errorCode == ERROR_TIMEOUT ||
                    errorCode == ERROR_FAILED_SSL_HANDSHAKE ||
                    errorCode == ERROR_IO
                if (!isFatalNetworkError) return
                mainHandler.post {
                    if (!isActivityAlive || isFinishing || isDestroyed) return@post
                    tryFailoverToNextUntriedMirror("NETWORK")
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: android.net.http.SslError?
            ) {
                handler?.cancel()
                if (!isActivityAlive || isFinishing || isDestroyed || view !== webView) return
                mainHandler.post {
                    if (!isActivityAlive || isFinishing || isDestroyed) return@post
                    tryFailoverToNextUntriedMirror("SSL")
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!isActivityAlive || isFinishing || isDestroyed || view !== webView) return
                if (url.isNullOrBlank() || url == "about:blank") return
                try {
                    view?.evaluateJavascript(AdBlocker.CLEAN_EMBED_JS, null)
                    view?.evaluateJavascript(UNIVERSAL_PLAYER_BRIDGE_JS, null)
                    val defaultCssFit = fitModes[fitIndex].first
                    view?.evaluateJavascript(
                        "if(window.playerControl) window.playerControl.setFit('$defaultCssFit');",
                        null
                    )
                } catch (_: Throwable) {
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                return false
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || !isActivityAlive || isFinishing || isDestroyed) {
                    callback?.onCustomViewHidden()
                    return
                }
                hideCustomFullscreenView()
                customFullscreenView = view
                customViewCallback = callback
                try {
                    rootLayout.addView(
                        view,
                        1,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                } catch (_: Exception) {
                    hideCustomFullscreenView()
                }
            }

            override fun onHideCustomView() {
                hideCustomFullscreenView()
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                try {
                    val allowed = request.resources.filter {
                        it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                    }.toTypedArray()
                    if (allowed.isNotEmpty()) {
                        request.grant(allowed)
                    } else {
                        request.deny()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun hideCustomFullscreenView() {
        customFullscreenView?.let { v ->
            try { rootLayout.removeView(v) } catch (_: Exception) {}
        }
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
    }

    inner class PlayerJsBridge {
        @JavascriptInterface
        fun onVideoReady() {
            mainHandler.post {
                if (!isActivityAlive || isFinishing || isDestroyed) return@post
                loadingOverlay.visibility = View.GONE
                if (!isStreamReady) {
                    isStreamReady = true
                    mainHandler.removeCallbacks(sessionProgressTicker)
                    mainHandler.postDelayed(sessionProgressTicker, 1000L)
                }
                // Jika pengguna membuka dari 'Continue Watching', sambung ke detik terakhir
                if (resumeSec > 0) {
                    seekToSeconds(resumeSec)
                    showCenterToast("RESUMED AT ${formatTime(resumeSec)}")
                    resumeSec = 0
                }
            }
        }

        @JavascriptInterface
        fun onPlayStateChanged(playing: Boolean) {
            mainHandler.post {
                isPlaying = playing
                playPauseBtn.text = if (playing) "PAUSE" else "PLAY"
            }
        }

        @JavascriptInterface
        fun onTimeUpdate(currentSec: Int, durationSec: Int) {
            mainHandler.post {
                if (durationSec > 0) {
                    currentDurationSec = durationSec
                    currentPositionSec = currentSec
                    timeTotalView.text = formatTime(durationSec)
                    if (!isUserSeeking) {
                        timeCurrentView.text = formatTime(currentSec)
                        val progress = ((currentSec.toLong() * 1000L) / durationSec).toInt()
                        seekBar.progress = progress.coerceIn(0, 1000)
                    }

                    // Simpan kemajuan tontonan ke ContinueWatchingManager setiap 5 saat
                    if (Math.abs(currentSec - lastSavedSec) >= 5) {
                        lastSavedSec = currentSec
                        saveCurrentProgress()
                    }
                }
            }
        }
    }

    private fun saveCurrentProgress() {
        val secToSave = if (currentPositionSec > 0) currentPositionSec else (fallbackBaseSec + sessionWatchedSec)
        val durToSave = when {
            currentDurationSec > 0 -> currentDurationSec
            currentEpisodeLabel.isNotBlank() || episodes.isNotEmpty() -> 2700
            else -> 6600
        }
        if (pageUrl.isNotBlank() && secToSave >= 2 && durToSave > 0) {
            ContinueWatchingManager.saveProgress(
                context = this,
                pageUrl = pageUrl,
                embedUrl = currentEmbedUrl,
                title = currentTitle,
                posterUrl = posterUrl,
                currentSec = secToSave,
                durationSec = durToSave,
                episodeLabel = currentEpisodeLabel,
                serverName = currentServerName,
                genre = currentGenre
            )
        }
    }

    private fun togglePlayPause() {
        rescheduleAutoHide()
        val optimisticNext = !isPlaying
        webView.evaluateJavascript(
            """
            (function() {
                if (window.playerControl && window.playerControl.togglePlay) {
                    return window.playerControl.togglePlay();
                }
                var v = window.__clActiveVideo || document.querySelector('video');
                if (v) {
                    if (v.paused) { v.play().catch(function(){}); return true; }
                    else { v.pause(); return false; }
                }
                return $optimisticNext;
            })();
            """.trimIndent()
        ) { res ->
            val nowPlaying = when {
                res?.contains("true") == true -> true
                res?.contains("false") == true -> false
                else -> optimisticNext
            }
            isPlaying = nowPlaying
            playPauseBtn.text = if (nowPlaying) "PAUSE" else "PLAY"
            showCenterToast(if (nowPlaying) "PLAY" else "PAUSE")
        }
    }

    private fun seekRelative(deltaSeconds: Int) {
        rescheduleAutoHide()
        val basePos = if (currentPositionSec > 0) currentPositionSec else (fallbackBaseSec + sessionWatchedSec)
        val effDur = if (currentDurationSec > 0) currentDurationSec else 0
        val newPos = if (effDur > 0) {
            (basePos + deltaSeconds).coerceIn(0, effDur)
        } else {
            (basePos + deltaSeconds).coerceAtLeast(0)
        }
        currentPositionSec = newPos
        fallbackBaseSec = newPos
        sessionWatchedSec = 0
        timeCurrentView.text = formatTime(newPos)
        if (effDur > 0) {
            seekBar.progress = ((newPos.toLong() * 1000L) / effDur).toInt().coerceIn(0, 1000)
        }
        webView.evaluateJavascript(
            """
            (function() {
                if (window.playerControl && window.playerControl.seekBy) {
                    window.playerControl.seekBy($deltaSeconds);
                    return;
                }
                var v = window.__clActiveVideo || document.querySelector('video');
                if (v) v.currentTime = Math.max(0, (v.currentTime || 0) + $deltaSeconds);
            })();
            """.trimIndent(),
            null
        )
        val label = if (deltaSeconds > 0) "+${deltaSeconds}s  •  ${formatTime(newPos)}" else "${deltaSeconds}s  •  ${formatTime(newPos)}"
        showCenterToast(label)
    }

    private fun seekToSeconds(targetSeconds: Int) {
        rescheduleAutoHide()
        val safeTarget = targetSeconds.coerceAtLeast(0)
        currentPositionSec = safeTarget
        fallbackBaseSec = safeTarget
        sessionWatchedSec = 0
        timeCurrentView.text = formatTime(safeTarget)
        if (currentDurationSec > 0) {
            seekBar.progress = ((safeTarget.toLong() * 1000L) / currentDurationSec).toInt().coerceIn(0, 1000)
        }
        webView.evaluateJavascript(
            """
            (function() {
                if (window.playerControl && window.playerControl.seekTo) {
                    window.playerControl.seekTo($safeTarget);
                    return;
                }
                var v = window.__clActiveVideo || document.querySelector('video');
                if (v) v.currentTime = $safeTarget;
            })();
            """.trimIndent(),
            null
        )
        showCenterToast("SEEK  •  ${formatTime(safeTarget)}")
    }

    private fun seekToRatio(ratio: Double) {
        rescheduleAutoHide()
        val clamped = ratio.coerceIn(0.0, 1.0)
        webView.evaluateJavascript(
            """
            (function() {
                if (window.playerControl && window.playerControl.seekToRatio) {
                    return window.playerControl.seekToRatio($clamped);
                }
                var v = window.__clActiveVideo || document.querySelector('video');
                if (v && v.duration > 0) {
                    v.currentTime = Math.max(0, v.duration * $clamped);
                    return Math.floor(v.currentTime);
                }
                return -1;
            })();
            """.trimIndent()
        ) { res ->
            val sec = res?.trim()?.toIntOrNull() ?: -1
            if (sec >= 0) {
                currentPositionSec = sec
                timeCurrentView.text = formatTime(sec)
                showCenterToast("SEEK  •  ${formatTime(sec)}")
            }
        }
    }

    private fun adjustVolume(direction: Int) {
        rescheduleAutoHide()
        val flag = if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, flag, 0)
        isMuted = false
        webView.evaluateJavascript("if(window.playerControl) window.playerControl.setMuted(false);", null)
        val pct = getCurrentVolumePercent()
        volumeStatusBtn.text = "VOL $pct%"
        showCenterToast("VOL: $pct%")
    }

    private fun toggleMute() {
        rescheduleAutoHide()
        isMuted = !isMuted
        webView.evaluateJavascript("if(window.playerControl) window.playerControl.setMuted($isMuted);", null)
        if (isMuted) {
            volumeStatusBtn.text = "MUTED"
            showCenterToast("MUTED")
        } else {
            val pct = getCurrentVolumePercent()
            volumeStatusBtn.text = "VOL $pct%"
            showCenterToast("VOL: $pct%")
        }
    }

    private fun getCurrentVolumePercent(): Int {
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return ((cur * 100f) / max).toInt()
    }

    private fun cyclePlaybackSpeed() {
        rescheduleAutoHide()
        speedIndex = (speedIndex + 1) % speeds.size
        val rate = speeds[speedIndex]
        webView.evaluateJavascript(
            """
            (function() {
                if (window.playerControl) window.playerControl.setSpeed($rate);
                var v = document.querySelector('video');
                if (v) v.playbackRate = $rate;
            })();
            """.trimIndent(),
            null
        )
        speedBtn.text = "${rate}x"
        showCenterToast("SPEED: ${rate}x")
    }

    private fun cycleAspectRatio() {
        rescheduleAutoHide()
        fitIndex = (fitIndex + 1) % fitModes.size
        val (cssFit, label) = fitModes[fitIndex]
        webView.evaluateJavascript(
            """
            (function() {
                if (window.playerControl) window.playerControl.setFit('$cssFit');
                var v = document.querySelector('video');
                if (v) v.style.objectFit = '$cssFit';
            })();
            """.trimIndent(),
            null
        )
        aspectBtn.text = label
        showCenterToast("ASPECT: $label")
    }

    private fun showServerSwitchDialog() {
        val snapshot = mirrors.toList()
        if (snapshot.isEmpty()) {
            showCenterToast("NO ALTERNATE SERVERS")
            return
        }
        val names = snapshot.map { "SERVER: ${it.name}" }.toTypedArray()
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("SWITCH SERVER")
            .setItems(names) { _, which ->
                val chosen = snapshot.getOrNull(which) ?: return@setItems
                startStreamResolution(pageUrl, chosen.embedUrl, chosen.name, isAutoFailover = false)
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun showEpisodeSwitchDialog() {
        val snapshot = episodes.toList()
        if (snapshot.isEmpty()) return
        val names = snapshot.map { it.label }.toTypedArray()
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("SELECT EPISODE")
            .setItems(names) { _, which ->
                saveCurrentProgress()
                val ep = snapshot.getOrNull(which) ?: return@setItems
                pageUrl = ep.url
                currentEpisodeLabel = ep.label
                currentTitle = "${currentTitle.substringBefore(" • ")} • ${ep.label}"
                currentDurationSec = 0
                currentPositionSec = 0
                fallbackBaseSec = 0
                sessionWatchedSec = 0
                lastSavedSec = 0
                isStreamReady = false
                val defaultLabel = if (Watch32Domain.isWatch32Uri(ep.url)) {
                    "W32 • Cinezo (No Ads)"
                } else {
                    "P2P Direct"
                }
                startStreamResolution(ep.url, "", defaultLabel, isAutoFailover = false)
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun toggleOsd() {
        if (osdContainer.visibility == View.VISIBLE) {
            osdContainer.visibility = View.GONE
            mainHandler.removeCallbacks(autoHideRunnable)
            webView.requestFocus()
        } else {
            osdContainer.visibility = View.VISIBLE
            serverBadgeBtn.requestFocus()
            rescheduleAutoHide()
        }
    }

    private fun rescheduleAutoHide() {
        mainHandler.removeCallbacks(autoHideRunnable)
        mainHandler.postDelayed(autoHideRunnable, 5000)
    }

    private fun showCenterToast(message: String) {
        centerToastView.text = message
        centerToastView.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideToastRunnable)
        mainHandler.postDelayed(hideToastRunnable, 1600)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val osdVisible = osdContainer.visibility == View.VISIBLE

        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                togglePlayPause()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekRelative(10)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekRelative(-10)
                return true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                toggleOsd()
                return true
            }
        }

        if (!osdVisible) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK -> {
                    osdContainer.visibility = View.VISIBLE
                    serverBadgeBtn.requestFocus()
                    rescheduleAutoHide()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    seekRelative(10)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    seekRelative(-10)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    togglePlayPause()
                    return true
                }
            }
        } else {
            rescheduleAutoHide()
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                osdContainer.visibility = View.GONE
                webView.requestFocus()
                return true
            }
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun createOsdButton(label: String, isAccent: Boolean, onClick: () -> Unit): Button {
        val normalBg = if (isAccent) "#2400D4B2" else "#26181818"
        val normalBorder = if (isAccent) "#00D4B2" else "#00000000"
        val normalStroke = if (isAccent) 2 else 0
        return Button(this).apply {
            text = label
            isAllCaps = true
            setTextColor(Color.parseColor(if (isAccent) "#FFFFFF" else "#D1D5DB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = if (isAccent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            letterSpacing = 0.05f
            isFocusable = true
            isFocusableInTouchMode = false
            background = createRoundedBg(normalBg, normalBorder, normalStroke, 24)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = dp(8)
            }
            setOnFocusChangeListener { v, hasFocus ->
                val btn = v as Button
                if (hasFocus) {
                    val c = Color.parseColor("#FFFFFF")
                    btn.setTextColor(c)
                    UiIcons.syncIconTint(btn, c)
                    btn.typeface = Typeface.DEFAULT_BOLD
                    btn.background = createRoundedBg("#3300D4B2", "#00D4B2", 2, 24)
                    btn.scaleX = 1.05f
                    btn.scaleY = 1.05f
                } else {
                    val c = Color.parseColor(if (isAccent) "#FFFFFF" else "#D1D5DB")
                    btn.setTextColor(c)
                    UiIcons.syncIconTint(btn, c)
                    btn.typeface = if (isAccent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    btn.background = createRoundedBg(normalBg, normalBorder, normalStroke, 24)
                    btn.scaleX = 1.0f
                    btn.scaleY = 1.0f
                }
            }
            setOnClickListener { onClick() }
        }
    }

    private fun createRoundedBg(
        fillHex: String,
        strokeHex: String,
        strokeWidthDp: Int,
        radiusDp: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeWidthDp > 0) {
                setStroke(dp(strokeWidthDp), Color.parseColor(strokeHex))
            }
        }
    }

    private fun formatTime(totalSeconds: Int): String {
        val hrs = totalSeconds / 3600
        val mins = (totalSeconds % 3600) / 60
        val secs = totalSeconds % 60
        return if (hrs > 0) {
            String.format("%02d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format("%02d:%02d", mins, secs)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    override fun onResume() {
        super.onResume()
        try { webView.onResume() } catch (_: Exception) {}
    }

    override fun onPause() {
        super.onPause()
        saveCurrentProgress()
        try { webView.onPause() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        isActivityAlive = false
        activeResolutionToken++
        saveCurrentProgress()
        mainHandler.removeCallbacksAndMessages(null)
        hideCustomFullscreenView()
        try { executor.shutdownNow() } catch (_: Exception) {}
        try {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.removeJavascriptInterface("AndroidPlayer")
            rootLayout.removeView(webView)
            webView.destroy()
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    companion object {
        private val UNIVERSAL_PLAYER_BRIDGE_JS = """
            (function() {
                if (!window.__clMediaHooked) {
                    window.__clMediaHooked = true;
                    try {
                        var origPlay = HTMLMediaElement.prototype.play;
                        HTMLMediaElement.prototype.play = function() {
                            if (this.tagName === 'VIDEO') {
                                window.__clActiveVideo = this;
                                if (window.__clBindVideoElement) window.__clBindVideoElement(this);
                            }
                            return origPlay.apply(this, arguments);
                        };
                        var origPause = HTMLMediaElement.prototype.pause;
                        HTMLMediaElement.prototype.pause = function() {
                            if (this.tagName === 'VIDEO') {
                                window.__clActiveVideo = this;
                                if (window.__clBindVideoElement) window.__clBindVideoElement(this);
                            }
                            return origPause.apply(this, arguments);
                        };
                    } catch (e) {}
                }

                function findActiveVideo() {
                    if (window.__clActiveVideo && window.__clActiveVideo.readyState >= 0) {
                        return window.__clActiveVideo;
                    }
                    var direct = document.querySelector('video');
                    if (direct) {
                        window.__clActiveVideo = direct;
                        return direct;
                    }
                    var frames = document.querySelectorAll('iframe');
                    for (var j = 0; j < frames.length; j++) {
                        try {
                            var doc = frames[j].contentDocument || (frames[j].contentWindow && frames[j].contentWindow.document);
                            if (doc) {
                                var fv = doc.querySelector('video');
                                if (fv) {
                                    window.__clActiveVideo = fv;
                                    return fv;
                                }
                            }
                        } catch (err) {}
                    }
                    return null;
                }

                function getEffectiveDuration(v) {
                    if (!v) return 0;
                    var d = v.duration;
                    if (d && isFinite(d) && d > 0) return d;
                    try {
                        if (v.seekable && v.seekable.length > 0) {
                            var end = v.seekable.end(v.seekable.length - 1);
                            if (end && isFinite(end) && end > 0) return end;
                        }
                    } catch (e) {}
                    return 0;
                }

                window.__clBindVideoElement = function(v) {
                    if (!v || v.__clBound) return;
                    v.__clBound = true;
                    window.__clActiveVideo = v;
                    try {
                        v.setAttribute('playsinline', 'true');
                        v.style.width = '100vw';
                        v.style.height = '100vh';
                        if (!v.style.objectFit) v.style.objectFit = 'contain';
                    } catch (e) {}
                    if (window.AndroidPlayer) window.AndroidPlayer.onVideoReady();
                    v.addEventListener('loadedmetadata', function() {
                        if (window.AndroidPlayer) {
                            window.AndroidPlayer.onVideoReady();
                            var dur = getEffectiveDuration(v);
                            if (dur > 0) {
                                window.AndroidPlayer.onTimeUpdate(Math.floor(v.currentTime || 0), Math.floor(dur));
                            }
                        }
                    });
                    v.addEventListener('playing', function() {
                        if (window.AndroidPlayer) window.AndroidPlayer.onPlayStateChanged(true);
                    });
                    v.addEventListener('play', function() {
                        if (window.AndroidPlayer) window.AndroidPlayer.onPlayStateChanged(true);
                    });
                    v.addEventListener('pause', function() {
                        if (window.AndroidPlayer) window.AndroidPlayer.onPlayStateChanged(false);
                    });
                    v.addEventListener('timeupdate', function() {
                        var dur = getEffectiveDuration(v);
                        if (window.AndroidPlayer && dur > 0) {
                            window.AndroidPlayer.onTimeUpdate(
                                Math.floor(v.currentTime || 0),
                                Math.floor(dur)
                            );
                        }
                    });
                };

                window.playerControl = {
                    togglePlay: function() {
                        var v = findActiveVideo();
                        if (v) {
                            window.__clBindVideoElement(v);
                            if (v.paused) {
                                v.play().catch(function(){});
                                if (window.AndroidPlayer) window.AndroidPlayer.onPlayStateChanged(true);
                                return true;
                            } else {
                                v.pause();
                                if (window.AndroidPlayer) window.AndroidPlayer.onPlayStateChanged(false);
                                return false;
                            }
                        }
                        var playBtn = document.querySelector('.jw-icon-playback, .vjs-play-control, .plyr__control[data-plyr="play"], button[aria-label*="Play"], button[aria-label*="Pause"]');
                        if (playBtn) {
                            playBtn.click();
                        }
                        return true;
                    },
                    seekBy: function(deltaSec) {
                        var v = findActiveVideo();
                        if (v) {
                            window.__clBindVideoElement(v);
                            var dur = getEffectiveDuration(v);
                            var target = Math.max(0, (v.currentTime || 0) + deltaSec);
                            if (dur > 0) target = Math.min(dur, target);
                            v.currentTime = target;
                            if (window.AndroidPlayer && dur > 0) {
                                window.AndroidPlayer.onTimeUpdate(Math.floor(target), Math.floor(dur));
                            }
                            return Math.floor(target);
                        }
                        return -1;
                    },
                    seekTo: function(targetSec) {
                        var v = findActiveVideo();
                        if (v) {
                            window.__clBindVideoElement(v);
                            var dur = getEffectiveDuration(v);
                            var target = Math.max(0, targetSec);
                            if (dur > 0) target = Math.min(dur, target);
                            v.currentTime = target;
                            if (window.AndroidPlayer && dur > 0) {
                                window.AndroidPlayer.onTimeUpdate(Math.floor(target), Math.floor(dur));
                            }
                            return Math.floor(target);
                        }
                        return -1;
                    },
                    seekToRatio: function(ratio) {
                        var v = findActiveVideo();
                        if (v) {
                            window.__clBindVideoElement(v);
                            var dur = getEffectiveDuration(v);
                            if (dur > 0) {
                                var target = Math.max(0, Math.min(dur, dur * ratio));
                                v.currentTime = target;
                                if (window.AndroidPlayer) {
                                    window.AndroidPlayer.onTimeUpdate(Math.floor(target), Math.floor(dur));
                                }
                                return Math.floor(target);
                            }
                        }
                        return -1;
                    },
                    setSpeed: function(rate) {
                        var v = findActiveVideo();
                        if (v) v.playbackRate = rate;
                    },
                    setFit: function(mode) {
                        var v = findActiveVideo();
                        if (v) v.style.objectFit = mode;
                    },
                    setMuted: function(mute) {
                        var v = findActiveVideo();
                        if (v) v.muted = mute;
                    }
                };

                if (!window.__citeralokaBridgeActive) {
                    window.__citeralokaBridgeActive = true;
                    setInterval(function() {
                        var v = findActiveVideo();
                        if (v) {
                            window.__clBindVideoElement(v);
                            var dur = getEffectiveDuration(v);
                            if (window.AndroidPlayer && dur > 0) {
                                window.AndroidPlayer.onTimeUpdate(
                                    Math.floor(v.currentTime || 0),
                                    Math.floor(dur)
                                );
                            }
                        }
                    }, 1500);
                    setTimeout(function() {
                        if (window.AndroidPlayer) window.AndroidPlayer.onVideoReady();
                    }, 2200);
                }
            })();
        """.trimIndent()
    }
}
