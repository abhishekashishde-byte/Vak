package com.ana.keyboard

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import java.util.concurrent.Executors
import kotlin.math.max

/** Animated media lives below the keyboard, so each frame does not redraw/redecode key geometry. */
class KeyboardBackdropView(context: Context) : FrameLayout(context), TextureView.SurfaceTextureListener {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val texture = TextureView(context).apply { isOpaque = false; surfaceTextureListener = this@KeyboardBackdropView; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private var worker = Executors.newSingleThreadExecutor()
    private var reference = ""
    private var generation = 0
    private var drawable: Drawable? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var allowed = true
    private var aggregateVisible = false
    private var prepared = false
    private var videoWidth = 0
    private var videoHeight = 0
    private var powerReceiverRegistered = false
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { updatePlayback() }
    }
    @Volatile var mediaPresent: Boolean = false; private set
    @Volatile var playing: Boolean = false; private set
    var failure: String? = null; private set
    var onMediaChanged: ((Boolean) -> Unit)? = null

    init {
        // These views never consume a key tap or become an input target.
        isClickable = false; isFocusable = false
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
    fun refresh() {
        val value = KeyboardPrefs.backgroundUri(context)
        if (value == reference && mediaPresent) { updatePlayback(); return }
        reference = value; generation++
        val token = generation
        stopPlayer(); (drawable as? AnimatedImageDrawable)?.stop()
        drawable = null; image.setImageDrawable(null); texture.visibility = View.GONE
        mediaPresent = false; playing = false; failure = null; onMediaChanged?.invoke(false)
        if (value.isBlank() || worker.isShutdown) return
        worker.execute {
            var decoded: Drawable? = null
            var error: String? = null
            try {
                val file = KeyboardMediaStore.localFile(context, value)
                if (KeyboardMediaStore.kind(value) == "video") {
                    require(file != null)
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(file.absolutePath)
                        val poster = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1200, 700)
                        if (poster != null) decoded = BitmapDrawable(resources, poster)
                    } finally { retriever.release() }
                } else {
                    val source = if (file != null) ImageDecoder.createSource(file) else {
                        val uri = Uri.parse(value)
                        require(uri.scheme == "content")
                        ImageDecoder.createSource(context.contentResolver, uri)
                    }
                    decoded = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                        val w = info.size.width; val h = info.size.height
                        require(w in 1..4096 && h in 1..4096 && w.toLong() * h <= 16_000_000)
                        val scale = minOf(1f, 1200f / w, 700f / h)
                        decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }
            } catch (_: Exception) { error = "Background is unavailable or unsupported; the normal theme is used." }
            val result = decoded
            post {
                if (token != generation || !isAttachedToWindow) { (result as? AnimatedImageDrawable)?.stop(); return@post }
                drawable = result; failure = error
                (drawable as? AnimatedImageDrawable)?.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                image.setImageDrawable(drawable)
                mediaPresent = drawable != null
                onMediaChanged?.invoke(mediaPresent)
                texture.visibility = if (KeyboardMediaStore.kind(reference) == "video" && mediaPresent) View.VISIBLE else View.GONE
                updatePlayback()
            }
        }
    }
    fun setPlaybackAllowed(value: Boolean) { allowed = value; updatePlayback() }
    private fun playbackEligible(): Boolean = allowed && aggregateVisible && isShown &&
        KeyboardPrefs.animateBackground(context) && (context.getSystemService(Context.POWER_SERVICE) as PowerManager).let { it.isInteractive && !it.isPowerSaveMode } &&
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

    private fun updatePlayback() {
        val animate = playbackEligible()
        (drawable as? AnimatedImageDrawable)?.let { if (animate) it.start() else it.stop() }
        playing = animate && (drawable as? AnimatedImageDrawable)?.isRunning == true
        if (KeyboardMediaStore.kind(reference) == "video") {
            if (!animate) stopPlayer()
            else if (player == null && texture.isAvailable && mediaPresent && failure == null) startVideo()
        }
    }
    private fun startVideo() {
        val file = KeyboardMediaStore.localFile(context, reference) ?: return
        val surfaceTexture = texture.surfaceTexture ?: return
        val next = MediaPlayer()
        player = next; prepared = false
        try {
            surface = Surface(surfaceTexture)
            next.setSurface(surface)
            next.setVolume(0f, 0f)
            next.isLooping = true
            next.setOnVideoSizeChangedListener { owner, w, h ->
                if (owner === player) { videoWidth = w; videoHeight = h; cropVideo() }
            }
            next.setOnPreparedListener { owner ->
                if (owner === player && playbackEligible()) {
                    prepared = true; image.visibility = View.GONE
                    owner.start(); playing = true
                }
            }
            next.setOnErrorListener { owner, _, _ ->
                if (owner === player) { failure = "Video decoder failed; using its still preview."; stopPlayer() }
                true
            }
            next.setDataSource(file.absolutePath)
            next.prepareAsync()
        } catch (_: Exception) { failure = "Video playback unavailable; using its still preview."; stopPlayer() }
    }
    private fun stopPlayer() {
        val old = player; player = null; prepared = false; playing = false
        try { old?.release() } catch (_: Exception) {}
        surface?.release(); surface = null
        image.visibility = View.VISIBLE
    }
    private fun cropVideo() {
        if (videoWidth <= 0 || videoHeight <= 0 || texture.width <= 0 || texture.height <= 0) return
        val scale = max(texture.width.toFloat() / videoWidth, texture.height.toFloat() / videoHeight)
        texture.setTransform(Matrix().apply { setScale(videoWidth * scale / texture.width, videoHeight * scale / texture.height, texture.width / 2f, texture.height / 2f) })
    }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); aggregateVisible = isVisible; updatePlayback() }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (worker.isShutdown) worker = Executors.newSingleThreadExecutor()
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) }
        if (android.os.Build.VERSION.SDK_INT >= 33) context.registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(powerReceiver, filter)
        powerReceiverRegistered = true
        refresh()
    }
    override fun onDetachedFromWindow() {
        generation++; reference = ""; (drawable as? AnimatedImageDrawable)?.stop()
        drawable = null; image.setImageDrawable(null); mediaPresent = false
        worker.shutdownNow()
        if (powerReceiverRegistered) { context.unregisterReceiver(powerReceiver); powerReceiverRegistered = false }
        stopPlayer(); super.onDetachedFromWindow()
    }
    fun dispose() { generation++; (drawable as? AnimatedImageDrawable)?.stop(); stopPlayer(); worker.shutdownNow() }
    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) { cropVideo(); updatePlayback() }
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = cropVideo()
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { stopPlayer(); return true }
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
