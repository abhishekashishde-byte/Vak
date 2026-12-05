package com.ana.keyboard

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.TextureView
import android.view.View
import android.widget.ImageView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.InputStream

@RunWith(AndroidJUnit4::class)
class KeyboardBackdropInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun fixture(name: String): ByteArray = instrumentation.context.assets.open(name + ".b64").use { Base64.decode(it.readBytes(), Base64.DEFAULT) }
    private fun import(name: String) = KeyboardMediaStore.importStream(context, ByteArrayInputStream(fixture(name)))
    private fun reject(block: () -> Unit) { try { block(); fail("Unsafe media accepted") } catch (_: IllegalArgumentException) {} catch (_: java.io.IOException) {} }

    @Test fun importsCheckRealBytesSizeAndLocalReferenceWithoutReplacingPreviousSelection() {
        val previous = KeyboardPrefs.backgroundUri(context)
        try {
            val gif = import("background.gif")
            KeyboardMediaStore.select(context, gif)
            assertEquals("gif", gif.kind); assertEquals(gif.file, KeyboardMediaStore.localFile(context, gif.reference))
            assertTrue(gif.file.canonicalPath.startsWith(context.noBackupFilesDir.canonicalPath + "/"))
            reject { KeyboardMediaStore.importStream(context, ByteArrayInputStream("not a GIF".toByteArray())) }
            reject { KeyboardMediaStore.import(context, Uri.parse("https://example.com/background.mp4")) }
            reject {
                val huge = object : InputStream() {
                    var remaining = KeyboardMediaStore.MAX_BYTES + 1
                    override fun read(): Int { if (remaining <= 0) return -1; remaining--; return 0 }
                    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                        if (remaining <= 0) return -1
                        val count = minOf(length, remaining); bytes.fill(0, offset, offset + count); remaining -= count; return count
                    }
                }
                KeyboardMediaStore.importStream(context, huge)
            }
            assertEquals(gif.reference, KeyboardPrefs.backgroundUri(context))
            assertNull(KeyboardMediaStore.localFile(context, "ana-background:../outside.mp4"))
            assertFalse(KeyboardMediaStore.directory(context).listFiles().orEmpty().any { it.name.endsWith(".pending") })
            val video = import("background.mp4")
            KeyboardMediaStore.select(context, video)
            assertEquals("video", video.kind); assertFalse(gif.file.exists()); assertTrue(video.file.exists())
            KeyboardMediaStore.clear(context); assertFalse(video.file.exists())
        } finally { KeyboardPrefs.setBackgroundUri(context, previous) }
    }

    @Test fun realGifFramesChangeAndPlaybackPausesResumesAndStopsOnDetach() = withBackground("background.gif") { view ->
        await("GIF decoding/playback") { view.mediaPresent && view.playing }
        val image = view.getChildAt(0) as ImageView
        var first = 0
        instrumentation.runOnMainSync {
            assertTrue(image.drawable is AnimatedImageDrawable)
            first = gifColor(image)
        }
        await("GIF stayed on a single still frame") { var changed = false; instrumentation.runOnMainSync { changed = gifColor(image) != first }; changed }
        instrumentation.runOnMainSync { view.setPlaybackAllowed(false); assertFalse(view.playing); assertFalse((image.drawable as AnimatedImageDrawable).isRunning) }
        instrumentation.runOnMainSync { view.setPlaybackAllowed(true) }
        await("GIF resume") { view.playing }
        instrumentation.runOnMainSync { view.visibility = View.GONE }
        await("Hidden GIF must stop") { !view.playing }
        instrumentation.runOnMainSync { view.visibility = View.VISIBLE }
        await("Visible GIF must resume") { view.playing }
        instrumentation.runOnMainSync { (view.parent as android.view.ViewGroup).removeView(view); assertFalse(view.playing) }
    }

    @Test fun realMutedLoopingVideoDecodesChangingFramesAndReleasesWhenHidden() = withBackground("background.mp4") { view ->
        await("MP4 playback/decoder") { view.playing }
        val texture = view.getChildAt(1) as TextureView
        var first: Bitmap? = null
        instrumentation.runOnMainSync { first = texture.bitmap }
        assertNotNull(first)
        await("Video must produce changing frames") {
            var changed = false
            instrumentation.runOnMainSync { val frame = texture.bitmap; changed = frame != null && !frame.sameAs(first); frame?.recycle() }
            changed
        }
        first?.recycle()
        SystemClock.sleep(1300)
        assertTrue("Video should loop beyond its one-second duration", view.playing)
        instrumentation.runOnMainSync { view.setPlaybackAllowed(false); assertFalse(view.playing) }
        instrumentation.runOnMainSync { view.setPlaybackAllowed(true) }
        await("Video must recreate decoder after resuming") { view.playing }
        Log.i("AnaBackgroundValidation", "mp4=decoded changingFrames=true looping=true pauseResume=true bytes=${fixture("background.mp4").size}")
    }

    private fun gifColor(image: ImageView): Int {
        val bitmap = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        val drawable = image.drawable
        drawable.setBounds(0, 0, 64, 32); drawable.draw(Canvas(bitmap))
        return bitmap.getPixel(32, 16).also { bitmap.recycle() }
    }
    private fun withBackground(name: String, block: (KeyboardBackdropView) -> Unit) {
        val device = UiDevice.getInstance(instrumentation)
        val previousUri = KeyboardPrefs.backgroundUri(context); val previousAnimation = KeyboardPrefs.animateBackground(context)
        val animationScale = device.executeShellCommand("settings get global animator_duration_scale").trim()
        var activity: Stage4EditorActivity? = null; var view: KeyboardBackdropView? = null
        try {
            device.executeShellCommand("input keyevent KEYCODE_WAKEUP"); device.executeShellCommand("wm dismiss-keyguard")
            device.executeShellCommand("settings put global animator_duration_scale 1")
            KeyboardPrefs.setAnimateBackground(context, true); KeyboardMediaStore.select(context, import(name))
            activity = instrumentation.startActivitySync(Intent(context, Stage4EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Stage4EditorActivity
            val receiving = activity
            instrumentation.runOnMainSync {
                receiving.hideKeyboard()
                view = KeyboardBackdropView(receiving)
                receiving.setContentView(view)
            }
            block(view!!)
        } finally {
            instrumentation.runOnMainSync { view?.dispose(); activity?.finish() }
            KeyboardMediaStore.clear(context); KeyboardPrefs.setBackgroundUri(context, previousUri); KeyboardPrefs.setAnimateBackground(context, previousAnimation)
            if (animationScale.matches(Regex("[0-9.]+"))) device.executeShellCommand("settings put global animator_duration_scale $animationScale")
            else device.executeShellCommand("settings put global animator_duration_scale 0")
        }
    }
    private fun await(message: String, predicate: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < end) { if (predicate()) return; SystemClock.sleep(40) }
        assertTrue(message, predicate())
    }
}
