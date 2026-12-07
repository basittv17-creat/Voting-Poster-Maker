package com.awisogera.votingpostermaker

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class PosterIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val captions = Captions(listOf("Election Battle", "Vote for Change", "Royal Contest",
        "The Vote", "Face Off", "Grand Final", "People Decide", "The Debate", "Vote Battle",
        "Election Edition"), "امیدوار A", "उम्मीदवार B")

    @Test fun rendersAllFiftyTemplatesDeterministically() {
        val image = Bitmap.createBitmap(256, 239, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val renderer = PosterRenderer(context.assets)
        val tested = mutableSetOf<String>()
        for (template in Templates.all) {
            val state = EditorState(template.id, a = Candidate(name = Lettering("محمّد علی")),
                b = Candidate(name = Lettering("अंजली शर्मा", font = Font.SERIF)),
                text = listOf(TextLayer(style = Lettering("Vote for a better future"))))
            val a = template.slot(Side.A)
            val b = template.slot(Side.B)
            assertTrue(a.right < b.left && a.top >= 0 && b.right <= 1000f)
            assertTrue("Candidate A photo slot must be tall enough: ${template.id}", a.height() >= 590f)
            assertTrue("Candidate B photo slot must be tall enough: ${template.id}", b.height() >= 590f)
            assertTrue("Candidate A label plate should be close to its photo: ${template.id}",
                template.plate(Side.A).top - a.bottom <= 20f)
            assertTrue("Candidate B label plate should be close to its photo: ${template.id}",
                template.plate(Side.B).top - b.bottom <= 20f)
            assertTrue(template.plate(Side.B).bottom <= 1000f)
            image.eraseColor(Color.TRANSPARENT)
            renderer.draw(canvas, 256f, 239f, state, emptyMap(), captions, editor = false)
            val first = checksum(image)
            assertTrue("Duplicate: ${template.id}", tested.add(first))
            image.eraseColor(Color.MAGENTA)
            renderer.draw(canvas, 256f, 239f, state, emptyMap(), captions, editor = false)
            assertEquals("Background depends on preceding draw: ${template.id}", first, checksum(image))
            image.eraseColor(Color.TRANSPARENT)
            renderer.draw(canvas, 256f, 239f, state, emptyMap(), captions, editor = true)
            assertNotEquals(first, checksum(image))
        }
        image.recycle()
        assertEquals(51, tested.size)
    }

    @Test fun reusedRendererKeepsFreshBitmapsOpaqueAfterOutlinedVersus() {
        val renderer = PosterRenderer(context.assets)
        val first = Bitmap.createBitmap(256, 239, Bitmap.Config.ARGB_8888)
        val second = Bitmap.createBitmap(256, 239, Bitmap.Config.ARGB_8888)
        try {
            // This family leaves the shared paint in STROKE mode after drawing the VS badge.
            val studio = Templates.all.first { it.family == Family.STUDIO }
            val state = EditorState(studio.id)
            renderer.draw(Canvas(first), 256f, 239f, state, emptyMap(), captions, editor = false)
            renderer.draw(Canvas(second), 256f, 239f, state, emptyMap(), captions, editor = false)
            assertEquals(checksum(first), checksum(second))
            val pixels = IntArray(second.width * second.height)
            second.getPixels(pixels, 0, second.width, 0, 0, second.width, second.height)
            assertTrue("The poster background must cover the entire bitmap",
                pixels.all { Color.alpha(it) == 255 })
        } finally {
            first.recycle()
            second.recycle()
        }
    }

    @Test fun exportsExact1030By961Dimensions() {
        val output = PosterOutput(context, PosterFiles(context))
        for (width in PosterOutput.RESOLUTIONS) {
            if (!output.supports(width)) continue
            val file = output.render(EditorState(), width, captions, AtomicBoolean())
            try {
                val bounds = BitmapFactory.Options().also { it.inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                assertEquals(PosterDimensions.WIDTH, bounds.outWidth)
                assertEquals(PosterDimensions.HEIGHT, bounds.outHeight)
            } finally {
                file.delete()
            }
        }
    }

    @Test fun opens1030By961EditorWithFivePrimaryTools() {
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            instrumentation.runOnMainSync {
                val content = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                val editor = content.getChildAt(0) as LinearLayout
                val toolbarScroll = editor.getChildAt(editor.childCount - 1) as android.widget.HorizontalScrollView
                val toolbar = toolbarScroll.getChildAt(0) as LinearLayout
                assertEquals(7, toolbar.childCount)
                val expected = listOf(R.string.a_photo, R.string.b_photo, R.string.templates,
                    R.string.background_remover, R.string.text, R.string.switch_pictures,
                    R.string.switch_names).map(activity::getString)
                assertEquals(expected, (0 until toolbar.childCount).map { toolbar.getChildAt(it).contentDescription })
                assertFalse(activity.isFinishing)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun opensEveryNonPhotoToolbarPanel() {
        val activity = openEditor()
        try {
            eventually { toolbar(activity).getChildAt(2).isEnabled }
            val automation = instrumentation.uiAutomation
            automation.serviceInfo = automation.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            }
            val panels = listOf(R.string.templates, R.string.background_remover, R.string.add_text)
            for ((offset, title) in panels.withIndex()) {
                val label = activity.getString(title)
                instrumentation.runOnMainSync { toolbar(activity).getChildAt(offset + 2).performClick() }
                awaitDialogText(label)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                instrumentation.waitForIdleSync()
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun candidateNameEditorsFocusKeyboardAndUpdateEachSideLive() {
        val activity = openEditor()
        try {
            eventually { toolbar(activity).getChildAt(0).isEnabled }
            val showName = MainActivity::class.java.getDeclaredMethod(
                "showName", Side::class.java, java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE, java.lang.Boolean.TYPE,
            ).apply { isAccessible = true }

            for (side in Side.entries) {
                val otherSide = if (side == Side.A) Side.B else Side.A
                val otherText = canvas(activity).state[otherSide].name.text
                instrumentation.runOnMainSync {
                    showName.invoke(activity, side, false, false, true)
                }
                val input = findEditText(activity) ?: throw AssertionError("Candidate name input was not shown")
                eventually { input.isAttachedToWindow && input.hasFocus() }
                val typed = if (side == Side.A) "Candidate A live typing" else "Candidate B live typing"
                instrumentation.runOnMainSync { input.setText(typed) }
                eventually { canvas(activity).state[side].name.text == typed }
                assertEquals("Typing on ${side.name} must not change the other candidate",
                    otherText, canvas(activity).state[otherSide].name.text)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun importsBothIndependentCandidatesAndRestoresTheSession() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val first = openEditor()
        var aOriginal: String? = null
        var bOriginal: String? = null
        val previous = PosterFiles(context).read()
        try {
            val editor = canvas(first)
            eventually { toolbar(first).getChildAt(0).isEnabled && editor.state == previous }
            fun pick(index: Int, color: Int, result: Int) {
                val image = File(File(context.cacheDir, "exports").apply { mkdirs() }, "fixture-$index.png")
                Bitmap.createBitmap(90, 144, Bitmap.Config.ARGB_8888).also { bitmap ->
                    Canvas(bitmap).drawCircle(45f, 66f, 42f, Paint().apply { this.color = color })
                    image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                }
                val uri = PosterOutput(context, PosterFiles(context)).shareUri(image)
                val picker = IntentFilter(MediaStore.ACTION_PICK_IMAGES).apply { addDataType("image/*") }
                val monitor = instrumentation.addMonitor(picker,
                    Instrumentation.ActivityResult(result, Intent().setData(uri)), true)
                try {
                    instrumentation.runOnMainSync { toolbar(first).getChildAt(index).performClick() }
                    eventually { monitor.hits > 0 }
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
            }

            pick(0, Color.RED, Activity.RESULT_OK)
            eventually { editor.state.a.original != previous.a.original && editor.state.namePanel == Side.A }
            aOriginal = editor.state.a.original
            assertNotNull(aOriginal)
            pick(1, Color.BLUE, Activity.RESULT_OK)
            eventually { editor.state.b.original != previous.b.original && editor.state.namePanel == Side.B }
            bOriginal = editor.state.b.original
            assertNotNull(bOriginal)
            assertNotEquals(aOriginal, bOriginal)
            assertEquals(aOriginal, editor.state.a.original)
            pick(0, Color.GREEN, Activity.RESULT_CANCELED)
            assertEquals(aOriginal, editor.state.a.original)
            assertEquals(bOriginal, editor.state.b.original)
        } finally {
            instrumentation.runOnMainSync { first.finish() }
        }
        val reopened = openEditor()
        try {
            val editor = canvas(reopened)
            eventually { editor.state.a.original == aOriginal && editor.state.b.original == bOriginal }
            assertEquals(Side.B, editor.state.activeSide)
            assertEquals(Side.B, editor.state.namePanel)
            assertEquals(aOriginal, PosterFiles(context).read().a.original)
        } finally {
            instrumentation.runOnMainSync { reopened.finish() }
        }
    }

    private fun awaitDialogText(label: String) {
        val automation = instrumentation.uiAutomation
        val deadline = SystemClock.uptimeMillis() + 8000L
        while (SystemClock.uptimeMillis() < deadline) {
            val roots = automation.windows.mapNotNull { it.root } + listOfNotNull(automation.rootInActiveWindow)
            if (roots.any { root ->
                    root.packageName == context.packageName &&
                        root.findAccessibilityNodeInfosByText(label).any { it.text?.toString() == label }
                }) return
            SystemClock.sleep(80)
        }
        throw AssertionError("Expected dialog text: $label")
    }

    @Test fun firstInstallShowsWelcomeAndSkipRemembersChoice() {
        val prefs = context.getSharedPreferences("first-run-tutorial", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        // Give the first-install scenario an explicitly empty project even when earlier
        // integration tests have stored candidate photos in the same emulator process.
        PosterFiles(context).save(EditorState())
        val activity = startEditorWithoutSkippingTutorial()
        try {
            val automation = instrumentation.uiAutomation
            automation.serviceInfo = automation.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            val welcome = activity.getString(R.string.tutorial_welcome_title)
            awaitDialogText(welcome)
            val skip = activity.getString(R.string.tutorial_skip)
            val end = SystemClock.uptimeMillis() + 8000L
            var clicked = false
            while (!clicked && SystemClock.uptimeMillis() < end) {
                val roots = instrumentation.uiAutomation.windows.mapNotNull { it.root } +
                    listOfNotNull(instrumentation.uiAutomation.rootInActiveWindow)
                val nodes = roots.flatMap { root ->
                    root.findAccessibilityNodeInfosByViewId("android:id/button2").orEmpty()
                }
                val node = nodes.firstOrNull { it.text?.toString() == skip }
                if (node != null) {
                    clicked = node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                    // AlertDialog's negative button has a stable framework view ID. On
                    // emulators that expose it but reject ACTION_CLICK, tap its real bounds.
                    if (!clicked) {
                        val bounds = android.graphics.Rect()
                        node.getBoundsInScreen(bounds)
                        if (!bounds.isEmpty) {
                            val x = bounds.exactCenterX()
                            val y = bounds.exactCenterY()
                            val downTime = SystemClock.uptimeMillis()
                            val down = android.view.MotionEvent.obtain(
                                downTime, downTime,
                                android.view.MotionEvent.ACTION_DOWN, x, y, 0)
                            val up = android.view.MotionEvent.obtain(
                                downTime, downTime + 80,
                                android.view.MotionEvent.ACTION_UP, x, y, 0)
                            try {
                                instrumentation.uiAutomation.injectInputEvent(down, true)
                                instrumentation.uiAutomation.injectInputEvent(up, true)
                                clicked = true
                            } finally {
                                down.recycle()
                                up.recycle()
                            }
                        }
                    }
                }
                if (!clicked) SystemClock.sleep(80)
            }
            assertTrue("Tutorial welcome dialog Skip button should be present and clickable", clicked)
            eventually { prefs.getBoolean("completed", false) }
        } finally {
            prefs.edit().putBoolean("completed", true).apply()
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun startEditorWithoutSkippingTutorial() = instrumentation.startActivitySync(
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun openEditor(): Activity {
        context.getSharedPreferences("first-run-tutorial", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("completed", true).commit()
        return startEditorWithoutSkippingTutorial()
    }

    private fun toolbar(activity: Activity): LinearLayout {
        val editor = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as LinearLayout
        val scroll = editor.getChildAt(editor.childCount - 1) as android.widget.HorizontalScrollView
        return scroll.getChildAt(0) as LinearLayout
    }

    private fun canvas(activity: Activity): PosterCanvasView {
        val editor = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as LinearLayout
        return (editor.getChildAt(2) as ViewGroup).getChildAt(0) as PosterCanvasView
    }

    private fun findEditText(activity: Activity): EditText? {
        fun search(view: View): EditText? {
            if (view is EditText) return view
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    search(view.getChildAt(index))?.let { return it }
                }
            }
            return null
        }
        return search(activity.findViewById(android.R.id.content))
    }

    private fun eventually(condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10000L
        var seen = false
        while (!seen && SystemClock.uptimeMillis() < end) {
            instrumentation.runOnMainSync { seen = condition() }
            if (!seen) SystemClock.sleep(40)
        }
        assertTrue("Expected editor state did not arrive", seen)
    }

    private fun checksum(image: Bitmap): String {
        val bytes = java.nio.ByteBuffer.allocate(image.byteCount)
        image.copyPixelsToBuffer(bytes)
        return MessageDigest.getInstance("SHA-256").digest(bytes.array()).joinToString("") { "%02x".format(it) }
    }
}
