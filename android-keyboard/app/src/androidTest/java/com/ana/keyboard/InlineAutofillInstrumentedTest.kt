package com.ana.keyboard

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InlineAutofillInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun supported() = UiVersions.newStylesBuilder().addStyle(InlineSuggestionUi.newStyleBuilder().build()).build()
    @Before fun setup() { KeyboardPrefs.setInlineAutofillEnabled(context, true) }

    @Test fun requestAdvertisesV1AndFallbackIsAvailableForUnsupportedRenderers() {
        instrumentation.runOnMainSync {
            val host = InlineAutofillController(context)
            val request = host.request(supported())!!
            assertEquals(3, request.maxSuggestionCount)
            assertTrue(UiVersions.INLINE_UI_VERSION_1 in UiVersions.getVersions(request.inlinePresentationSpecs.first().style))
            assertTrue(request.inlinePresentationSpecs.first().minSize.height > 0)
            assertNull(host.request(Bundle.EMPTY))
            assertFalse(host.receiveItems(emptyList()))
        }
    }

    @Test fun lateProviderViewsAreIgnoredAfterFieldChanges() {
        instrumentation.runOnMainSync {
            val controller = InlineAutofillController(context)
            val row = LinearLayout(context)
            var visible = false
            controller.bind(row) { visible = it }
            controller.request(supported())
            var response: ((View?) -> Unit)? = null
            val delayed = object : InlineAutofillController.Item {
                override val key = Any()
                override fun inflate(callback: (View?) -> Unit) { response = callback }
            }
            assertTrue(controller.receiveItems(listOf(delayed)))
            controller.newSession()
            response!!(TextView(context).apply { text = "Old field suggestion" })
            assertEquals(0, row.childCount)
            assertFalse(visible)
        }
    }

    @Test fun providerViewsAreReusedAcrossHostRebuildAndEmptyResponseRestoresLocalStrip() {
        instrumentation.runOnMainSync {
            val controller = InlineAutofillController(context)
            var inflated = 0; var visible = false
            val row = LinearLayout(context)
            controller.bind(row) { visible = it }
            controller.request(supported())
            val item = object : InlineAutofillController.Item {
                override val key = Any()
                override fun inflate(callback: (View?) -> Unit) { inflated++; callback(TextView(context)) }
            }
            controller.receiveItems(listOf(item))
            assertEquals(1, row.childCount); assertTrue(visible)
            val rebuilt = LinearLayout(context)
            controller.bind(rebuilt) { visible = it }
            assertEquals(1, rebuilt.childCount); assertEquals(1, inflated)
            controller.receiveItems(emptyList())
            assertEquals(0, rebuilt.childCount); assertFalse(visible)
            controller.receiveItems(listOf(item))
            assertEquals(1, rebuilt.childCount); assertTrue(visible)
            assertEquals(1, inflated)
        }
    }
}
