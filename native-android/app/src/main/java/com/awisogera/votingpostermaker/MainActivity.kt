package com.awisogera.votingpostermaker

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_CANCELED
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_DOWNLOADING
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_DOWNLOAD_PAUSED
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_FAILED
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_INSTALLING

class MainActivity : Activity() {
    private lateinit var files: PosterFiles
    private lateinit var output: PosterOutput
    private lateinit var canvas: PosterCanvasView
    private lateinit var root: LinearLayout
    private lateinit var captions: Captions
    private lateinit var namePanel: FrameLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var saveButton: View
    private lateinit var state: EditorState
    private var tutorialStep = TUTORIAL_NONE
    private var tutorialWelcomeDialog: AlertDialog? = null
    private var tutorialWelcomeDialogTitle: String? = null
    private var activeToolbarDialog: AlertDialog? = null
    private var activeToolbarDialogTitle: String? = null
    private var tutorialBannerVisible = false
    private var tutorialTargetView: View? = null
    private var tutorialTargetForeground: android.graphics.drawable.Drawable? = null
    private var tutorialTargetElevation = 0f
    private val tutorialPrefs by lazy { getSharedPreferences("first-run-tutorial", MODE_PRIVATE) }
    private val main = Handler(Looper.getMainLooper())
    private val previewPhotos = mutableMapOf<String, Bitmap>()
    private val previews = android.util.LruCache<String, Bitmap>(28)
    private val thumbnailRenderer by lazy { PosterRenderer(assets) }
    private val queuedPreviews = mutableSetOf<String>()
    private val removing = mutableSetOf<Side>()
    private var documentSave: File? = null
    private var saveFailed = false
    private var ready = false
    private var exportActive = false
    private var exportStop: AtomicBoolean? = null
    private var pendingNameSide: Side? = null
    private val saveLater = Runnable { flush() }
    private val purple = 0xff651abb.toInt()
    private val ink = 0xff1c1529.toInt()
    private val lavender = 0xfff5edfd.toInt()
    private var removerProgressOverlay: FrameLayout? = null
    private var removerProgressText: TextView? = null
    private var liveCoinsView: TextView? = null
    private var pendingPosterShareFile: File? = null
    private var bannerAdContainer: FrameLayout? = null
    private var bannerAdView: AdView? = null
    private var interstitialAd: InterstitialAd? = null
    private var interstitialAdLoading = false
    private var consentInformation: ConsentInformation? = null
    private var privacyOptionsRequired = false
    private val liveWalletRequestActive = AtomicBoolean(false)
    private val liveWalletWorker = Executors.newSingleThreadExecutor()
    private val liveWalletPoll = object : Runnable {
        override fun run() {
            refreshLiveWallet()
            main.postDelayed(this, 30_000L)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val language = newBase.getSharedPreferences("editor-language", MODE_PRIVATE).getString("tag", null)
        val system = newBase.resources.configuration.locales[0].language
        val tag = language ?: system.takeIf { it in setOf("en", "ur", "hi") } ?: "en"
        val locale = Locale.forLanguageTag(tag)
        val config = Configuration(newBase.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        files = PosterFiles(applicationContext)
        output = PosterOutput(applicationContext, files)
        documentSave = savedInstanceState?.getString("document")?.let { name ->
            File(File(cacheDir, "exports"), File(name).name).takeIf(File::isFile)
        }
        captions = Captions(resources.getStringArray(R.array.template_titles).toList(),
            getString(R.string.candidate_a), getString(R.string.candidate_b))
        state = EditorState()
        buildLayout()
        if (BuildConfig.DISTRIBUTION_STORE == "samsung") {
            main.post { if (!isDestroyed) initializeAdMob() }
        }
        if (BuildConfig.DISTRIBUTION_STORE != "play") {
            main.post { if (!isDestroyed) ReferralBootstrap.start(applicationContext) }
            main.postDelayed(liveWalletPoll, 5_000L)
        }
        disk.execute {
            val loaded = files.read()
            val photos = loadedPhotos(loaded)
            main.post {
                if (isDestroyed) return@post
                previewPhotos.putAll(photos)
                ready = true
                for (index in 0 until toolbar.childCount) toolbar.getChildAt(index).isEnabled = true
                update(loaded, persist = false)
                loaded.namePanel?.let { showName(it, restore = true) }
                if (!tutorialPrefs.getBoolean("completed", false) &&
                    loaded.a.original == null && loaded.b.original == null) {
                    main.post { if (!isFinishing && !isDestroyed) showTutorialWelcome() }
                }
            }
        }
    }

    private fun buildLayout() {
        // Draw edge-to-edge on Android 15+ and earlier supported versions.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            layoutDirection = resources.configuration.layoutDirection
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, ime.bottom))
            insets
        }

