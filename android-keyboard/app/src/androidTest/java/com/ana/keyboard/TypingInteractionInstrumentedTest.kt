package com.ana.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TypingInteractionInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val density get() = context.resources.displayMetrics.density

    private class Harness(val view: AnaKeyboardView, val canvas: Canvas) {
        val keys = mutableListOf<String>()
        val glides = mutableListOf<AnaKeyboardView.GlideTrace>()
        @Suppress("UNCHECKED_CAST") fun center(code: String): Pair<Float, Float> {
            val field = AnaKeyboardView::class.java.getDeclaredField("placed").apply { isAccessible = true }
            val key = (field.get(view) as List<AnaKeyboardView.PlacedKey>).first { it.key.code == code }
            return key.rect.centerX() to key.rect.centerY()
        }
        private var downTime = 0L
        fun event(time: Long, action: Int, vararg pointers: Pair<Int, Pair<Float, Float>>) {
            val properties = pointers.map { (id, _) -> MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
            val coordinates = pointers.map { (_, point) -> MotionEvent.PointerCoords().apply { x = point.first; y = point.second; pressure = 1f; size = 1f } }.toTypedArray()
            if (action == MotionEvent.ACTION_DOWN) downTime = time
            val event = MotionEvent.obtain(downTime, time, action, pointers.size, properties, coordinates,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            view.onTouchEvent(event)
            event.recycle()
        }
    }

    private fun harness(swipe: Boolean = false): Harness {
        KeyboardPrefs.setGlideTypingEnabled(context, swipe)
        val view = AnaKeyboardView(context)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1080, 720)
        val canvas = Canvas(Bitmap.createBitmap(1080, 720, Bitmap.Config.ARGB_8888))
        view.draw(canvas)
        val harness = Harness(view, canvas)
        view.listener = object : AnaKeyboardView.Listener {
            override fun onKey(code: String) { harness.keys.add(code) }
            override fun onGlide(trace: AnaKeyboardView.GlideTrace) { harness.glides.add(trace) }
            override fun onPressFeedback(view: View) {}
        }
        return harness
    }

    @Test fun reusedFingerIdsAndReverseReleaseOrderPreserveEveryTap() {
        instrumentation.runOnMainSync {
            val h = harness(swipe = true)
            val a = h.center("a"); val b = h.center("b"); val c = h.center("c")
            var t = SystemClock.uptimeMillis()
            repeat(50) {
                h.event(t, MotionEvent.ACTION_DOWN, 0 to a)
                h.event(t + 10, MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), 0 to a, 1 to b)
                h.event(t + 20, MotionEvent.ACTION_POINTER_UP or (1 shl 8), 0 to a, 1 to b)
                h.event(t + 25, MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), 0 to a, 1 to c)
                h.event(t + 35, MotionEvent.ACTION_POINTER_UP or (1 shl 8), 0 to a, 1 to c)
                h.event(t + 40, MotionEvent.ACTION_UP, 0 to a)
                t += 50
            }
            assertEquals("abc".repeat(50), h.keys.joinToString(""))
            assertTrue(h.glides.isEmpty())
            KeyboardPrefs.setGlideTypingEnabled(context, false)
        }
    }

    @Test fun glideKeepsTheWholePathAndDisabledModeRemainsTapTyping() {
        instrumentation.runOnMainSync {
            for (enabled in listOf(false, true)) {
                val h = harness(enabled)
                val t = SystemClock.uptimeMillis()
                val points = listOf("h", "e", "l", "o").map(h::center)
                h.event(t, MotionEvent.ACTION_DOWN, 0 to points.first())
                points.drop(1).forEachIndexed { index, point -> h.event(t + (index + 1) * 90, MotionEvent.ACTION_MOVE, 0 to point) }
                h.event(t + 300, MotionEvent.ACTION_UP, 0 to points.last())
                if (enabled) {
                    assertEquals(1, h.glides.size)
                    assertTrue(h.keys.isEmpty())
                    val trace = h.glides.single()
                    assertEquals(points.first().first / 1080, trace.points.first().x, 0.0001f)
                    assertEquals(points.last().first / 1080, trace.points.last().x, 0.0001f)
                    assertTrue(trace.points.size >= 4)
                } else {
                    assertTrue(h.glides.isEmpty())
                    assertEquals(listOf("h"), h.keys)
                }
            }
            KeyboardPrefs.setGlideTypingEnabled(context, false)
        }
    }

    @Test fun bottomEdgeTapsKeepTheirKeysDuringFastTyping() {
        instrumentation.runOnMainSync {
            val h = harness()
            val bottom = h.view.height - 1f
            val space = h.center("SPACE").first to bottom
            val enter = h.center("ENTER").first to bottom
            val time = SystemClock.uptimeMillis()
            repeat(12) { i ->
                val t = time + i * 40L
                val point = if (i % 2 == 0) space else enter
                h.event(t, MotionEvent.ACTION_DOWN, 0 to point)
                h.event(t + 20, MotionEvent.ACTION_UP, 0 to point)
            }
            assertEquals(List(12) { if (it % 2 == 0) "SPACE" else "ENTER" }, h.keys)
        }
    }

    @Test fun spaceScrubbingMovesTheCursorWithoutInsertingSpace() {
        instrumentation.runOnMainSync {
            val h = harness()
            val origin = h.center("SPACE"); val t = SystemClock.uptimeMillis()
            h.event(t, MotionEvent.ACTION_DOWN, 0 to origin)
            h.event(t + 190, MotionEvent.ACTION_MOVE, 0 to (origin.first + 20 * density to origin.second))
            h.event(t + 230, MotionEvent.ACTION_MOVE, 0 to (origin.first + 65 * density to origin.second))
            h.event(t + 250, MotionEvent.ACTION_UP, 0 to (origin.first + 65 * density to origin.second))
            assertTrue(h.keys.size >= 2)
            assertTrue(h.keys.all { it == "CURSOR_RIGHT" })
        }
    }

    @Test fun backspaceDragPreviewsRealEditorSelectionAndCommitsOnlyOnRelease() {
        instrumentation.runOnMainSync {
            for (cancel in listOf(false, true)) {
                val h = harness()
                val editor = EditText(context).apply { setText("Hello world"); setSelection(text.length) }
                val connection = editor.onCreateInputConnection(EditorInfo())!!
                var deletion: WordDeleteController? = null
                h.view.listener = object : AnaKeyboardView.Listener {
                    override fun onKey(code: String) { fail("Gesture must not emit ordinary Backspace") }
                    override fun onGlide(trace: AnaKeyboardView.GlideTrace) { fail("Delete must not become glide") }
                    override fun onPressFeedback(view: View) {}
                    override fun onDeleteGestureStart(): Boolean { deletion = WordDeleteController.begin(connection); return deletion != null }
                    override fun onDeleteGestureSelection(words: Int) { deletion?.selectWords(words) }
                    override fun onDeleteGestureFinish(commit: Boolean) { deletion?.finish(commit); deletion = null }
                }
                val origin = h.center("BACKSPACE"); val end = origin.first - 25 * density to origin.second
                val t = SystemClock.uptimeMillis()
                h.event(t, MotionEvent.ACTION_DOWN, 0 to origin)
                h.event(t + 100, MotionEvent.ACTION_MOVE, 0 to end)
                assertEquals("Hello world", editor.text.toString())
                assertEquals("world", connection.getSelectedText(0).toString())
                h.event(t + 120, if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, 0 to end)
                assertEquals(if (cancel) "Hello world" else "Hello ", editor.text.toString())
                assertEquals(editor.selectionStart, editor.selectionEnd)
            }
        }
    }

    @Test fun recordsDispatchAndSoftwareDrawLatencyWithoutDroppedCharacters() {
        instrumentation.runOnMainSync {
            val h = harness()
            val point = h.center("a")
            val timings = mutableListOf<Double>()
            var time = SystemClock.uptimeMillis()
            repeat(180) { index ->
                val start = System.nanoTime()
                h.event(time, MotionEvent.ACTION_DOWN, 0 to point)
                h.event(time + 15, MotionEvent.ACTION_UP, 0 to point)
                h.view.draw(h.canvas)
                if (index >= 30) timings += (System.nanoTime() - start) / 1_000_000.0
                time += 25
            }
            assertEquals("a".repeat(180), h.keys.joinToString(""))
            val sorted = timings.sorted()
            val median = sorted[sorted.size / 2]
            val p95 = sorted[(sorted.size * 0.95).toInt()]
            Log.i("AnaTypingBenchmark", "dispatch_and_software_draw_ms median=$median p95=$p95 samples=${sorted.size}; emulator CPU metric, not physical touch-to-screen latency")
            assertTrue("Typing dispatch/draw stalled: p95=$p95 ms", p95 < 100.0)
        }
    }
}
