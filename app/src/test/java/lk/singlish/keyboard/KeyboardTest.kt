package lk.singlish.keyboard

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.io.File

/** Presses real key positions on the real keyboard service, connected to a real text field. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h720dp-xhdpi")
class KeyboardTest {
    private val service = Robolectric.buildService(KeyboardService::class.java).create().get()
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private lateinit var field: EditText
    private lateinit var view: KeyboardView
    private lateinit var panel: Panel
    private val prefs = Prefs(service)

    private fun lay(v: View, width: Int, height: Int = 0) {
        val exact = View.MeasureSpec.EXACTLY
        v.measure(View.MeasureSpec.makeMeasureSpec(width, exact), if (height == 0) 0 else View.MeasureSpec.makeMeasureSpec(height, exact))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun texts(v: View): List<TextView> =
        if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else listOfNotNull(v as? TextView)

    private fun open(type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE) {
        field = EditText(activity).apply { inputType = type }
        activity.setContentView(field)
        field.requestFocus()
        val info = EditorInfo()
        val ic = field.onCreateInputConnection(info)
        service.onCreateInputMethodInterface().startInput(ic, info)
        panel = service.onCreateInputView() as Panel
        view = panel.keys
        lay(panel, 720)
        service.onStartInputView(info, false)
    }

    private fun press(match: (Key) -> Boolean) {
        val (x, y) = view.centre(match)
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            MotionEvent.obtain(now, now, action, x, y, 0).let { view.dispatchTouchEvent(it); it.recycle() }
        }
    }

    private fun code(c: Int) = press { it.code == c }

    private fun type(s: String) = s.forEach { ch ->
        when {
            ch == ' ' -> code(Code.SPACE)
            ch.isUpperCase() -> { SystemClock.sleep(1000); code(Code.SHIFT); press { it.text == ch.lowercase() } }
            else -> press { it.code == Code.TEXT && it.text == ch.toString() }
        }
    }

    /** Ends the small fade-in, which has no frames here. */
    private fun showNow(v: View) {
        v.animate().cancel()
        v.alpha = 1f
        v.translationY = 0f
        if (v is ViewGroup) for (i in 0 until v.childCount) showNow(v.getChildAt(i))
    }

    private fun shot(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val dir = File(System.getProperty("shots") ?: return).apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun vibratesEvenWhenThePhoneHasTouchVibrationOff() {
        android.provider.Settings.System.putInt(service.contentResolver, "haptic_feedback_enabled", 0)
        assertFalse(prefs.vibrate) // follows the phone until it is chosen here
        prefs.vibrate = true
        open()
        val motor = shadowOf(service.getSystemService(android.os.Vibrator::class.java))
        type("q")
        assert(motor.isVibrating || motor.effectId == android.os.VibrationEffect.EFFECT_CLICK) { "no vibration" }
        assertEquals("ද්", field.text.toString())
    }

    @Test fun singlishSentence() {
        open()
        type("mama gedhara yanavaa")
        assertEquals("මම ගෙදර යනවා", field.text.toString())
        code(Code.SPACE)
        type("kaNa")
        assertEquals("මම ගෙදර යනවා කණ", field.text.toString())
    }

    @Test fun backspaceUndoesOneKeyThenDeletes() {
        open()
        type("kaa")
        assertEquals("කා", field.text.toString())
        code(Code.DELETE)
        assertEquals("ක", field.text.toString())
        code(Code.DELETE)
        assertEquals("ක්", field.text.toString())
        code(Code.DELETE)
        assertEquals("", field.text.toString())
        type("ma")
        assertEquals("ම", field.text.toString())
    }

    @Test fun switchToEnglishAndBack() {
        open()
        type("mama")
        code(Code.LANGUAGE)
        type(" ok ")
        code(Code.LANGUAGE)
        type("oba")
        assertEquals("මම ok ඔබ", field.text.toString())
    }

    @Test fun symbolsEndTheWord() {
        open()
        type("mama")
        code(Code.SYMBOLS)
        type("1?")
        code(Code.SPACE)
        assertEquals(Page.LETTERS, view.page)
        type("oba")
        assertEquals("මම1? ඔබ", field.text.toString())
    }

    @Test fun clearedFieldStartsFresh() {
        open()
        type("mama")
        field.setText("") // what a chat app does when the message is sent
        service.onUpdateSelection(2, 2, 0, 0, -1, -1)
        type("oba")
        assertEquals("ඔබ", field.text.toString())
    }

    @Test fun lateReportOfPreviousWordIsIgnored() {
        open()
        type("mama m")
        service.onUpdateSelection(0, 0, 3, 3, -1, -1)
        type("a")
        assertEquals("මම ම", field.text.toString())
    }

    @Test fun passwordsAreEnglish() {
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertFalse(view.singlish)
        type("abc")
        assertEquals("abc", field.text.toString())
    }

    @Test fun numberRow() {
        prefs.extraRow = ExtraRow.NUMBERS
        open()
        type("mama2025")
        assertEquals("මම2025", field.text.toString())
    }

    @Test fun clipboardPastesAndForgets() {
        open()
        val manager = service.getSystemService(ClipboardManager::class.java)
        for (text in listOf("ආයුබෝවන්", "hello", "ආයුබෝවන්")) manager.setPrimaryClip(ClipData.newPlainText("", text))
        shadowOf(Looper.getMainLooper()).idle()
        type("mama")
        panel.show(Sheet.CLIPBOARD)
        lay(panel, 720)
        shot(panel, "clipboard")
        assertEquals(1, texts(panel).count { it.text.toString() == "ආයුබෝවන්" })
        texts(panel).first { it.text.toString() == "hello" }.performClick()
        assertEquals("මමhello", field.text.toString())
        assertEquals(Sheet.NONE, panel.sheet)
        panel.show(Sheet.CLIPBOARD)
        texts(panel).first { it.text.toString() == prefs.localized().getString(R.string.clear_all) }.performClick()
        assertEquals("[]", prefs.clips)
    }

    @Test fun voiceWritesWords() {
        open()
        type("mama")
        shadowOf(service.application).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        shadowOf(service.packageManager).addOrUpdateService(ServiceInfo().apply { packageName = "voice"; name = "Voice" })
        shadowOf(service.packageManager).addIntentFilterForService(ComponentName("voice", "Voice"), IntentFilter("android.speech.RecognitionService"))
        service.onVoice()
        val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        assertEquals("si-LK", recognizer.lastRecognizerIntent.getStringExtra("android.speech.extra.LANGUAGE"))
        fun words(s: String) = Bundle().apply { putStringArrayList("results_recognition", arrayListOf(s)) }
        recognizer.triggerOnPartialResults(words(" ගෙදර"))
        recognizer.triggerOnResults(words(" ගෙදර යනවා"))
        assertEquals("මම ගෙදර යනවා ", field.text.toString())
        type("oba")
        assertEquals("මම ගෙදර යනවා ඔබ", field.text.toString())
    }

    @Test fun voiceNeedsPermissionFirst() {
        open()
        service.onVoice()
        assertEquals(MainActivity.ASK_MICROPHONE, shadowOf(service.application).nextStartedActivity.action)
    }

    @Test fun saysWhereTheVoiceGoesBeforeAskingForTheMicrophone() {
        val a = Robolectric.buildActivity(MainActivity::class.java, android.content.Intent(MainActivity.ASK_MICROPHONE)).setup().get()
        fun asked() = shadowOf(a).lastRequestedPermission
        assertEquals(null, asked())
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assert(texts(dialog.window!!.decorView).any { it.text.toString() == a.getString(R.string.microphone_why) })
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(android.Manifest.permission.RECORD_AUDIO, asked().requestedPermissions.single())
    }

    @Test fun settingsApplyNextTimeItOpens() {
        open()
        prefs.theme = Theme.DARK
        service.onStartInputView(EditorInfo().apply { inputType = 1 }, false)
        val f = KeyboardService::class.java.getDeclaredField("panel").apply { isAccessible = true }
        assert(f.get(service) !== panel)
    }

    @Test fun pictureBehindKeys() {
        val b = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 3000f, 2000f, intArrayOf(0xFFFF8A3D.toInt(), 0xFF7B2FF7.toInt(), 0xFF00B3A4.toInt()), null, Shader.TileMode.CLAMP) })
        val source = File(service.cacheDir, "in.jpg")
        source.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        Picture.save(service, Uri.fromFile(source), prefs.picture)
        assert(Picture.ready(prefs.picture)!!.width <= 2160)
        prefs.extraRow = ExtraRow.NUMBERS
        open()
        shot(panel, "picture")
    }

    @Test fun screenshots() {
        open()
        shot(panel, "light")
        code(Code.SYMBOLS)
        shot(panel, "symbols")
    }

    @Test @Config(qualifiers = "+night") fun screenshotDark() { open(); shot(panel, "dark") }

    private fun words() = texts(panel).filter { it.visibility == View.VISIBLE && it.parent === texts(panel)[0].parent }.map { it.text.toString() }

    private fun swipe(match: (Key) -> Boolean, dx: Float, dy: Float) {
        val (x, y) = view.centre(match)
        val now = SystemClock.uptimeMillis()
        for ((action, part) in listOf(MotionEvent.ACTION_DOWN to 0f, MotionEvent.ACTION_MOVE to 0.5f, MotionEvent.ACTION_MOVE to 1f, MotionEvent.ACTION_UP to 1f)) {
            MotionEvent.obtain(now, now, action, x + dx * part, y + dy * part, 0).let { view.dispatchTouchEvent(it); it.recycle() }
        }
    }

    @Test fun shortcutsExpandAndUndo() {
        open()
        code(Code.LANGUAGE)
        type("gm")
        assertEquals("Good morning", words()[1])
        type(" ")
        assertEquals("Good morning ", field.text.toString())
        code(Code.DELETE)
        assertEquals("gm", field.text.toString().lowercase())
        field.setText("")
        open()
        prefs.useShortcuts = false
        open()
        type("bs ")
        assertEquals("bs ", field.text.toString())
    }

    @Test fun shortcutInSinglish() { open(); type("bs "); assertEquals("බුදු සරණයි ", field.text.toString()) }

    @Test fun doubleSpaceMakesAFullStop() {
        open()
        type("mama  ")
        assertEquals("මම. ", field.text.toString())
        prefs.doubleSpace = false
        open()
        type("mama  ")
        assertEquals("මම  ", field.text.toString())
    }

    @Test fun suggestsCommonWordsHoweverSpelt() {
        open()
        type("gedar")
        assertEquals("ගෙදර", words()[1])
        shot(panel, "suggestions")
        texts(panel).first { it.text.toString() == "ගෙදර" }.performClick()
        assertEquals("ගෙදර ", field.text.toString())
        type("qavas")
        assert("දවස" in words()) { words().toString() }
        code(Code.LANGUAGE)
        field.setText("")
        type("definately")
        assertEquals("definitely", words()[1])
    }

    @Test fun learnsOnlyWhenAskedAndTwice() {
        open()
        type("nimesh nimesh nimesh ")
        val learned = Words(service, KeyboardService.loadEngine(service))
        assertEquals(emptyList<String>(), learned.saved())
        prefs.learn = true
        open()
        type("nimesh ")
        assertEquals(emptyList<String>(), learned.saved())
        type("nimesh ")
        assertEquals(1, Words(service, KeyboardService.loadEngine(service)).saved().size)
        type("nime")
        assertEquals("නිමෙශ්".length, words()[1].length)
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        type("secret secret secret ")
        assertEquals(1, Words(service, KeyboardService.loadEngine(service)).saved().size)
    }

    @Test fun backupAndRestore() {
        val words = Words(service, KeyboardService.loadEngine(service))
        repeat(3) { words.learn("නිමල්") }
        prefs.shortcuts = prefs.shortcuts + Shortcut("OMW", "On my way")
        val file = Uri.fromFile(File(service.cacheDir, "backup.json"))
        val screen = Robolectric.buildActivity(WordsActivity::class.java).setup().get()
        screen.write(file)
        words.clear()
        prefs.shortcuts = emptyList()
        Robolectric.buildActivity(WordsActivity::class.java).setup().get().read(file)
        assertEquals(listOf("නිමල්"), Words(service, KeyboardService.loadEngine(service)).saved())
        assertEquals("On my way", prefs.shortcuts.first { it.short == "OMW" }.full)
    }

    @Test fun gestures() {
        open()
        type("ka")
        swipe({ it.text == "n" }, 0f, -90f)
        type("a")
        assertEquals("කණ", field.text.toString())
        type(" mama")
        swipe({ it.code == Code.DELETE }, -160f, 0f)
        assertEquals("කණ ", field.text.toString())
        swipe({ it.code == Code.DELETE }, -160f, 0f)
        assertEquals("", field.text.toString())
        prefs.gestures = false
        open()
        swipe({ it.text == "n" }, 0f, -90f)
        assertEquals("ජ්", field.text.toString()) // the key above, as before
    }

    @Test fun slidingOnSpaceMovesInsteadOfTyping() {
        open()
        type("mama")
        swipe({ it.code == Code.SPACE }, -120f, 0f)
        assertEquals("මම", field.text.toString())
        prefs.spaceCursor = false
        open()
        type("mama")
        code(Code.SPACE)
        assertEquals("මම ", field.text.toString())
    }

    @Test fun emojiRowAndAllThemes() {
        prefs.extraRow = ExtraRow.BOTH
        for (theme in Theme.values()) {
            prefs.theme = theme
            open()
            press { it.text == "🙏" }
            assertEquals("🙏", field.text.toString())
            shot(panel, "theme-${theme.name.lowercase()}")
        }
    }

    @Test fun leavesRoomForTheSystemButtons() {
        open()
        val keys = panel.height
        fun bars(navigation: Int, caption: Int) = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, navigation))
            .setInsets(WindowInsets.Type.captionBar(), Insets.of(0, 0, 0, caption)).build()
        // Gestures with the switcher shown, gestures without it, and three buttons.
        for ((insets, room) in listOf(bars(48, 96) to 96, bars(48, 0) to 48, bars(96, 0) to 96)) {
            panel.dispatchApplyWindowInsets(insets)
            lay(panel, 720)
            assertEquals(keys + room, panel.height)
        }
        shot(panel, "system-buttons")
    }

    private fun checkArrangements(width: Int, name: String) {
        for (arrange in Arrange.values()) {
            prefs.setArrange(arrange)
            open()
            lay(panel, width)
            // Every key of every page still types itself and none lies over another.
            for (page in Page.values()) {
                for (key in Layouts.rows(page, ExtraRow.NONE).flatten().filter { it.code == Code.TEXT }) {
                    view.page = page
                    val before = field.text.length
                    press { it.text == key.text }
                    assert(field.text.length > before) { "$arrange $page ${key.text}" }
                    code(Code.ENTER)
                }
            }
            view.page = Page.LETTERS
            field.setText("")
            service.onUpdateSelection(9, 9, 0, 0, -1, -1)
            type("mama")
            assertEquals("මම", field.text.toString())
            assert(panel.height < service.resources.displayMetrics.heightPixels * 0.6) { "too high: ${panel.height}" }
            type(" ")
            shot(panel, "arrange-$name-${arrange.name.lowercase()}")
        }
    }

    @Test fun arrangements() = checkArrangements(720, "upright")

    @Test @Config(qualifiers = "w720dp-h360dp-land-xhdpi") fun arrangementsLying() {
        prefs.extraRow = ExtraRow.BOTH
        checkArrangements(1440, "lying")
        assertEquals(Arrange.FULL, prefs.arrange(lying = false)) // kept apart from the upright phone
    }

    @Test fun flipAndFullButtons() {
        prefs.setArrange(Arrange.LEFT)
        open()
        code(Code.TO_RIGHT)
        assertEquals(Arrange.RIGHT, prefs.arrange())
        open()
        code(Code.FULL)
        assertEquals(Arrange.FULL, prefs.arrange())
    }

    @Test fun toolsSheet() {
        prefs.learn = true
        open()
        type("nimesh nimesh ")
        val app = shadowOf(service.application)
        fun tap(id: Int) = texts(panel).first { it.text.toString() == prefs.localized().getString(id) }.let { t ->
            generateSequence<View>(t) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        }
        fun look(name: String) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)); lay(panel, 720); showNow(panel); shot(panel, "tools-$name") }
        for (language in listOf("en", "si")) {
            prefs.language = language
            open()
            panel.show(Sheet.TOOLS)
            look(language)
            tap(R.string.use_shortcuts)
            look("shortcuts-$language")
            panel.show(Sheet.WORDS)
            look("words-$language")
            panel.show(Sheet.GESTURES)
            look("gestures-$language")
        }
        panel.show(Sheet.SHORTCUTS)
        texts(panel).first { it.text.toString() == "Good night" }.let { (it.parent as View).performClick() }
        assertEquals("Good night", field.text.toString())
        panel.show(Sheet.GESTURES)
        tap(R.string.double_space)
        assertFalse(prefs.doubleSpace)
        panel.show(Sheet.TOOLS)
        tap(R.string.arrange_split)
        assertEquals(Arrange.SPLIT, prefs.arrange())
        for ((name, screen) in listOf(R.string.themes to ThemeActivity::class.java, R.string.settings to SettingsActivity::class.java)) {
            panel.show(Sheet.TOOLS)
            tap(name)
            assertEquals(screen.name, app.nextStartedActivity.component!!.className)
        }
        panel.show(Sheet.SHORTCUTS)
        texts(panel).first { it.text.startsWith("+") }.let { (it.parent as View).performClick() }
        assertEquals(ShortcutsActivity.ADD, app.nextStartedActivity.action)
    }

    private fun find(v: View, match: (View) -> Boolean): View? =
        if (match(v)) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it), match) } }

    @Test fun emojiBoard() {
        val app = service.application
        assert(Emojis.load(app).size == 8 && Emojis.load(app).all { it.size > 50 }) { Emojis.load(app).map { it.size }.toString() }
        open()
        fun tap(name: String) = find(panel) { it.contentDescription == name }!!.performClick()
        fun board() = find(panel) { it is EmojiBoard } as EmojiBoard
        fun pick(i: Int) = board().grid.let { it.performItemClick(null, i, i.toLong()) }
        fun look(name: String) { lay(panel, 720); showNow(panel); shot(panel, "emoji-$name") }
        type("mama")
        panel.showSuggestions(emptyList())
        tap("Emoji")
        assertEquals(Sheet.EMOJI, panel.sheet)
        look("faces")
        pick(0)
        assertEquals("මම😀", field.text.toString())
        tap("Food")
        look("food")
        tap("Flags")
        look("flags")
        tap("Used last")
        assertEquals("😀", (board().grid.adapter.getItem(0) as Emojis.Emoji).text)
        // A long press offers skin tones, and picking one goes back to the group.
        tap("Faces and people")
        val hand = (0 until board().grid.adapter.count).first { (board().grid.adapter.getItem(it) as Emojis.Emoji).text == "👋" }
        board().grid.onItemLongClickListener!!.onItemLongClick(board().grid, null, hand, 0)
        assertEquals(6, board().grid.adapter.count)
        look("tones")
        pick(5)
        assertEquals("මම😀👋🏿", field.text.toString())
        assert(board().grid.adapter.count > 100)
        assertEquals(listOf("👋🏿", "😀"), prefs.recentEmojis)
        tap("Back to the keys".takeIf { n -> find(panel) { it.contentDescription == n } != null } ?: prefs.localized().getString(R.string.back_to_keys))
        assertEquals(Sheet.NONE, panel.sheet)
        type("mama")
        assertEquals("මම😀👋🏿මම", field.text.toString())
    }

    @Test @Config(qualifiers = "w720dp-h360dp-land-xhdpi") fun emojiBoardLying() {
        Emojis.load(service.application)
        open()
        panel.show(Sheet.EMOJI)
        lay(panel, 1440)
        showNow(panel)
        shot(panel, "emoji-lying")
    }

    @Test @Config(qualifiers = "w320dp-h533dp-hdpi") fun barFitsOnANarrowPhone() {
        open()
        lay(panel, 480)
        val settings = find(panel) { it.contentDescription == prefs.localized().getString(R.string.settings) }!!
        assert(settings.right <= 480 && settings.width >= 36 * 1.5f) { "${settings.left}..${settings.right}" }
    }

    /** The pictures for the Play Store page: a text field with the keyboard under it, 1080 pixels wide. */
    @Test @Config(qualifiers = "w360dp-h540dp-xxhdpi") fun storePictures() {
        fun picture(name: String, words: String, setUp: () -> Unit = {}, then: () -> Unit = {}) {
            service.getSharedPreferences("settings", 0).edit().clear().commit()
            setUp()
            open()
            type(words)
            then()
            (field.parent as ViewGroup).removeView(field)
            field.apply { textSize = 24f; background = null; gravity = android.view.Gravity.TOP; isCursorVisible = false; setPadding(60, 60, 60, 60); setTextColor(0xFF101B2D.toInt()) }
            val page = android.widget.LinearLayout(activity).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setBackgroundColor(0xFFFFFFFF.toInt())
                addView(field, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
                addView(panel, android.widget.LinearLayout.LayoutParams(-1, -2))
            }
            activity.setContentView(page)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            lay(page, 1080, 1620)
            showNow(page)
            shot(page, "store-$name")
            page.removeAllViews()
        }
        picture("typing", "mama gedhara yanavaa. oba enavadha")
        picture("english", "", setUp = { prefs.theme = Theme.LAGOON; prefs.extraRow = ExtraRow.NUMBERS }) { code(Code.LANGUAGE); type("Good morning") }
        picture("moving", "suba dhavasak ", setUp = { prefs.theme = Theme.AURORA; prefs.extraRow = ExtraRow.BOTH })
        picture("split", "kohomadha ", setUp = { prefs.theme = Theme.PADDY; prefs.setArrange(Arrange.SPLIT) })
        Emojis.load(service.application)
        picture("emoji", "suba upan dhinayak ") { panel.show(Sheet.EMOJI) }
        picture("tools", "sthuthiyi ", then = { panel.show(Sheet.TOOLS) })
        for ((name, type) in listOf("themes" to ThemeActivity::class.java, "home" to MainActivity::class.java)) {
            prefs.language = "en"
            val root = screen(type, "store-$name", 1620).window.decorView
            lay(root, 1080, 1620)
            shot(root, "store-$name")
        }
    }

    @Test fun popupIsDrawn() {
        prefs.theme = Theme.LAGOON
        open()
        val (x, y) = view.centre { it.text == "t" }
        val now = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0))
        SystemClock.sleep(200)
        shot(panel, "popup")
    }

    @Test fun seasonsFollowTheDate() {
        fun on(month: Int, day: Int) = Season.now(java.util.Calendar.getInstance().apply { set(2027, month, day) })
        assertEquals(listOf(Season.AVURUDU, Season.VESAK, Season.CHRISTMAS, null), listOf(on(3, 14), on(4, 20), on(11, 25), on(6, 1)))
        for (season in Season.values()) {
            val b = Bitmap.createBitmap(720, 432, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(0xFF33404D.toInt()); SeasonPainter(season, 2f).draw(this, 720f, 432f, 0.5f) }
            File(System.getProperty("shots") ?: return, "season-${season.name.lowercase()}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun skies() {
        for (part in DayPart.values()) {
            val sky = SkyView(activity, part)
            activity.setContentView(sky)
            lay(sky, 720, 1440)
            shot(sky, "sky-start")
            SystemClock.sleep(3500)
            shot(sky, "sky-${part.name.lowercase()}")
        }
        assertEquals(listOf(DayPart.NIGHT, DayPart.MORNING, DayPart.AFTERNOON, DayPart.EVENING, DayPart.NIGHT), listOf(4, 5, 12, 16, 19).map { DayPart.now(it) })
    }

    private fun screen(type: Class<out Activity>, name: String, height: Int = 1440): Activity {
        val a = Robolectric.buildActivity(type).setup().get()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4))
        val root = a.window.decorView
        lay(root, 720, height)
        shot(root, name)
        return a
    }

    @Test fun firstOpening() {
        val a = screen(MainActivity::class.java, "welcome")
        val all = { texts(a.window.decorView) }
        val part = DayPart.now()
        assert(all().any { it.text.toString() == prefs.localized("en").getString(part.greeting) })
        all().first { it.text.toString() == "සිංහල" }.performClick()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        assert(all().any { it.text.toString() == prefs.localized("si").getString(part.greeting) })
        lay(a.window.decorView, 720, 1440)
        shot(a.window.decorView, "welcome-si")
        all().first { it.text.toString() == "ඊළඟ" }.performClick()
        assertEquals("si", prefs.language)
        val setup = screen(MainActivity::class.java, "setup")
        texts(setup.window.decorView).first { it.text.toString() == "පස්සේ කරන්නම්" }.performClick()
        lay(setup.window.decorView, 720, 1440)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4))
        shot(setup.window.decorView, "home")
        assert(texts(setup.window.decorView).any { it.text.toString() == "© 2026 MR digital" })
    }

    @Test fun appScreens() {
        for (language in listOf("en", "si")) {
            prefs.language = language
            screen(ThemeActivity::class.java, "themes-$language")
            screen(ThemeActivity::class.java, "themes-long-$language", 3000)
            screen(SettingsActivity::class.java, "settings-$language", 4400)
            screen(ShortcutsActivity::class.java, "shortcuts-$language")
            screen(WordsActivity::class.java, "words-$language")
            screen(AboutActivity::class.java, "about-$language")
            screen(GuideActivity::class.java, "guide-$language")
        }
    }

    @Test @Config(qualifiers = "+night") fun appScreenDark() {
        prefs.language = "si"
        screen(SettingsActivity::class.java, "settings-dark")
        screen(ThemeActivity::class.java, "themes-dark")
    }
}
