package lk.singlish.keyboard

import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

class KeyboardService : InputMethodService(), KeyboardView.Listener, Panel.Actions {
    private val engine by lazy { loadEngine(this) }
    private val typist by lazy { Typist(engine) { currentInputConnection }.also { it.onWord = ::onWord } }
    private val words by lazy { Words(this, engine) }
    private val prefs by lazy { Prefs(this) }
    private val clips by lazy { Clips(this, prefs) }
    private val voice by lazy { Voice(this, { currentInputConnection }) { message, listening -> panel?.showMessage(message, listening) } }
    private var panel: Panel? = null
    private var look: List<Any?>? = null
    private val view get() = panel?.keys
    private var lastShift = 0L
    private var lastSpace = 0L
    private var autoShift = false

    // Settings read once per field, so typing never waits for them.
    private var suggest = false
    private var learn = false
    private var remember = false // keep the emojis used last; not in private browsing
    private var spelling = false
    private var doubleSpace = false
    private var suggestedFor: String? = null
    private var shortcuts = emptyList<Shortcut>()

    override fun onCreate() {
        super.onCreate()
        clips.start()
    }

    override fun onDestroy() {
        voice.stop()
        clips.stop()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        voice.stop()
        look = prefs.look()
        return Panel(this, prefs, clips, engine::hint, this).also {
            it.keys.listener = this
            panel = it
        }
    }

    /** The full-screen editor hides the app in landscape, so never use it. */
    override fun onEvaluateFullscreenMode() = false

