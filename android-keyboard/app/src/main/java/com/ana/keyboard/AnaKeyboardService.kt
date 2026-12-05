package com.ana.keyboard

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.inputmethodservice.InputMethodService
import java.util.concurrent.Executors

class AnaKeyboardService : InputMethodService(), AnaKeyboardView.Listener {
    private lateinit var keyboard: AnaKeyboardView
    private lateinit var entitySession: EntityInputSession
    private var pendingEntitySave: EntityPolicy.Candidate? = null
    private var inlineAutofill: InlineAutofillController? = null
    private lateinit var emojiPanel: EmojiPanelView
    private lateinit var editingPanel: EditingPanelView
    private val editorActions = EditorActions { currentInputConnection }
    private var clipboardActive = false
    private lateinit var clipboardPanel: ClipboardPanelView
    private lateinit var translationPicker: TranslationLanguagePickerView
    private lateinit var inputLanguagePicker: InputLanguagePickerView
    private lateinit var contentHost: FrameLayout
    private lateinit var bottomSpacer: View
    private lateinit var status: TextView
    private lateinit var targetButton: Button
    private lateinit var suggestionEngine: LocalSuggestionEngine
    private lateinit var correctionPreview: LinearLayout
    private lateinit var correctionPreviewText: TextView

    private var voiceButton: ImageButton? = null
    private lateinit var keyboardBackdrop: KeyboardBackdropView
    private var builtToolbarConfig = ""
    private fun toolbarConfig(): String = listOf(
        KeyboardPrefs.toolbarEnabled(this), KeyboardPrefs.voiceTypingEnabled(this),
        KeyboardPrefs.toolbarActions(this).sorted().joinToString(","), KeyboardPrefs.theme(this)
    ).joinToString("|")
    private var appAiButton: Button? = null
    private val aiButtons = mutableListOf<Button>()
    private var localWriter: LocalWriterClient? = null
    private var localWriterButton: Button? = null
    private var localWriterEpoch = 0L
    private data class LocalProposal(val target: LocalWritingTarget, val text: String)
    private var localProposal: LocalProposal? = null
    private val suggestionButtons = mutableListOf<TextView>()
    private val suggestionEntries = MutableList<SuggestionEntry?>(3) { null }

    private val executor = Executors.newSingleThreadExecutor()
    private val smartSentenceExecutor = Executors.newSingleThreadExecutor()
    private val feedbackExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val vibrator by lazy { getSystemService(Context.VIBRATOR_SERVICE) as Vibrator }
    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val clipboardManager by lazy { getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    private val clipboardSession by lazy {
        ClipboardSession(this, mainHandler, { ClipboardSession.read(clipboardManager) },
            { ClipboardSession.clearMatching(clipboardManager, it) }, {
                syncQuickClipboard()
                if (::clipboardPanel.isInitialized && clipboardPanel.visibility == View.VISIBLE) clipboardPanel.setItems(KeyboardPrefs.clipboardItems(this))
                requestSuggestionsSoon()
            })
    }
    private var quickClipboardText = ""
    private var quickClipboardImageUri = ""
    private var quickClipboardImageMime = ""
    private val cloudActivityChanged: () -> Unit = {
        mainHandler.post { if (::status.isInitialized) status.text = defaultStatus() }
    }
    private val privateStorageChanged: () -> Unit = {
        mainHandler.post {
            ClipboardSession.cleanupPersistedOtp(this, clipboardManager)
            if (::keyboard.isInitialized) {
                refreshQuickClipboard()
                refreshTypingCache()
                suggestionEngine.refreshUserData()
                updateAiAvailability()
                requestSuggestionsSoon()
            }
        }
    }
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        mainHandler.post {
            if (!clipboardActive) return@post
            refreshQuickClipboard()
            if (::clipboardPanel.isInitialized && clipboardPanel.visibility == View.VISIBLE) clipboardPanel.setItems(KeyboardPrefs.clipboardItems(this))
            requestSuggestionsSoon()
        }
    }

    private var capsLock = false
    private var lastShiftTap = 0L
    private var lastSpaceTap = 0L
    private var lastSuggestedWord = ""
    private var bestCorrection: String? = null
    private var lastLooksLikeTypo = false

    private var pendingGlide: String? = null
    private var pendingGlideCapitalized = false
    private var pendingGlideToken = 0
    private var pendingDelimitedWord: String? = null
    private var lastAutoCorrection: AutoCorrectionRecord? = null
    private var lastSentenceCorrection: SentenceCorrectionRecord? = null
    private var pendingSentenceProposal: SentenceProposal? = null
    private var pendingReplyProposal: ReplyProposal? = null
    private var smartSentenceToken = 0
    private var lastSmartSentenceChecked = ""
    @Volatile private var smartSentenceInFlight = false
    @Volatile private var explicitAiActionInFlight = false
    private var shortcutCache: Map<String, String> = emptyMap()

    // Cached once per input session so physical key taps never need to query
    // SharedPreferences or rebuild dictionaries on the hot path.
    private var cachedWordSuggestionsEnabled = true
    private var cachedSmartSentenceEnabled = false
    private var cachedAutoCorrectionEnabled = true
    private var cachedDoubleSpacePeriodEnabled = true
    private var cachedAutoSpacePunctuation = true
    private var cachedAutoSpaceSuggestion = true
    private var cachedHapticEnabled = true
    private var cachedHapticStrengthMs = 6
    private var cachedSoundEnabled = true
    private var cachedInputBadge = "EN"
    private var cachedTypingBadges = emptyList<String>()
    private var wordDelete: WordDeleteController? = null
    private var cachedPersonalWords: Set<String> = emptySet()
    private var cachedLearnedCorrections: Map<String, String> = emptyMap()
    private var cachedKnownPrefixes: Set<String> = emptySet()
    private val composingBuffer = ComposingWordBuffer()
    private var spatialWordDecoder = SpatialWordDecoder(CoreLexicon.decodingWords("EN"))
    private var spatialTapCount = 0
    private var forwardingSpatialTap = false
    private fun resetSpatialWord() {
        spatialWordDecoder.reset()
        spatialTapCount = 0
    }
    private fun spatialWordCorrection(raw: String): String? {
        if (!cachedAutoCorrectionEnabled || isSensitiveField() ||
            KeyboardPrefs.incognitoEnabled(this) || isEmailField() ||
            raw.length < 4 || raw.firstOrNull()?.isUpperCase() == true ||
            raw.lowercase() in cachedPersonalWords || spatialTapCount != raw.length) return null
        val best = spatialWordDecoder.completedWords(2)
        val top = best.firstOrNull() ?: return null
        if (top.text == raw.lowercase() || top.text.length != raw.length) return null
        if (top.text.zip(raw.lowercase()).count { it.first != it.second } != 1) return null
        if (best.size > 1 && top.score - best[1].score < 0.55) return null
        return top.text
    }

    private var localCompositionActive = false
    private var typingIdleSawLetter = false
    private var typingIdleSawPunctuation = false

    private var voiceController: VoiceRecognitionController? = null
    private var voiceListening = false
    private var voiceFinalizing = false
    @Volatile private var voiceEpoch = 0L
    private var voiceEditorEpoch = 0L
    private var voiceTarget: VoiceEditorTarget? = null
    private enum class VoiceMode { DICTATE, EDIT_COMMAND }
    private var voiceMode = VoiceMode.DICTATE
    private var voiceEditSource: ActionText? = null

    private enum class SuggestionKind { WORD, NEXT_WORD, IMAGE, EMOJI, CLIPBOARD, ENTITY, SAVE_ENTITY }
    private data class SuggestionEntry(
        val label: String,
        val value: String,
        val kind: SuggestionKind,
        val mimeType: String = "",
        val entityCategory: String = ""
    )

    private data class AutoCorrectionRecord(val original: String, val corrected: String)
    private data class SentenceCorrectionRecord(val original: String, val corrected: String, val trailing: String)
    private data class SentenceCandidate(val text: String, val suffix: String, val trailing: String)
    private data class SentenceProposal(
        val original: String,
        val corrected: String,
        val suffix: String,
        val trailing: String,
        val connection: InputConnection
    )
    private data class ReplyRequestSource(
        val message: String,
        val instruction: String,
        val editorText: String,
        val selected: Boolean,
        val insertOnly: Boolean
    )
    private data class ReplyProposal(
        val reply: String,
        val editorText: String,
        val selected: Boolean,
        val insertOnly: Boolean,
        val connection: InputConnection,
        val shieldedCount: Int
    )

    private val smartSentenceRunnable = Runnable { runSmartSentenceCorrection() }

    private val typingIdleRunnable = Runnable {
        val sawLetter = typingIdleSawLetter
        val sawPunctuation = typingIdleSawPunctuation
        typingIdleSawLetter = false
        typingIdleSawPunctuation = false

        if (!isSensitiveField() && !KeyboardPrefs.incognitoEnabled(this)) {
            showTypedWordCandidate()
            requestSuggestionsSoon()
        } else {
            clearSuggestions()
        }
        if (sawLetter || sawPunctuation) scheduleSmartSentenceCorrection()
    }

    private val glideFallbackRunnable = Runnable {
        val raw = pendingGlide ?: return@Runnable
        val fallback = CoreLexicon.decodeGlide(raw, KeyboardPrefs.inputBadge(this))
        if (!fallback.isNullOrBlank()) commitGlide(fallback)
        else {
            pendingGlide = null
            pendingGlideCapitalized = false
            showStatus("Swipe not recognized")
        }
    }

    private val suggestionRunnable = Runnable {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) {
            showEntries(listOfNotNull(clipboardQuickEntry()))
            return@Runnable
        }
        if (showEntitySuggestions()) return@Runnable
        if (!cachedWordSuggestionsEnabled) {
            showEntries(listOfNotNull(clipboardQuickEntry()))
            return@Runnable
        }

        val word = currentWord()
        suggestionEngine.setLanguage(cachedInputBadge)
        if (!word.isNullOrBlank()) {
            // When the current word is complete and familiar, show next-word
            // choices immediately; users should not need to type a space first.
            val history = currentInputConnection?.getTextBeforeCursor(220, 0)?.toString().orEmpty()
            if (CoreLexicon.nextWordsContext(history, cachedInputBadge).isNotEmpty()) {
                suggestionEngine.requestNext(word, history)
            } else {
                suggestionEngine.request(word, history)
            }
            return@Runnable
        }
        val previous = lastCompletedWord()
        if (!previous.isNullOrBlank()) suggestionEngine.requestNext(previous, currentInputConnection?.getTextBeforeCursor(220, 0)?.toString().orEmpty())
        else showEntries(listOfNotNull(clipboardQuickEntry()))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun refreshTypingCache() {
        cachedWordSuggestionsEnabled = KeyboardPrefs.wordSuggestionsEnabled(this)
        cachedSmartSentenceEnabled = KeyboardPrefs.smartSentenceCorrectionEnabled(this)
        cachedAutoCorrectionEnabled = KeyboardPrefs.autoCorrectionEnabled(this)
        cachedDoubleSpacePeriodEnabled = KeyboardPrefs.doubleSpacePeriodEnabled(this)
        cachedAutoSpacePunctuation = KeyboardPrefs.autoSpaceAfterPunctuation(this)
        cachedAutoSpaceSuggestion = KeyboardPrefs.autoSpaceAfterSuggestion(this)
        cachedHapticEnabled = KeyboardPrefs.hapticEnabled(this)
        cachedHapticStrengthMs = KeyboardPrefs.hapticStrengthMs(this)
        cachedSoundEnabled = KeyboardPrefs.soundEnabled(this)
        val previousLanguages = cachedTypingBadges
        cachedInputBadge = KeyboardPrefs.inputBadge(this)
        cachedTypingBadges = KeyboardPrefs.enabledTypingBadges(this)
        if (previousLanguages != cachedTypingBadges) {
            spatialWordDecoder = SpatialWordDecoder(cachedTypingBadges.flatMap { CoreLexicon.decodingWords(it) }.distinct())
            spatialTapCount = 0
        }
        cachedPersonalWords = cachedTypingBadges.flatMap { KeyboardPrefs.personalDictionary(this, it) }
            .map { it.lowercase() }.toSet()
        cachedLearnedCorrections = buildMap {
            cachedTypingBadges.asReversed().forEach { language -> putAll(KeyboardPrefs.learnedCorrections(this@AnaKeyboardService, language)) }
        }
        cachedKnownPrefixes = TouchLanguageRanker.buildPrefixSet(cachedPersonalWords +
            cachedLearnedCorrections.keys + cachedLearnedCorrections.values +
            cachedTypingBadges.flatMap { CoreLexicon.decodingWords(it) })
    }

    private fun scheduleTypingIdleUpdate(letter: Boolean, punctuation: Boolean) {
        typingIdleSawLetter = typingIdleSawLetter || letter
        typingIdleSawPunctuation = typingIdleSawPunctuation || punctuation
        mainHandler.removeCallbacks(typingIdleRunnable)
        // Do not wake suggestion/regex work between fast keystrokes.
        // Wait for a real pause in typing.
        mainHandler.postDelayed(typingIdleRunnable, 180)
    }

    override fun onCreate() {
        super.onCreate()
        entitySession = EntityInputSession(this)
        if (Build.VERSION.SDK_INT >= 30) inlineAutofill = InlineAutofillController(this)
        KeyboardPrefs.preparePrivateStorage(this)
        SecurePreferences.addStateListener(privateStorageChanged)
        CloudActivity.addListener(cloudActivityChanged)
        suggestionEngine = LocalSuggestionEngine(
            this,
            onResult = { word, suggestions, typo -> mainHandler.post { handleSuggestionResult(word, suggestions, typo) } },
            onNextResult = { previous, suggestions -> mainHandler.post { handleNextWordResult(previous, suggestions) } }
        )
        try { clipboardManager.addPrimaryClipChangedListener(clipboardListener) } catch (_: Exception) {}
    }

    override fun onCreateInputView(): View {
        builtToolbarConfig = toolbarConfig()
        aiButtons.clear()
        suggestionButtons.clear()
        voiceButton = null
        appAiButton = null
        localWriterButton = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(keyboardShellColor())
        }

