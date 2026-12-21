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
        disk.execute {
            val loaded = files.read()
            val photos = loadedPhotos(loaded)
            main.post {
                if (isDestroyed) return@post
                previewPhotos.putAll(photos)
                ready = true
                play.registerListener(listener)
                checkPlay(false)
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
        canvas.setOnTouchListener{_,e->
            if(e.actionMasked==0){dragging=true;recorded=false}
            if(e.actionMasked==1 || e.actionMasked==3) dragging=false
            false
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
        if(persist && state.copy(activeSide=next.activeSide,namePanel=next.namePanel)!=next){
            if(state.stack==next.stack && state.layers().any { o->
                val src=o.optString("source")
                o.optBoolean("locked") && when(src){
                    "Photo A"->state.a.copy(name=next.a.name)!=next.a
                    "Photo B"->state.b.copy(name=next.b.name)!=next.b
                    "Name A"->state.a.name!=next.a.name
                    "Name B"->state.b.name!=next.b.name
                    "Background","Frame A","Frame B","VS"->state.template!=next.template
                    else->state.text.find{it.id==src}!=next.text.find{it.id==src}
                }
            }) return message("Layer locked")
            if(!dragging || !recorded){
                undoList.add(state)
                if(undoList.size>60) undoList.removeAt(0)
                recorded=dragging
            }
            redoList.clear()
        }
        state = next
        val keep = Side.entries.mapNotNull { state[it].visible }.toSet() +
            Side.entries.mapNotNull { state[it].original }
        previewPhotos.keys.retainAll(keep+next.logos())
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
                // Media may be shared with history and other projects.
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
        (Side.entries.mapNotNull { snapshot[it].visible }+snapshot.logos()).distinct().mapNotNull { key ->
            runCatching { files.load(key, 900) }.getOrNull()?.let { key to it }
        }.toMap()

    private fun showTutorialWelcome(replay: Boolean = false) {
        clearTutorialVisuals()
        if (replay) tutorialPrefs.edit().putBoolean("completed", false).apply()
        tutorialStep = TUTORIAL_NONE
        tutorialWelcomeDialog?.dismiss()
        tutorialWelcomeDialog = AlertDialog.Builder(this)
            .setTitle(R.string.tutorial_welcome_title)
            .setMessage(R.string.tutorial_welcome_message)
            .setPositiveButton(R.string.tutorial_next) { _, _ -> showTutorialStep(TUTORIAL_A_PHOTO) }
            .setNegativeButton(R.string.tutorial_skip) { _, _ -> completeTutorial() }
            .show().also { dialog ->
                dialog.setOnDismissListener {
                    if (tutorialWelcomeDialog === dialog) tutorialWelcomeDialog = null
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


    private val undoList=mutableListOf<EditorState>()
    private val redoList=mutableListOf<EditorState>()
    private var dragging=false
    private var recorded=false
    private fun history(back:Boolean){
        val list=if(back) undoList else redoList
        if(list.isEmpty()) return message("No more changes")
        val next=list.last()
        val busy=progress("Loading")
        disk.execute {
            val images=loadedPhotos(next)
            main.post {
                busy.dismiss()
                if(!isDestroyed && list.lastOrNull()==next){
                    list.removeAt(list.lastIndex)
                    (if(back) redoList else undoList).add(state)
                    previewPhotos.putAll(images)
                    update(next.copy(namePanel=null),false)
                    flush()
                }
            }
        }
    }
    private fun message(s:String){ Toast.makeText(this,s,Toast.LENGTH_SHORT).show() }
    private fun choices(title:String,items:List<String>,run:(Int)->Unit){
        AlertDialog.Builder(this).setTitle(title).setItems(items.toTypedArray()){_,i->run(i)}.show()
    }
    private fun ask(title:String,initial:String,done:(String)->Unit){
        val input=edit(initial,64,1)
        AlertDialog.Builder(this).setTitle(title).setView(input).setPositiveButton("OK"){_,_->
            input.text.toString().trim().takeIf{it.isNotEmpty()}?.let(done)
        }.setNegativeButton(android.R.string.cancel,null).show()
    }
    private fun projects(){
        flush()
        val prefs=files.prefs
        val busy=progress("Saving")
        disk.execute {
            main.post {
                busy.dismiss()
                if(isDestroyed || saveFailed) return@post
                val list=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
                val dialog=AlertDialog.Builder(this).setTitle("My Projects").setView(ScrollView(this).apply{addView(list)}).create()
                fun open(id:String){
                    prefs.edit().putString("active",id).apply()
                    dialog.dismiss()
                    recreate()
                }
                fun fresh()="project-"+java.util.UUID.randomUUID()
                list.addView(action("+ New project"){ask("Project name","Poster"){name->
                    val id=fresh()
                    prefs.edit().putString(id,name).apply()
                    open(id)
                }})
                filesDir.listFiles()?.filter{it.name.matches(Regex("(square-editor-v1|project-[a-f0-9-]+)[.]json"))}?.sortedByDescending{it.lastModified()}?.forEach { file->
                    val id=file.nameWithoutExtension
                    val name=prefs.getString(id,"Poster") ?: "Poster"
                    val line=row()
                    val thumb=ImageView(this)
                    line.addView(thumb,LinearLayout.LayoutParams(dp(78),dp(78)))
                    thumbnails.execute {
                        val image=runCatching {
                            val doc=StateCodec.decode(file.readText())
                            val photos=(doc.logos()+listOfNotNull(doc.a.visible,doc.b.visible)).associateWith{requireNotNull(files.load(it,180))}
                            Bitmap.createBitmap(180,168,Bitmap.Config.ARGB_8888).also{
                                PosterRenderer(assets).draw(Canvas(it),180f,168f,doc,photos,captions,false)
                            }
                        }.getOrNull()
                        main.post { thumb.setImageBitmap(image) }
                    }
                    line.addView(action(name+"\n"+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.lastModified()))){
                        choices(name,listOf("Open","Rename","Duplicate","Delete")){index->
                            when(index){
                                0->open(id)
                                1->ask("Rename",name){prefs.edit().putString(id,it).apply(); dialog.dismiss(); projects()}
                                2->{
                                    val copy=fresh()
                                    runCatching { file.copyTo(File(filesDir,"$copy.json")) }.onSuccess{
                                        prefs.edit().putString(copy,"$name copy").apply()
                                        open(copy)
                                    }.onFailure {message("Copy failed")}
                                }
                                3->AlertDialog.Builder(this).setMessage("Delete $name?").setPositiveButton("Delete"){_,_->
                                    if(id==files.active) ready=false
                                    android.util.AtomicFile(file).delete()
                                    prefs.edit().remove(id).apply()
                                    if(id==files.active) open(fresh()) else {dialog.dismiss(); projects()}
                                }.setNegativeButton(android.R.string.cancel,null).show()
                            }
                        }
                    })
                    list.addView(line)
                }
                dialog.show()
            }
        }
    }
    private fun logo(key:String){
        val busy=progress("Loading logo")
        disk.execute {
            val image=runCatching{files.load(key,900)}.getOrNull()
            main.post {
                busy.dismiss()
                if(image==null) message("Image unavailable") else {
                    previewPhotos[key]=image
                    update(state.withLayers(state.layers()+org.json.JSONObject().put("source","Logo").put("id",java.util.UUID.randomUUID().toString()).put("logo",key)))
                }
            }
        }
    }
    private fun logoPicker(){
        val keys=files.prefs.getStringSet("logos",emptySet()).orEmpty().toList()
        choices("Logo",listOf("Choose image")+keys.mapIndexed{i,_->"★ Logo ${i+1}"}){i->
            if(i==0) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="image/*";addCategory(Intent.CATEGORY_OPENABLE)},918)
            else logo(keys[i-1])
        }
    }

    private fun progress(s:String)=AlertDialog.Builder(this).setMessage(s).setCancelable(false).show()
    private fun layers(){
        val items=state.layers().toMutableList()
        val list=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val dialog=AlertDialog.Builder(this).setTitle("Layers · hold and drag").setView(ScrollView(this).apply{addView(list)}).create()
        fun commit(){update(state.withLayers(items));dialog.dismiss();layers()}
        items.indices.reversed().forEach { i->
            val obj=items[i]
            if(obj.optBoolean("deleted")) return@forEach
            val src=obj.getString("source")
            val name=obj.optString("name",state.text.find{it.id==src}?.style?.text ?: src)
            val locked=obj.optBoolean("locked")
            val group=obj.optString("group")
            val members=items.filter{it===obj || group.isNotEmpty() && it.optString("group")==group}
            val button=action((if(locked)"🔒 " else "")+(if(obj.optBoolean("hidden"))"◌ " else "")+name+" "+group){
                val options=if(locked) listOf("Unlock") else listOf("Select / move","Lock","Hide / show","Opacity %","Rename","Duplicate","Group (same name)","Ungroup","Forward","Backward","Delete")+
                    if(src=="Logo") listOf("Size","Rotate","Flip","Crop %","Shadow","Glow","Border","★ Favourite","Remove background") else emptyList()
                choices(name,options){n->
                    val opt=options[n]
                    if(opt!="Unlock" && members.any{it.optBoolean("locked")}) return@choices message("Unlock group first")
                    when(opt){
                        "Select / move"->{canvas.moving=obj.getString("id");dialog.dismiss();message("Drag once on poster");return@choices}
                        "Lock","Unlock"->obj.put("locked",!locked)
                        "Hide / show"->members.forEach{it.put("hidden",!it.optBoolean("hidden"))}
                        "Rename","Group (same name)"->{ask(opt,if(n==4)name else group){obj.put(if(n==4)"name" else "group",it);commit()};return@choices}
                        "Ungroup"->obj.remove("group")
                        "Duplicate"->{
                            val id=java.util.UUID.randomUUID().toString()
                            val copy=org.json.JSONObject(obj.toString()).put("id",id).put("dx",obj.optInt("dx")+25)
                            val layer=state.text.find{it.id==src}
                            if(layer!=null && state.text.size>=24) return@choices notice(R.string.text_limit)
                            items.add(i+1,copy)
                            if(layer!=null){
                                copy.put("source",id).put("dx",0)
                                update(state.copy(text=state.text+layer.copy(id=id,y=(layer.y-.04f).coerceAtLeast(.06f))).withLayers(items))
                                dialog.dismiss()
                                layers()
                                return@choices
                            }
                        }
                        "Delete"->members.forEach{it.put("deleted",true)}
                        "Forward","Backward"->items.add((i+if(n==8)1 else -1).coerceIn(0,items.lastIndex),items.removeAt(i))
                        "Opacity %","Size","Rotate","Crop %"->{
                            ask(opt,""){value->value.toIntOrNull()?.let { v->
                                when(opt){
                                    "Opacity %"->members.forEach{it.put("alpha",v.coerceIn(0,100)*255/100)}
                                    "Size"->obj.put("size",v.coerceIn(10,1800))
                                    "Rotate"->obj.put("angle",v%360)
                                    else->obj.put("crop",v.coerceIn(0,45))
                                }
                                commit()
                            }}
                            return@choices
                        }
                        "★ Favourite"->{
                            val set=files.prefs.getStringSet("logos",emptySet()).orEmpty().toMutableSet()
                            val key=obj.getString("logo")
                            if(!set.add(key)) set.remove(key)
                            files.prefs.edit().putStringSet("logos",set).apply()
                            message("Favourites updated")
                            return@choices
                        }
                        "Remove background"->{
                            val busy=progress("Removing background")
                            disk.execute {
                                val result=runCatching {
                                    val tool=SubjectCutout(this,files)
                                    val client=tool.createSegmenter()
                                    try {
                                        val key=(tool.process(obj.getString("logo"),client) as SubjectCutout.Result.Ready).key
                                        key to requireNotNull(files.load(key,900))
                                    } finally {client.close()}
                                }
                                main.post {
                                    busy.dismiss()
                                    result.onSuccess{(key,image)->previewPhotos[key]=image;obj.put("logo",key);commit()}.onFailure{message("Could not remove background")}
                                }
                            }
                            return@choices
                        }
                        else->obj.put(opt.lowercase(),!obj.optBoolean(opt.lowercase()))
                    }
                    commit()
                }
            }
            button.setOnLongClickListener{v->
                if(!locked) v.startDragAndDrop(ClipData.newPlainText("layer","$i"),View.DragShadowBuilder(v),obj,0)
                true
            }
            button.setOnDragListener{_,e->
                val from=items.indexOf(e.localState)
                if(from<0) false else {
                    if(e.action==android.view.DragEvent.ACTION_DROP && !locked){items.add(i,items.removeAt(from));commit()}
                    true
                }
            }
            list.addView(button)
        }
        dialog.show()
    }

    private val play by lazy {com.google.android.play.core.appupdate.AppUpdateManagerFactory.create(this)}
    private val listener=com.google.android.play.core.install.InstallStateUpdatedListener{result->
        if(result.installStatus()==com.google.android.play.core.install.model.InstallStatus.DOWNLOADED) restartPrompt()
    }
    private var prompted=false
    private fun restartPrompt(){
        if(isDestroyed || isFinishing || prompted) return
        prompted=true
        AlertDialog.Builder(this).setMessage("Update downloaded").setPositiveButton("Restart"){_,_->
            flush()
            disk.execute {main.post {if(!saveFailed && !isDestroyed) play.completeUpdate()}}
        }.setNegativeButton("Later",null).setOnDismissListener{prompted=false}.show()
    }
    private fun checkPlay(manual:Boolean){
        play.appUpdateInfo.addOnSuccessListener(this){info->
            val flexible=com.google.android.play.core.install.model.AppUpdateType.FLEXIBLE
            if(info.installStatus()==com.google.android.play.core.install.model.InstallStatus.DOWNLOADED) restartPrompt()
            else if(info.updateAvailability()==com.google.android.play.core.install.model.UpdateAvailability.UPDATE_AVAILABLE && info.isUpdateTypeAllowed(flexible)){
                AlertDialog.Builder(this).setMessage("Google Play update available").setNegativeButton("Later",null).setPositiveButton("Update"){_,_->
                    runCatching{check(play.startUpdateFlowForResult(info,flexible,this,919))}.onFailure{message("Open Google Play to update")}
                }.show()
            } else if(manual) message("No flexible update available")
        }.addOnFailureListener(this){if(manual) runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(playStoreUrl())))}.onFailure{message("Google Play unavailable")}}
    }
    override fun onResume(){
        super.onResume()
        if(ready) play.appUpdateInfo.addOnSuccessListener(this){if(it.installStatus()==com.google.android.play.core.install.model.InstallStatus.DOWNLOADED)restartPrompt()}
    }

    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, R.string.share_app)
            menu.add(0, 2, 1, R.string.language)
            menu.add(0, 3, 2, R.string.tutorial_menu)
            menu.add(0, 4, 3, R.string.privacy_policy)
            listOf("My Projects","Undo","Redo","Swap A/B","Layers","Logo","Check for updates").forEachIndexed{i,s->menu.add(0,10+i,10+i,s)}
            setOnMenuItemClickListener {
                if(!ready || removing.isNotEmpty() || pendingNameSide!=null) return@setOnMenuItemClickListener true
                when (it.itemId) {
                    10->projects()
                    11->history(true)
                    12->history(false)
                    13->update(state.copy(a=state.b,b=state.a))
                    14->layers()
                    15->logoPicker()
                    16->checkPlay(true)
                    1 -> shareApp()
                    2 -> chooseLanguage()
                    3 -> showTutorialWelcome(replay = true)
                    4 -> openPrivacyPolicy()
                }
                true
            }
        }.show()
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
        "https://play.google.com/store/apps/details?id=$packageName"

    private fun shareApp() {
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
        if(requestCode==918){
            if(resultCode==RESULT_OK && uri!=null){
                val busy=progress("Importing")
                disk.execute {
                    val entry=runCatching{files.import(uri)}
                    main.post{busy.dismiss();if(!isDestroyed)entry.onSuccess{logo(it)}.onFailure{message("Import failed")}}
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

        val prefs=files.prefs
        val stars=prefs.getStringSet("stars",emptySet()).orEmpty().toMutableSet()
        val results=Templates.all.toMutableList()
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val search=EditText(this).apply{hint="Search · تلاش · खोज"}
        val fav=CheckBox(this).apply{text="★ Favourites"}
        val names=listOf("ur","hi","en").map{tag->
            val config=android.content.res.Configuration(resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(tag))
            createConfigurationContext(config).resources.getStringArray(R.array.template_names)
        }
        val tags=listOf("red سرخ لال लाल","orange نارنجی नारंगी","yellow gold سنہری پیلا पीला सुनहरा","green سبز ہرا हरा","blue نیلا नीला","purple جامنی बैंगनी","pink گلابی गुलाबी")
        fun colorTag(value:Int):String{
            val hsv=FloatArray(3)
            Color.colorToHSV(value,hsv)
            return when{
                hsv[2]<.22f->"black کالا काला"
                hsv[1]<.15f->"white gray سفید सफेद"
                else->tags[listOf(16,40,70,165,250,295,345).indexOfFirst{hsv[0]<it}.coerceAtLeast(0)]
            }
        }
        fun remember(){
            val q=search.text.toString().trim()
            if(q.isNotEmpty()) prefs.edit().putString("recent",(listOf(q)+prefs.getString("recent","").orEmpty().lines()).distinct().take(8).joinToString("\n")).apply()
        }
        val adapter = object : BaseAdapter() {
            override fun getCount() = results.size
            override fun getItem(position: Int) = results[position]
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
                preview.contentDescription = localizedTemplateNames.getOrNull(Templates.all.indexOf(item)) ?: item.label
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
                                    ((gallery.getChildAt(index) as? FrameLayout)?.getChildAt(0) as? ImageView)?.takeIf { it.tag == item.id }
                                        ?.setImageBitmap(image)
                                }
                            }
                        }
                    }
                }
                return FrameLayout(this@MainActivity).apply{
                    layoutParams=android.widget.AbsListView.LayoutParams(-1,preview.layoutParams.height)
                    addView(preview,FrameLayout.LayoutParams(-1,-1))
                    val star=TextView(context).apply{
                        text=if(item.id in stars)"★" else "☆"
                        textSize=26f
                        setBackgroundColor(Color.WHITE)
                        setTextColor(Color.BLACK)
                        isFocusable=false
                        setOnClickListener{
                            if(!stars.add(item.id)) stars.remove(item.id)
                            prefs.edit().putStringSet("stars",stars.toSet()).apply()
                            if(fav.isChecked) results.remove(item)
                            notifyDataSetChanged()
                        }
                    }
                    addView(star,FrameLayout.LayoutParams(dp(40),dp(40),Gravity.TOP or Gravity.END))
                }
            }
        }
        fun filterNow(){
            results.clear()
            Templates.all.forEachIndexed{i,t->
                val hay=listOf(t.label,t.family.name,t.frame.name,colorTag(t.left),colorTag(t.right),colorTag(t.accent),names.joinToString(" "){it.getOrNull(i).orEmpty()},"vote ووٹ वोट").joinToString(" ")
                if((!fav.isChecked || t.id in stars) && search.text.toString().trim().split(" ").all{hay.contains(it,true)})results.add(t)
            }
            adapter.notifyDataSetChanged()
        }
        panel.addView(search)
        panel.addView(row().apply{
            addView(fav)
            addView(action("Recent"){val q=prefs.getString("recent","").orEmpty().lines();choices("Recent",q){search.setText(q[it])}})
            addView(action("Filter"){val q=listOf("")+Family.entries.map{it.name};choices("Style",q){search.setText(q[it])}})
        })
        search.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
            override fun afterTextChanged(s:android.text.Editable?){filterNow()}
            override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
        })
        fav.setOnCheckedChangeListener{_,_->filterNow()}
        panel.addView(gallery,LinearLayout.LayoutParams(-1,0,1f))
        gallery.adapter = adapter
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (guidedSelection) R.string.tutorial_templates_title else R.string.templates)
            .setView(panel)
            .setNegativeButton(R.string.cancel, null).create()
        gallery.setOnItemClickListener { _, _, position, _ ->
            remember()
            update(state.copy(template = results[position].id))
            flush()
            dialog.dismiss()
            if (guidedSelection) showTutorialStep(TUTORIAL_TEXT)
        }
        dialog.show()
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
        dialog.show()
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
        AlertDialog.Builder(this)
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
            }.setNegativeButton(R.string.cancel, null).show()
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
        if(exportActive || documentSave!=null) return
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val widthInput=edit("1030",4,1)
        val qualityInput=edit("95",3,1)
        val format=android.widget.Spinner(this).apply{adapter=android.widget.ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("png","jpg","webp"))}
        val transparent=CheckBox(this).apply{text="Transparent PNG"}
        val info=TextView(this)
        val checker=object:View(this){
            override fun onDraw(c:Canvas){
                val p=android.graphics.Paint()
                for(x in 0..width/18) for(y in 0..height/18){
                    p.color=if((x+y)%2==0) Color.WHITE else Color.LTGRAY
                    c.drawRect(x*18f,y*18f,x*18f+18,y*18f+18,p)
                }
            }
        }
        val opts=state.layers()
        val checks=opts.map{item->CheckBox(this).apply{
            text=item.optString("name",state.text.find{it.id==item.optString("source")}?.style?.text ?: item.optString("source"))
            isChecked=!item.optBoolean("hidden") && !item.optBoolean("deleted")
            isEnabled=!item.optBoolean("deleted")
        }}
        fun snapshot()=state.withLayers(opts.mapIndexed{i,o->org.json.JSONObject(o.toString()).put("hidden",!checks[i].isChecked || transparent.isChecked && o.optString("source")=="Background")})
        val preview=ImageView(this)
        fun refresh(){
            val w=widthInput.text.toString().toIntOrNull() ?: 0
            val ext=if(transparent.isChecked)"png" else format.selectedItem.toString()
            val bmp=Bitmap.createBitmap(258,241,Bitmap.Config.ARGB_8888)
            PosterRenderer(assets).draw(Canvas(bmp),258f,241f,snapshot(),previewPhotos,captions,false)
            val bytes=java.io.ByteArrayOutputStream()
            bmp.compress(when(ext){"jpg"->Bitmap.CompressFormat.JPEG;"webp"->Bitmap.CompressFormat.WEBP;else->Bitmap.CompressFormat.PNG},qualityInput.text.toString().toIntOrNull()?.coerceIn(0,100)?:95,bytes)
            info.text="$w × ${PosterOutput.height(w)} · ≈ ${(bytes.size()*(w/258.0)*(w/258.0)/1024).toInt()} KB"
            preview.setImageBitmap(bmp)
        }
        val dialog=AlertDialog.Builder(this).setView(ScrollView(this).apply{addView(box)}).create()
        box.addView(FrameLayout(this).apply{addView(checker);addView(preview)},LinearLayout.LayoutParams(dp(160),dp(149)))
        box.addView(action("Resolution · custom width below"){choices("Resolution",listOf("Original","HD","Full HD","2K","4K")){widthInput.setText(PosterOutput.RESOLUTIONS[it].toString());refresh()}})
        box.addView(widthInput)
        box.addView(format)
        box.addView(TextView(this).apply{text="Quality 0–100 · JPG / WebP"})
        box.addView(qualityInput)
        box.addView(transparent)
        box.addView(info)
        box.addView(action("Refresh preview & estimate"){refresh()})
        fun send(share:Boolean,key:String?=null){
            val w=if(key!=null)1030 else widthInput.text.toString().toIntOrNull()?:0
            if(!output.supports(w)) return message("Choose a supported width (128–4096) or free memory")
            dialog.dismiss()
            export(w,share,snapshot(),if(key!=null || transparent.isChecked)"png" else format.selectedItem.toString(),qualityInput.text.toString().toIntOrNull()?.coerceIn(0,100)?:95,key)
        }
        box.addView(action(getString(R.string.save_gallery)){send(false)})
        box.addView(action(getString(R.string.share_poster)){send(true)})
        Side.entries.forEach{side->state[side].cutout?.let{key->box.addView(action("PNG · $side"){send(false,key)})}}
        checks.forEach{v->box.addView(v);v.setOnCheckedChangeListener{_,_->refresh()}}
        transparent.setOnCheckedChangeListener{_,_->refresh()}
        dialog.show()
        refresh()
    }

    private fun export(size:Int,share:Boolean,snapshot:EditorState,ext:String,quality:Int,key:String?) {
        val stop = AtomicBoolean()
        exportStop = stop
        exportActive = true
        val progress = progress(R.string.exporting, stop)
        disk.execute {
            var rendered: File? = null
            val result = runCatching {
                rendered = output.render(snapshot,size,captions,stop,ext,quality,key)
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
                            file == null -> notice(R.string.saved)
                            share -> shareExport(file)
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
            type = PosterOutput.mime(file)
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
                    if (result.isSuccess) notice(R.string.saved)
                    else if (result.exceptionOrNull() !is CancellationException) notice(R.string.export_failed)
                }
            }
        }
    }

    private fun shareExport(file: File) {
        val uri = output.shareUri(file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = PosterOutput.mime(file)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, getString(R.string.poster_share_message, playStoreUrl()))
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_poster)))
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

    override fun onPause() {
        flush()
        super.onPause()
    }

    override fun onDestroy() {
        exportStop?.set(true)
        main.removeCallbacks(saveLater)
        play.unregisterListener(listener)
        super.onDestroy()
    }

    private class DownloadPending : Exception()
    private class NothingDetected : Exception()

    companion object {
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
        private val disk = Executors.newSingleThreadExecutor()
        private val inference = Executors.newSingleThreadExecutor()
        private val thumbnails = Executors.newSingleThreadExecutor()
    }
}
