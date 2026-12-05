package com.ana.keyboard

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Executors

class GifPickerActivity : Activity() {

    private val io = Executors.newFixedThreadPool(4)
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var search: EditText
    private var requestId = 0

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(22, 22, 24)
        window.navigationBarColor = Color.rgb(18, 18, 20)
        if (KeyboardPrivacySession.protectedInput || KeyboardPrefs.incognitoEnabled(this)) { finish(); return }
        setContentView(buildUi())
        loadGifs("")
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(24, 24, 26))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        root.addView(TextView(this).apply {
            text = "GIFs • online"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        root.addView(TextView(this).apply {
            text = "Searches and previews use the Ana server / KLIPY. Tapping a GIF downloads it before insertion. From phone uses the local picker."
            textSize = 12f; setTextColor(Color.LTGRAY)
        })
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        search = EditText(this).apply {
            hint = "Search KLIPY"
            setHintTextColor(Color.rgb(155, 155, 160))
            setTextColor(Color.WHITE)
            setSingleLine(true)
            textSize = 16f
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setBackgroundColor(Color.rgb(48, 48, 52))
            setPadding(dp(14), 0, dp(14), 0)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) { runSearch(); true } else false
            }
        }
        searchRow.addView(search, LinearLayout.LayoutParams(0, dp(48), 1f))
        searchRow.addView(Button(this).apply {
            text = "Search"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(58, 58, 62))
            setOnClickListener { runSearch() }
        }, LinearLayout.LayoutParams(dp(92), dp(48)).apply { marginStart = dp(8) })
        root.addView(searchRow)

        val stateRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        status = TextView(this).apply {
            text = "Trending GIFs"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER_VERTICAL
        }
        progress = ProgressBar(this).apply { visibility = View.GONE }
        stateRow.addView(status, LinearLayout.LayoutParams(0, dp(42), 1f))
        stateRow.addView(progress, LinearLayout.LayoutParams(dp(30), dp(30)))
        root.addView(stateRow)

        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(2), 0, dp(6)) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(results, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        footer.addView(Button(this).apply {
            text = "From phone"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(48, 48, 52))
            setOnClickListener { openPhoneGif() }
        }, LinearLayout.LayoutParams(dp(118), dp(44)))
        footer.addView(TextView(this).apply {
            text = "Powered by KLIPY"
            textSize = 12f
            setTextColor(Color.rgb(190, 190, 195))
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(footer)
        return root
    }

    private fun runSearch() = loadGifs(search.text.toString().trim().take(80))

    private fun loadGifs(query: String) {
        if (KeyboardPrefs.incognitoEnabled(this)) { status.text = "Online GIFs are paused in Incognito"; return }
        val thisRequest = ++requestId
        progress.visibility = View.VISIBLE
        status.text = "Loading…"
        results.removeAllViews()
        io.execute {
            try {
                val items = GifRepository.fetch(query, KeyboardPrefs.baseUrl(this))
                runOnUiThread {
                    if (thisRequest != requestId || (isFinishing || isDestroyed)) return@runOnUiThread
                    progress.visibility = View.GONE
                    status.text = if (items.isEmpty()) "No GIFs found" else if (query.isBlank()) "Trending GIFs" else "Results for “$query”"
                    render(items)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (thisRequest != requestId || (isFinishing || isDestroyed)) return@runOnUiThread
                    progress.visibility = View.GONE
                    val detail = error.message?.take(90).orEmpty()
                    status.text = if (detail.isBlank()) "GIF search unavailable — choose one from your phone" else "GIF search unavailable: $detail"
                }
            }
        }
    }

    private fun render(items: List<GifItem>) {
        results.removeAllViews()
        items.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            pair.forEach { item ->
                row.addView(gifTile(item), LinearLayout.LayoutParams(0, dp(132), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, dp(132), 1f))
            results.addView(row)
        }
    }

    private fun gifTile(item: GifItem): ImageView = ImageView(this).apply {
        setBackgroundColor(Color.rgb(42, 42, 45))
        scaleType = ImageView.ScaleType.CENTER_CROP
        contentDescription = item.title
        setOnClickListener { chooseOnlineGif(item.shareUrl) }
        loadPreview(this, item.previewUrl)
    }

    private fun loadPreview(view: ImageView, url: String) {
        val generation = requestId
        io.execute {
            try {
                if (KeyboardPrefs.incognitoEnabled(this)) return@execute
                val bytes = GifNetwork.bytes(url, 4 * 1024 * 1024)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 4096 || bounds.outHeight > 4096) return@execute
                val options = BitmapFactory.Options().apply {
                    var sample = 1
                    while (bounds.outWidth / sample > 600 || bounds.outHeight / sample > 600) sample *= 2
                    inSampleSize = sample
                }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@execute
                runOnUiThread { if (!isFinishing && !isDestroyed && generation == requestId) view.setImageBitmap(bitmap) else bitmap.recycle() }
            } catch (_: Exception) { }
        }
    }

    private fun chooseOnlineGif(remoteUrl: String) {
        if (KeyboardPrefs.incognitoEnabled(this)) return
        status.text = "Downloading GIF…"; progress.visibility = View.VISIBLE
        io.execute {
            try {
                val bytes = GifNetwork.bytes(remoteUrl, GifCache.MAX_BYTES)
                if (KeyboardPrefs.incognitoEnabled(this) || (isFinishing || isDestroyed)) return@execute
                val uri = GifCache.put(this, bytes)
                runOnUiThread {
                    if (isFinishing || isDestroyed || KeyboardPrefs.incognitoEnabled(this)) return@runOnUiThread
                    if (!KeyboardPrefs.incognitoEnabled(this) && uri.scheme == "content" && contentResolver.getType(uri) == "image/gif") KeyboardPrefs.setPendingGifUri(this, uri.toString()); finish()
                }
            } catch (_: Exception) {
                runOnUiThread { if (!(isFinishing || isDestroyed)) { progress.visibility = View.GONE; status.text = "Could not download GIF (maximum 12 MB). Try another or From phone." } }
            }
        }
    }

    private fun openPhoneGif() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/gif"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_GIF)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_GIF && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                if (!KeyboardPrefs.incognitoEnabled(this) && uri.scheme == "content" && contentResolver.getType(uri) == "image/gif") KeyboardPrefs.setPendingGifUri(this, uri.toString())
            }
            finish()
        }
    }

    override fun onDestroy() { requestId++; io.shutdownNow(); super.onDestroy() }

    companion object {
        private const val REQUEST_GIF = 71
    }
}