        if (KeyboardPrefs.toolbarEnabled(this)) {
            val toolbarScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
            }
            val toolbar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(5), dp(4), dp(5), dp(3))
            }

            fun show(id: String) = KeyboardPrefs.toolbarActionEnabled(this@AnaKeyboardService, id)
            fun addAi(id: String, label: String, action: AnaApi.Action) {
                if (!show(id)) return
                toolbar.addView(actionButton("Cloud $label") { runAnaAction(action) }.also { aiButtons += it })
            }

            localWriterButton = actionButton("Local") { showLocalWritingMenu() }.also { toolbar.addView(it, 0) }
            targetButton = actionButton("→ ${KeyboardPrefs.targetBadge(this)}") { showTranslationPicker() }
                .also { toolbar.addView(it) }
            addAi("translate", "Translate", AnaApi.Action.TRANSLATE)
            addAi("write", "Write", AnaApi.Action.WRITE)
            if (show("reply")) toolbar.addView(actionButton("Cloud Reply") { runReplyAction() }.also { aiButtons += it })
            addAi("correct", "Correct", AnaApi.Action.FIX)
            addAi("shorter", "Shorter", AnaApi.Action.SHORTER)
            addAi("friendly", "Friendly", AnaApi.Action.FRIENDLY)
            addAi("formal", "Formal", AnaApi.Action.FORMAL)
            addAi("du", "Du", AnaApi.Action.DU)
            addAi("sie", "Sie", AnaApi.Action.SIE)
            toolbar.addView(actionButton("Edit") { showEditingPanel() })
            if (show("clipboard")) toolbar.addView(iconButton(R.drawable.ic_clipboard, "Clipboard") { showClipboardPanel() })
            if (show("undo")) toolbar.addView(actionButton("Undo") { performUndo() })
            if (show("redo")) toolbar.addView(actionButton("Redo") { editorActions.context(android.R.id.redo) })
            if (show("select_all")) toolbar.addView(actionButton("Select all") { performSelectAll() })
            if (show("app_ai")) {
                appAiButton = actionButton(if (isAppAiAllowed()) "Cloud app ✓" else "Cloud off") { toggleCurrentAppAi() }
                    .also { toolbar.addView(it) }
            }
            if (show("private")) {
                toolbar.addView(actionButton(if (KeyboardPrefs.incognitoEnabled(this)) "Private ✓" else "Private") {
                    val enabled = KeyboardPrefs.toggleIncognito(this)
                    if (enabled) {
                        stopVoiceTyping(false)
                        clearSuggestions()
                        hidePanels()
                        keyboard.visibility = View.VISIBLE
                        if (::keyboardBackdrop.isInitialized) keyboardBackdrop.visibility = View.VISIBLE
                    }
                    updateAiAvailability()
                    showStatus(if (enabled) "INCOGNITO • learning, clipboard history and Ana AI are off" else defaultStatus())
                    requestSuggestionsSoon()
                })
            }
            if (KeyboardPrefs.voiceTypingEnabled(this)) {
                if (show("voice_edit")) toolbar.addView(actionButton("Voice edit") { startVoiceEditCommand() }.also { aiButtons += it })
                if (show("voice")) {
                    voiceButton = iconButton(R.drawable.ic_mic, "Voice typing") { toggleVoiceTyping() }.apply {
                        setOnLongClickListener { showVoiceLanguageMenu(this); true }
                    }
                        .also { toolbar.addView(it) }
                }
            }

            toolbarScroll.addView(toolbar)
            root.addView(toolbarScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
        } else {
            targetButton = Button(this).apply { visibility = View.GONE }
        }

        run {
            val suggestionStrip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(1), dp(4), dp(1))
                setBackgroundColor(Color.argb(232, 31, 31, 31))
            }
            repeat(3) { index ->
                val cell = TextView(this).apply {
                    textSize = 16f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setPadding(dp(5), 0, dp(5), 0)
                    contentDescription = "Suggestion ${index + 1}"
                    setOnClickListener { applySuggestionEntry(index) }
                }
                suggestionButtons += cell
                suggestionStrip.addView(cell, LinearLayout.LayoutParams(0, dp(38), 1f))
            }
            val stripFrame = FrameLayout(this)
            stripFrame.addView(suggestionStrip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
            val inlineRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val inlineScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                visibility = View.GONE
                addView(inlineRow)
            }
            stripFrame.addView(inlineScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
            inlineAutofill?.bind(inlineRow) { active ->
                inlineScroll.visibility = if (active) View.VISIBLE else View.GONE
                suggestionStrip.visibility = if (active) View.GONE else View.VISIBLE
            }
            root.addView(stripFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        }

        correctionPreviewText = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.WHITE)
            maxLines = Int.MAX_VALUE
            gravity = Gravity.TOP
            setPadding(dp(10), dp(7), dp(8), dp(9))
        }
        val correctionTextScroller = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(correctionPreviewText, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        correctionPreview = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(3), dp(4), dp(3))
            setBackgroundColor(Color.argb(245, 43, 43, 43))
            visibility = View.GONE
            addView(correctionTextScroller, LinearLayout.LayoutParams(0, dp(112), 1f))
            addView(Button(this@AnaKeyboardService).apply {
                text = "Reject"
                isAllCaps = false
                textSize = 11f
                minWidth = 0
                minimumWidth = 0
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.rgb(72, 72, 72))
                setOnClickListener { rejectActiveProposal() }
            }, LinearLayout.LayoutParams(dp(72), dp(48)).apply { marginEnd = dp(5) })
            addView(Button(this@AnaKeyboardService).apply {
                text = "Accept"
                isAllCaps = false
                textSize = 11f
                minWidth = 0
                minimumWidth = 0
                setTextColor(Color.BLACK)
                backgroundTintList = ColorStateList.valueOf(Color.rgb(230, 181, 65))
                setOnClickListener { applyActiveProposal() }
            }, LinearLayout.LayoutParams(dp(72), dp(48)))
        }
        root.addView(correctionPreview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(118)))

        status = TextView(this).apply {
            text = defaultStatus()
            textSize = 11f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            setBackgroundColor(Color.argb(218, 35, 35, 35))
        }
        root.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)))

        contentHost = FrameLayout(this)
        keyboard = AnaKeyboardView(this).apply { listener = this@AnaKeyboardService }
        emojiPanel = EmojiPanelView(this).apply {
            visibility = View.GONE
            listener = object : EmojiPanelView.Listener {
                override fun onEmoji(emoji: String) {
                    currentInputConnection?.let { connection ->
                        finishLocalComposition(connection)
                        if (connection.commitText(emoji, 1)) KeyboardPrefs.rememberEmoji(this@AnaKeyboardService, emoji)
                    }
                    clearSuggestions()
                }

                override fun onBackspace() { currentInputConnection?.let { finishLocalComposition(it) }; editorActions.backspace() }
                override fun onGifRequested() {
                    if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this@AnaKeyboardService)) { showStatus("Online GIFs are paused in private input"); return }
                    startActivity(Intent(this@AnaKeyboardService, GifPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    showStatus("Search GIFs")
                }

                override fun onBackToLetters() = showLetterKeyboard()
            }
        }
        clipboardPanel = ClipboardPanelView(this).apply {
            visibility = View.GONE
            listener = object : ClipboardPanelView.Listener {
                override fun onPaste(text: String) {
                    if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this@AnaKeyboardService)) return
                    currentInputConnection?.let { connection ->
                        finishLocalComposition(connection)
                        connection.commitText(text, 1)
                    }
                    showLetterKeyboard()
                    requestSuggestionsSoon()
                }

                override fun onBackToLetters() = showLetterKeyboard()

                override fun onClearHistory() {
                    KeyboardPrefs.clearClipboardHistory(this@AnaKeyboardService)
                    refreshQuickClipboard()
                    refreshClipboardPanel()
                    showStatus("Unpinned clipboard history cleared")
                }

                override fun onPickImage() {
                    if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this@AnaKeyboardService)) return
                    startActivity(
                        Intent(this@AnaKeyboardService, PhotoPasteActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    showStatus("Choose a photo or screenshot")
                }

                override fun onTogglePin(text: String) {
                    KeyboardPrefs.toggleClipboardPin(this@AnaKeyboardService, text)
                    refreshClipboardPanel()
                }

                override fun onDelete(text: String) {
                    KeyboardPrefs.deleteClipboardItem(this@AnaKeyboardService, text)
                    refreshQuickClipboard()
                    refreshClipboardPanel()
                    showStatus("Clipboard item deleted")
                }
            }
        }
        translationPicker = TranslationLanguagePickerView(this).apply {
            visibility = View.GONE
            listener = object : TranslationLanguagePickerView.Listener {
                override fun onLanguageSelected(name: String) {
                    KeyboardPrefs.setTarget(this@AnaKeyboardService, name)
                    if (::targetButton.isInitialized) targetButton.text = "→ ${KeyboardPrefs.targetBadge(this@AnaKeyboardService)}"
                    showLetterKeyboard()
                    showStatus("Translate to $name")
                }

                override fun onBackToKeyboard() = showLetterKeyboard()
            }
        }
        inputLanguagePicker = InputLanguagePickerView(this).apply {
            visibility = View.GONE
            listener = object : InputLanguagePickerView.Listener {
                override fun onLanguageSelected(name: String) {
                    KeyboardPrefs.setInputLanguage(this@AnaKeyboardService, name)
                    refreshTypingCache()
                    suggestionEngine.setLanguage(cachedInputBadge)
                    shortcutCache = KeyboardPrefs.textShortcuts(this@AnaKeyboardService)
                    keyboard.refreshPreferences()
                    showLetterKeyboard()
                    showStatus("Typing: $name")
                }

                override fun onBackToKeyboard() = showLetterKeyboard()
            }
        }

        editingPanel = EditingPanelView(this) { handleEditingAction(it) }.apply { visibility = View.GONE }
        contentHost.addView(editingPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (::keyboardBackdrop.isInitialized) keyboardBackdrop.dispose()
        keyboardBackdrop = KeyboardBackdropView(this).apply {
            onMediaChanged = { keyboard.setMediaBehindKeys(it) }
            addView(keyboard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        contentHost.addView(keyboardBackdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentHost.addView(emojiPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentHost.addView(clipboardPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentHost.addView(translationPicker, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentHost.addView(inputLanguagePicker, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(
            contentHost,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(KeyboardSizing.keyboardHeightDp(this)))
        )

        bottomSpacer = View(this).apply { setBackgroundColor(keyboardShellColor()) }
        root.addView(
            bottomSpacer,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(KeyboardSizing.bottomSpacerDp(this)))
        )

        loadBackgroundImage()
        refreshTypingCache()
        suggestionEngine.setLanguage(cachedInputBadge)
        shortcutCache = KeyboardPrefs.textShortcuts(this)
        clearSuggestions()
        updateAiAvailability()
        return root
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        cancelLocalWriting()
        stopVoiceTyping(false)
        voiceEditorEpoch++
        finishEntitySession()
        super.onStartInput(attribute, restarting)
        clipboardActive = false
        clipboardSession.hide()
        editorActions.reset()
        inlineAutofill?.newSession()
        wordDelete = null
        KeyboardPrivacySession.protectedInput = isSensitiveField()
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) pendingEntitySave = null
        if (::entitySession.isInitialized) entitySession.start(attribute, currentInputConnection, isSensitiveField())
        capsLock = false
        lastSpaceTap = 0L
        pendingDelimitedWord = null
        lastAutoCorrection = null
        lastSentenceCorrection = null
        pendingSentenceProposal = null
        pendingReplyProposal = null
        if (::correctionPreview.isInitialized) correctionPreview.visibility = View.GONE
        lastSmartSentenceChecked = ""
        smartSentenceToken++
        mainHandler.removeCallbacks(smartSentenceRunnable)
        cancelPendingGlide()
        clearSuggestions()
        if (::keyboard.isInitialized) {
            keyboard.setSymbols(false)
            updateEnterKeyForEditor(attribute)
            refreshShiftFromEditor()
            updateAiAvailability()
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // Android may reuse an IME view for hours. Apply toolbar/microphone settings on return.
        if (::keyboard.isInitialized && builtToolbarConfig != toolbarConfig()) setInputView(onCreateInputView())
        clipboardActive = true
        KeyboardPrivacySession.protectedInput = isSensitiveField()
        if (!entitySession.boundTo(currentInputConnection)) entitySession.start(info, currentInputConnection, isSensitiveField())
        composingBuffer.clear()
        localCompositionActive = false
        stopVoiceTyping(false)
        if (::keyboard.isInitialized) {
            refreshTypingCache()
            showLetterKeyboard()
            applyKeyboardSizing()
            keyboard.refreshPreferences()
            updateEnterKeyForEditor(info)
            loadBackgroundImage()
            if (::targetButton.isInitialized) targetButton.text = "→ ${KeyboardPrefs.targetBadge(this)}"
            suggestionEngine.setLanguage(cachedInputBadge)
            suggestionEngine.refreshUserData()
            shortcutCache = KeyboardPrefs.textShortcuts(this)
            refreshQuickClipboard()
            if (appAiButton != null) appAiButton?.text = if (isAppAiAllowed()) "Cloud app ✓" else "Cloud off"
            updateAiAvailability()
            requestSuggestionsSoon()
            mainHandler.postDelayed({
            commitPendingGifIfAny()
            commitPendingImageIfAny()
        }, 120)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        cancelLocalWriting()
        stopVoiceTyping(false)
        if (::keyboardBackdrop.isInitialized) keyboardBackdrop.setPlaybackAllowed(false)
        clipboardActive = false
        clipboardSession.hide()
        syncQuickClipboard()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        cancelLocalWriting()
        stopVoiceTyping(false)
        voiceEditorEpoch++
        clipboardActive = false
        clipboardSession.hide()
        syncQuickClipboard()
        finishEntitySession()
        inlineAutofill?.newSession()
        KeyboardPrivacySession.protectedInput = false
        super.onFinishInput()
    }

    private fun finishEntitySession() {
        if (::entitySession.isInitialized) entitySession.finish(isSensitiveField())?.let { pendingEntitySave = it }
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? =
        if (Build.VERSION.SDK_INT >= 30) try { inlineAutofill?.request(uiExtras) } catch (_: Exception) { null } else null

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean =
        if (Build.VERSION.SDK_INT >= 30) try { inlineAutofill?.receive(response.inlineSuggestions) == true } catch (_: Exception) { false } else false

    private fun applyKeyboardSizing() {
        if (::contentHost.isInitialized) {
            contentHost.layoutParams = (contentHost.layoutParams ?: LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(KeyboardSizing.keyboardHeightDp(this))
            )).apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = dp(KeyboardSizing.keyboardHeightDp(this@AnaKeyboardService))
            }
        }
        if (::bottomSpacer.isInitialized) {
            bottomSpacer.layoutParams = (bottomSpacer.layoutParams ?: LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(KeyboardSizing.bottomSpacerDp(this))
            )).apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = dp(KeyboardSizing.bottomSpacerDp(this@AnaKeyboardService))
            }
        }
        if (::keyboard.isInitialized) {
            keyboard.requestLayout()
            keyboard.invalidate()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::keyboard.isInitialized) {
            applyKeyboardSizing()
            keyboard.refreshPreferences()
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        mainHandler.postDelayed({
            commitPendingGifIfAny()
            commitPendingImageIfAny()
        }, 120)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (oldSelStart != newSelStart || oldSelEnd != newSelEnd) requestSuggestionsSoon()
        // If the editor/user moved out of Ana's composing region, do not let the
        // next key replace stale text somewhere else in the document.
        if (!composingBuffer.isEmpty && candidatesStart < 0) {
            composingBuffer.clear()
            localCompositionActive = false
        }
    }

    private fun hidePanels() {
        if (::editingPanel.isInitialized) editingPanel.visibility = View.GONE
        if (::emojiPanel.isInitialized) emojiPanel.visibility = View.GONE
        if (::clipboardPanel.isInitialized) clipboardPanel.visibility = View.GONE
        if (::translationPicker.isInitialized) translationPicker.visibility = View.GONE
        if (::inputLanguagePicker.isInitialized) inputLanguagePicker.visibility = View.GONE
        if (::keyboard.isInitialized) keyboard.visibility = View.GONE
        if (::keyboardBackdrop.isInitialized) keyboardBackdrop.visibility = View.GONE
    }

    private fun showEmojiPanel() {
        stopVoiceTyping(false)
        hidePanels()
        emojiPanel.refresh()
        emojiPanel.visibility = View.VISIBLE
        showStatus("Emoji & GIF")
    }

    private fun showClipboardPanel() {
        if (isSensitiveField()) {
            showStatus("Clipboard is hidden in private fields")
            return
        }
        if (KeyboardPrefs.incognitoEnabled(this)) {
            showStatus("Clipboard history is paused in Incognito mode")
            return
        }
        stopVoiceTyping(false)
        refreshClipboardPanel()
        hidePanels()
        clipboardPanel.visibility = View.VISIBLE
        showStatus("Clipboard")
    }

    private fun showTranslationPicker() {
        if (isSensitiveField()) return
        stopVoiceTyping(false)
        translationPicker.refresh()
        hidePanels()
        translationPicker.visibility = View.VISIBLE
        showStatus("Choose translation language")
    }

    private fun showInputLanguagePicker() {
        stopVoiceTyping(false)
        inputLanguagePicker.refresh()
        hidePanels()
        inputLanguagePicker.visibility = View.VISIBLE
        showStatus("Choose keyboard language")
    }

    private fun refreshClipboardPanel() {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) return
        clipboardPanel.setItems(KeyboardPrefs.clipboardItems(this))
    }

    private fun showEditingPanel() {
        currentInputConnection?.let { finishLocalComposition(it) }
        stopVoiceTyping(false)
        hidePanels()
        editingPanel.setSelecting(editorActions.selecting)
        editingPanel.visibility = View.VISIBLE
        showStatus("Editing • availability depends on the receiving app")
    }

    private fun handleEditingAction(label: String) {
        currentInputConnection?.let { finishLocalComposition(it) }
        when (label) {
            "ABC" -> { showLetterKeyboard(); return }
            "Select" -> { editorActions.selecting = !editorActions.selecting; editingPanel.setSelecting(editorActions.selecting); return }
        }
        val direction = when (label) {
            "Left" -> EditorActions.Direction.LEFT; "Right" -> EditorActions.Direction.RIGHT
            "Up" -> EditorActions.Direction.UP; "Down" -> EditorActions.Direction.DOWN; else -> null
        }
        val sent = if (direction != null) editorActions.move(direction) else {
            val id = when (label) {
                "Select all" -> android.R.id.selectAll; "Cut" -> android.R.id.cut; "Copy" -> android.R.id.copy
                "Paste" -> android.R.id.paste; "Undo" -> android.R.id.undo; "Redo" -> android.R.id.redo; else -> return
            }
            editorActions.context(id)
        }
        clearSuggestions()
        showStatus(if (sent) "$label requested" else "This editor does not support $label")
    }

    private fun showLetterKeyboard() {
        hidePanels()
        keyboard.visibility = View.VISIBLE
        if (::keyboardBackdrop.isInitialized) keyboardBackdrop.visibility = View.VISIBLE
        requestSuggestionsSoon()
    }

    private fun keyboardShellColor(): Int = when (KeyboardPrefs.theme(this)) {
        "light" -> Color.rgb(225, 228, 232)
        "midnight" -> Color.BLACK
        "gold" -> Color.rgb(17, 17, 17)
        else -> Color.rgb(26, 26, 26)
    }

    private fun controlColor(): Int =
        if (KeyboardPrefs.theme(this) == "gold") Color.rgb(79, 68, 42) else Color.rgb(48, 48, 50)

    private fun actionButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setTextColor(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(controlColor())
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(5) }
    }

    private fun iconButton(icon: Int, description: String, onClick: () -> Unit): ImageButton = ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(controlColor())
        contentDescription = description
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(43), dp(40)).apply { marginEnd = dp(5) }
    }

    private fun vibrateSuggestionTap() {
        if (!KeyboardPrefs.hapticEnabled(this)) return
        vibrator.vibrate(
            VibrationEffect.createOneShot(
                KeyboardPrefs.hapticStrengthMs(this).toLong(),
                VibrationEffect.DEFAULT_AMPLITUDE
            )
        )
    }

    override fun onPressFeedback(view: View) {
        val haptic = cachedHapticEnabled
        val strength = cachedHapticStrengthMs
        val sound = cachedSoundEnabled
        // Binder calls for vibration/audio must not sit in front of character delivery.
        feedbackExecutor.execute {
            if (haptic) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(
                        strength.toLong(),
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
            }
            if (sound) audioManager.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.34f)
        }
    }

    override fun onKeyCandidates(candidates: List<SpatialTouchDecoder.Candidate>) {
        val prefix = if (isSensitiveField()) "" else composingBuffer.value()
        val chosen = TouchLanguageRanker.choose(
            candidates = candidates,
            currentPrefix = prefix,
            languageBadge = suggestionEngine.contextBadge(),
            knownPrefixes = cachedKnownPrefixes,
            enabledBadges = cachedTypingBadges
        ) ?: return
        if (!isSensitiveField() && !KeyboardPrefs.incognitoEnabled(this) &&
            chosen.length == 1 && chosen[0].isLetter()) {
            spatialWordDecoder.append(candidates)
            spatialTapCount++
            forwardingSpatialTap = true
        }
        try { onKey(chosen) } finally { forwardingSpatialTap = false }
    }

    override fun onReplaceLastKey(text: String) {
        val connection = currentInputConnection ?: return
        finishLocalComposition(connection)
        connection.deleteSurroundingText(1, 0)
        connection.commitText(text, 1)
        scheduleTypingIdleUpdate(text.any { it.isLetter() }, text in setOf(",", ".", "?", "!", ":", ";"))
    }

    override fun onDeleteGestureStart(): Boolean {
        if (localWriter != null || localProposal != null) { cancelLocalWriting(); setAiBusy(false) }
        if (isSensitiveField()) return false
        val connection = currentInputConnection ?: return false
        finishLocalComposition(connection)
        connection.finishComposingText()
        resetSpatialWord()
        smartSentenceToken++
        mainHandler.removeCallbacks(smartSentenceRunnable)
        pendingDelimitedWord = null
        lastAutoCorrection = null
        wordDelete = WordDeleteController.begin(connection)
        clearSuggestions()
        return wordDelete != null
    }

    override fun onDeleteGestureSelection(words: Int) {
        val selection = wordDelete ?: return
        if (selection.connection === currentInputConnection && !isSensitiveField()) selection.selectWords(words)
    }

    override fun onDeleteGestureFinish(commit: Boolean) {
        val selection = wordDelete ?: return
        wordDelete = null
        if (selection.connection !== currentInputConnection) return
        selection.finish(commit && !isSensitiveField())
        refreshShiftFromEditor()
        requestSuggestionsSoon()
    }

    override fun onGlide(trace: AnaKeyboardView.GlideTrace) {
        if (localWriter != null || localProposal != null) { cancelLocalWriting(); setAiBusy(false) }
        val raw = trace.sequence.lowercase().filter { it.isLetter() }
        if (raw.isBlank() || !KeyboardPrefs.glideTypingEnabled(this)) return

        flushPendingGlideFast()
        suggestionEngine.setLanguage(cachedInputBadge)
        pendingGlide = raw
        pendingGlideCapitalized = keyboard.isShifted()
        val token = ++pendingGlideToken
        mainHandler.removeCallbacks(glideFallbackRunnable)

        suggestionEngine.decodeGlideAsync(trace) { decoded ->
            mainHandler.post {
                if (token != pendingGlideToken || pendingGlide == null) return@post
                if (!decoded.isNullOrBlank()) commitGlide(decoded)
                else glideFallbackRunnable.run()
            }
        }
        mainHandler.postDelayed(glideFallbackRunnable, 360)
    }

    private fun flushPendingGlideFast() {
        val raw = pendingGlide ?: return
        mainHandler.removeCallbacks(glideFallbackRunnable)
        val fallback = CoreLexicon.decodeGlide(raw, KeyboardPrefs.inputBadge(this))
        if (!fallback.isNullOrBlank()) commitGlide(fallback) else cancelPendingGlide()
    }

    private fun cancelPendingGlide() {
        mainHandler.removeCallbacks(glideFallbackRunnable)
        pendingGlide = null
        pendingGlideCapitalized = false
        pendingGlideToken++
    }

    private fun appendComposingCharacter(connection: InputConnection, text: String) {
        if (isSensitiveField()) {
            connection.commitText(text, 1)
            return
        }
        val value = composingBuffer.append(text)
        localCompositionActive = connection.setComposingText(value, 1)
    }

    private fun finishLocalComposition(connection: InputConnection): String? {
        if (composingBuffer.isEmpty) return null
        val value = composingBuffer.value()
        if (localCompositionActive) connection.finishComposingText()
        composingBuffer.clear()
        localCompositionActive = false
        return value
    }

    private fun backspaceLocalComposition(connection: InputConnection): Boolean {
        if (composingBuffer.isEmpty) return false
        val value = composingBuffer.backspace()
        if (value.isEmpty()) {
            connection.setComposingText("", 1)
            connection.finishComposingText()
            localCompositionActive = false
        } else {
            localCompositionActive = connection.setComposingText(value, 1)
        }
        scheduleTypingIdleUpdate(letter = value.isNotEmpty(), punctuation = false)
        return true
    }

    override fun onKey(code: String) {
        if (localWriter != null || localProposal != null) { cancelLocalWriting(); setAiBusy(false) }
        if (pendingReplyProposal != null) {
            dismissReplyProposal()
            finishExplicitAiAction()
        }
        if (pendingSentenceProposal != null) dismissSentenceProposal(markChecked = false)
        if (code == "CURSOR_LEFT" || code == "CURSOR_RIGHT") {
            smartSentenceToken++
            mainHandler.removeCallbacks(smartSentenceRunnable)
            moveCursor(if (code == "CURSOR_RIGHT") 1 else -1)
            return
        }
        if (pendingGlide != null) flushPendingGlideFast()
        // Any new key cancels an older sentence check/result. Space or punctuation
        // will schedule a fresh check after the key is committed.
        smartSentenceToken++
        mainHandler.removeCallbacks(smartSentenceRunnable)
        if (code != "BACKSPACE" && code != "SPACE") lastAutoCorrection = null

        val connection = currentInputConnection ?: return
        if (code.length == 1 || code in setOf("SPACE", "ENTER", "BACKSPACE")) {
            entitySession.noteEdit()
            pendingEntitySave = null
        }
        when (code) {
            "SHIFT" -> handleShift()
            "SYMBOLS" -> {
                keyboard.setSymbols(true)
                clearSuggestions()
            }
            "SYMBOL_PAGE" -> {
                keyboard.toggleSymbolPage()
                clearSuggestions()
            }
            "ABC" -> {
                keyboard.setSymbols(false)
                refreshShiftFromEditor()
                requestSuggestionsSoon()
            }
            "LANGUAGE" -> showInputLanguagePicker()
            "EMOJI" -> showEmojiPanel()
            "CLIPBOARD" -> showClipboardPanel()
            "BACKSPACE" -> {
                resetSpatialWord()
                if (undoLastSentenceCorrection()) return
                if (undoLastAutoCorrection()) return
                if (backspaceLocalComposition(connection)) return
                val selected = connection.getSelectedText(0)?.toString().orEmpty()
                if (selected.isNotEmpty()) connection.commitText("", 1)
                else if (!connection.deleteSurroundingTextInCodePoints(1, 0)) {
                    val previous = connection.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                    val count = if (previous.isEmpty()) 0 else Character.charCount(previous.codePointBefore(previous.length))
                    if (count > 0) connection.deleteSurroundingText(count, 0)
                }
                refreshShiftFromEditor()
                showTypedWordCandidate()
                requestSuggestionsSoon()
            }
            "SPACE" -> handleSpace()
            "ENTER" -> {
                handleEnter()
                clearSuggestions()
            }
            else -> {
                var typed = code
                if (code.length == 1 && code[0].isLetter() && keyboard.isShifted()) typed = code.uppercase()
                val punctuation = typed in setOf(",", ".", "?", "!", ":", ";")
                val emailPrefixBeforeKey = currentEmailPrefix()
                val emailDot = typed == "." && (isEmailField() || emailPrefixBeforeKey?.contains('@') == true)
                val composingCharacter = typed.length == 1 &&
                    (typed[0].isLetter() || (typed == "'" && !composingBuffer.isEmpty))

                if (composingCharacter) {
                    if (!forwardingSpatialTap && typed.length == 1 && typed[0].isLetter()) {
                        spatialWordDecoder.append(listOf(SpatialTouchDecoder.Candidate(typed, 1f, 0f, true)))
                        spatialTapCount++
                    }
                    appendComposingCharacter(connection, typed)
                } else {
                    resetSpatialWord()
                    finishLocalComposition(connection)
                    if (punctuation && typed != "." && emailPrefixBeforeKey?.contains('@') == true) {
                        rememberEmailAtCursor(connection)
                    }
                    if (emailDot) connection.commitText(typed, 1)
                    else if (punctuation && cachedAutoSpacePunctuation && (typed != "." || SmartPeriodPolicy.shouldAutoSpace(connection.getTextBeforeCursor(100, 0)?.toString().orEmpty(), emailField = isEmailField()))) connection.commitText("$typed ", 1)
                    else connection.commitText(typed, 1)
                }
                if (!capsLock && keyboard.isShifted() && typed.any { it.isLetter() }) keyboard.setShifted(false)

                // Suggestions, regex scans and sentence intelligence only run
                // after a real typing idle period. The physical key path ends here.
                scheduleTypingIdleUpdate(typed.any { it.isLetter() }, punctuation && !emailDot)
            }
        }
    }

    private fun showEntitySuggestions(): Boolean {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !KeyboardPrefs.entitySuggestionsEnabled(this)) return false
        val connection = currentInputConnection ?: return false
        entitySession.refresh(false)?.let { pendingEntitySave = it }
        val category = FormMemory.category(currentInputEditorInfo)
        val emailPrefix = currentEmailPrefix()
        val entries = mutableListOf<SuggestionEntry>()
        if (category != null && category != "email") {
            val prefix = connection.getTextBeforeCursor(513, 0)?.toString().orEmpty()
            FormMemory.suggestions(this, category, prefix).forEach {
                entries += SuggestionEntry(it.replace('\n', ' '), it, SuggestionKind.ENTITY, entityCategory = category)
            }
        } else if (emailPrefix != null) {
            KeyboardPrefs.emailSuggestions(this, emailPrefix, 3).forEach {
                entries += SuggestionEntry(it, it, SuggestionKind.ENTITY, entityCategory = "email")
            }
        }
        val candidate = pendingEntitySave
        if (candidate != null) {
            val saved = if (candidate.category == "email") KeyboardPrefs.learnedEmails(this).any { it.address.equals(candidate.value, true) }
                else FormMemory.contains(this, candidate.category, candidate.value)
            if (!saved) {
                val preview = candidate.value.replace('\n', ' ').take(18)
                entries.add(0, SuggestionEntry("Save $preview?", candidate.value, SuggestionKind.SAVE_ENTITY, entityCategory = candidate.category))
            }
        }
        if (entries.isNotEmpty() || category != null || emailPrefix != null) {
            showEntries(entries.take(3))
            return true
        }
        return false
    }

    private fun rememberFormField(connection: InputConnection) {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !KeyboardPrefs.entitySuggestionsEnabled(this)) return
        val category = FormMemory.category(currentInputEditorInfo) ?: return
        if (category == "email") return
        EntityEditor.readField(connection)?.let { FormMemory.remember(this, category, it) }
    }

    private fun currentEmailPrefix(): String? {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !KeyboardPrefs.entitySuggestionsEnabled(this)) return null
        val before = currentInputConnection?.getTextBeforeCursor(320, 0)?.toString().orEmpty()
        EmailSuggestionPolicy.prefixAtCursor(before, isEmailField())?.let { return it }
        val token = before.takeLastWhile(EntityEditor::emailCharacter)
        return token.takeIf { it.length >= 2 && KeyboardPrefs.emailSuggestions(this, it, 1).isNotEmpty() }
    }

    private fun rememberEmailAtCursor(connection: InputConnection) {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !KeyboardPrefs.entitySuggestionsEnabled(this)) return
        val category = FormMemory.category(currentInputEditorInfo)
        if (category != null && category != "email") return
        val value = if (category == "email") EntityEditor.readField(connection)?.let(EmailSuggestionPolicy::normalizeEmail)
            else EntityEditor.emailAtCursor(connection)
        if (value != null) KeyboardPrefs.rememberEmail(this, value)
    }

    private fun currentWord(): String? {
        val before = currentInputConnection?.getTextBeforeCursor(80, 0)?.toString().orEmpty()
        if (before.isBlank()) return null
        return Regex("([\\p{L}']{2,})$").find(before)?.value
    }

    private fun showTypedWordCandidate() {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || suggestionButtons.isEmpty()) return
        if (showEntitySuggestions() || !KeyboardPrefs.wordSuggestionsEnabled(this)) return

        val word = currentWord()
        if (word.isNullOrBlank()) {
            clearSuggestions()
            return
        }
        showEntries(listOf(SuggestionEntry(word, word, SuggestionKind.WORD)))
    }

    private fun lastCompletedWord(): String? {
        val before = currentInputConnection?.getTextBeforeCursor(180, 0)?.toString().orEmpty()
        if (before.isBlank()) return null
        return Regex("([\\p{L}']{2,})[\\s.,!?;:]+$").find(before)?.groupValues?.getOrNull(1)
    }

    private fun recentWordsBeforeCursor(): List<String> {
        val before = currentInputConnection?.getTextBeforeCursor(220, 0)?.toString().orEmpty()
        return Regex("[\\p{L}']{2,}").findAll(before).map { it.value }.toList().takeLast(2)
    }

    private fun learnTransitionFromContext() {
        val words = recentWordsBeforeCursor()
        if (words.size == 2 && !isSensitiveField() && !KeyboardPrefs.incognitoEnabled(this)) {
            suggestionEngine.learnTransition(words[0], words[1])
            val context = currentInputConnection?.getTextBeforeCursor(220, 0)?.toString().orEmpty()
            val recent = Regex("[\\p{L}']{2,}").findAll(context).map { it.value }.toList().takeLast(3)
            if (recent.size == 3) suggestionEngine.learnTransition(recent[0] + " " + recent[1], recent[2])
        }
    }

    private fun clipboardAccess(): ClipboardPolicy.Access {
        val info = currentInputEditorInfo
        return ClipboardPolicy.access(clipboardActive, KeyboardPrefs.incognitoEnabled(this), isPasswordField(),
            info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0,
            KeyboardPrivacyPolicy.isSensitivePackage(currentAppPackage()), isOtpField())
    }

    private fun syncQuickClipboard() {
        val value = clipboardSession.quick
        quickClipboardText = value?.text.orEmpty()
        quickClipboardImageUri = value?.imageUri.orEmpty()
        quickClipboardImageMime = value?.imageMime.orEmpty()
    }

    private fun refreshQuickClipboard() {
        ClipboardSession.cleanupPersistedOtp(this, clipboardManager)
        clipboardSession.capture(clipboardAccess())
        syncQuickClipboard()
    }

    private fun clipboardQuickEntry(): SuggestionEntry? {
        val access = clipboardAccess()
        if (access == ClipboardPolicy.Access.NONE) return null
        clipboardSession.expireQuickIfNeeded()
        syncQuickClipboard()
        clipboardSession.otp?.let { return SuggestionEntry("Paste code · $it", it, SuggestionKind.CLIPBOARD) }
        if (access == ClipboardPolicy.Access.OTP_ONLY) return null
        if (quickClipboardImageUri.isNotBlank() && editorAcceptsMime(quickClipboardImageMime)) {
            return SuggestionEntry("Paste image", quickClipboardImageUri, SuggestionKind.IMAGE, quickClipboardImageMime)
        }
        val value = quickClipboardText
        if (value.isBlank()) return null
        val label = "Paste · " + value.replace('\n', ' ').replace(Regex("\\s+"), " ").take(20)
        return SuggestionEntry(label, value, SuggestionKind.CLIPBOARD)
    }

    private fun requestSuggestionsSoon() {
        mainHandler.removeCallbacks(suggestionRunnable)
        if (clipboardAccess() != ClipboardPolicy.Access.OTP_ONLY && (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this))) {
            clearSuggestions()
            return
        }
        mainHandler.postDelayed(suggestionRunnable, 130)
    }

    private fun scheduleSmartSentenceCorrection() {
        smartSentenceToken++
        mainHandler.removeCallbacks(smartSentenceRunnable)
        if (explicitAiActionInFlight || !cachedSmartSentenceEnabled || isSensitiveField() || isEmailField() || KeyboardPrefs.incognitoEnabled(this) || !isAppAiAllowed()) return
        mainHandler.postDelayed(smartSentenceRunnable, 700)
    }

    private fun currentParagraphCandidate(): SentenceCandidate? {
        val connection = currentInputConnection ?: return null
        // Read enough history to include the complete active paragraph, not just
        // the final sentence. This lets Ana repair an earlier missed typo when
        // later words make the intended meaning clear.
        val before = connection.getTextBeforeCursor(2600, 0)?.toString().orEmpty()
        if (before.isBlank()) return null

        val trailing = Regex("\\s*$").find(before)?.value.orEmpty()
        val content = if (trailing.isEmpty()) before else before.dropLast(trailing.length)
        if (content.length < 10) return null

        val lastLineBreak = content.lastIndexOf('\n')
        var start = if (lastLineBreak >= 0) lastLineBreak + 1 else 0
        while (start < content.length && content[start].isWhitespace()) start++
        if (start >= content.length) return null

        val paragraph = content.substring(start)
        val wordCount = Regex("[\\p{L}']+").findAll(paragraph).count()
        if (wordCount < 3 || paragraph.length < 10) return null
        val suffix = before.substring(start)
        return SentenceCandidate(paragraph, suffix, trailing)
    }

    private fun runSmartSentenceCorrection() {
        if (explicitAiActionInFlight || !KeyboardPrefs.smartSentenceCorrectionEnabled(this) || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !isAppAiAllowed()) return
        if (smartSentenceInFlight || pendingSentenceProposal != null) return
        val baseUrl = KeyboardPrefs.baseUrl(this)
        if (baseUrl.isBlank()) return
        val candidate = currentParagraphCandidate() ?: return
        if (candidate.text == lastSmartSentenceChecked) return
        val connection = currentInputConnection ?: return
        val token = smartSentenceToken
        val languageHint = KeyboardPrefs.inputLanguage(this)
        val shieldEnabled = KeyboardPrefs.privacyShieldEnabled(this)
        showStatus(if (shieldEnabled) "CLOUD AI • checking paragraph • Privacy Shield active" else "CLOUD AI • checking paragraph")
        smartSentenceInFlight = true

        runCloudWork(smartSentenceExecutor) {
            try {
                val cloudResult = AnaApi.correctParagraph(baseUrl, candidate.text, languageHint, shieldEnabled, cloudGlossary())
                val corrected = cloudResult.text.trim()
                mainHandler.post {
                    if (token != smartSentenceToken || currentInputConnection !== connection) {
                        if (currentInputConnection === connection) {
                            showStatus(defaultStatus())
                            if (token != smartSentenceToken) {
                                mainHandler.postDelayed(smartSentenceRunnable, 900)
                            }
                        }
                        return@post
                    }
                    if (!KeyboardPrefs.smartSentenceCorrectionEnabled(this@AnaKeyboardService) || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this@AnaKeyboardService) || !isAppAiAllowed()) {
                        showStatus(defaultStatus())
                        return@post
                    }

                    if (corrected == candidate.text) {
                        lastSmartSentenceChecked = candidate.text
                        showStatus(defaultStatus())
                        return@post
                    }
                    if (!isSafeSentenceCorrection(candidate.text, corrected)) {
                        // Do not leave the keyboard stuck on "checking" if the
                        // model returned something too different to auto-apply.
                        showStatus(defaultStatus())
                        return@post
                    }

                    // Do not silently rewrite a paragraph. Keep obvious local
                    // typo correction automatic, but present AI paragraph rewrites
                    // as a reviewable proposal with explicit Accept / Reject.
                    val tail = connection.getTextBeforeCursor(candidate.suffix.length, 0)?.toString().orEmpty()
                    if (tail != candidate.suffix) {
                        showStatus(defaultStatus())
                        scheduleSmartSentenceCorrection()
                        return@post
                    }

                    showSentenceProposal(candidate, corrected, connection, cloudResult.shieldedCount)
                }
            } catch (_: Exception) {
                // Network/API failure must never interrupt typing, but it should
                // not fail invisibly either.
                mainHandler.post {
                    if (token == smartSentenceToken && KeyboardPrefs.smartSentenceCorrectionEnabled(this@AnaKeyboardService)) {
                        showStatus("Paragraph check unavailable")
                    }
                }
            } finally {
                mainHandler.post {
                    smartSentenceInFlight = false
                    // If the user continued typing while an older request was in
                    // flight, schedule one fresh check for the latest sentence.
                    if (token != smartSentenceToken && !explicitAiActionInFlight && KeyboardPrefs.smartSentenceCorrectionEnabled(this@AnaKeyboardService)) {
                        mainHandler.removeCallbacks(smartSentenceRunnable)
                        mainHandler.postDelayed(smartSentenceRunnable, 850)
                    }
                }
            }
        }
    }

    private fun showSentenceProposal(candidate: SentenceCandidate, corrected: String, connection: InputConnection, shieldedCount: Int = 0) {
        pendingSentenceProposal = SentenceProposal(candidate.text, corrected, candidate.suffix, candidate.trailing, connection)
        if (KeyboardPrefs.smartCorrectionMode(this) == "auto") {
            applySentenceProposal(auto = true)
            return
        }
        if (::correctionPreviewText.isInitialized) {
            correctionPreviewText.text = buildCorrectionPreview(candidate.text, corrected)
            correctionPreview.visibility = View.VISIBLE
        }
        showStatus(if (shieldedCount > 0) "CLOUD AI • correction ready • Privacy Shield protected $shieldedCount" else "CLOUD AI • correction ready for review")
    }

    private fun buildCorrectionPreview(before: String, after: String): String {
        val cleanBefore = before.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        val cleanAfter = after.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        return "Before: $cleanBefore\n\nAfter:  $cleanAfter"
    }

    private fun dismissSentenceProposal(markChecked: Boolean) {
        val proposal = pendingSentenceProposal
        if (markChecked && proposal != null) lastSmartSentenceChecked = proposal.original
        pendingSentenceProposal = null
        if (::correctionPreview.isInitialized) correctionPreview.visibility = View.GONE
    }

    private fun rejectActiveProposal() {
        if (localProposal != null) { cancelLocalWriting(); showStatus("Local suggestion rejected • original text retained"); return }
        if (pendingReplyProposal != null) rejectReplyProposal()
        else rejectSentenceProposal()
    }

    private fun applyActiveProposal() {
        localProposal?.let { proposal ->
            val allowed = !isSensitiveField() && !KeyboardPrefs.incognitoEnabled(this)
            val applied = allowed && proposal.target.apply(currentInputConnection, voiceEditorEpoch, proposal.text)
            cancelLocalWriting()
            clearSuggestions(); refreshShiftFromEditor()
            showStatus(if (applied) "Local suggestion inserted" else "Draft or privacy changed • original text retained")
            return
        }
        if (pendingReplyProposal != null) applyReplyProposal()
        else applySentenceProposal()
    }

    private fun dismissReplyProposal() {
        pendingReplyProposal = null
        if (::correctionPreview.isInitialized) correctionPreview.visibility = View.GONE
    }

    private fun rejectReplyProposal() {
        if (pendingReplyProposal == null) return
        dismissReplyProposal()
        finishExplicitAiAction()
        showStatus("Reply rejected — your text was left unchanged")
    }

    private fun applyReplyProposal() {
        val proposal = pendingReplyProposal ?: return
        val connection = currentInputConnection
        if (connection == null || connection !== proposal.connection || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) {
            dismissReplyProposal()
            finishExplicitAiAction()
            showStatus("Text field changed — reply not inserted")
            return
        }

        val stillMatches = when {
            proposal.selected -> connection.getSelectedText(0)?.toString() == proposal.editorText
            proposal.insertOnly -> currentDraftLine(connection).isBlank()
            proposal.editorText.isNotEmpty() -> connection.getTextBeforeCursor(proposal.editorText.length, 0)?.toString() == proposal.editorText
            else -> true
        }
        if (!stillMatches) {
            dismissReplyProposal()
            finishExplicitAiAction()
            showStatus("Draft changed — reply not inserted")
            return
        }

        finishLocalComposition(connection)
        if (proposal.selected || proposal.insertOnly) {
            connection.commitText(proposal.reply, 1)
        } else {
            connection.deleteSurroundingText(proposal.editorText.length, 0)
            connection.commitText(proposal.reply, 1)
        }

        val protected = proposal.shieldedCount
        dismissReplyProposal()
        finishExplicitAiAction()
        clearSuggestions()
        refreshShiftFromEditor()
        showStatus(if (protected > 0) "Reply inserted • Privacy Shield protected $protected" else "Reply inserted")
    }

    private fun rejectSentenceProposal() {
        val proposal = pendingSentenceProposal ?: return
        lastSmartSentenceChecked = proposal.original
        dismissSentenceProposal(markChecked = false)
        showStatus("Correction rejected")
    }

    private fun applySentenceProposal(auto: Boolean = false) {
        val proposal = pendingSentenceProposal ?: return
        val connection = currentInputConnection
        if (connection == null || connection !== proposal.connection || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) {
            dismissSentenceProposal(markChecked = false)
            showStatus("Text field changed — correction not applied")
            return
        }

        finishLocalComposition(connection)
        val tail = connection.getTextBeforeCursor(proposal.suffix.length, 0)?.toString().orEmpty()
        if (tail != proposal.suffix) {
            dismissSentenceProposal(markChecked = false)
            showStatus("Draft changed — correction not applied")
            scheduleSmartSentenceCorrection()
            return
        }

        val replacement = proposal.corrected + proposal.trailing
        connection.beginBatchEdit()
        val deleted = connection.deleteSurroundingText(proposal.suffix.length, 0)
        if (!deleted) {
            connection.endBatchEdit()
            dismissSentenceProposal(markChecked = false)
            showStatus("CLOUD AI • could not apply correction")
            return
        }
        connection.commitText(replacement, 1)
        connection.endBatchEdit()

        lastSentenceCorrection = SentenceCorrectionRecord(proposal.original, proposal.corrected, proposal.trailing)
        lastSmartSentenceChecked = proposal.corrected
        dismissSentenceProposal(markChecked = false)
        clearSuggestions()
        refreshShiftFromEditor()
        showStatus(if (auto) "CLOUD AI • correction applied automatically" else "Paragraph corrected")
    }

    private fun isSafeSentenceCorrection(original: String, corrected: String): Boolean {
        if (corrected.isBlank() || corrected == original) return false
        val originalNumbers = Regex("\\d+(?:[.,]\\d+)?").findAll(original).map { it.value }.toList()
        val correctedNumbers = Regex("\\d+(?:[.,]\\d+)?").findAll(corrected).map { it.value }.toList()
        if (originalNumbers != correctedNumbers) return false

        val originalWords = Regex("[\\p{L}']+").findAll(original).count()
        val correctedWords = Regex("[\\p{L}']+").findAll(corrected).count()
        if (kotlin.math.abs(originalWords - correctedWords) > maxOf(2, originalWords / 3)) return false
        if (kotlin.math.abs(original.length - corrected.length) > maxOf(30, original.length / 2)) return false
        return true
    }

    private fun undoLastSentenceCorrection(): Boolean {
        val record = lastSentenceCorrection ?: return false
        val connection = currentInputConnection ?: return false
        val tail = record.corrected + record.trailing
        val current = connection.getTextBeforeCursor(tail.length, 0)?.toString().orEmpty()
        if (current != tail) {
            lastSentenceCorrection = null
            return false
        }
        connection.deleteSurroundingText(tail.length, 0)
        connection.commitText(record.original + record.trailing, 1)
        lastSmartSentenceChecked = record.original
        lastSentenceCorrection = null
        showStatus("Paragraph correction undone")
        return true
    }

    private fun handleSuggestionResult(word: String, suggestions: List<String>, looksLikeTypo: Boolean) {
        if (showEntitySuggestions()) return
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || currentEmailPrefix() != null) return
        val delimited = pendingDelimitedWord
        if (delimited != null && delimited.equals(word, ignoreCase = true) && looksLikeTypo) {
            val correction = suggestions.firstOrNull()
            if (!correction.isNullOrBlank() && replaceDelimitedWordNearCursor(delimited, correction)) {
                pendingDelimitedWord = null
                clearSuggestions()
                requestSuggestionsSoon()
                return
            }
        }

        if (isSensitiveField()) return
        if (currentWord() != word || !cachedWordSuggestionsEnabled) return

        val clean = suggestions
            .filterNot { it.equals(word, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(2)

        lastSuggestedWord = word
        lastLooksLikeTypo = looksLikeTypo
        bestCorrection = clean.firstOrNull()

        val emoji = (listOf(suggestionEngine.contextBadge()) + cachedTypingBadges).distinct()
            .firstNotNullOfOrNull { CoreLexicon.emojiForWord(word, it) }
        val entries = mutableListOf(SuggestionEntry(word, word, SuggestionKind.WORD))
        clean.take(if (emoji != null) 1 else 2).forEach { entries += SuggestionEntry(it, it, SuggestionKind.WORD) }
        if (emoji != null && entries.size < 3) entries += SuggestionEntry(emoji, emoji, SuggestionKind.EMOJI)
        showEntries(entries)
    }

    private fun handleNextWordResult(previous: String, suggestions: List<String>) {
        if (showEntitySuggestions() || KeyboardPrefs.incognitoEnabled(this)) return
        if (currentEmailPrefix() != null) return
        if (isSensitiveField() || !cachedWordSuggestionsEnabled) return
        val currentPrevious = currentWord() ?: lastCompletedWord()
        if (!previous.equals(currentPrevious, ignoreCase = true)) return
        val clipboard = clipboardQuickEntry()
        val limit = if (clipboard != null) 2 else 3
        val entries = suggestions
            .distinctBy { it.lowercase() }
            .take(limit)
            .map { SuggestionEntry(it, it, SuggestionKind.NEXT_WORD) }
            .toMutableList()
        if (clipboard != null && entries.size < 3) entries += clipboard
        showEntries(entries)
    }

    private fun showEntries(entries: List<SuggestionEntry>) {
        suggestionButtons.forEachIndexed { index, button ->
            val entry = entries.getOrNull(index)
            suggestionEntries[index] = entry
            button.text = entry?.label.orEmpty()
            button.alpha = if (entry == null) 0f else 1f
            button.contentDescription = entry?.let {
                when (it.kind) {
                    SuggestionKind.CLIPBOARD -> "Paste " + it.value.take(40)
                    SuggestionKind.IMAGE -> "Paste image from clipboard"
                    SuggestionKind.EMOJI -> "Insert emoji " + it.value
                    SuggestionKind.NEXT_WORD -> "Next word " + it.value
                    SuggestionKind.WORD -> "Word suggestion " + it.value
                    SuggestionKind.ENTITY -> "Fill saved " + it.entityCategory + ": " + it.value
                    SuggestionKind.SAVE_ENTITY -> "Save " + it.entityCategory + " for next time: " + it.value
                }
            } ?: "Empty suggestion"
        }
    }

    private fun applySuggestionEntry(index: Int) {
        val entry = suggestionEntries.getOrNull(index) ?: return
        val connection = currentInputConnection ?: return
        vibrateSuggestionTap()
        when (entry.kind) {
            SuggestionKind.SAVE_ENTITY -> {
                if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !KeyboardPrefs.entitySuggestionsEnabled(this)) return
                if (entry.entityCategory == "email") KeyboardPrefs.rememberEmail(this, entry.value)
                else FormMemory.remember(this, entry.entityCategory, entry.value, explicit = true)
                val saved = if (entry.entityCategory == "email") KeyboardPrefs.learnedEmails(this).any { it.address.equals(entry.value, true) }
                    else FormMemory.contains(this, entry.entityCategory, entry.value)
                if (saved) pendingEntitySave = null
                showStatus(if (saved) "Saved locally for next time" else "Could not save — check personal memory settings")
                requestSuggestionsSoon()
            }
            SuggestionKind.ENTITY -> {
                if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !KeyboardPrefs.entitySuggestionsEnabled(this) || !FormMemory.categoryAllowed(this, entry.entityCategory)) return
                val category = FormMemory.category(currentInputEditorInfo)
                if (category != null && category != entry.entityCategory) return
                finishLocalComposition(connection)
                if (EntityEditor.replace(connection, entry.value, wholeField = category != null)) {
                    if (entry.entityCategory == "email") KeyboardPrefs.rememberEmail(this, entry.value)
                    else FormMemory.remember(this, entry.entityCategory, entry.value, explicit = true)
                    pendingEntitySave = null
                    clearSuggestions()
                    refreshShiftFromEditor()
                }
            }
            SuggestionKind.WORD -> applyWordSuggestion(entry.value)
            SuggestionKind.NEXT_WORD -> {
                finishLocalComposition(connection)
                val previous = lastCompletedWord()
                val before = connection.getTextBeforeCursor(1, 0)?.toString().orEmpty()
                val prefix = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
                val suffix = if (cachedAutoSpaceSuggestion) " " else ""
                connection.commitText(prefix + entry.value + suffix, 1)
                if (!previous.isNullOrBlank()) suggestionEngine.learnTransition(previous, entry.value)
                clearSuggestions()
                refreshShiftFromEditor()
                if (cachedAutoSpaceSuggestion) requestSuggestionsSoon()
            }
            SuggestionKind.IMAGE -> {
                finishLocalComposition(connection)
                val uri = try { Uri.parse(entry.value) } catch (_: Exception) { null }
                if (uri != null) {
                    val inserted = commitRichImage(uri, entry.mimeType.ifBlank { "image/*" }, "Clipboard image")
                    showStatus(if (inserted) "Image pasted" else "This app does not accept image paste")
                }
                clearSuggestions()
            }
            SuggestionKind.EMOJI -> {
                finishLocalComposition(connection)
                val before = connection.getTextBeforeCursor(1, 0)?.toString().orEmpty()
                val prefix = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
                val suffix = if (cachedAutoSpaceSuggestion) " " else ""
                connection.commitText(prefix + entry.value + suffix, 1)
                clearSuggestions()
                if (cachedAutoSpaceSuggestion) requestSuggestionsSoon()
            }
            SuggestionKind.CLIPBOARD -> {
                val current = clipboardQuickEntry() ?: return
                if (current.value != entry.value) return
                finishLocalComposition(connection)
                connection.commitText(entry.value, 1)
                clearSuggestions()
                refreshShiftFromEditor()
            }
        }
    }

    private fun commitGlide(value: String) {
        val raw = pendingGlide ?: value
        mainHandler.removeCallbacks(glideFallbackRunnable)
        val connection = currentInputConnection
        if (connection != null) {
            val clean = value.trim().ifBlank { raw }
            val finalWord = if (pendingGlideCapitalized) clean.replaceFirstChar { it.uppercase() } else clean.lowercase()
            connection.commitText("$finalWord ", 1)
            pendingDelimitedWord = finalWord
        }
        pendingGlide = null
        pendingGlideCapitalized = false
        pendingGlideToken++
        clearSuggestions()
        if (!capsLock) keyboard.setShifted(false)
        refreshShiftFromEditor()
        scheduleSmartSentenceCorrection()
    }

    private fun clearSuggestions() {
        suggestionButtons.forEachIndexed { index, button ->
            button.text = ""
            button.alpha = 0f
            suggestionEntries[index] = null
        }
        lastSuggestedWord = ""
        bestCorrection = null
        lastLooksLikeTypo = false
    }

    private fun applyWordSuggestion(suggestion: String) {
        val connection = currentInputConnection ?: return
        finishLocalComposition(connection)
        val word = currentWord() ?: return
        val suffix = if (cachedAutoSpaceSuggestion) " " else ""

        if (suggestion.equals(word, ignoreCase = true)) {
            KeyboardPrefs.addPersonalWord(this, word)
            refreshTypingCache()
            suggestionEngine.refreshUserData()
            connection.commitText(suffix, 1)
            pendingDelimitedWord = null
            clearSuggestions()
            refreshShiftFromEditor()
            showStatus("$word added to your dictionary")
            return
        }

        val replacement = adjustCase(word, suggestion)
        connection.deleteSurroundingText(word.length, 0)
        connection.commitText(replacement + suffix, 1)
        KeyboardPrefs.learnCorrection(this, word, suggestion)
        refreshTypingCache()
        suggestionEngine.refreshUserData()
        pendingDelimitedWord = null
        clearSuggestions()
        refreshShiftFromEditor()
    }

    private fun adjustCase(original: String, suggestion: String): String = when {
        original.all { !it.isLetter() || it.isUpperCase() } -> suggestion.uppercase()
        original.firstOrNull()?.isUpperCase() == true -> suggestion.replaceFirstChar { it.uppercase() }
        else -> suggestion.lowercase()
    }

    private fun immediateCorrection(word: String): String? {
        if (!cachedAutoCorrectionEnabled || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || isEmailField()) return null
        if (word.length < 3 || word.firstOrNull()?.isUpperCase() == true || word.lowercase() in cachedPersonalWords) return null
        val fast = suggestionEngine.fastResult(word)
        if (fast.highConfidenceTypo) return fast.suggestions.firstOrNull()
        if (suggestionEngine.contextBadge() == "HIN" || suggestionEngine.isKnownWord(word)) return null
        spatialWordCorrection(word)?.let { return it }
        if (lastLooksLikeTypo && lastSuggestedWord == word) {
            bestCorrection?.takeIf { !it.equals(word, ignoreCase = true) }?.let { return it }
        }
        return null
    }

    private fun handleSpace() {
        val connection = currentInputConnection ?: return
        val emailContext = currentEmailPrefix() != null
        val bufferedWord = finishLocalComposition(connection)
        if (emailContext) rememberEmailAtCursor(connection)
        if (expandTextShortcut(connection)) {
            connection.commitText(" ", 1)
            lastSpaceTap = SystemClock.elapsedRealtime()
            pendingDelimitedWord = null
            lastAutoCorrection = null
            clearSuggestions()
            refreshShiftFromEditor()
            showStatus("LOCAL • shortcut expanded")
            return
        }
        val wordBeforeSpace = if (emailContext) null else bufferedWord?.takeIf { it.isNotBlank() } ?: currentWord()
        var corrected = false

        if (!wordBeforeSpace.isNullOrBlank()) {
            val correction = immediateCorrection(wordBeforeSpace)
            if (!correction.isNullOrBlank()) {
                val adjusted = adjustCase(wordBeforeSpace, correction)
                connection.deleteSurroundingText(wordBeforeSpace.length, 0)
                connection.commitText(adjusted, 1)
                lastAutoCorrection = AutoCorrectionRecord(wordBeforeSpace, adjusted)
                corrected = true
            }
        }

        resetSpatialWord()
        if (!wordBeforeSpace.isNullOrBlank()) learnTransitionFromContext()

        val now = SystemClock.elapsedRealtime()
        val before = connection.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val canPeriod = cachedDoubleSpacePeriodEnabled && now - lastSpaceTap < 420 &&
            before.length >= 2 && before.last() == ' ' && !before[before.length - 2].isWhitespace()

        if (canPeriod) {
            connection.deleteSurroundingText(1, 0)
            connection.commitText(". ", 1)
            lastSpaceTap = 0L
            pendingDelimitedWord = null
            lastAutoCorrection = null
        } else {
            connection.commitText(" ", 1)
            lastSpaceTap = now
            if (!corrected && !wordBeforeSpace.isNullOrBlank() && cachedAutoCorrectionEnabled) {
                pendingDelimitedWord = wordBeforeSpace
                suggestionEngine.setLanguage(cachedInputBadge)
                suggestionEngine.request(wordBeforeSpace, connection.getTextBeforeCursor(220, 0)?.toString().orEmpty())
            } else {
                pendingDelimitedWord = null
            }
        }

        clearSuggestions()
        refreshShiftFromEditor()
        requestSuggestionsSoon()
        scheduleSmartSentenceCorrection()
    }

    private fun replaceDelimitedWordNearCursor(original: String, suggestion: String): Boolean {
        val connection = currentInputConnection ?: return false
        val before = connection.getTextBeforeCursor(120, 0)?.toString().orEmpty()
        val escaped = Regex.escape(original)
        val match = Regex("(?i)(^|[^\\p{L}'])($escaped) ([\\p{L}']*)$").find(before) ?: return false
        val trailing = match.groupValues[3]
        val deleteCount = original.length + 1 + trailing.length
        val adjusted = adjustCase(original, suggestion)
        connection.deleteSurroundingText(deleteCount, 0)
        connection.commitText("$adjusted $trailing", 1)
        if (trailing.isEmpty()) lastAutoCorrection = AutoCorrectionRecord(original, adjusted)
        return true
    }

    private fun undoLastAutoCorrection(): Boolean {
        val record = lastAutoCorrection ?: return false
        val connection = currentInputConnection ?: return false
        val tail = connection.getTextBeforeCursor(record.corrected.length + 1, 0)?.toString().orEmpty()
        if (tail != "${record.corrected} ") {
            lastAutoCorrection = null
            return false
        }
        connection.deleteSurroundingText(record.corrected.length + 1, 0)
        connection.commitText(record.original, 1)
        KeyboardPrefs.addPersonalWord(this, record.original)
        refreshTypingCache()
        suggestionEngine.refreshUserData()
        lastAutoCorrection = null
        pendingDelimitedWord = null
        showStatus("${record.original} learned")
        requestSuggestionsSoon()
        return true
    }

    private fun expandTextShortcut(connection: InputConnection): Boolean {
        if (isSensitiveField() || shortcutCache.isEmpty()) return false
        val before = connection.getTextBeforeCursor(80, 0)?.toString().orEmpty()
        val trigger = Regex("([^\\s]{1,24})$").find(before)?.groupValues?.getOrNull(1) ?: return false
        val expansion = shortcutCache[trigger] ?: return false
        if (expansion.isBlank()) return false
        connection.deleteSurroundingText(trigger.length, 0)
        connection.commitText(expansion, 1)
        return true
    }

    private fun moveCursor(direction: Int) {
        val connection = currentInputConnection ?: return
        finishLocalComposition(connection)
        connection.finishComposingText()
        val keyCode = if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        clearSuggestions()
    }

    private fun performUndo() {
        if (undoLastSentenceCorrection()) return
        if (undoLastAutoCorrection()) return
        editorActions.context(android.R.id.undo)
    }

    private fun sendEditorShortcut(keyCode: Int, metaState: Int) {
        val connection = currentInputConnection ?: return
        finishLocalComposition(connection)
        val now = SystemClock.uptimeMillis()
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState))
        clearSuggestions()
        requestSuggestionsSoon()
    }

    private fun performSelectAll() {
        val connection = currentInputConnection ?: return
        finishLocalComposition(connection)
        connection.performContextMenuAction(android.R.id.selectAll)
        clearSuggestions()
        showStatus("Selected all")
    }

    private fun handleShift() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastShiftTap < 330) {
            capsLock = !capsLock
            keyboard.setShifted(capsLock)
            showStatus(if (capsLock) "Caps lock" else "Caps lock off")
        } else {
            if (capsLock) capsLock = false
            keyboard.setShifted(!keyboard.isShifted())
        }
        lastShiftTap = now
    }

    private fun editorRequestsMultiline(info: EditorInfo?): Boolean {
        if (info == null) return true
        val inputType = info.inputType
        val klass = inputType and InputType.TYPE_MASK_CLASS
        if (klass != InputType.TYPE_CLASS_TEXT) return false
        return (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0 ||
            (inputType and InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE) != 0
    }

    private fun editorAction(info: EditorInfo?): Int? {
        if (info == null || editorRequestsMultiline(info)) return null

        val standard = info.imeOptions and EditorInfo.IME_MASK_ACTION
        if (standard != EditorInfo.IME_ACTION_NONE && standard != EditorInfo.IME_ACTION_UNSPECIFIED) {
            return standard
        }

        return info.actionId.takeIf { it > 0 && !info.actionLabel.isNullOrBlank() }
    }

    private fun editorActionLabel(info: EditorInfo?): String {
        if (info == null || editorRequestsMultiline(info)) return "Enter"

        return when (editorAction(info)) {
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_DONE -> "Done"
            EditorInfo.IME_ACTION_PREVIOUS -> "Previous"
            else -> info.actionLabel?.toString()?.trim()?.take(10).orEmpty().ifBlank { "Enter" }
        }
    }

    private fun updateEnterKeyForEditor(info: EditorInfo? = currentInputEditorInfo) {
        if (!::keyboard.isInitialized) return
        keyboard.setEnterLabel(editorActionLabel(info))
    }

    private fun handleEnter() {
        val connection = currentInputConnection ?: return
        val info = currentInputEditorInfo
        finishLocalComposition(connection)
        rememberEmailAtCursor(connection)
        rememberFormField(connection)

        val action = editorAction(info)
        if (action != null) {
            val handled = try { connection.performEditorAction(action) } catch (_: Exception) { false }
            if (!handled) {
                try {
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                } catch (_: Exception) {
                    // If the host field refuses its advertised action, do not
                    // turn a login/search action into an accidental newline.
                }
            }
            return
        }

        // Multiline writing surfaces (messages, email bodies, notes, documents)
        // keep Enter as a genuine newline.
        connection.commitText("\n", 1)
        refreshShiftFromEditor()
    }

    private fun refreshShiftFromEditor() {
        if (!::keyboard.isInitialized || keyboard.isSymbols() || capsLock) return
        if (isEmailField()) {
            keyboard.setShifted(false)
            return
        }
        if (!KeyboardPrefs.autoCapitalisationEnabled(this)) {
            keyboard.setShifted(false)
            return
        }
        val connection = currentInputConnection ?: return
        val inputType = currentInputEditorInfo?.inputType ?: InputType.TYPE_CLASS_TEXT
        keyboard.setShifted(connection.getCursorCapsMode(inputType) != 0)
    }

    private fun loadBackgroundImage() {
        if (!::keyboardBackdrop.isInitialized) return
        keyboardBackdrop.setPlaybackAllowed(true)
        keyboardBackdrop.refresh()
    }

    private fun editorAcceptsMime(mimeType: String): Boolean = RichContentInserter.accepts(currentInputEditorInfo, mimeType)

    private fun commitRichImage(uri: Uri, mimeType: String, label: String): Boolean =
        RichContentInserter.insert(currentInputConnection, currentInputEditorInfo, uri, mimeType,
            isSensitiveField() || KeyboardPrefs.incognitoEnabled(this), label)

    private fun commitPendingImageIfAny() {
        val pending = KeyboardPrefs.consumePendingImage(this) ?: return
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) return
        val uri = try { Uri.parse(pending.first) } catch (_: Exception) { return }
        val inserted = commitRichImage(uri, pending.second, "Photo")
        showStatus(if (inserted) "Photo inserted" else "This app does not accept photo or screenshot paste")
    }

    private fun commitPendingGifIfAny() {
        val raw = KeyboardPrefs.consumePendingGifUri(this)
        if (raw.isBlank() || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) return
        val uri = try { Uri.parse(raw) } catch (_: Exception) { return }
        val committed = commitRichImage(uri, "image/gif", "GIF")
        showStatus(if (committed) "GIF inserted" else "This app does not accept GIFs from keyboards")
    }

    private fun isPasswordField(): Boolean {
        val inputType = currentInputEditorInfo?.inputType ?: return false
        val klass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (klass) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun isOtpField(): Boolean {
        val info = currentInputEditorInfo ?: return false
        return ClipboardPolicy.isOtpField(listOfNotNull(info.hintText?.toString(), info.label?.toString(), info.fieldName, info.privateImeOptions).joinToString(" "))
    }

    private fun isEmailField(): Boolean {
        val info = currentInputEditorInfo ?: return false
        val inputType = info.inputType
        val klass = inputType and InputType.TYPE_MASK_CLASS
        if (klass == InputType.TYPE_CLASS_TEXT) {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            if (
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            ) return true
        }

        val hint = listOfNotNull(info.hintText?.toString(), info.label?.toString(), info.fieldName)
            .joinToString(" ")
            .lowercase()
        return Regex("""\b(e-?mail|email[ -]?address|mail[ -]?address)\b""").containsMatchIn(hint)
    }

    private fun isSensitiveField(): Boolean {
        val info = currentInputEditorInfo
        val noLearning = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        return KeyboardPrivacyPolicy.isProtectedInput(isPasswordField(), isOtpField(), noLearning, currentAppPackage())
    }

    private fun currentAppPackage(): String = currentInputEditorInfo?.packageName?.trim().orEmpty()

    private fun isAppAiAllowed(): Boolean =
        KeyboardPrefs.aiAllowedForPackage(this, currentAppPackage())

    private fun toggleCurrentAppAi() {
        val packageName = currentAppPackage()
        if (packageName.isBlank()) {
            showStatus("App privacy setting is unavailable here")
            return
        }
        val next = !isAppAiAllowed()
        KeyboardPrefs.setAiAllowedForPackage(this, packageName, next)
        if (!next) stopVoiceTyping(false)
        appAiButton?.text = if (next) "Cloud app ✓" else "Cloud off"
        updateAiAvailability()
        showStatus(if (next) "Cloud AI enabled for this app" else "Cloud AI off • Local tools stay on device")
    }

    private fun updateAiAvailability() {
        if (!::status.isInitialized) return
        val privateField = isSensitiveField()
        val incognito = KeyboardPrefs.incognitoEnabled(this)
        if (privateField || incognito) pendingEntitySave = null
        val appAllowed = isAppAiAllowed()
        if (privateField || incognito) cancelLocalWriting()
        localWriterButton?.isEnabled = !privateField && !incognito
        KeyboardPrivacySession.protectedInput = privateField
        if (::keyboard.isInitialized) keyboard.setLearningAllowed(
            KeyboardPrivacyPolicy.canLearn(privateField, incognito, KeyboardPrefs.personalStorageAvailable(this)))
        aiButtons.forEach { it.isEnabled = !privateField && !incognito && appAllowed }
        if (::targetButton.isInitialized) targetButton.isEnabled = !privateField
        appAiButton?.isEnabled = !privateField
        appAiButton?.text = if (appAllowed) "Cloud app ✓" else "Cloud off"
        voiceButton?.isEnabled = !privateField && !incognito
        if (privateField) {
            dismissSentenceProposal(markChecked = false)
            status.text = if (clipboardAccess() == ClipboardPolicy.Access.OTP_ONLY) "OTP FIELD • code paste only • no learning or history" else "PRIVATE FIELD • Ana AI, voice, learning and clipboard are off"
            clearSuggestions()
        } else if (incognito) {
            dismissSentenceProposal(markChecked = false)
            status.text = "INCOGNITO • learning, clipboard history and Ana AI are off"
        } else if (!appAllowed) {
            dismissSentenceProposal(markChecked = false)
            status.text = "CLOUD AI OFF • Local tools and typing stay on device"
        } else {
            status.text = defaultStatus()
        }
    }

    private fun toggleVoiceTyping() {
        when {
            voiceFinalizing -> showStatus("Finishing dictation…")
            voiceListening -> finishVoiceTyping()
            else -> {
                voiceMode = VoiceMode.DICTATE
                voiceEditSource = null
                startVoiceTyping()
            }
        }
    }

    private fun startVoiceEditCommand() {
        if (voiceFinalizing) {
            showStatus("Finishing dictation…")
            return
        }
        if (voiceListening) {
            finishVoiceTyping()
            return
        }
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !isAppAiAllowed()) {
            showStatus("Voice edit is unavailable in this private context")
            return
        }
        val connection = currentInputConnection ?: return
        val selected = connection.getSelectedText(0)?.toString().orEmpty()
        if (selected.isBlank()) {
            showStatus("Select text first, then tap Voice edit")
            return
        }
        voiceMode = VoiceMode.EDIT_COMMAND
        voiceEditSource = ActionText(selected.take(8000), true)
        startVoiceTyping()
    }

    private fun setVoiceListeningUi(listening: Boolean) {
        voiceButton?.setImageResource(if (listening) R.drawable.ic_stop else R.drawable.ic_mic)
        voiceButton?.contentDescription = if (listening) "Stop voice typing" else "Voice typing"
        if (::keyboardBackdrop.isInitialized) keyboardBackdrop.setPlaybackAllowed(!listening && !voiceFinalizing)
    }

    private fun showVoiceLanguageMenu(anchor: View) {
        if (voiceListening || voiceFinalizing) { showStatus("Finish dictation before changing its language"); return }
        android.widget.PopupMenu(this, anchor).apply {
            VoiceLanguage.choices.forEach { (tag, label) ->
                menu.add(label).setOnMenuItemClickListener {
                    KeyboardPrefs.setSpokenLanguage(this@AnaKeyboardService, tag)
                    showStatus("Speech: $label • independent of keyboard layout")
                    true
                }
            }
            show()
        }
    }

    private fun startVoiceTyping() {
        val hadLocalWork = localWriter != null || localProposal != null
        cancelLocalWriting()
        if (hadLocalWork) setAiBusy(false)
        if (!KeyboardPrefs.voiceTypingEnabled(this)) { showStatus("Voice typing is turned off in settings"); return }
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) { showStatus("Voice typing is disabled in this private context"); return }
        if (voiceMode == VoiceMode.EDIT_COMMAND && (KeyboardPrefs.strictOfflineVoice(this) || !isAppAiAllowed())) {
            showStatus("Voice edit uses Cloud AI and is unavailable with strict offline voice"); return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, MicrophonePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            showStatus("Allow microphone permission, then tap the microphone again"); return
        }
        val connection = currentInputConnection ?: return
        connection.finishComposingText()
        composingBuffer.clear(); localCompositionActive = false
        voiceController?.cancel()
        voiceEpoch++
        val token = voiceEpoch
        val target = VoiceEditorTarget(connection, voiceEditorEpoch)
        voiceTarget = target
        voiceListening = true; voiceFinalizing = false
        setVoiceListeningUi(true)
        val controller = VoiceRecognitionController(this, object : VoiceRecognitionController.Events {
            private fun valid() = token == voiceEpoch && target.unchanged(currentInputConnection, voiceEditorEpoch) &&
                !isSensitiveField() && !KeyboardPrefs.incognitoEnabled(this@AnaKeyboardService)
            override fun status(message: String) {
                if (token != voiceEpoch) return
                if (message.startsWith("Finishing")) { voiceListening = false; voiceFinalizing = true }
                showStatus(message)
            }
            override fun partial(text: String) {
                if (!valid()) { stopVoiceTyping(false); return }
                // Preview outside the receiving editor: cancellation cannot erase selected text.
                showStatus("Heard • ${VoiceLanguage.label(KeyboardPrefs.spokenLanguage(this@AnaKeyboardService))}: ${text.take(180)}")
            }
            override fun result(text: String, incomplete: Boolean) {
                if (!valid()) { stopVoiceTyping(false); showStatus("Text field changed — dictation was not inserted"); return }
                voiceListening = false; voiceFinalizing = false; setVoiceListeningUi(false)
                if (voiceMode == VoiceMode.EDIT_COMMAND) {
                    if (incomplete) { voiceEditSource = null; voiceMode = VoiceMode.DICTATE; showStatus("Edit instruction was incomplete — please retry") }
                    else finishVoiceEditCommand(text)
                } else finishDictation(text, incomplete)
            }
            override fun failed(message: String) {
                if (token != voiceEpoch) return
                voiceListening = false; voiceFinalizing = false; setVoiceListeningUi(false)
                voiceEditSource = null; voiceMode = VoiceMode.DICTATE
                showStatus(message)
            }
        })
        voiceController = controller
        controller.start(VoiceRecognitionController.Options(
            KeyboardPrefs.spokenLanguage(this), KeyboardPrefs.strictOfflineVoice(this) || !isAppAiAllowed(), KeyboardPrefs.preferOnDeviceDictation(this)))
    }

    private fun cloudGlossary(): List<String> =
        (
            KeyboardPrefs.personalDictionary(this, cachedInputBadge) +
            KeyboardPrefs.sharedGlossaryTerms(this, cachedInputBadge)
        ).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(80)

    private fun commitDictationText(target: VoiceEditorTarget, token: Long, text: String, message: String) {
        voiceFinalizing = false
        setVoiceListeningUi(false)
        if (token != voiceEpoch || !target.unchanged(currentInputConnection, voiceEditorEpoch) ||
            isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) {
            showStatus("Text field changed — dictation was not inserted"); return
        }
        val inserted = text.isNotBlank() && target.insert(text.trim() + " ")
        clearSuggestions(); refreshShiftFromEditor()
        showStatus(if (inserted) message else "This editor did not accept dictation")
    }

    private fun finishDictation(raw: String, incomplete: Boolean = false) {
        val target = voiceTarget ?: return
        val token = voiceEpoch
        val cleanMode = KeyboardPrefs.dictationMode(this) == "clean"
        val baseUrl = KeyboardPrefs.baseUrl(this)
        val canUseCloud = cleanMode && !incomplete && !KeyboardPrefs.strictOfflineVoice(this) &&
            baseUrl.isNotBlank() && isAppAiAllowed() && !KeyboardPrefs.incognitoEnabled(this) && !isSensitiveField()
        if (!canUseCloud) {
            commitDictationText(target, token, raw, if (incomplete) "Partial transcript inserted — final result unavailable" else "Dictation inserted")
            return
        }
        voiceFinalizing = true
        val shield = KeyboardPrefs.privacyShieldEnabled(this)
        val language = VoiceLanguage.label(KeyboardPrefs.spokenLanguage(this))
        val glossary = cloudGlossary()
        showStatus("CLOUD AI • cleaning dictation${if (shield) " • Privacy Shield active" else ""}")
        runCloudWork {
            if (token != voiceEpoch || KeyboardPrefs.strictOfflineVoice(this) || KeyboardPrivacySession.protectedInput ||
                KeyboardPrefs.incognitoEnabled(this)) {
                mainHandler.post { if (token == voiceEpoch) commitDictationText(target, token, raw, "Exact dictation inserted") }
                return@runCloudWork
            }
            try {
                val result = AnaApi.cleanDictation(baseUrl, raw, language, shield, glossary)
                mainHandler.post {
                    if (token == voiceEpoch) commitDictationText(target, token, result.text, "Clean dictation inserted")
                }
            } catch (_: Exception) {
                mainHandler.post {
                    if (token == voiceEpoch) commitDictationText(target, token, raw, "Clean-up unavailable — exact dictation inserted")
                }
            }
        }
    }

    private fun finishVoiceEditCommand(command: String) {
        if (KeyboardPrefs.strictOfflineVoice(this) || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !isAppAiAllowed()) {
            voiceEditSource = null; voiceMode = VoiceMode.DICTATE
            showStatus("Cloud Voice edit is unavailable in this context"); return
        }
        val token = voiceEpoch
        val editorEpoch = voiceEditorEpoch
        val source = voiceEditSource
        voiceEditSource = null
        voiceMode = VoiceMode.DICTATE
        if (command.isBlank() || source == null) {
            showStatus(if (command.isBlank()) "No edit instruction heard" else "Select text first")
            return
        }
        val connection = currentInputConnection ?: return
        val selected = connection.getSelectedText(0)?.toString().orEmpty()
        if (selected != source.text) {
            showStatus("Selection changed — Voice edit cancelled")
            return
        }
        val baseUrl = KeyboardPrefs.baseUrl(this)
        if (baseUrl.isBlank()) {
            showStatus("Set your Ana address in keyboard settings first")
            return
        }
        val shield = KeyboardPrefs.privacyShieldEnabled(this)
        setAiBusy(true)
        showStatus(if (shield) "CLOUD AI • Voice edit • Privacy Shield active" else "CLOUD AI • Voice edit")
        runCloudWork {
            if (token != voiceEpoch || KeyboardPrefs.strictOfflineVoice(this) || KeyboardPrivacySession.protectedInput || KeyboardPrefs.incognitoEnabled(this)) {
                mainHandler.post { setAiBusy(false) }
                return@runCloudWork
            }
            try {
                val result = AnaApi.voiceEdit(baseUrl, source.text, command, KeyboardPrefs.target(this), shield, cloudGlossary())
                mainHandler.post {
                    if (token != voiceEpoch || editorEpoch != voiceEditorEpoch || KeyboardPrefs.strictOfflineVoice(this) || isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || currentInputConnection !== connection || connection.getSelectedText(0)?.toString() != source.text) {
                        setAiBusy(false)
                        showStatus("Selection changed — Ana left it untouched")
                        return@post
                    }
                    connection.commitText(result.text, 1)
                    setAiBusy(false)
                    showStatus(if (result.shieldedCount > 0) "Voice edit applied • Privacy Shield protected ${result.shieldedCount}" else "Voice edit applied")
                    clearSuggestions()
                    refreshShiftFromEditor()
                }
            } catch (error: Exception) {
                mainHandler.post {
                    setAiBusy(false)
                    showStatus(error.message ?: "Voice edit failed")
                }
            }
        }
    }

    private fun finishVoiceTyping() {
        if (!voiceListening) return
        voiceController?.stop()
    }

    private fun stopVoiceTyping(showMessage: Boolean) {
        voiceEpoch++
        voiceController?.cancel(); voiceController = null
        voiceTarget = null
        voiceListening = false; voiceFinalizing = false
        voiceEditSource = null; voiceMode = VoiceMode.DICTATE
        setVoiceListeningUi(false)
        if (showMessage) showStatus("Voice typing cancelled")
    }

    private data class ActionText(val text: String, val selected: Boolean)
    private data class ExplicitActionText(val editorText: String, val aiText: String, val selected: Boolean)

    private fun actionText(): ActionText? {
        val connection = currentInputConnection ?: return null
        val selected = connection.getSelectedText(0)?.toString().orEmpty()
        if (selected.isNotBlank()) return ActionText(selected.take(8000), true)

        val before = connection.getTextBeforeCursor(8000, 0)?.toString().orEmpty()
        if (before.isBlank()) return null
        val lineStart = before.lastIndexOf('\n') + 1
        val draft = before.substring(lineStart).takeLast(8000)
        return if (draft.isBlank()) null else ActionText(draft, false)
    }

    private fun explicitActionText(): ExplicitActionText? {
        val source = actionText() ?: return null
        val connection = currentInputConnection ?: return null
        val proposal = pendingSentenceProposal
        var aiText = source.text

        if (!source.selected && proposal != null && proposal.connection === connection) {
            val tail = connection.getTextBeforeCursor(proposal.suffix.length, 0)?.toString().orEmpty()
            val sameDraft = tail == proposal.suffix &&
                source.text.trimEnd().equals(proposal.original.trimEnd(), ignoreCase = false)
            if (sameDraft) aiText = proposal.corrected
        }

        // An explicit toolbar command owns this text now. Invalidate any
        // background paragraph check and remove its proposal so it cannot
        // compete with Translate / Write / tone actions later.
        smartSentenceToken++
        mainHandler.removeCallbacks(smartSentenceRunnable)
        dismissReplyProposal()
        dismissSentenceProposal(markChecked = false)
        explicitAiActionInFlight = true
        return ExplicitActionText(source.text, aiText, source.selected)
    }

    private fun finishExplicitAiAction() {
        explicitAiActionInFlight = false
        // Do not immediately re-run Smart Correction on the result of an
        // explicit action. Normal typing will schedule the next check.
        smartSentenceToken++
        mainHandler.removeCallbacks(smartSentenceRunnable)
        dismissSentenceProposal(markChecked = false)
    }

    private fun currentDraftLine(connection: InputConnection): String {
        val before = connection.getTextBeforeCursor(8000, 0)?.toString().orEmpty()
        val lineStart = before.lastIndexOf('\n') + 1
        return before.substring(lineStart).takeLast(8000)
    }

    private fun primaryClipboardText(): String {
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) return ""
        return try {
            val clip = clipboardManager.primaryClip
            if (clip == null || clip.itemCount == 0) ""
            else clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty().take(8000)
        } catch (_: Exception) {
            ""
        }
    }

    private fun clipboardWasRecentlyCopied(text: String): Boolean {
        if (text.isBlank()) return false
        val item = KeyboardPrefs.clipboardItems(this).firstOrNull { it.text == text }
        val age = item?.let { System.currentTimeMillis() - it.createdAt } ?: Long.MAX_VALUE
        return age in 0..(10L * 60L * 1000L)
    }

    private fun replyRequestSource(): ReplyRequestSource? {
        val connection = currentInputConnection ?: return null
        val selected = connection.getSelectedText(0)?.toString().orEmpty()
        if (selected.isNotBlank()) {
            return ReplyRequestSource(selected.take(8000), "", selected, true, false)
        }

        val draft = currentDraftLine(connection)
        // Only on explicit Reply: read the foreground app's visible non-editable text.
        // Password fields, incognito and app-level AI blocks are checked by runReplyAction.
        val screenText = if (AnaScreenContextService.isConnected() && isAppAiAllowed()) {
            AnaScreenContextService.visibleText(currentAppPackage())
        } else null
        if (!screenText.isNullOrBlank()) {
            return ReplyRequestSource(screenText, draft.take(1200), draft, false, draft.isBlank())
        }
        val clipboard = primaryClipboardText()
        val freshClipboard = clipboard.isNotBlank() && clipboardWasRecentlyCopied(clipboard)

        if (freshClipboard && !draft.trim().equals(clipboard.trim(), ignoreCase = false)) {
            if (draft.isBlank()) {
                return ReplyRequestSource(clipboard, "", "", false, true)
            }
            if (draft.length <= 1200) {
                return ReplyRequestSource(clipboard, draft, draft, false, false)
            }
        }

        if (draft.isNotBlank()) return ReplyRequestSource(draft.take(8000), "", draft, false, false)
        if (clipboard.isNotBlank()) return ReplyRequestSource(clipboard, "", "", false, true)
        return null
    }

    private fun runReplyAction() {
        cancelLocalWriting()
        if (isSensitiveField()) {
            showStatus("Ana AI is disabled in private fields")
            return
        }
        if (KeyboardPrefs.incognitoEnabled(this)) {
            showStatus("Ana AI is disabled in Incognito mode")
            return
        }
        if (!isAppAiAllowed()) {
            showStatus("Ana AI is off for this app")
            return
        }

        val baseUrl = KeyboardPrefs.baseUrl(this)
        if (baseUrl.isBlank()) {
            showStatus("Open Ana Keyboard settings and set your Ana address")
            return
        }

        val source = replyRequestSource()
        if (source == null) {
            showStatus("Copy or select the message you want to reply to, then tap Reply")
            return
        }

        smartSentenceToken++
        mainHandler.removeCallbacks(smartSentenceRunnable)
        dismissSentenceProposal(markChecked = false)
        dismissReplyProposal()
        explicitAiActionInFlight = true

        val connection = currentInputConnection ?: run {
            finishExplicitAiAction()
            return
        }
        val target = KeyboardPrefs.target(this)
        val shieldEnabled = KeyboardPrefs.privacyShieldEnabled(this)
        setAiBusy(true)
        showStatus(if (shieldEnabled) "CLOUD AI • drafting reply in $target… • Privacy Shield active" else "CLOUD AI • drafting reply in $target…")

        runCloudWork {
            try {
                val result = AnaApi.reply(baseUrl, source.message, source.instruction, target, shieldEnabled, cloudGlossary())
                mainHandler.post {
                    if (currentInputConnection !== connection) {
                        finishExplicitAiAction()
                        setAiBusy(false)
                        showStatus("Text field changed — reply was not inserted")
                        return@post
                    }

                    val stillMatches = when {
                        source.selected -> connection.getSelectedText(0)?.toString() == source.editorText
                        source.insertOnly -> currentDraftLine(connection).isBlank()
                        source.editorText.isNotEmpty() -> connection.getTextBeforeCursor(source.editorText.length, 0)?.toString() == source.editorText
                        else -> true
                    }
                    if (!stillMatches) {
                        finishExplicitAiAction()
                        setAiBusy(false)
                        showStatus("Draft changed — Ana left it untouched")
                        return@post
                    }

                    pendingReplyProposal = ReplyProposal(
                        reply = result.text,
                        editorText = source.editorText,
                        selected = source.selected,
                        insertOnly = source.insertOnly,
                        connection = connection,
                        shieldedCount = result.shieldedCount
                    )
                    correctionPreviewText.text = "Reply:\n\n" + result.text
                    correctionPreview.visibility = View.VISIBLE
                    setAiBusy(false)
                    showStatus("Reply ready — read it, then Accept or Reject")
                }
            } catch (error: Exception) {
                mainHandler.post {
                    finishExplicitAiAction()
                    setAiBusy(false)
                    showStatus(error.message ?: "Ana could not draft the reply")
                }
            }
        }
    }

    private fun cancelLocalWriting() {
        localWriterEpoch++
        val active = localWriter != null || localProposal != null
        localWriter?.close(); localWriter = null; localProposal = null
        if (active) {
            explicitAiActionInFlight = false
            if (::correctionPreview.isInitialized) correctionPreview.visibility = View.GONE
        }
    }

    private fun showLocalWritingMenu() {
        val anchor = localWriterButton ?: return
        val menu = android.widget.PopupMenu(this, anchor)
        LocalWritingPolicy.Action.entries.forEach { action ->
            menu.menu.add(if (action == LocalWritingPolicy.Action.TRANSLATE) "Translate → ${KeyboardPrefs.target(this)}" else action.label)
                .setOnMenuItemClickListener { runLocalWriting(action); true }
        }
        menu.menu.add("Install / manage local model").setOnMenuItemClickListener {
            startActivity(Intent(this, MainActivity::class.java).putExtra("screen", "local_writing").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }
        menu.menu.add("Cancel local work").setOnMenuItemClickListener {
            cancelLocalWriting(); setAiBusy(false); showStatus("Local writing cancelled • original text retained"); true
        }
        menu.show()
    }

    private fun runLocalWriting(action: LocalWritingPolicy.Action) {
        if (CloudActivity.aiActive || (explicitAiActionInFlight && localWriter == null && localProposal == null)) {
            showStatus("Finish or reject the current Cloud AI proposal before starting Local writing"); return
        }
        cancelLocalWriting()
        stopVoiceTyping(false)
        if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this)) {
            showStatus("Local writing is paused in this private context"); return
        }
        if (!LocalModelStore.ready(this)) {
            LocalModelStore.check(this)
            showStatus("Install / verify the optional model in Local writing settings. No cloud fallback."); return
        }
        val source = explicitActionText() ?: run { showStatus("Select or type a short passage first"); return }
        val language = getSharedPreferences("ana_keyboard_settings", MODE_PRIVATE).getString("local_writing_language", "en") ?: "en"
        val prompt = try { LocalWritingPolicy.prompt(source.aiText, action, language, if (action == LocalWritingPolicy.Action.TRANSLATE) KeyboardPrefs.target(this) else language) }
        catch (error: Exception) { finishExplicitAiAction(); showStatus(error.message ?: "Unsupported local request"); return }
        val connection = currentInputConnection ?: run { finishExplicitAiAction(); return }
        val target = LocalWritingTarget(connection, voiceEditorEpoch, source.editorText, source.selected)
        if (!target.unchanged(currentInputConnection, voiceEditorEpoch)) {
            finishExplicitAiAction(); showStatus("This editor cannot provide a stable passage for Local writing"); return
        }
        val epoch = localWriterEpoch
        val client = LocalWriterClient(this)
        localWriter = client
        setAiBusy(true)
        showStatus("LOCAL WRITING • on-device model • review before insertion")
        client.start(prompt) { result ->
            if (epoch != localWriterEpoch) return@start
            localWriter = null
            explicitAiActionInFlight = false
            setAiBusy(false)
            if (isSensitiveField() || KeyboardPrefs.incognitoEnabled(this) || !target.unchanged(currentInputConnection, voiceEditorEpoch)) {
                showStatus("Draft or privacy changed • local result discarded"); return@start
            }
            if (result.error.isNotBlank()) { showStatus(result.error); return@start }
            if (result.text.isBlank()) { showStatus("Local model returned no suggestion"); return@start }
            localProposal = LocalProposal(target, result.text)
            explicitAiActionInFlight = true
            correctionPreviewText.text = "Local model suggestion • review carefully:\n\n${result.text}"
            correctionPreview.visibility = View.VISIBLE
            showStatus("Local suggestion ready • Accept or Reject • ${result.elapsedMs / 1000.0}s")
        }
    }

    private fun runAnaAction(action: AnaApi.Action) {
        cancelLocalWriting()
        if (action == AnaApi.Action.REPLY) {
            runReplyAction()
            return
        }
        if (isSensitiveField()) {
            showStatus("Ana AI is disabled in private fields")
            return
        }
        if (KeyboardPrefs.incognitoEnabled(this)) {
            showStatus("Ana AI is disabled in Incognito mode")
            return
        }
        if (!isAppAiAllowed()) {
            showStatus("Ana AI is off for this app")
            return
        }
        val baseUrl = KeyboardPrefs.baseUrl(this)
        if (baseUrl.isBlank()) {
            showStatus("Open Ana Keyboard settings and set your Ana address")
            return
        }
        val source = explicitActionText()
        if (source == null) {
            val message = when (action) {
                AnaApi.Action.WRITE -> "Type or dictate what you want to write, then tap Write"
                AnaApi.Action.REPLY -> "Copy or select the message you want to reply to, then tap Reply"
                AnaApi.Action.FIX -> "Type or select the message you want Ana to correct"
                else -> "Type or select some text first"
            }
            showStatus(message)
            return
        }

        val connection = currentInputConnection ?: return
        val target = KeyboardPrefs.target(this)
        val shieldEnabled = KeyboardPrefs.privacyShieldEnabled(this)
        setAiBusy(true)
        val busyMessage = when (action) {
            AnaApi.Action.WRITE -> "CLOUD AI • writing in $target…"
            AnaApi.Action.REPLY -> "CLOUD AI • drafting reply in $target…"
            AnaApi.Action.FIX -> "CLOUD AI • correcting to $target…"
            AnaApi.Action.TRANSLATE -> "CLOUD AI • translating to $target…"
            AnaApi.Action.SHORTER -> "CLOUD AI • shortening…"
            AnaApi.Action.FORMAL -> "CLOUD AI • making formal…"
            AnaApi.Action.FRIENDLY -> "CLOUD AI • making friendly…"
            AnaApi.Action.DU -> "CLOUD AI • converting to Du…"
            AnaApi.Action.SIE -> "CLOUD AI • converting to Sie…"
            else -> "CLOUD AI • working…"
        }
        showStatus(if (shieldEnabled) "$busyMessage • Privacy Shield active" else busyMessage)

        runCloudWork {
            try {
                val result = AnaApi.transform(baseUrl, source.aiText, action, target, shieldEnabled, cloudGlossary())
                mainHandler.post {
                    if (currentInputConnection !== connection) {
                        finishExplicitAiAction()
                        setAiBusy(false)
                        showStatus("Text field changed — result was not inserted")
                        return@post
                    }
                    val stillMatches = if (source.selected) {
                        connection.getSelectedText(0)?.toString() == source.editorText
                    } else {
                        connection.getTextBeforeCursor(source.editorText.length, 0)?.toString() == source.editorText
                    }
                    if (!stillMatches) {
                        finishExplicitAiAction()
                        setAiBusy(false)
                        showStatus("Draft changed — Ana left it untouched")
                        return@post
                    }

                    if (source.selected) connection.commitText(result.text, 1)
                    else {
                        connection.deleteSurroundingText(source.editorText.length, 0)
                        connection.commitText(result.text, 1)
                    }
                    finishExplicitAiAction()
                    setAiBusy(false)
                    showStatus(if (result.shieldedCount > 0) "Done • Privacy Shield protected ${result.shieldedCount}" else "Done")
                    clearSuggestions()
                    refreshShiftFromEditor()
                }
            } catch (error: Exception) {
                mainHandler.post {
                    finishExplicitAiAction()
                    setAiBusy(false)
                    showStatus(error.message ?: "Ana request failed")
                }
            }
        }
    }

    private fun setAiBusy(busy: Boolean) {
        if (busy) {
            aiButtons.forEach { it.isEnabled = false }
            if (::targetButton.isInitialized) targetButton.isEnabled = false
        } else {
            updateAiAvailability()
        }
    }

    private fun runCloudWork(pool: java.util.concurrent.ExecutorService = executor, work: () -> Unit) {
        val request = CloudRequest(work)
        try { pool.execute(request) }
        catch (_: java.util.concurrent.RejectedExecutionException) { request.finish() }
    }

    private fun defaultStatus(): String = when {
        CloudActivity.aiActive -> "CLOUD AI • HTTPS • " + if (KeyboardPrefs.privacyShieldEnabled(this)) "masking enabled" else "masking off"
        CloudActivity.syncActive -> "CLOUD SYNC • account learning"
        localWriter != null -> "LOCAL WRITING • isolated on-device model • Cancel in Local menu"
        clipboardAccess() == ClipboardPolicy.Access.OTP_ONLY -> "OTP FIELD • code paste only • no learning or history"
        isSensitiveField() -> "PRIVATE INPUT • learning, clipboard and cloud tools paused"
        KeyboardPrefs.incognitoEnabled(this) -> "INCOGNITO • local typing only"
        voiceListening -> if (voiceController?.onDevice == true) "VOICE • on-device recognition" else "VOICE • system service may use network"
        !KeyboardPrefs.personalStorageAvailable(this) -> "LOCAL • personal memory loading or locked"
        !isAppAiAllowed() -> "LOCAL • Cloud AI off for this app"
        else -> "LOCAL • On-device typing"
    }

    private fun showStatus(message: String) {
        if (!::status.isInitialized) return
        status.text = message
        mainHandler.removeCallbacksAndMessages(STATUS_TOKEN)
        mainHandler.postAtTime({
            if (!isSensitiveField() && !voiceListening && !voiceFinalizing) status.text = defaultStatus()
        }, STATUS_TOKEN, SystemClock.uptimeMillis() + 2600)
    }

    override fun onDestroy() {
        cancelLocalWriting()
        finishEntitySession()
        inlineAutofill?.newSession()
        cancelPendingGlide()
        stopVoiceTyping(false)
        if (::keyboardBackdrop.isInitialized) keyboardBackdrop.dispose()
        SecurePreferences.removeStateListener(privateStorageChanged)
        CloudActivity.removeListener(cloudActivityChanged)
        KeyboardPrivacySession.protectedInput = false
        clipboardSession.close()
        try { clipboardManager.removePrimaryClipChangedListener(clipboardListener) } catch (_: Exception) {}
        suggestionEngine.close()
        executor.shutdownNow().filterIsInstance<CloudRequest>().forEach { it.finish() }
        smartSentenceExecutor.shutdownNow().filterIsInstance<CloudRequest>().forEach { it.finish() }
        feedbackExecutor.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private val STATUS_TOKEN = Any()
    }
}