    /**
     * Android hides the keys while a hardware keyboard is connected, and emulators always report one.
     * Singlish cannot be typed on those keys, so always show ours.
     */
    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        if (!restarting) voice.stop()
        typist.forget()
        typist.singlish = prefs.singlish && !needsEnglish(info.inputType)
        typist.plain = needsEnglish(info.inputType)
        val open = !typist.plain && info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
        suggest = open && prefs.suggest
        spelling = prefs.spelling
        remember = !typist.plain && info.imeOptions and NO_LEARNING == 0
        learn = open && prefs.learn && info.imeOptions and NO_LEARNING == 0
        if (suggest) Thread { words.warm() }.start()
        shortcuts = if (open && prefs.useShortcuts) prefs.shortcuts else emptyList()
        doubleSpace = prefs.doubleSpace && !typist.plain
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // The settings changed since the keyboard was drawn.
        if (panel != null && look != prefs.look()) setInputView(onCreateInputView())
        val p = panel ?: return
        val v = p.keys
        p.showLanguage(typist.singlish)
        v.options = options()
        if (!restarting) {
            p.show(Sheet.NONE)
            p.showMessage(null, false)
            v.page = if (isNumberField(info)) Page.SYMBOLS else Page.LETTERS
            if (prefs.seasonal) p.playSeason()
        }
        p.setVoiceVisible(!isPassword(info.inputType))
        v.shift = Shift.OFF
        autoCapital()
        suggestedFor = null
        updateSuggestions()
    }

    private fun options() = KeyOptions(prefs.vibrate, prefs.sound, prefs.popup, prefs.gestures, prefs.spaceCursor)

    override fun onFinishInputView(finishing: Boolean) {
        voice.stop()
        super.onFinishInputView(finishing)
    }

    override fun onFinishInput() {
        typist.forget()
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, wordStart: Int, wordEnd: Int) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, wordStart, wordEnd)
        typist.onSelectionChanged(newStart, newEnd, wordStart, wordEnd)
        autoCapital()
        updateSuggestions()
    }

    override fun onKey(key: Key) {
        val v = view ?: return
        voice.stop()
        panel?.showMessage(null, false)
        when (key.code) {
            Code.TEXT -> {
                typist.type(v.output(key))
                if (v.shift == Shift.ONCE) v.shift = Shift.OFF
            }
            Code.SPACE -> {
                space()
                if (v.page != Page.LETTERS && !isNumberField(currentInputEditorInfo)) v.page = Page.LETTERS
            }
            Code.DELETE -> if (!typist.backspace()) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            Code.ENTER -> enter()
            Code.SHIFT -> shift(v)
            Code.LANGUAGE -> onLanguage()
            Code.TO_LEFT -> arrange(Arrange.LEFT)
            Code.TO_RIGHT -> arrange(Arrange.RIGHT)
            Code.FULL -> arrange(Arrange.FULL)
            Code.LETTERS -> v.page = Page.LETTERS
            Code.SYMBOLS -> v.page = Page.SYMBOLS
            Code.SYMBOLS_MORE -> v.page = Page.SYMBOLS_MORE
        }
        updateSuggestions()
    }

    private fun arrange(value: Arrange) {
        prefs.setArrange(value)
        onChanged()
    }

    override fun onChanged() {
        val p = panel ?: return
        p.keys.options = options()
        doubleSpace = prefs.doubleSpace && !typist.plain
        // Not at once: the key that asked for it is still being let go.
        if (look != prefs.look()) p.post { if (isInputViewShown) onStartInputView(currentInputEditorInfo, true) }
    }

    override fun savedWords() = words.saved()

    override fun onOpen(screen: Class<*>, action: String?) = openSettings(action, screen)

    override fun onLanguage() {
        val p = panel ?: return
        typist.finish()
        typist.singlish = !typist.singlish
        prefs.singlish = typist.singlish
        p.showLanguage(typist.singlish)
        p.keys.shift = Shift.OFF
        p.keys.page = Page.LETTERS
        p.show(Sheet.NONE)
        autoCapital()
    }

    private fun shortcut() = typist.typed.let { typed -> shortcuts.firstOrNull { it.short.equals(typed, ignoreCase = true) } }

    private fun space() {
        val now = SystemClock.uptimeMillis()
        val twice = now - lastSpace < 600
        lastSpace = now
        val shortcut = shortcut()
        when {
            shortcut != null -> typist.expand(shortcut.full)
            twice && doubleSpace && typist.fullStop() -> lastSpace = 0
            else -> typist.type(" ")
        }
    }

    private fun onWord(word: String) {
        if (learn) words.learn(word)
    }

    private fun updateSuggestions() {
        val p = panel ?: return
        val typed = typist.typed
        if (typed == suggestedFor) return
        suggestedFor = typed
        if (typed.isEmpty()) return p.showSuggestions(emptyList())
        val list = listOfNotNull(shortcut()?.full) +
            if (suggest) words.suggest(typed, typist.shown, typist.singlish, spelling) else emptyList()
        p.showSuggestions(list.take(3))
    }

    override fun onSuggestion(text: String) {
        typist.replace(text)
        if (shortcuts.none { it.full == text }) onWord(text)
        updateSuggestions()
    }

    override fun onEmoji(emoji: String) {
        view?.feedback(Key(Code.TEXT, emoji))
        typist.type(emoji)
        if (remember) prefs.recentEmojis = (listOf(emoji) + prefs.recentEmojis).distinct().take(40)
        updateSuggestions()
    }

    override fun onDelete() {
        val key = Key(Code.DELETE)
        view?.feedback(key)
        onKey(key)
    }

    override fun onLongPress(key: Key): Boolean {
        if (key.code != Code.LANGUAGE) return false
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        return true
    }

    override fun onGesture(gesture: Gesture, key: Key) {
        when (gesture) {
            Gesture.CAPITAL -> typist.type(key.text.uppercase())
            Gesture.DELETE_WORD -> typist.deleteWord()
            Gesture.HIDE -> requestHideSelf(0)
        }
        updateSuggestions()
    }

    /** Arrow keys move over whole letters, also where a Sinhala letter is several characters. */
    override fun onCursor(step: Int) {
        val ic = currentInputConnection ?: return
        typist.finish()
        // At the end of the text an arrow key would leave the field.
        val next = if (step < 0) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0)
        if (!next.isNullOrEmpty()) sendDownUpKeyEvents(if (step < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
        updateSuggestions()
    }

    private fun shift(v: KeyboardView) {
        val now = SystemClock.uptimeMillis()
        v.shift = when {
            v.shift == Shift.LOCKED -> Shift.OFF
            now - lastShift < 350 -> Shift.LOCKED
            v.shift == Shift.ONCE -> Shift.OFF
            else -> Shift.ONCE
        }
        autoShift = false
        lastShift = now
    }

    private fun enter() {
        val word = typist.shown
        typist.finish()
        if (word.isNotEmpty()) onWord(word)
        // Runs the field's own action (send, search ...), or adds a new line when it has none.
        if (!sendDefaultEditorAction(true)) currentInputConnection?.commitText("\n", 1)
    }

    /** English starts sentences with a capital. In Singlish a capital is a different letter, so never there. */
    private fun autoCapital() {
        val v = view ?: return
        if (typist.singlish || v.shift == Shift.LOCKED || !isInputViewShown) return
        val type = currentInputEditorInfo?.inputType ?: return
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return
        val caps = currentInputConnection?.getCursorCapsMode(type) ?: 0
        // Never undo a shift the user pressed.
        if (caps != 0) v.shift = Shift.ONCE else if (autoShift) v.shift = Shift.OFF
        autoShift = caps != 0
    }

    override fun onVoice() {
        if (voice.listening) return voice.stop()
        if (!voice.allowed()) return openSettings(MainActivity.ASK_MICROPHONE)
        typist.finish()
        voice.start(typist.singlish)
    }

    override fun onHome() = openSettings(null)

    override fun onSettings() = openSettings(null, SettingsActivity::class.java)

    private fun openSettings(action: String?, screen: Class<*> = MainActivity::class.java) {
        requestHideSelf(0)
        startActivity(Intent(this, screen).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    override fun onPaste(text: String) {
        typist.insert(text)
        updateSuggestions()
    }

    private fun isNumberField(info: EditorInfo?) = when ((info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> true
        else -> false
    }

    companion object {
        /** EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, which has a name only from Android 8: private browsing. */
        private const val NO_LEARNING = 0x1000000

        fun loadEngine(context: Context) =
            SinglishEngine(context.assets.open("singlish_rules.json").use { it.readBytes().decodeToString() })

        fun isPassword(inputType: Int): Boolean {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }

        /** Passwords, e-mail and web addresses are never Sinhala. */
        fun needsEnglish(inputType: Int): Boolean {
            if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT || isPassword(inputType)) return true
            return when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI -> true
                else -> false
            }
        }
    }
}