        val headerShell = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xff102b9f.toInt(), 0xff5120cf.toInt(), 0xff8416c9.toInt())).apply {
                cornerRadius = dp(22).toFloat()
            }
            elevation = dp(4).toFloat()
        }
        val header = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(3), dp(5), dp(3))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xffeee8ff.toInt(), Color.WHITE, 0xfffff1d4.toInt())).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xffffd66f.toInt())
            }
        }
        header.addView(PremiumBrandMark(this).apply {
            contentDescription = getString(R.string.app_name)
        }, LinearLayout.LayoutParams(dp(54), dp(54)))
        header.addView(label(getString(R.string.app_name).replaceFirst(" ", "\n"),
            16f, bold = true).apply {
            setTextColor(0xff17134d.toInt())
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            maxLines = 2
            setLineSpacing(dp(-1).toFloat(), .96f)
            setPadding(dp(5), 0, dp(2), 0)
        }, LinearLayout.LayoutParams(0, -1, 1f))
        saveButton = row().apply {
            gravity = Gravity.CENTER
            setPadding(dp(9), 0, dp(11), 0)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff8f24f5.toInt(), 0xff5b12d6.toInt(), 0xff3505a8.toInt())).apply {
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), 0xffe9d6ff.toInt())
            }
            elevation = dp(6).toFloat()
            isFocusable = true
            isClickable = true
            contentDescription = getString(R.string.save)
            setOnClickListener {
                if (ready) {
                    if (tutorialStep == TUTORIAL_SAVE) completeTutorial()
                    showExport()
                }
            }
            addView(PremiumSaveGlyph(this@MainActivity), LinearLayout.LayoutParams(dp(21), dp(21)))
            addView(label(getString(R.string.save), 14f, bold = true).apply {
                setTextColor(Color.WHITE)
                setPadding(dp(5), 0, 0, 0)
            })
        }
        header.addView(saveButton, LinearLayout.LayoutParams(-2, dp(48)))
        header.addView(label("⋮", 25f, bold = true).apply {
            gravity = Gravity.CENTER
            setTextColor(0xff5d19c9.toInt())
            background = GradientDrawable().apply {
                setColor(0xfff2eaff.toInt())
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), 0xffd5b8ff.toInt())
            }
            isFocusable = true
            isClickable = true
            contentDescription = getString(R.string.more_options)
            setOnClickListener { showMenu(this) }
        }, LinearLayout.LayoutParams(dp(34), dp(44)).apply {
            marginStart = dp(4)
        })
        headerShell.addView(header, LinearLayout.LayoutParams(-1, -1))
        root.addView(headerShell, LinearLayout.LayoutParams(-1, dp(82)))
        if (BuildConfig.DISTRIBUTION_STORE != "play") {
            val walletSummary = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(5), dp(13), dp(5))
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0xff171c8f.toInt(), 0xff5420c9.toInt(), 0xff7d1cc9.toInt())).apply {
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), 0xffffd66f.toInt())
                }
                elevation = dp(3).toFloat()
                isFocusable = true
                isClickable = true
                contentDescription = getString(R.string.coin_palace_title)
                setOnClickListener { openReferralWallet() }
            }
            walletSummary.addView(label("🪙", 23f), LinearLayout.LayoutParams(dp(34), -1))
            val walletLabels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            walletLabels.addView(label(getString(R.string.live_wallet_balance), 10f, bold = true).apply {
                setTextColor(0xffffe8a6.toInt())
            })
            liveCoinsView = label(getString(R.string.live_wallet_loading), 15f, bold = true).apply {
                setTextColor(Color.WHITE)
            }
            walletLabels.addView(liveCoinsView)
            walletSummary.addView(walletLabels, LinearLayout.LayoutParams(0, -1, 1f))
            walletSummary.addView(label("›", 27f, bold = true).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(dp(24), -1))
            root.addView(walletSummary, LinearLayout.LayoutParams(-1, dp(56)).apply {
                setMargins(dp(12), dp(6), dp(12), dp(5))
            })
        }
        if (BuildConfig.DISTRIBUTION_STORE == "samsung") {
            val bannerWidthDp = (resources.displayMetrics.widthPixels /
                resources.displayMetrics.density).toInt() - 16
            val bannerView = AdView(this).apply {
                adUnitId = if (BuildConfig.DEBUG) TEST_BANNER_AD_UNIT_ID else LIVE_BANNER_AD_UNIT_ID
                setAdSize(AdSize.getLargeAnchoredAdaptiveBannerAdSize(
                    this@MainActivity, bannerWidthDp.coerceAtLeast(1),
                ))
            }
            val bannerContainer = FrameLayout(this).apply {
                visibility = View.GONE
                setBackgroundColor(Color.WHITE)
                clipToPadding = true
                clipChildren = true
            }
            bannerContainer.addView(
                bannerView,
                FrameLayout.LayoutParams(-1, -2, Gravity.CENTER),
            )
            bannerAdView = bannerView
            bannerAdContainer = bannerContainer
            root.addView(bannerContainer, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(8), dp(1), dp(8), dp(2))
            })
        }
        root.addView(divider())

        canvas = PosterCanvasView(this, captions, { if (ready) update(it) },
            { if (ready) showName(it) }, { if (ready) showTextEditor(it) }, { if (ready) pick(it) }).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = getString(R.string.poster_canvas)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val canvasContainer = FrameLayout(this).apply {
            setPadding(dp(12), dp(10), dp(12), dp(2))
            setBackgroundColor(0xfffbf8ff.toInt())
            addView(canvas, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(canvasContainer, LinearLayout.LayoutParams(-1, 0, 1f))
        namePanel = FrameLayout(this)
        root.addView(namePanel, LinearLayout.LayoutParams(-1, -2))
        root.addView(divider())

        toolbar = row().apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xffeee5ff.toInt(), Color.WHITE, 0xffffeffa.toInt())).apply {
                cornerRadius = dp(25).toFloat()
                setStroke(dp(1), 0xffd8c2ff.toInt())
            }
            elevation = dp(7).toFloat()
        }
        val titles = listOf(
            R.string.a_photo, R.string.b_photo, R.string.templates,
            R.string.background_remover, R.string.text, R.string.switch_pictures, R.string.switch_names,
        )
        val actions: List<() -> Unit> = listOf(
            { pick(Side.A) }, { pick(Side.B) }, ::showTemplates, ::showRemover, ::showTextTools,
            ::swapCandidatePhotos, ::swapCandidateNames,
        )
        for ((index, title) in titles.withIndex()) {
            // Fixed-width tiles live in a horizontal scroller, so every tool remains reachable.
            val caption = getString(title)
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(1), dp(3), dp(1), dp(2))
                isFocusable = true
                isClickable = true
                isEnabled = ready
                contentDescription = caption
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x30651abb),
                    shape(0x12ffffff, 14), shape(0x30ffffff, 14))
                setOnClickListener { if (ready) actions[index]() }
                val toolIcon: View = if (index == 3) {
                    FrameLayout(this@MainActivity).apply {
                        addView(ToolIcon(this@MainActivity, index).apply {
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        }, FrameLayout.LayoutParams(-1, -1))
                        val progressOverlay = FrameLayout(this@MainActivity).apply {
                            visibility = View.GONE
                            background = shape(0xfff5edfd.toInt(), 14)
                            isClickable = false
                            isFocusable = false
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        }
                        val spinner = ProgressBar(this@MainActivity).apply {
                            isIndeterminate = true
                            indeterminateTintList = android.content.res.ColorStateList.valueOf(purple)
                        }
                        progressOverlay.addView(
                            spinner,
                            FrameLayout.LayoutParams(dp(43), dp(43), Gravity.CENTER)
                        )
                        val percent = label("0%", 10f, bold = true).apply {
                            gravity = Gravity.CENTER
                            setTextColor(purple)
                            setPadding(dp(1), 0, dp(1), 0)
                            background = shape(Color.WHITE, 10)
                            elevation = dp(1).toFloat()
                        }
                        progressOverlay.addView(
                            percent,
                            FrameLayout.LayoutParams(dp(29), dp(18), Gravity.CENTER)
                        )
                        removerProgressOverlay = progressOverlay
                        removerProgressText = percent
                        addView(progressOverlay, FrameLayout.LayoutParams(-1, -1))
                    }
                } else {
                    ToolIcon(this@MainActivity, index).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                }
                addView(toolIcon, LinearLayout.LayoutParams(dp(47), dp(47)))
                addView(label(caption, 10f, bold = true).apply {
                    gravity = Gravity.CENTER
                    maxLines = 2
                    setTextColor(0xff21153d.toInt())
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            toolbar.addView(item, LinearLayout.LayoutParams(dp(70), -1))
        }
        val toolbarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            addView(toolbar, ViewGroup.LayoutParams(-2, -1))
        }
        root.addView(toolbarScroll, LinearLayout.LayoutParams(-1, dp(108)).apply {
            setMargins(dp(7), dp(5), dp(7), dp(5))
        })
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun initializeAdMob() {
        if (BuildConfig.DISTRIBUTION_STORE != "samsung") return

        val consent = UserMessagingPlatform.getConsentInformation(this)
        consentInformation = consent
        val parameters = ConsentRequestParameters.Builder().build()
        consent.requestConsentInfoUpdate(
            this,
            parameters,
            {
                refreshPrivacyOptionsRequirement()
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(this) {
                    refreshPrivacyOptionsRequirement()
                    if (consent.canRequestAds()) initializeMobileAdsSdk()
                }
            },
            {
                refreshPrivacyOptionsRequirement()
                // UMP can still use a valid consent choice from the prior session after a network error.
                if (consent.canRequestAds()) initializeMobileAdsSdk()
            },
        )
    }

    private fun refreshPrivacyOptionsRequirement() {
        privacyOptionsRequired = consentInformation?.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    private fun showAdPrivacyOptions() {
        val consent = consentInformation ?: return
        UserMessagingPlatform.showPrivacyOptionsForm(this) {
            refreshPrivacyOptionsRequirement()
            if (consent.canRequestAds()) {
                initializeMobileAdsSdk()
            } else {
                interstitialAd = null
                bannerAdContainer?.visibility = View.GONE
                bannerAdView?.pause()
            }
        }
    }

    private fun initializeMobileAdsSdk() {
        if (BuildConfig.DISTRIBUTION_STORE != "samsung" ||
            consentInformation?.canRequestAds() != true
        ) return
        if (adsSdkInitialized) {
            loadBannerAd()
            loadInterstitialAd()
            return
        }
        if (adsSdkInitializing) return
        adsSdkInitializing = true
        MobileAds.initialize(applicationContext) {
            adsSdkInitialized = true
            adsSdkInitializing = false
            main.post {
                if (!isDestroyed && consentInformation?.canRequestAds() == true) {
                    loadBannerAd()
                    loadInterstitialAd()
                }
            }
        }
    }

    private fun loadBannerAd() {
        val view = bannerAdView ?: return
        if (BuildConfig.DISTRIBUTION_STORE != "samsung" || isDestroyed) return
        view.adListener = object : AdListener() {
            override fun onAdLoaded() {
                if (!isDestroyed) bannerAdContainer?.visibility = View.VISIBLE
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                bannerAdContainer?.visibility = View.GONE
            }
        }
        view.loadAd(AdRequest.Builder().build())
    }

    private fun loadInterstitialAd() {
        if (BuildConfig.DISTRIBUTION_STORE != "samsung" ||
            !adsSdkInitialized || isDestroyed || interstitialAd != null || interstitialAdLoading
        ) return

        interstitialAdLoading = true
        val unitId = if (BuildConfig.DEBUG) TEST_INTERSTITIAL_AD_UNIT_ID else LIVE_INTERSTITIAL_AD_UNIT_ID
        InterstitialAd.load(
            this,
            unitId,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAdLoading = false
                    if (!isDestroyed) interstitialAd = ad
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAdLoading = false
                    interstitialAd = null
                }
            },
        )
    }

    /**
     * Count completed poster save/share actions and show at most one interstitial
     * for every two such actions. If no ad is ready, never block the user's task.
     */
    private fun maybeShowInterstitialAfterPosterAction(continueAction: () -> Unit) {
        if (BuildConfig.DISTRIBUTION_STORE != "samsung") {
            continueAction()
            return
        }

        val preferences = getSharedPreferences("poster-ad-frequency", MODE_PRIVATE)
        val actionCount = preferences.getInt("completed-poster-actions", 0) + 1
        preferences.edit().putInt("completed-poster-actions", actionCount).apply()

        if (actionCount % 2 != 0) {
            if (interstitialAd == null) loadInterstitialAd()
            continueAction()
            return
        }

        val ad = interstitialAd
        if (ad == null || isFinishing || isDestroyed) {
            loadInterstitialAd()
            continueAction()
            return
        }

        interstitialAd = null
        var continued = false
        fun continueOnce() {
            if (continued) return
            continued = true
            loadInterstitialAd()
            if (!isFinishing && !isDestroyed) continueAction()
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() = continueOnce()
            override fun onAdFailedToShowFullScreenContent(error: AdError) = continueOnce()
        }
        try {
            ad.show(this)
        } catch (_: Exception) {
            continueOnce()
        }
    }

    private fun swapCandidatePhotos() {
        if (!ready || exportActive || pendingNameSide != null) return
        if (state.a.original == null && state.b.original == null) {
            notice(R.string.no_photos_to_switch)
            return
        }
        update(state.swapPhotos())
        flush()
        Toast.makeText(this, R.string.pictures_switched, Toast.LENGTH_SHORT).show()
    }

    private fun swapCandidateNames() {
        if (!ready || exportActive || pendingNameSide != null) return
        if (state.a.name.text.isBlank() && state.b.name.text.isBlank()) {
            notice(R.string.no_names_to_switch)
            return
        }
        update(state.swapNames())
        flush()
        Toast.makeText(this, R.string.names_switched, Toast.LENGTH_SHORT).show()
    }

    private fun update(next: EditorState, persist: Boolean = true) {
        state = next
        val keep = Side.entries.mapNotNull { state[it].visible }.toSet() +
            Side.entries.mapNotNull { state[it].original }
        previewPhotos.keys.retainAll(keep)
        canvas.state = next
        canvas.photos = previewPhotos.toMap()
        canvas.invalidate()
        if (persist) {
            main.removeCallbacks(saveLater)
            main.postDelayed(saveLater, 240)
        }
    }

    private fun flush(discardAfterCommit: List<String?> = emptyList()) {
        if (!ready) return
        main.removeCallbacks(saveLater)
        val snapshot = state
        val retained = Side.entries.flatMap { listOf(snapshot[it].original, snapshot[it].cutout) }.toSet()
        disk.execute {
            try {
                files.save(snapshot)
                discardAfterCommit.filterNot { it in retained }.forEach(files::discard)
                main.post { saveFailed = false }
            } catch (_: Exception) {
                main.post {
                    if (!saveFailed && !isDestroyed) notice(R.string.save_failed)
                    saveFailed = true
                }
            }
        }
    }

    private fun loadedPhotos(snapshot: EditorState): Map<String, Bitmap> =
        Side.entries.mapNotNull { snapshot[it].visible }.distinct().mapNotNull { key ->
            runCatching { files.load(key, 900) }.getOrNull()?.let { key to it }
        }.toMap()

    private fun showTutorialWelcome(replay: Boolean = false) {
        clearTutorialVisuals()
        if (replay) tutorialPrefs.edit().putBoolean("completed", false).apply()
        tutorialStep = TUTORIAL_NONE
        tutorialWelcomeDialog?.dismiss()
        tutorialWelcomeDialogTitle = getString(R.string.tutorial_welcome_title)
        tutorialWelcomeDialog = AlertDialog.Builder(this)
            .setTitle(requireNotNull(tutorialWelcomeDialogTitle))
            .setMessage(R.string.tutorial_welcome_message)
            .setPositiveButton(R.string.tutorial_next) { _, _ -> showTutorialStep(TUTORIAL_A_PHOTO) }
            .setNegativeButton(R.string.tutorial_skip) { _, _ -> completeTutorial() }
            .show().also { dialog ->
                dialog.setOnDismissListener {
                    if (tutorialWelcomeDialog === dialog) {
                        tutorialWelcomeDialog = null
                        tutorialWelcomeDialogTitle = null
                    }
                }
            }
    }

    private fun showTutorialStep(step: Int) {
        tutorialStep = step
        tutorialPrefs.edit().putInt("step", step).apply()
        clearTutorialHighlight()
        canvas.tutorialHighlightSide = null
        when (step) {
            TUTORIAL_A_PHOTO -> showTutorialHint(R.string.tutorial_a_photo_hint, toolbar.getChildAt(0))
            TUTORIAL_WAIT_A_PHOTO -> showTutorialHint(R.string.tutorial_choose_a_photo_hint, null)
            TUTORIAL_A_NAME -> {
                clearTutorialBanner()
                canvas.tutorialHighlightSide = Side.A
                canvas.invalidate()
            }
            TUTORIAL_B_PHOTO -> showTutorialHint(R.string.tutorial_b_photo_hint, toolbar.getChildAt(1))
            TUTORIAL_WAIT_B_PHOTO -> showTutorialHint(R.string.tutorial_choose_b_photo_hint, null)
            TUTORIAL_B_NAME -> {
                clearTutorialBanner()
                canvas.tutorialHighlightSide = Side.B
                canvas.invalidate()
            }
            TUTORIAL_TEMPLATES -> showTutorialHint(R.string.tutorial_templates_hint, toolbar.getChildAt(2))
            TUTORIAL_SELECT_TEMPLATE -> showTutorialHint(R.string.tutorial_select_template_hint, null)
            TUTORIAL_TEXT -> showTutorialHint(R.string.tutorial_text_hint, toolbar.getChildAt(4))
            TUTORIAL_TEXT_OPTIONS -> showTutorialHint(R.string.tutorial_text_options_hint, null)
            TUTORIAL_SAVE -> showTutorialHint(R.string.tutorial_save_hint, saveButton)
        }
    }

    private fun showTutorialHint(message: Int, target: View?) {
        clearTutorialBanner()
        clearTutorialHighlight()
        canvas.tutorialHighlightSide = null
        canvas.invalidate()
        if (target != null) {
            tutorialTargetView = target
            tutorialTargetForeground = target.foreground
            tutorialTargetElevation = target.elevation
            target.foreground = GradientDrawable().apply {
                setColor(0x00ffffff)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(3), 0xffffc83d.toInt())
            }
            target.elevation = dp(11).toFloat()
            target.invalidate()
        }

        val banner = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(7), dp(7), dp(7))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xfffff5d7.toInt(), 0xfff4eaff.toInt())).apply {
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), 0xffffc83d.toInt())
            }
            addView(label("👆  " + getString(message), 12f, bold = true).apply {
                setTextColor(0xff2b1b50.toInt())
                maxLines = 3
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(action(getString(R.string.tutorial_skip), primary = false) {
                completeTutorial()
            })
        }
        namePanel.removeAllViews()
        namePanel.addView(banner, FrameLayout.LayoutParams(-1, -2))
        tutorialBannerVisible = true
    }

    private fun clearTutorialHighlight() {
        tutorialTargetView?.let { target ->
            target.foreground = tutorialTargetForeground
            target.elevation = tutorialTargetElevation
            target.invalidate()
        }
        tutorialTargetView = null
        tutorialTargetForeground = null
    }

    private fun clearTutorialBanner() {
        if (tutorialBannerVisible) {
            namePanel.removeAllViews()
            tutorialBannerVisible = false
        }
    }

    private fun clearTutorialVisuals() {
        clearTutorialHighlight()
        clearTutorialBanner()
        if (::canvas.isInitialized) {
            canvas.tutorialHighlightSide = null
            canvas.invalidate()
        }
    }

    private fun completeTutorial() {
        tutorialPrefs.edit().putBoolean("completed", true).remove("step").apply()
        tutorialStep = TUTORIAL_NONE
        clearTutorialVisuals()
    }

    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            if (BuildConfig.DISTRIBUTION_STORE == "play") {
                menu.add(0, 1, 0, R.string.share_app_standard)
            } else {
                menu.add(0, 5, 0, R.string.coin_palace_title)
                menu.add(0, 1, 1, R.string.share_and_earn)
                menu.add(0, 6, 2, R.string.withdraw_your_payment)
            }
            menu.add(0, 2, 3, R.string.language)
            menu.add(0, 3, 4, R.string.tutorial_menu)
            if (BuildConfig.DISTRIBUTION_STORE == "samsung" && privacyOptionsRequired) {
                menu.add(0, 7, 5, R.string.ad_privacy_options)
            }
            menu.add(0, 4, 6, R.string.privacy_policy)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> shareApp()
                    2 -> chooseLanguage()
                    3 -> showTutorialWelcome(replay = true)
                    4 -> openPrivacyPolicy()
                    5 -> openReferralWallet()
                    6 -> openReferralWallet(openWithdrawal = true)
                    7 -> showAdPrivacyOptions()
                }
                true
            }
        }.show()
    }

    private fun openReferralWallet(openShare: Boolean = false, openWithdrawal: Boolean = false) {
        if (BuildConfig.DISTRIBUTION_STORE == "play") return
        runCatching {
            startActivity(Intent(this, ReferralWalletActivity::class.java).apply {
                if (openShare) putExtra(ReferralWalletActivity.EXTRA_OPEN_SHARE, true)
                if (openWithdrawal) putExtra(ReferralWalletActivity.EXTRA_OPEN_WITHDRAWAL, true)
            })
        }.onFailure { notice(R.string.wallet_open_failed) }
    }

    private fun refreshLiveWallet() {
        if (BuildConfig.DISTRIBUTION_STORE == "play" ||
            BuildConfig.REFERRAL_API_BASE_URL.isBlank() ||
            liveCoinsView == null ||
            !liveWalletRequestActive.compareAndSet(false, true)) return

        liveWalletWorker.execute {
            runCatching { PosterShareRewardQueue.sync(applicationContext) }
            val result = runCatching { ReferralApi.wallet(applicationContext) }
            main.post {
                liveWalletRequestActive.set(false)
                if (isDestroyed) return@post
                result.onSuccess { wallet ->
                    val visibleBalance = wallet.balance + PosterShareRewardQueue.pendingCoins(applicationContext)
                    liveCoinsView?.text = getString(R.string.wallet_coins, visibleBalance)
                }.onFailure {
                    val current = liveCoinsView?.text?.toString()
                    if (current == getString(R.string.live_wallet_loading)) {
                        liveCoinsView?.setText(R.string.live_wallet_unavailable)
                    }
                }
            }
        }
    }

    private fun openPrivacyPolicy() {
        val policyUrl = "https://basittv17-creat.github.io/Voting-Poster-Maker/privacy-policy.html"
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(policyUrl))) }
            .onFailure { notice(R.string.privacy_policy_unavailable) }
    }

    private fun chooseLanguage() {
        val locales = listOf("en", "ur", "hi")
        val selected = locales.indexOf(resources.configuration.locales[0].language)
        AlertDialog.Builder(this).setTitle(R.string.language)
            .setSingleChoiceItems(arrayOf("English", "اردو", "हिन्दी"), selected) { dialog, index ->
                dialog.dismiss()
                if (index != selected) {
                    getSharedPreferences("editor-language", MODE_PRIVATE).edit().putString("tag", locales[index]).apply()
                    flush()
                    recreate()
                }
            }.setNegativeButton(R.string.cancel, null).show()
    }

    private fun playStoreUrl(): String =
        if (BuildConfig.DISTRIBUTION_STORE == "samsung") {
            BuildConfig.GALAXY_STORE_APP_URL.takeIf(String::isNotBlank)
                ?: getString(R.string.galaxy_store_link_pending)
        } else if (BuildConfig.DISTRIBUTION_STORE == "web") {
            BuildConfig.REFERRAL_API_BASE_URL.trimEnd('/') + "/download"
        } else {
            "https://play.google.com/store/apps/details?id=com.awisogera.votingpostermaker"
        }

    private fun shareApp() {
        if (BuildConfig.DISTRIBUTION_STORE != "play") {
            openReferralWallet(openShare = true)
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, playStoreUrl())
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_app)))
    }

    @Suppress("DEPRECATION")
    private fun pick(side: Side) {
        if (exportActive || pendingNameSide != null) return
        when {
            tutorialStep == TUTORIAL_A_PHOTO && side == Side.A -> showTutorialStep(TUTORIAL_WAIT_A_PHOTO)
            tutorialStep == TUTORIAL_B_PHOTO && side == Side.B -> showTutorialStep(TUTORIAL_WAIT_B_PHOTO)
        }
        val fallback = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        val backported = Intent("com.google.android.gms.provider.action.PICK_IMAGES").apply { type = "image/*" }
        val request = if (side == Side.A) PICK_A else PICK_B
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= 33 ||
                (Build.VERSION.SDK_INT >= 30 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2)) {
                add(Intent(MediaStore.ACTION_PICK_IMAGES).apply { type = "image/*" })
            }
            add(backported)
            add(fallback)
        }
        for (intent in candidates) {
            try {
                startActivityForResult(intent, request)
                return
            } catch (_: android.content.ActivityNotFoundException) {
                continue
            }
        }
        notice(R.string.photo_unavailable)
    }

    @Deprecated("Activity result dispatch for platform picker and document intents")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == SHARE_POSTER) {
            val sharedFile = pendingPosterShareFile.also { pendingPosterShareFile = null }
            sharedFile?.delete()
            if (sharedFile != null) {
                PosterShareRewardQueue.enqueue(applicationContext)
                liveWalletWorker.execute {
                    runCatching { PosterShareRewardQueue.sync(applicationContext) }
                    val balance = runCatching { ReferralApi.wallet(applicationContext).balance }
                    main.post {
                        if (!isDestroyed) {
                            balance.onSuccess { value ->
                                liveCoinsView?.text = getString(
                                    R.string.wallet_coins,
                                    value + PosterShareRewardQueue.pendingCoins(applicationContext),
                                )
                            }
                            playRewardSound()
                            AlertDialog.Builder(this)
                                .setTitle(R.string.poster_share_congratulations)
                                .setMessage(R.string.poster_share_reward_earned)
                                .setPositiveButton(android.R.string.ok, null)
                                .show()
                        }
                    }
                }
            }
            return
        }
        if (requestCode == SAVE_DOCUMENT) {
            val source = documentSave.also { documentSave = null }
            if (resultCode == RESULT_OK && uri != null && source != null) saveDocument(source, uri)
            else source?.delete()
            return
        }
        val side = when (requestCode) {
            PICK_A -> Side.A
            PICK_B -> Side.B
            else -> return
        }
        if (resultCode == RESULT_OK && uri != null) {
            importPhoto(side, uri)
        } else {
            if (tutorialStep == TUTORIAL_WAIT_A_PHOTO && side == Side.A) showTutorialStep(TUTORIAL_A_PHOTO)
            if (tutorialStep == TUTORIAL_WAIT_B_PHOTO && side == Side.B) showTutorialStep(TUTORIAL_B_PHOTO)
        }
    }

    private fun importPhoto(side: Side, uri: Uri) {
        pendingNameSide = side
        val progress = progress(R.string.importing)
        disk.execute {
            var key: String? = null
            val result = runCatching {
                val imported = files.import(uri).also { key = it }
                imported to requireNotNull(files.load(imported, 900))
            }
            if (result.isFailure) files.discard(key)
            main.post {
                pendingNameSide = null
                if (isDestroyed) {
                    files.discard(key)
                    return@post
                }
                progress.dismiss()
                result.onSuccess { (imported, bitmap) ->
                    val previous = state[side]
                    previewPhotos[imported] = bitmap
                    update(state.update(side, Candidate(original = imported, name = previous.name)).copy(namePanel = side))
                    flush(listOf(previous.original, previous.cutout))
                    if (side == Side.A && tutorialStep == TUTORIAL_WAIT_A_PHOTO) showTutorialStep(TUTORIAL_A_NAME)
                    if (side == Side.B && tutorialStep == TUTORIAL_WAIT_B_PHOTO) showTutorialStep(TUTORIAL_B_NAME)
                    showName(side, afterImport = true)
                }.onFailure {
                    if (side == Side.A && tutorialStep == TUTORIAL_WAIT_A_PHOTO) showTutorialStep(TUTORIAL_A_PHOTO)
                    if (side == Side.B && tutorialStep == TUTORIAL_WAIT_B_PHOTO) showTutorialStep(TUTORIAL_B_PHOTO)
                    notice(R.string.photo_failed)
                }
            }
        }
    }

    private fun showName(side: Side, afterImport: Boolean = false, restore: Boolean = false, focusInput: Boolean = !restore) {
        val current = state[side].name
        if (!restore) update(state.copy(activeSide = side, namePanel = side))
        val input = edit(current.text, 120, 1)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                val candidate = state[side]
                update(state.update(side, candidate.copy(name = candidate.name.copy(text = s.toString()))))
            }
            override fun afterTextChanged(s: Editable) = Unit
        })
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(3), dp(13), dp(6))
            if ((tutorialStep == TUTORIAL_A_NAME && side == Side.A) ||
                (tutorialStep == TUTORIAL_B_NAME && side == Side.B)) {
                addView(label(getString(if (side == Side.A) R.string.tutorial_name_a_hint else R.string.tutorial_name_b_hint),
                    12f, bold = true).apply {
                    setTextColor(0xff5d19c9.toInt())
                    setPadding(dp(3), dp(2), dp(3), dp(4))
                })
            } else if (tutorialStep == TUTORIAL_SAVE) {
                addView(label(getString(R.string.tutorial_save_hint), 12f, bold = true).apply {
                    setTextColor(0xff5d19c9.toInt())
                    setPadding(dp(3), dp(2), dp(3), dp(4))
                })
            }
            val header = row()
            header.addView(label(getString(R.string.enter_name, side.name), 15f, bold = true),
                LinearLayout.LayoutParams(0, dp(37), 1f))
            header.addView(action(getString(R.string.close)) { closeName() })
            addView(header)
            addView(input, LinearLayout.LayoutParams(-1, dp(49)))
            if (state[side].original != null) {
                val zoom = row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(label(getString(R.string.zoom_controls), 14f, bold = true),
                        LinearLayout.LayoutParams(0, dp(46), 1f))
                    addView(action("−") {
                        adjustPhotoZoom(side, 1f / 1.15f)
                    }.apply {
                        contentDescription = getString(R.string.zoom_out)
                    }, LinearLayout.LayoutParams(dp(52), dp(46)))
                    addView(action("+") {
                        adjustPhotoZoom(side, 1.15f)
                    }.apply {
                        contentDescription = getString(R.string.zoom_in)
                    }, LinearLayout.LayoutParams(dp(52), dp(46)))
                }
                addView(zoom)
            }
            val actions = row().apply {
                gravity = Gravity.END
                addView(action(getString(R.string.style)) {
                    showLettering(R.string.enter_name_simple, state[side].name.copy(text = input.text.toString()),
                        120, 1) { style ->
                        update(state.update(side, state[side].copy(name = style)))
                        showName(side, afterImport, restore = true)
                    }
                })
                if (state[side].original != null) addView(action(getString(R.string.reset_fit)) {
                    update(state.update(side, state[side].copy(x = 0f, y = 0f, zoom = 1f)))
                })
                addView(action(getString(R.string.done), primary = true) {
                    val guidedNext = when {
                        tutorialStep == TUTORIAL_A_NAME && side == Side.A -> TUTORIAL_B_PHOTO
                        tutorialStep == TUTORIAL_B_NAME && side == Side.B -> TUTORIAL_TEMPLATES
                        else -> TUTORIAL_NONE
                    }
                    val guidedName = guidedNext != TUTORIAL_NONE
                    val next = state[side].copy(name = state[side].name.copy(text = input.text.toString()))
                    update(state.update(side, next))
                    closeName()
                    if (afterImport && state.autoRemove) remove(side)
                    else if (afterImport && !guidedName) AlertDialog.Builder(this@MainActivity).setTitle(R.string.background_remover)
                        .setMessage(R.string.remove_prompt).setPositiveButton(R.string.remove) { _, _ -> remove(side) }
                        .setNegativeButton(R.string.skip, null).show()
                    if (guidedName) showTutorialStep(guidedNext)
                })
            }
            addView(actions)
        }
        namePanel.removeAllViews()
        namePanel.addView(panel)

        // Keep live canvas updates, and bring up the keyboard as soon as a candidate
        // name is opened from either name plate or the Text > Candidate A/B menu.
        if (focusInput) {
            input.requestFocus()
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            input.post {
                if (!isFinishing && !isDestroyed && input.isAttachedToWindow) {
                    input.requestFocus()
                    getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                        ?.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }

    private fun adjustPhotoZoom(side: Side, factor: Float) {
        if (exportActive) return
        val current = state[side]
        if (current.original == null) return
        val next = current.move(0f, 0f, factor)
        if (next == current) return
        update(state.update(side, next))
        flush()
    }

    private fun closeName() {
        currentFocus?.let {
            getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .hideSoftInputFromWindow(it.windowToken, 0)
        }
        namePanel.removeAllViews()
        update(state.copy(namePanel = null))
        flush()
    }

    private fun showToolbarDialog(dialog: AlertDialog, title: String) {
        activeToolbarDialog = dialog
        activeToolbarDialogTitle = title
        dialog.setOnDismissListener {
            if (activeToolbarDialog === dialog) {
                activeToolbarDialog = null
                activeToolbarDialogTitle = null
            }
        }
        dialog.show()
    }

    private fun showTemplates() {
        if (tutorialStep == TUTORIAL_TEMPLATES) showTutorialStep(TUTORIAL_SELECT_TEMPLATE)
        val guidedSelection = tutorialStep == TUTORIAL_SELECT_TEMPLATE
        val gallery = GridView(this).apply {
            numColumns = 2
            verticalSpacing = dp(10)
            horizontalSpacing = dp(10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            clipToPadding = false
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val localizedTemplateNames = resources.getStringArray(R.array.template_names)
        val adapter = object : BaseAdapter() {
            override fun getCount() = Templates.all.size
            override fun getItem(position: Int) = Templates.all[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val preview = (convertView as? ImageView) ?: ImageView(this@MainActivity).apply {
                    val bar = resources.displayMetrics.widthPixels
                    layoutParams = android.widget.AbsListView.LayoutParams(-1, (bar / 2 - dp(45)).coerceIn(dp(96), dp(225)))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    background = shape(lavender, 8)
                }
                val item = getItem(position)
                preview.tag = item.id
                preview.contentDescription = localizedTemplateNames.getOrNull(position) ?: item.label
                preview.setImageBitmap(previews.get(item.id))
                if (previews.get(item.id) == null && queuedPreviews.add(item.id)) {
                    thumbnails.execute {
                        val image = runCatching {
                            Bitmap.createBitmap(
                                PosterDimensions.THUMBNAIL_WIDTH,
                                PosterDimensions.THUMBNAIL_HEIGHT,
                                Bitmap.Config.ARGB_8888,
                            ).also {
                                thumbnailRenderer.draw(
                                    Canvas(it),
                                    PosterDimensions.THUMBNAIL_WIDTH.toFloat(),
                                    PosterDimensions.THUMBNAIL_HEIGHT.toFloat(),
                                    EditorState(template = item.id), emptyMap(), captions, editor = true,
                                )
                            }
                        }.getOrNull()
                        main.post {
                            queuedPreviews.remove(item.id)
                            if (image != null && !isDestroyed) {
                                previews.put(item.id, image)
                                if (preview.tag == item.id) preview.setImageBitmap(image)
                                else for (index in 0 until gallery.childCount) {
                                    (gallery.getChildAt(index) as? ImageView)?.takeIf { it.tag == item.id }
                                        ?.setImageBitmap(image)
                                }
                            }
                        }
                    }
                }
                return preview
            }
        }
        gallery.adapter = adapter
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (guidedSelection) R.string.tutorial_templates_title else R.string.templates)
            .setView(gallery)
            .setNegativeButton(R.string.cancel, null).create()
        gallery.setOnItemClickListener { _, _, position, _ ->
            update(state.copy(template = Templates.all[position].id))
            flush()
            dialog.dismiss()
            if (guidedSelection) showTutorialStep(TUTORIAL_TEXT)
        }
        showToolbarDialog(dialog, getString(if (guidedSelection) R.string.tutorial_templates_title else R.string.templates))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * .78).toInt())
    }

    private fun showRemover() {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(8), dp(17), dp(8))
        }
        val automatic = CheckBox(this).apply {
            text = getString(R.string.auto_remove)
            isChecked = state.autoRemove
            setOnCheckedChangeListener { _, checked -> update(state.copy(autoRemove = checked)); flush() }
        }
        body.addView(automatic)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.background_remover).setView(body)
            .setNegativeButton(R.string.done, null).create()
        for (side in Side.entries) {
            val candidate = state[side]
            body.addView(label(getString(if (side == Side.A) R.string.candidate_a else R.string.candidate_b), 16f, bold = true))
            candidate.visible?.let(previewPhotos::get)?.let { photo ->
                body.addView(ImageView(this).apply {
                    setImageBitmap(photo)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    background = shape(lavender, 8)
                }, LinearLayout.LayoutParams(-1, dp(80)))
            }
            body.addView(row().apply {
                if (candidate.original == null) {
                    addView(action(getString(if (side == Side.A) R.string.a_photo else R.string.b_photo)) {
                        dialog.dismiss()
                        pick(side)
                    })
                } else if (candidate.cutout == null) {
                    addView(action(getString(R.string.remove), primary = true) { dialog.dismiss(); remove(side) })
                } else {
                    val actionTitle = if (candidate.useCutout) R.string.restore_original else R.string.use_cutout
                    addView(action(getString(actionTitle)) {
                        dialog.dismiss()
                        swapCutout(side)
                    })
                    addView(action(getString(R.string.retry)) { dialog.dismiss(); remove(side) })
                }
            })
        }
        showToolbarDialog(dialog, getString(R.string.background_remover))
    }

    private fun swapCutout(side: Side) {
        val candidate = state[side]
        val target = candidate.copy(useCutout = !candidate.useCutout)
        val key = target.visible ?: return
        if (key in previewPhotos) {
            update(state.update(side, target))
            flush()
            return
        }
        disk.execute {
            val bitmap = runCatching { files.load(key, 900) }.getOrNull()
            main.post {
                if (!isDestroyed && state[side].original == candidate.original && state[side].cutout == candidate.cutout) {
                    if (bitmap == null) notice(R.string.photo_failed)
                    else {
                        previewPhotos[key] = bitmap
                        update(state.update(side, state[side].copy(useCutout = target.useCutout)))
                        flush()
                    }
                }
            }
        }
    }

    private fun updateRemoverProgress(visible: Boolean, percent: Int? = null) {
        val updateView = Runnable {
            val overlay = removerProgressOverlay ?: return@Runnable
            overlay.visibility = if (visible && !isDestroyed) View.VISIBLE else View.GONE
            removerProgressText?.text = percent?.coerceIn(0, 100)?.let { "$it%" } ?: "…"
        }
        if (Looper.myLooper() == Looper.getMainLooper()) updateView.run() else main.post(updateView)
    }

    private fun hasValidatedInternet(): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun remove(side: Side) {
        val original = state[side].original ?: return
        if (!removing.add(side)) return

        updateRemoverProgress(true, 0)
        val engine = SubjectCutout(applicationContext, files)
        val segmenter = engine.createSegmenter()
        val installer = ModuleInstall.getClient(this)

        val processingStarted = AtomicBoolean(false)
        val flowFinished = AtomicBoolean(false)
        lateinit var listener: InstallStatusListener
        lateinit var downloadTimeout: Runnable

        fun finishWithError(message: Int) {
            if (!flowFinished.compareAndSet(false, true)) return
            runCatching { installer.unregisterListener(listener) }
            main.removeCallbacks(downloadTimeout)
            segmenter.close()
            main.post {
                removing.remove(side)
                updateRemoverProgress(removing.isNotEmpty())
                if (isDestroyed) return@post
                AlertDialog.Builder(this).setTitle(R.string.background_remover).setMessage(message)
                    .setPositiveButton(R.string.done, null).show()
            }
        }

        fun startProcessing() {
            if (!processingStarted.compareAndSet(false, true)) return
            runCatching { installer.unregisterListener(listener) }
            main.removeCallbacks(downloadTimeout)
            updateRemoverProgress(true)
            inference.execute {
                var key: String? = null
                val result = runCatching {
                    when (val cutout = engine.process(original, segmenter)) {
                        is SubjectCutout.Result.Ready -> {
                            key = cutout.key
                            requireNotNull(files.load(cutout.key, 900))
                        }
                        SubjectCutout.Result.NoSubject -> throw NothingDetected()
                    }
                }
                segmenter.close()
                main.post {
                    removing.remove(side)
                    updateRemoverProgress(removing.isNotEmpty())
                    if (!flowFinished.compareAndSet(false, true)) {
                        files.discard(key)
                        return@post
                    }
                    if (isDestroyed || state[side].original != original) {
                        files.discard(key)
                        return@post
                    }
                    result.onSuccess { photo ->
                        val previous = state[side].cutout
                        val savedKey = requireNotNull(key)
                        previewPhotos[savedKey] = photo
                        update(state.update(side, state[side].copy(cutout = savedKey, useCutout = true)))
                        flush(listOf(previous))
                        notice(R.string.model_ready)
                    }.onFailure {
                        files.discard(key)
                        val message = if (it is NothingDetected) R.string.no_subject else R.string.model_error
                        AlertDialog.Builder(this).setTitle(R.string.background_remover).setMessage(message)
                            .setPositiveButton(R.string.done, null).show()
                    }
                }
            }
        }

        listener = InstallStatusListener { status ->
            when (status.installState) {
                STATE_DOWNLOADING -> {
                    val percent = status.progressInfo?.let { info ->
                        val total = info.totalBytesToDownload
                        if (total > 0L) {
                            ((info.bytesDownloaded.coerceIn(0L, total) * 100L) / total).toInt()
                        } else null
                    }
                    updateRemoverProgress(true, percent)
                }
                STATE_DOWNLOAD_PAUSED -> {
                    if (!hasValidatedInternet()) finishWithError(R.string.model_no_internet)
                    else updateRemoverProgress(true)
                }
                STATE_INSTALLING -> updateRemoverProgress(true, 100)
                STATE_COMPLETED -> {
                    updateRemoverProgress(true, 100)
                    startProcessing()
                }
                STATE_FAILED, STATE_CANCELED -> finishWithError(
                    if (!hasValidatedInternet()) R.string.model_no_internet else R.string.model_download_failed
                )
            }
        }

        downloadTimeout = Runnable {
            if (!processingStarted.get() && !flowFinished.get()) {
                finishWithError(
                    if (!hasValidatedInternet()) R.string.model_no_internet else R.string.model_download_failed
                )
            }
        }
        main.postDelayed(downloadTimeout, 180_000L)

        installer.areModulesAvailable(segmenter)
            .addOnSuccessListener { availability ->
                if (availability.areModulesAvailable()) {
                    startProcessing()
                } else if (!hasValidatedInternet()) {
                    finishWithError(R.string.model_no_internet)
                } else {
                    updateRemoverProgress(true, 0)
                    val request = ModuleInstallRequest.newBuilder()
                        .addApi(segmenter)
                        .setListener(listener)
                        .build()
                    installer.installModules(request)
                        .addOnSuccessListener { response ->
                            if (response.areModulesAlreadyInstalled()) startProcessing()
                            else updateRemoverProgress(true)
                        }
                        .addOnFailureListener {
                            finishWithError(
                                if (!hasValidatedInternet()) R.string.model_no_internet else R.string.model_download_failed
                            )
                        }
                }
            }
            .addOnFailureListener {
                finishWithError(if (!hasValidatedInternet()) R.string.model_no_internet else R.string.model_error)
            }
    }

    private fun showTextTools() {
        if (tutorialStep == TUTORIAL_TEXT) showTutorialStep(TUTORIAL_TEXT_OPTIONS)
        val guidedText = tutorialStep == TUTORIAL_TEXT_OPTIONS
        val items = listOf(getString(R.string.add_text), captions.a, captions.b) +
            state.text.map { it.style.text.replace('\n', ' ').take(44) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (guidedText) R.string.tutorial_text_options_title else R.string.text)
            .setItems(items.toTypedArray()) { _, index ->
                if (guidedText) showTutorialStep(TUTORIAL_SAVE)
                when (index) {
                    0 -> if (state.text.size < 24) showTextEditor(TextLayer(
                        y = (.89f - (state.text.size % 5) * .075f).coerceAtLeast(.45f)))
                        else notice(R.string.text_limit)
                    1 -> showName(Side.A, focusInput = true)
                    2 -> showName(Side.B, focusInput = true)
                    else -> state.text.getOrNull(index - 3)?.let(::showTextEditor)
                }
            }.setNegativeButton(R.string.cancel, null).create()
        showToolbarDialog(dialog, getString(if (guidedText) R.string.tutorial_text_options_title else R.string.text))
    }

    private fun showTextEditor(layer: TextLayer) {
        val exists = state.text.any { it.id == layer.id }
        showLettering(if (exists) R.string.edit_text else R.string.add_text, layer.style, 480, 3,
            onDelete = if (exists) {
                { update(state.copy(text = state.text.filterNot { it.id == layer.id })); flush() }
            } else null) { style ->
            if (style.text.isBlank()) {
                if (exists) update(state.copy(text = state.text.filterNot { it.id == layer.id }))
            } else {
                val next = if (exists) state.text.map { if (it.id == layer.id) it.copy(style = style) else it }
                else state.text + layer.copy(style = style)
                update(state.copy(text = next))
            }
            flush()
        }
    }

    private fun showLettering(title: Int, starting: Lettering, limit: Int, lines: Int,
        onDelete: (() -> Unit)? = null, onSave: (Lettering) -> Unit) {
        var style = starting
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(9), dp(15), dp(9))
        }
        val input = edit(starting.text, limit, lines)
        body.addView(input)
        val options = row().apply { gravity = Gravity.CENTER }
        val font = action(getString(R.string.font)) {
            choice(R.string.font, listOf(R.string.font_system, R.string.font_serif, R.string.font_bold,
                R.string.font_condensed), style.font.ordinal) { style = style.copy(font = Font.entries[it]) }
        }
        val align = action(getString(R.string.align)) {
            choice(R.string.align, listOf(R.string.left, R.string.center, R.string.right), style.align.ordinal) {
                style = style.copy(align = Align.entries[it])
            }
        }
        val color = action(getString(R.string.color)) {
            val values = listOf(null, Color.WHITE, Color.BLACK, 0xffffcf57.toInt(), 0xffff5252.toInt(),
                0xff9bdbff.toInt(), 0xff7bffbc.toInt(), 0xffd399ff.toInt())
            choice(R.string.color, listOf(R.string.default_color, R.string.white, R.string.black,
                R.string.gold, R.string.red, R.string.blue, R.string.green, R.string.purple), values.indexOf(style.color)) {
                style = style.copy(color = values[it])
            }
        }
        options.addView(font)
        options.addView(align)
        options.addView(color)
        body.addView(options)
        body.addView(label(getString(R.string.font_size), 14f))
        body.addView(SeekBar(this).apply {
            contentDescription = getString(R.string.font_size)
            max = 150
            progress = (style.size * 100f).toInt() - 50
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    style = style.copy(size = (50 + progress) / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        })
        body.addView(CheckBox(this).apply {
            text = getString(R.string.outline)
            isChecked = style.outline
            setOnCheckedChangeListener { _, checked -> style = style.copy(outline = checked) }
        })
        body.addView(CheckBox(this).apply {
            text = getString(R.string.shadow)
            isChecked = style.shadow
            setOnCheckedChangeListener { _, checked -> style = style.copy(shadow = checked) }
        })
        val builder = AlertDialog.Builder(this).setTitle(title)
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton(R.string.done) { _, _ -> onSave(style.copy(text = input.text.toString())) }
            .setNegativeButton(R.string.cancel, null)
        if (onDelete != null) builder.setNeutralButton(R.string.delete) { _, _ -> onDelete() }
        builder.show()
    }

    private fun choice(title: Int, options: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(options.map { getString(it) }.toTypedArray(), selected) { dialog, index ->
                onSelect(index)
                dialog.dismiss()
            }.setNegativeButton(R.string.cancel, null).show()
    }

    private fun showExport() {
        if (exportActive || documentSave != null) return
        val sizes = PosterOutput.RESOLUTIONS.filter(output::supports)
        if (sizes.isEmpty()) {
            notice(R.string.memory_low)
            return
        }
        val display = sizes.map { "$it × ${PosterDimensions.HEIGHT} px" }.toTypedArray()
        var selected = 0
        AlertDialog.Builder(this).setTitle(R.string.export_title)
            .setSingleChoiceItems(display, selected) { _, index -> selected = index }
            .setPositiveButton(R.string.save_gallery) { _, _ -> export(sizes[selected], share = false) }
            .setNeutralButton(R.string.share_poster) { _, _ -> export(sizes[selected], share = true) }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun export(size: Int, share: Boolean) {
        val snapshot = state
        val stop = AtomicBoolean()
        exportStop = stop
        exportActive = true
        val progress = progress(R.string.exporting, stop)
        disk.execute {
            var rendered: File? = null
            val result = runCatching {
                rendered = output.render(snapshot, size, captions, stop)
                if (!share && Build.VERSION.SDK_INT >= 29) {
                    output.gallery(requireNotNull(rendered), stop)
                    rendered?.delete()
                    rendered = null
                }
                rendered
            }
            if (result.isFailure) rendered?.delete()
            main.post {
                exportActive = false
                exportStop = null
                if (!isDestroyed) {
                    progress.dismiss()
                    result.onSuccess { file ->
                        when {
                            file == null -> maybeShowInterstitialAfterPosterAction {
                                notice(R.string.saved)
                            }
                            share -> maybeShowInterstitialAfterPosterAction {
                                shareExport(file)
                            }
                            else -> chooseDestination(file)
                        }
                    }.onFailure { if (it !is CancellationException) notice(R.string.export_failed) }
                } else rendered?.delete()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun chooseDestination(file: File) {
        documentSave = file
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "image/png"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_TITLE, file.name)
        }
        try {
            startActivityForResult(intent, SAVE_DOCUMENT)
        } catch (_: android.content.ActivityNotFoundException) {
            documentSave = null
            file.delete()
            notice(R.string.export_failed)
        }
    }

    private fun saveDocument(file: File, uri: Uri) {
        val stop = AtomicBoolean()
        val progress = progress(R.string.exporting, stop)
        disk.execute {
            val result = runCatching { output.copy(file, uri, stop) }
            if (result.isFailure) runCatching { contentResolver.delete(uri, null, null) }
            file.delete()
            main.post {
                if (!isDestroyed) {
                    progress.dismiss()
                    if (result.isSuccess) {
                        maybeShowInterstitialAfterPosterAction { notice(R.string.saved) }
                    } else if (result.exceptionOrNull() !is CancellationException) {
                        notice(R.string.export_failed)
                    }
                }
            }
        }
    }

    private fun shareExport(file: File) {
        val targets = listOf(
            "com.whatsapp" to R.string.poster_share_whatsapp,
            "com.whatsapp.w4b" to R.string.poster_share_whatsapp_business,
        ).mapNotNull { (packageName, title) ->
            runCatching {
                packageManager.getApplicationInfo(packageName, 0)
                Triple(packageName, getString(title), packageManager.getApplicationIcon(packageName))
            }.getOrNull()
        }
        if (targets.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage(R.string.poster_share_whatsapp_missing)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            file.delete()
            return
        }

        val choices = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.poster_share_choose_app)
            .setView(choices)
            .setNegativeButton(R.string.cancel) { _, _ -> file.delete() }
            .create()
        targets.forEach { (packageName, title, icon) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(10), dp(8), dp(10))
                isClickable = true
                isFocusable = true
                background = ripple()
            }
            item.addView(ImageView(this).apply {
                setImageDrawable(icon)
                contentDescription = title
            }, LinearLayout.LayoutParams(dp(42), dp(42)))
            item.addView(label(title, 16f, bold = true).apply {
                setPadding(dp(14), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            item.setOnClickListener {
                dialog.dismiss()
                val uri = output.shareUri(file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    setPackage(packageName)
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, getString(R.string.poster_share_message, playStoreUrl()))
                    clipData = ClipData.newRawUri(file.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                pendingPosterShareFile = file
                try {
                    startActivityForResult(send, SHARE_POSTER)
                } catch (_: android.content.ActivityNotFoundException) {
                    pendingPosterShareFile = null
                    file.delete()
                    notice(R.string.poster_share_whatsapp_missing)
                }
            }
            choices.addView(item, LinearLayout.LayoutParams(-1, dp(62)))
        }
        dialog.setOnCancelListener { file.delete() }
        dialog.show()
    }

    private fun playRewardSound() {
        runCatching {
            val tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 85)
            tone.startTone(android.media.ToneGenerator.TONE_PROP_ACK, 220)
            main.postDelayed({ tone.release() }, 350L)
        }
    }

    private fun edit(value: String, limit: Int, lines: Int) = EditText(this).apply {
        setText(value)
        setSelection(text.length)
        maxLines = lines
        if (lines == 1) setSingleLine()
        else inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        filters = arrayOf(InputFilter.LengthFilter(limit))
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textSize = 18f
    }

    private fun progress(message: Int, stop: AtomicBoolean? = null): AlertDialog {
        val box = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
            addView(ProgressBar(this@MainActivity), LinearLayout.LayoutParams(dp(35), dp(35)))
            addView(label(getString(message), 15f).apply { setPaddingRelative(dp(16), 0, 0, 0) })
        }
        val builder = AlertDialog.Builder(this).setView(box).setCancelable(false)
        if (stop != null) builder.setNegativeButton(R.string.cancel) { _, _ -> stop.set(true) }
        return builder.show()
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun label(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(ink)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    private fun action(value: String, primary: Boolean = false, run: (View) -> Unit) =
        label(value, 13f, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(9), 0, dp(9), 0)
            minimumHeight = dp(48)
            minWidth = dp(46)
            setTextColor(if (primary) Color.WHITE else purple)
            background = if (primary) shape(purple, 9) else ripple()
            isFocusable = true
            setOnClickListener(run)
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Button::class.java.name
                }
            }
        }

    private fun divider() = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
        setBackgroundColor(0xffeee8f3.toInt())
    }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun ripple() = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x30651abb), null, shape(Color.WHITE, 9))
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun notice(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onSaveInstanceState(outState: Bundle) {
        documentSave?.let { outState.putString("document", it.name) }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        bannerAdView?.resume()
        if (::root.isInitialized && BuildConfig.DISTRIBUTION_STORE != "play") {
            main.removeCallbacks(liveWalletPoll)
            main.postDelayed(liveWalletPoll, 1_200L)
        }
    }

    override fun onPause() {
        main.removeCallbacks(liveWalletPoll)
        bannerAdView?.pause()
        flush()
        super.onPause()
    }

    override fun onDestroy() {
        exportStop?.set(true)
        main.removeCallbacks(saveLater)
        main.removeCallbacks(liveWalletPoll)
        bannerAdView?.destroy()
        bannerAdView = null
        bannerAdContainer = null
        interstitialAd = null
        liveWalletWorker.shutdownNow()
        super.onDestroy()
    }

    private class DownloadPending : Exception()
    private class NothingDetected : Exception()

    companion object {
        private const val LIVE_BANNER_AD_UNIT_ID = "ca-app-pub-6979350155785113/6899433226"
        private const val LIVE_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-6979350155785113/4820064790"
        private const val TEST_BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/9214589741"
        private const val TEST_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"
        @Volatile private var adsSdkInitialized = false
        @Volatile private var adsSdkInitializing = false
        private const val TUTORIAL_NONE = 0
        private const val TUTORIAL_A_PHOTO = 1
        private const val TUTORIAL_WAIT_A_PHOTO = 2
        private const val TUTORIAL_A_NAME = 3
        private const val TUTORIAL_B_PHOTO = 4
        private const val TUTORIAL_WAIT_B_PHOTO = 5
        private const val TUTORIAL_B_NAME = 6
        private const val TUTORIAL_TEMPLATES = 7
        private const val TUTORIAL_SELECT_TEMPLATE = 8
        private const val TUTORIAL_TEXT = 9
        private const val TUTORIAL_TEXT_OPTIONS = 10
        private const val TUTORIAL_SAVE = 11
        private const val PICK_A = 100
        private const val PICK_B = 101
        private const val SAVE_DOCUMENT = 102
        private const val SHARE_POSTER = 103
        private val disk = Executors.newSingleThreadExecutor()
        private val inference = Executors.newSingleThreadExecutor()
        private val thumbnails = Executors.newSingleThreadExecutor()
    }
}
