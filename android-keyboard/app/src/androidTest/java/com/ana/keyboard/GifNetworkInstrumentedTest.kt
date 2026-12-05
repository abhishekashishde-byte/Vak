package com.ana.keyboard

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Actual provider calls: a working parser mock alone cannot establish working GIF search. */
@RunWith(AndroidJUnit4::class)
class GifNetworkInstrumentedTest {
    @Test fun liveTrendingSearchAndValidatedDownload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val start = System.currentTimeMillis()
        val trending = GifRepository.fetch("", KeyboardPrefs.baseUrl(context))
        assertTrue("Live GIF trending returned no results", trending.isNotEmpty())
        val results = GifRepository.fetch("happy", KeyboardPrefs.baseUrl(context))
        assertTrue("Live GIF search returned no results", results.isNotEmpty())
        val bytes = GifNetwork.bytes(results.first().shareUrl, GifCache.MAX_BYTES)
        val uri = GifCache.put(context, bytes)
        assertArrayEquals(bytes, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        Log.i("AnaGifValidation", "trending=${trending.size}, search=${results.size}, bytes=${bytes.size}, elapsedMs=${System.currentTimeMillis()-start}")
    }
}
