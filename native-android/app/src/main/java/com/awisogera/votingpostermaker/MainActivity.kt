package com.awisogera.votingpostermaker

import android.content.ClipData
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

private val night = Color(0xff080d1b)
private val panelColor = Color(0xff151f38)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xff64e5fb), secondary = Color(0xffc8afff),
                tertiary = Color(0xffffd98a), background = night, surface = panelColor,
            )) { PosterApp(viewModel()) }
        }
    }
}

@Composable
private fun PosterApp(vm: EditorViewModel) {
    val document by vm.document.collectAsStateWithLifecycle()
    val savedProjects by vm.projects.collectAsStateWithLifecycle(initialValue = null)
    val projects = savedProjects.orEmpty()
    val notice by vm.notice.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf("home") }
    var mode by rememberSaveable { mutableStateOf(PosterMode.VOTING) }
    val messages = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context.applicationContext) { EditorPreferences(context.applicationContext) }
    val resume by preferences.resumeDesign.collectAsStateWithLifecycle(initialValue = null)
    val hasLaunched by preferences.hasLaunched.collectAsStateWithLifecycle(initialValue = null)
    var startupHandled by rememberSaveable { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SavedPoster?>(null) }
    var templateQuery by rememberSaveable { mutableStateOf("") }
    var candidateCount by rememberSaveable { mutableIntStateOf(2) }
    var projectQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(resume, hasLaunched, savedProjects, screen) {
        val savedProjectsSnapshot = savedProjects
        if (!startupHandled && resume != null && hasLaunched != null && savedProjectsSnapshot != null) {
            startupHandled = true
            if (hasLaunched == false && savedProjectsSnapshot.isEmpty() && screen == "home") {
                // First install: open the editable A/B vs VS starter layout immediately.
                mode = PosterMode.VOTING
                vm.open(templates(PosterMode.VOTING).first().create(PosterMode.VOTING))
                screen = "editor"
            } else if (resume == true && screen == "home") {
                val latest = projects.firstOrNull()
                if (latest != null && vm.open(latest)) {
                    mode = vm.document.value?.mode ?: mode
                    screen = "editor"
                }
            }
            preferences.setHasLaunched(true)
        }
    }
    LaunchedEffect(notice) {
        notice?.let {
            messages.showSnackbar(it)
            if (vm.notice.value == it) vm.notice.value = null
        }
    }
    // A process restart leaves drafts in My Designs.
    val current = document
    val page = if (screen == "editor" && current == null) "projects" else screen
    BackHandler(page != "home") {
        // Hardware Back first deselects the active layer. A second Back leaves the editor.
        // Keep this parent-level fallback in sync with the editor's contextual Back handler.
        if (page == "editor" && vm.document.value?.selectedId != null) {
            vm.select(null)
        } else {
            vm.cancelCutout()
            screen = if (page == "editor") "gallery" else "home"
        }
    }
    Scaffold(containerColor = night, snackbarHost = { SnackbarHost(messages) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            if (page != "editor") {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (page != "home") TextButton(onClick = { screen = "home" }) { Text("Back") }
                    Text("Voting Poster Maker", style = MaterialTheme.typography.titleLarge)
                }
            }
            when (page) {
                "home" -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Create a poster", style = MaterialTheme.typography.headlineLarge)
                    OutlinedButton(onClick = { screen = "projects" }, modifier = Modifier.fillMaxWidth()) { Text("My Designs") }
                    ModeCard(PosterMode.VOTING, "Design a side-by-side poster with two photos.", Color(0xff183876)) {
                        mode = PosterMode.VOTING; candidateCount = 2; templateQuery = ""; screen = "gallery"
                    }
                    ModeCard(PosterMode.SINGLE, "Design a campaign, event or announcement around one photo.", Color(0xff48247a)) {
                        mode = PosterMode.SINGLE; templateQuery = ""; screen = "gallery"
                    }
                    Row {
                        TextButton(onClick = { screen = "settings" }) { Text("Settings") }
                        TextButton(onClick = { screen = "help" }) { Text("Help") }
                        TextButton(onClick = { screen = "privacy" }) { Text("Privacy policy") }
                    }
                }
                "gallery" -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(mode.title, style = MaterialTheme.typography.headlineMedium)
                    OutlinedTextField(templateQuery, { templateQuery = it }, label = { Text("Search templates") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (mode == PosterMode.VOTING) {
                        Text("Choose number of people (2 by default)")
                        ToolRow {
                            listOf(2, 3, 4).forEach { count ->
                                FilterChip(candidateCount == count, { candidateCount = count }, label = { Text("$count people") })
                            }
                        }
                    }
                    val matchingTemplates = templates(mode).filter {
                        (mode != PosterMode.VOTING || it.photoCount(mode) == candidateCount) &&
                            it.name.contains(templateQuery.trim(), ignoreCase = true)
                    }
                    if (matchingTemplates.isEmpty()) Text("No matching templates.")
                    matchingTemplates.forEach { template ->
                        val preview = remember(template, mode) { template.create(mode) }
                        Card(onClick = { vm.open(template.create(mode)); screen = "editor" }) {
                            PosterCanvas(preview, vm.renderer, Modifier.fillMaxWidth().height(150.dp))
                            Text(template.name, Modifier.padding(14.dp), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                "projects" -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("My Designs", style = MaterialTheme.typography.headlineMedium)
                    if (projects.isEmpty()) Text("Your editable designs will appear here.")
                    OutlinedTextField(projectQuery, { projectQuery = it }, label = { Text("Search designs") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    projects.filter { it.title.contains(projectQuery.trim(), ignoreCase = true) }.forEach { item ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                                if (vm.open(item)) {
                                    mode = vm.document.value?.mode ?: mode
                                    screen = "editor"
                                }
                            }) { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            TextButton(onClick = { vm.duplicateSaved(item) }) { Text("Copy") }
                            TextButton(onClick = { pendingDelete = item }) { Text("Delete") }
                        }
                    }
                }
                "settings" -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Resume latest design on launch", Modifier.weight(1f))
                    Switch(checked = resume == true, onCheckedChange = { enabled ->
                        scope.launch {
                            try { preferences.setResumeDesign(enabled) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { vm.notice.value = "Could not save settings." }
                        }
                    })
                }
                "help" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Editing a poster", style = MaterialTheme.typography.headlineMedium)
                    Text("Choose a template. Tap a photo slot to import a picture. Tap any visible unlocked object to edit it. Drag to move it, and use two fingers to resize or rotate it.")
                    Text("Changes are saved automatically in My Designs. Use Export to save or share an image.")
                }
                "privacy" -> Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Privacy Policy", style = MaterialTheme.typography.headlineMedium)
                    Text("Last updated: December 3, 2026")
                    Text("Offline operation", style = MaterialTheme.typography.titleMedium)
                    Text("Voting Poster Maker is designed to work offline. The native app does not request the Android INTERNET permission and does not send personal information to the developer.")
                    Text("Photos and saved designs", style = MaterialTheme.typography.titleMedium)
                    Text("Photos are selected through Android's system Photo Picker or document picker. Selected files are copied into app-private storage, and editable designs are saved in a local database. These files stay on this device until app data is cleared or the app is uninstalled.")
                    Text("On-device image processing", style = MaterialTheme.typography.titleMedium)
                    Text("Background removal uses on-device image processing. Your selected photo is processed locally and is not uploaded by this app.")
                    Text("Export and sharing", style = MaterialTheme.typography.titleMedium)
                    Text("Posters are saved to your gallery only when you choose Save. If you choose Share, Android sends the selected poster to the app or recipient you choose. The recipient's privacy practices then apply.")
                    Text("Data collection and advertising", style = MaterialTheme.typography.titleMedium)
                    Text("This version has no account sign-in, advertising, analytics, or in-app purchases. The app does not collect or send personal or sensitive user data to the developer or any app server. A poster is shared with another app only when you explicitly choose Share.")
                    Text("Permissions", style = MaterialTheme.typography.titleMedium)
                    Text("The app uses Android's Photo Picker, document picker, and MediaStore instead of broad photo, video, or storage permissions. It does not request camera, microphone, contacts, or location access.")
                    Text("Children's privacy", style = MaterialTheme.typography.titleMedium)
                    Text("The app does not knowingly collect personal information from children.")
                    Text("Contact", style = MaterialTheme.typography.titleMedium)
                    Text("For privacy questions, use the developer contact information shown on the Google Play listing.")
                }
                "editor" -> if (current != null) EditorScreen(current, vm) {
                    vm.cancelCutout()
                    screen = "home"
                }
            }
        }
    }
    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete saved design?") },
            text = { Text(item.title + " and files used only by this design will be deleted from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    vm.deleteSaved(item)
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ModeCard(mode: PosterMode, subtitle: String, color: Color, open: () -> Unit) {
    Card(onClick = open, shape = RoundedCornerShape(26.dp)) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(color, panelColor))).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(mode.title, style = MaterialTheme.typography.headlineSmall)
            Text(subtitle, color = Color(0xffdbe8ff))
            Text("Choose template", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ColumnScope.EditorScreen(document: PosterDocument, vm: EditorViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard by vm.clipboard.collectAsStateWithLifecycle()
    val processing by vm.busy.collectAsStateWithLifecycle()
    val preview by vm.cutout.collectAsStateWithLifecycle()
    var panel by rememberSaveable(document.id) { mutableStateOf("") }
    var pickTarget by rememberSaveable { mutableStateOf("") }
    var pickDocument by rememberSaveable { mutableStateOf("") }
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var format by rememberSaveable { mutableStateOf(ExportFormat.PNG) }
    var edge by rememberSaveable { mutableIntStateOf(1920) }
    var quality by rememberSaveable { mutableIntStateOf(94) }
    var customEdge by rememberSaveable { mutableStateOf("1920") }
    var viewportZoom by rememberSaveable(document.id) { mutableFloatStateOf(1f) }
    var viewportPan by remember(document.id) { mutableStateOf(Offset.Zero) }
    var moveCanvas by rememberSaveable(document.id) { mutableStateOf(false) }
    var showGrid by rememberSaveable(document.id) { mutableStateOf(false) }
    val selected = document.selected
    val photo = selected?.takeIf { it.kind == LayerKind.PHOTO && it.visible && !it.locked }
    val toolStripScroll = rememberScrollState()
    LaunchedEffect(selected?.id) { toolStripScroll.scrollTo(0) }
    val activePreview = preview?.takeIf { it.documentId == document.id && it.layerId == photo?.id }
    var refine by remember(document.id, photo?.id) { mutableStateOf(false) }
    var showOriginal by remember(activePreview?.image) { mutableStateOf(false) }
    var checkerboard by remember(activePreview?.image) { mutableStateOf(true) }
    fun dismissPanel() {
        if (panel == "Remove BG") vm.cancelCutout()
        refine = false
        panel = ""
    }
    fun editorBack() {
        when {
            refine -> refine = false
            panel.isNotEmpty() -> dismissPanel()
            selected != null -> vm.select(null)
        }
    }
    BackHandler(panel.isNotEmpty() || selected != null, onBack = ::editorBack)
    fun openPanel(name: String) {
        if (panel == "Remove BG" && name != panel) vm.cancelCutout()
        refine = false
        panel = name
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) vm.import(it, pickTarget, pickDocument)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.import(it, pickTarget, pickDocument)
    }
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data.takeIf { result.resultCode == android.app.Activity.RESULT_OK }
        val file = pendingExport?.let(::File)
        pendingExport = null
        if (uri != null && file != null) scope.launch {
            try {
                vm.exporter.copyTo(file, uri)
                vm.notice.value = "Poster saved."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { vm.notice.value = "Could not save the poster." }
            finally { file.delete() }
        } else file?.delete()
    }
    fun pick(target: String) {
        pickTarget = target
        pickDocument = document.id
        if (target.startsWith("font:")) fontPicker.launch(arrayOf("*/*"))
        else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun export(share: Boolean, preferredPackage: String? = null) {
        if (exporting) return
        exporting = true
        val exportFormat = format
        val exportEdge = edge
        val exportQuality = quality
        scope.launch {
            var output: File? = null
            var keepForShare = false
            var keepForPicker = false
            try {
                val file = vm.exporter.render(
                    document,
                    if (exportEdge == 0) maxOf(document.width, document.height) else exportEdge,
                    exportFormat,
                    exportQuality,
                )
                output = file
                when {
                    share -> {
                        val uri = vm.exporter.shareUri(file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = exportFormat.mime
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        if (preferredPackage == null) {
                            context.startActivity(Intent.createChooser(intent, "Share poster"))
                        } else {
                            // Match the legacy WhatsApp/Facebook actions, attaching the real PNG/JPEG.
                            // Not every phone has those apps; let the user choose another recipient.
                            try {
                                context.startActivity(Intent(intent).setPackage(preferredPackage))
                            } catch (_: ActivityNotFoundException) {
                                try {
                                    if (preferredPackage == "com.whatsapp") {
                                        context.startActivity(Intent(intent).setPackage("com.whatsapp.w4b"))
                                    } else {
                                        context.startActivity(Intent.createChooser(intent, "Share poster"))
                                    }
                                } catch (_: ActivityNotFoundException) {
                                    context.startActivity(Intent.createChooser(intent, "Share poster"))
                                }
                            }
                        }
                        keepForShare = true
                    }
                    Build.VERSION.SDK_INT >= 29 && exportFormat != ExportFormat.PDF -> {
                        vm.exporter.saveToGallery(file, exportFormat)
                        vm.notice.value = "Poster saved to gallery."
                        file.delete()
                        output = null
                    }
                    else -> {
                        pendingExport = file.path
                        savePicker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = exportFormat.mime
                            putExtra(Intent.EXTRA_TITLE, file.name)
                        })
                        keepForPicker = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                vm.notice.value = "Try exporting at a smaller resolution."
                pendingExport = null
            } catch (e: Exception) {
                vm.notice.value = e.message ?: "Could not export the poster."
                pendingExport = null
            } finally {
                if (!keepForShare && !keepForPicker) output?.delete()
                exporting = false
            }
        }
    }

    val displayed = if (activePreview?.temporary != true) document else document.updateLayer(activePreview.layerId) {
        if (it.asset == activePreview.original) it.copy(cutout = if (showOriginal) null else activePreview.image) else it
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = close) { Text("Home") }
        Text(photo?.name ?: document.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { openPanel("Export") }) { Text("Export") }
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val panelHeight = if (panel == "Drawing") (maxHeight * .85f).coerceAtMost(540.dp) else (maxHeight * .55f).coerceAtMost(300.dp)
        Column(Modifier.fillMaxSize()) {
            PosterCanvas(displayed, vm.renderer, Modifier.weight(1f).fillMaxWidth(),
                vm = vm, inputEnabled = panel != "Remove BG",
                checkerboardLayer = activePreview?.takeIf { it.temporary && !showOriginal && checkerboard }?.layerId,
                zoom = viewportZoom, pan = viewportPan, moveCanvas = moveCanvas, showGrid = showGrid,
                onViewport = { zoom, pan -> viewportZoom = zoom; viewportPan = pan },
            ) { layer, tapped ->
                val contextualPhoto = layer?.kind == LayerKind.PHOTO
                if (layer != null) {
                    panel = if (contextualPhoto) "" else if (layer.kind == LayerKind.TEXT && !layer.locked) "Tool: Edit Text" else "Selection"
                    if (tapped && contextualPhoto && layer.asset == null) pick(layer.id)
                } else if (tapped) panel = ""
            }
            if (panel.isNotEmpty()) key(panel, selected?.id, refine) {
                Surface(color = panelColor, shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().heightIn(max = panelHeight)
                        .semantics { contentDescription = "Editor panel" }.verticalScroll(rememberScrollState()).padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (panel == "Selection") selected?.name ?: "Selection" else panel.removePrefix("Tool: "), Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = ::dismissPanel) { Text("Close") }
                        }
                        when (panel) {
                            "Remove BG" -> if (photo != null) {
                                when {
                                    processing -> {
                                        LinearProgressIndicator(Modifier.fillMaxWidth())
                                        Text("Removing background on this device…")
                                        Tool("Cancel", ::dismissPanel)
                                    }
                                    refine && activePreview != null -> MaskRefinementPanel(activePreview, vm) { refine = false }
                                    activePreview != null && activePreview.temporary -> {
                                        Text("Preview background removal")
                                        ToolRow {
                                            Tool("Apply") { vm.applyCutout(); panel = "" }
                                            Tool("Cancel", ::dismissPanel)
                                            Tool("Refine edges") { refine = true }
                                        }
                                        ToolRow {
                                        Tool(if (showOriginal) "Show cutout" else "Show original") { showOriginal = !showOriginal }
                                        if (!showOriginal) Tool(if (checkerboard) "On poster" else "Checkerboard") { checkerboard = !checkerboard }
                                    }
                                    }
                                    else -> {
                                        ToolRow {
                                            Tool("Auto remove") { vm.segment(photo) }
                                            Tool("Refine edges") { vm.startManualMask(photo); refine = true }
                                        }
                                        if (photo.cutout != null) Tool("Restore original") {
                                            vm.layer(photo.id) { it.copy(cutout = null) }
                                            dismissPanel()
                                        }
                                    }
                                }
                            }
                            "Crop" -> if (photo != null) CropTools(photo, vm)
                            "Adjust" -> if (photo != null) PhotoAdjustments(photo, vm)
                            "Selection" -> if (selected != null) LayerTools(selected, vm, ::pick) { panel = it }
                            "Layers" -> LayersPanel(document, vm) { panel = "Selection" }
                            "Background" -> {
                                BackgroundTools { bg -> vm.edit { it.copy(background = bg) } }
                                Tool("Import background") { pick("global") }
                            }
                            "Photo Background" -> {
                                val photo = selected?.takeIf { it.kind == LayerKind.PHOTO && !it.locked }
                                if (photo == null) {
                                    Text("Select an unlocked photo to change its background.")
                                } else {
                                    BackgroundTools { bg -> vm.layer(photo.id) { it.copy(backdrop = bg) } }
                                    Tool("Import background") { pick("background:${photo.id}") }
                                }
                            }
                            "Elements" -> ElementTools(vm)
                            "Shapes", "Stickers", "Campaign Badges", "Emoji" -> ElementTools(vm, panel)
                            "Drawing" -> DrawingStudio { layer -> vm.add(layer); panel = "Selection" }
                            "Gradient Studio" -> GradientStudio(document.background) { bg -> vm.edit { it.copy(background = bg) } }
                            "Photo Gradient" -> if (photo != null) GradientStudio(photo.backdrop) { bg -> vm.layer(photo.id) { it.copy(backdrop = bg) } }
                            "3D Backgrounds" -> {
                                val textLayer = selected?.takeIf { it.kind == LayerKind.TEXT && !it.locked }
                                if (textLayer == null) {
                                    Text("Select an unlocked text layer to apply one of the original 3D styles.")
                                    Tool("Add text") {
                                        vm.add(PosterLayer(kind = LayerKind.TEXT, name = "Text",
                                            width = 820f, height = 230f, text = "Your headline", autoFitText = true))
                                        panel = "Selection"
                                    }
                                } else {
                                    ToolRow {
                                        legacyTextPresets.forEach { preset ->
                                            Tool(preset.title) {
                                                vm.layer(textLayer.id, preset::applyTo)
                                                panel = "Selection"
                                            }
                                        }
                                    }
                                    Text("Modern text styles")
                                    ToolRow {
                                        modernTextPresets.forEach { preset ->
                                            Tool(preset.title) {
                                                vm.layer(textLayer.id, preset::applyTo)
                                                panel = "Selection"
                                            }
                                        }
                                    }
                                }
                            }
                            "Frame" -> if (document.mode == PosterMode.VOTING) {
                                Text("Apply an original voting frame without losing photos, text or stickers.")
                                ToolRow {
                                    Tool("No frame") { vm.edit { it.switchVotingFrame(null).removeDecorativeFrame() } }
                                    Tool("Green & Gold") { vm.edit { it.switchVotingFrame("green_gold") } }
                                    Tool("Tagda Muqabla #1") { vm.edit { it.switchVotingFrame("tagda_muqabla") } }
                                }
                                Text("Modern frames")
                                ToolRow {
                                    decorativeFramePresets.forEach { preset ->
                                        Tool(preset.title) { vm.edit { it.applyDecorativeFrame(preset.style) } }
                                    }
                                }
                            }
                            "VS Styles" -> VsTools(document, vm)
                            "Canvas" -> {
                                ToolRow {
                                    Tool(if (moveCanvas) "Edit layers" else "Pan / pinch canvas") { moveCanvas = !moveCanvas }
                                    Tool("Zoom in") { viewportZoom = (viewportZoom + .25f).coerceAtMost(4f) }
                                    Tool("Zoom out") {
                                        viewportZoom = (viewportZoom - .25f).coerceAtLeast(1f)
                                        if (viewportZoom == 1f) viewportPan = Offset.Zero
                                    }
                                    Tool("Reset view") { viewportZoom = 1f; viewportPan = Offset.Zero; moveCanvas = false }
                                    Tool(if (showGrid) "Hide grid" else "Show grid") { showGrid = !showGrid }
                                }
                                CanvasTools(document, vm)
                            }
                            "Export" -> {
                                ToolRow {
                                    ExportFormat.entries.forEach { option -> FilterChip(format == option, { format = option }, { Text(option.name) }) }
                                }
                                ToolRow {
                                    FilterChip(edge == 0, { edge = 0 }, { Text("Canvas size") })
                                    listOf(1280, 1920, 3840).forEach { size ->
                                        FilterChip(edge == size, { edge = size }, { Text("${size}px") })
                                    }
                                }
                                ToolRow {
                                    Button(onClick = { export(false) }, enabled = !exporting) { Text("Save") }
                                    OutlinedButton(onClick = { export(true, "com.whatsapp") }, enabled = !exporting) { Text("WhatsApp") }
                                    OutlinedButton(onClick = { export(true, "com.facebook.katana") }, enabled = !exporting) { Text("Facebook") }
                                    OutlinedButton(onClick = { export(true) }, enabled = !exporting) { Text("Share others") }
                                }
                                OutlinedTextField(customEdge, { customEdge = it.filter(Char::isDigit).take(4) }, label = { Text("Custom long edge (px)") }, singleLine = true)
                                val requestedEdge = customEdge.toIntOrNull()
                                Button(onClick = { requestedEdge?.let { edge = it } }, enabled = requestedEdge != null && requestedEdge in 128..8192) { Text("Use custom size") }
                                if (format == ExportFormat.JPEG || format == ExportFormat.WEBP) {
                                    Text("Quality: $quality%")
                                    Slider(value = quality.toFloat(), onValueChange = { quality = it.toInt() }, valueRange = 10f..100f)
                                }
                                if (exporting) LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            else -> if (selected != null && panel.startsWith("Tool: ")) {
                                NamedLayerTool(panel.removePrefix("Tool: "), selected, vm, ::pick)
                            }
                        }
                    }
                }
            }
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .semantics { contentDescription = "Editor tools" },
        ) {
            if (photo != null) {
                // Keep the contextual Back action fixed. The tool strip gets its own
                // bounded scroll viewport so Back never disappears off-screen.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = ::editorBack,
                    modifier = Modifier.width(48.dp).heightIn(min = 48.dp)
                        .semantics { contentDescription = "Photo toolbar Back" },
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) { Text("Back", maxLines = 1) }
                Text(
                    photo.name,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                        .semantics { contentDescription = photo.name },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
                IconButton(
                    onClick = { dismissPanel(); vm.undo() },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "Photo toolbar Undo" },
                ) { Text("↶", style = MaterialTheme.typography.titleLarge) }
                IconButton(
                    onClick = { dismissPanel(); vm.redo() },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "Photo toolbar Redo" },
                ) { Text("↷", style = MaterialTheme.typography.titleLarge) }
                }
                ToolRow(Modifier.fillMaxWidth().semantics { contentDescription = "Editor tool strip" }, toolStripScroll) {
                        val photoAction = if (photo.asset == null) "Add" else "Replace"
                        CompactTool(photoAction, "$photoAction photo") {
                            dismissPanel()
                            pick(photo.id)
                        }
                        if (photo.asset != null) CompactTool("Remove BG", "Remove BG") { openPanel("Remove BG") }
                        CompactTool("Mask", "Photo Mask") { openPanel("Tool: Photo Mask") }
                        CompactTool("Border", "Photo Border") { openPanel("Tool: Photo Border") }
                        Tool("Zoom in") { openPanel(""); vm.layer(photo.id) { it.copy(cropZoom = (it.cropZoom * 1.15f).coerceAtMost(4f)) } }
                        Tool("Zoom out") { openPanel(""); vm.layer(photo.id) { it.copy(cropZoom = (it.cropZoom / 1.15f).coerceAtLeast(.2f)) } }
                        Tool("Backgrounds") { openPanel("Photo Background") }
                        Tool("Crop") { openPanel("Crop") }
                        Tool("Rotate") { openPanel(""); vm.layer(photo.id) { it.copy(rotation = (it.rotation + 90f) % 360f) } }
                        Tool("Flip H") { openPanel(""); vm.layer(photo.id) { it.copy(flipX = !it.flipX) } }
                        Tool("Flip V") { openPanel(""); vm.layer(photo.id) { it.copy(flipY = !it.flipY) } }
                        Tool("Reset photo") {
                            openPanel("")
                            vm.edit { it.resetPhotoToSlot(photo.id) }
                        }
                        Tool("Adjust") { openPanel("Adjust") }
                        Tool("Photo Gradient") { openPanel("Photo Gradient") }
                        (photoToolSections.drop(2) + commonToolSections).forEach { label -> Tool(label) { openPanel("Tool: $label") } }
                        Tool("Import Photo Background") { pick("background:${photo.id}") }
                        Tool("Vignette") { vm.layer(photo.id) { it.copy(vignette = !it.vignette) } }
                        Tool("B&W") { vm.layer(photo.id) { it.copy(saturation = 0f) } }
                        Tool("Reset Filters") { vm.layer(photo.id) { it.copy(saturation = 1f, contrast = 1f, warmth = 0f, brightness = 0f, vignette = false) } }
                        if (photo.cutout != null) Tool("Restore Original") { vm.layer(photo.id) { it.copy(cutout = null) } }
                        Tool("Duplicate") { vm.add(photo.duplicate()); dismissPanel() }
                        Tool("Copy layer") { vm.copyLayer(photo) }
                        Tool("Forward") { vm.reorder(photo.id, 1) }
                        Tool("Backward") { vm.reorder(photo.id, -1) }
                        Tool("Lock") { vm.layer(photo.id) { it.copy(locked = true) }; dismissPanel() }
                        Tool("Layer options") { openPanel("Selection") }
                    }
            } else if (selected != null && !selected.locked && selected.kind == LayerKind.TEXT) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { dismissPanel(); vm.select(null) }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Back") }
                    Text(selected.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { dismissPanel(); vm.undo() }, modifier = Modifier.semantics { contentDescription = "Text toolbar Undo" }) { Text("↶") }
                    IconButton(onClick = { dismissPanel(); vm.redo() }, modifier = Modifier.semantics { contentDescription = "Text toolbar Redo" }) { Text("↷") }
                }
                ToolRow(Modifier.fillMaxWidth().semantics { contentDescription = "Editor tool strip" }, toolStripScroll) {
                    Tool("Text Color") { openPanel("Tool: Text Color") }
                    Tool("Undo") { dismissPanel(); vm.undo() }
                    Tool("Redo") { dismissPanel(); vm.redo() }
                    Tool("Bold") { vm.layer(selected.id) { it.copy(bold = !it.bold) } }
                    Tool("Italic") { vm.layer(selected.id) { it.copy(italic = !it.italic) } }
                    Tool("Underline") { vm.layer(selected.id) { it.copy(underline = !it.underline) } }
                    Tool("Strikethrough") { vm.layer(selected.id) { it.copy(strikethrough = !it.strikethrough) } }
                    Tool("Auto Fit") { vm.layer(selected.id) { it.copy(autoFitText = !it.autoFitText) } }
                    Tool("Import Font") { pick("font:${selected.id}") }
                    Tool("Reset Text Style") { vm.layer(selected.id) { it.resetTextStyle() } }
                    textToolSections.filterNot { it == "Text Color" }.forEach { label ->
                        Tool(label) { openPanel("Tool: $label") }
                    }
                    commonToolSections.forEach { label -> Tool(label) { openPanel("Tool: $label") } }
                    Tool("Duplicate") { vm.add(selected.duplicate()); openPanel("Tool: Edit Text") }
                    Tool("Copy layer") { vm.copyLayer(selected) }
                    Tool("Forward") { vm.reorder(selected.id, 1) }
                    Tool("Backward") { vm.reorder(selected.id, -1) }
                    Tool("Lock") { vm.layer(selected.id) { it.copy(locked = true) }; dismissPanel() }
                    Tool("Delete") { vm.remove(selected); dismissPanel() }
                    Tool("Layer options") { openPanel("Selection") }
                }
            } else ToolRow(Modifier.fillMaxWidth().semantics { contentDescription = "Editor tool strip" }, toolStripScroll) {
                Tool("Text") {
                    vm.add(PosterLayer(kind = LayerKind.TEXT, name = "Text", width = 820f, height = 230f, text = "Your headline", autoFitText = true))
                    panel = "Tool: Edit Text"
                }
                document.layers.filter { it.slot != null }.forEach { photoLayer ->
                    Tool(photoLayer.slot ?: "Photo") {
                        vm.select(photoLayer.id)
                        panel = if (photoLayer.visible && !photoLayer.locked) "" else "Selection"
                        if (photoLayer.asset == null && !photoLayer.locked) pick(photoLayer.id)
                    }
                }
                Tool("Undo", vm::undo)
                Tool("Redo", vm::redo)
                Tool("Background") { panel = "Background" }
                Tool("Gradient Studio") { panel = "Gradient Studio" }
                Tool("Import Background") { pick("global") }
                Tool("3D Backgrounds") { panel = "3D Backgrounds" }
                Tool("Shapes") { panel = "Shapes" }
                Tool("Stickers") { panel = "Stickers" }
                Tool("Campaign Badges") { panel = "Campaign Badges" }
                Tool("Emoji") { panel = "Emoji" }
                Tool("Elements") { panel = "Elements" }
                Tool("Drawing") { panel = "Drawing" }
                if (document.mode == PosterMode.VOTING) {
                    if (document.layers.none { it.slot in listOf("C", "D") }) Tool("Frame") { panel = "Frame" }
                    Tool("VS Styles") { panel = "VS Styles" }
                    Tool("Swap A/B photos") { vm.edit { it.swapVotingPhotos() } }
                }
                Tool("Layers") { panel = "Layers" }
                Tool("Canvas") { panel = "Canvas" }
                Tool("Import image") { pick("new") }
                if (clipboard != null) Tool("Paste layer") {
                    vm.pasteLayer()
                    panel = "Selection"
                }
            }
        }
    }
}

@Composable
fun ToolRow(
    modifier: Modifier = Modifier,
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier.fillMaxWidth().horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
fun Tool(label: String, action: () -> Unit) = ToolButton(label, label, 12.dp, action)

@Composable
private fun CompactTool(label: String, description: String, action: () -> Unit) =
    ToolButton(label, description, 5.dp, action)

@Composable
private fun ToolButton(label: String, description: String, horizontalPadding: Dp, action: () -> Unit) {
    OutlinedButton(
        onClick = action,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        contentPadding = PaddingValues(horizontal = horizontalPadding),
    ) { Text(label) }
}
