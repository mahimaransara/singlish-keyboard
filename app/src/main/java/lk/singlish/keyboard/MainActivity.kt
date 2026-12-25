package lk.singlish.keyboard

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The first screens (greeting and language, then turning the keyboard on), and after that the home screen. */
class MainActivity : Screen() {
    private enum class Step { WELCOME, SETUP, HOME }

    private val manager get() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
    private var step: Step? = null
    private var skipped = false
    private var enabled = false
    private var refreshSetup: () -> Unit = {}

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        skipped = state?.getBoolean("skipped") ?: false
        next()
        if (state == null) askMicrophone(intent)
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putBoolean("skipped", skipped)
    }

    private fun isEnabled() = manager.enabledInputMethodList.any { it.packageName == packageName }
    private fun isChosen() = isEnabled() && Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty().startsWith("$packageName/")

    private var homeWasChosen = false

    private fun next() {
        val now = when {
            prefs.language == null -> Step.WELCOME
            !isChosen() && !skipped -> Step.SETUP
            else -> Step.HOME
        }
        // The home screen also shows whether this is the phone's keyboard, so it is drawn again when that changes.
        val chosen = isChosen()
        if (now == step && (now != Step.HOME || chosen == homeWasChosen)) return
        homeWasChosen = chosen
        step = now
        when (now) {
            Step.WELCOME -> welcome()
            Step.SETUP -> setup()
            Step.HOME -> home()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The system's lists cover this screen, so this is when a choice made there shows up.
        if (!hasFocus) return
        next()
        refreshSetup()
    }

    // ---- 1. greeting and language ----

    private fun welcome() {
        var language = "en"
        val greeting = text("", 38f, bold = true).apply { setTextColor(-1); setShadowLayer(8 * dp, 0f, 2 * dp, 0x66000000) }
        val subtitle = text("", 16f).apply { setTextColor(-1); setShadowLayer(6 * dp, 0f, dp, 0x80000000.toInt()) }
        val question = text("", 15f, bold = true).apply { gravity = Gravity.CENTER; setPadding(px(16), px(4), px(16), 0) }
        val proceed = button(R.string.next) { prefs.language = language; restart() }

        fun write(change: String) {
            language = change
            val texts = prefs.localized(change)
            greeting.text = texts.getString(DayPart.now().greeting)
            subtitle.text = texts.getString(R.string.welcome)
            question.text = texts.getString(R.string.choose_language)
            proceed.text = texts.getString(R.string.next)
        }
        write(language)
        val sheet = column().apply {
            background = shape(colour(R.color.card), 26)
            setPadding(px(8), px(16), px(8), px(12))
            add(question)
            choice(listOf("English", "සිංහල"), 0) { i ->
                greeting.animate().alpha(0f).setDuration(120).withEndAction {
                    write(if (i == 0) "en" else "si")
                    greeting.animate().alpha(1f).duration = 200
                }
            }
            val side = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            side.setMargins(px(14), px(6), px(14), 0)
            addView(proceed, side)
        }
        val content = column().apply {
            setPadding(px(20), px(24), px(20), px(4))
            add(greeting)
            add(subtitle, top = 4)
            addView(View(context), LinearLayout.LayoutParams(0, px(40), 1f))
            add(sheet)
            add(copyright(-1).apply { setShadowLayer(4 * dp, 0f, dp, 0x80000000.toInt()) })
        }
        behindSky(content)
    }

    private fun behindSky(content: LinearLayout) {
        val front = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        setContentView(sky(ViewGroup.LayoutParams.MATCH_PARENT) { addView(front) })
        fitSystemBars(front)
        arrive(content)
    }

    /** Opens the app again in the language that was just chosen. */
    private fun restart() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
        fade()
    }

    // ---- 2. turning the keyboard on ----

    private fun setup() {
        val first = button(R.string.enable) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        val second = button(R.string.choose) { manager.showInputMethodPicker() }
        val explain = text("", 16f).apply { gravity = Gravity.CENTER; setPadding(px(16), px(4), px(16), px(8)) }
        val number = text("", 14f, bold = true).apply { gravity = Gravity.CENTER; setTextColor(colour(R.color.accent)) }
        fun write() {
            enabled = isEnabled()
            number.setText(if (enabled) R.string.step_2 else R.string.step_1)
            explain.setText(if (enabled) R.string.setup_choose else R.string.setup_enable)
            first.visibility = if (enabled) View.GONE else View.VISIBLE
            second.visibility = if (enabled) View.VISIBLE else View.GONE
        }
        write()
        refreshSetup = { if (step == Step.SETUP && enabled != isEnabled()) write() }
        behindSky(column().apply {
            setPadding(px(20), px(24), px(20), px(4))
            add(text(getString(R.string.setup_title), 28f, bold = true).apply { setTextColor(-1); setShadowLayer(8 * dp, 0f, 2 * dp, 0x66000000) })
            addView(View(context), LinearLayout.LayoutParams(0, px(40), 1f))
            add(column().apply {
                background = shape(colour(R.color.card), 26)
                setPadding(px(16), px(16), px(16), px(8))
                add(number)
                add(explain)
                add(first)
                add(second)
                add(text(getString(R.string.later), 15f, faint = true).apply {
                    gravity = Gravity.CENTER
                    minHeight = px(48)
                    background = ripple()
                    setOnClickListener { skipped = true; next() }
                })
            })
            add(copyright(-1).apply { setShadowLayer(4 * dp, 0f, dp, 0x80000000.toInt()) })
        })
    }

    // ---- 3. home ----

    private fun home() {
        val content = column().apply {
            setPadding(px(16), px(4), px(16), px(16))
            if (!isChosen()) {
                card {
                    add(text(getString(R.string.setup_missing)).apply { setPadding(px(16), px(10), px(16), px(10)) })
                    link(R.string.setup_now) { skipped = false; next() }
                }
            }
            add(LinearLayout(context).apply {
                addView(tile(R.drawable.ic_themes, R.string.themes, R.string.themes_note, ThemeActivity::class.java), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { rightMargin = px(6) })
                addView(tile(R.drawable.ic_settings, R.string.settings, R.string.settings_note, SettingsActivity::class.java), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = px(6) })
            }, top = 12)
            heading(R.string.try_title)
            tryBox()
            card {
                link(R.string.guide, R.string.guide_note) { open(GuideActivity::class.java) }
            }
            add(copyright(), top = 12)
        }
        val head = sky(px(210)) {
            addView(text(getString(DayPart.now().greeting), 30f, bold = true).apply {
                setTextColor(-1)
                setShadowLayer(8 * dp, 0f, 2 * dp, 0x66000000)
                setPadding(px(20), px(44), px(20), 0)
            })
        }
        val all = column().apply { add(head); add(content) }
        val root = FrameLayout(this).apply { addView(ScrollView(context).apply { addView(all) }) }
        setContentView(root)
        fitSystemBars(root, top = false) // the sky reaches behind the status bar
        arrive(content)
    }

    private fun tile(image: Int, title: Int, note: Int, screen: Class<out Screen>) = column().apply {
        background = ripple(shape(colour(R.color.card), 22), 22)
        setPadding(px(16), px(18), px(16), px(18))
        addView(android.widget.ImageView(context).apply { setImageResource(image); setColorFilter(colour(R.color.accent)) }, LinearLayout.LayoutParams(px(30), px(30)))
        add(text(getString(title), 19f, bold = true), top = 10)
        add(text(getString(note), 13f, faint = true), top = 2)
        setOnClickListener { open(screen) }
    }

    // ---- microphone ----

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        askMicrophone(intent)
    }

    /** The keyboard itself cannot ask for a permission, so its microphone button opens this screen. */
    private fun askMicrophone(intent: Intent?) {
        if (intent?.action != ASK_MICROPHONE || Build.VERSION.SDK_INT < 23) return
        // Google Play wants people told where their voice goes before the system asks for the microphone.
        AlertDialog.Builder(this).setTitle(R.string.voice).setMessage(R.string.microphone_why)
            .setPositiveButton(R.string.agree) { _, _ -> requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
            .setNegativeButton(R.string.later, null).show()
    }

    override fun onRequestPermissionsResult(request: Int, permissions: Array<String>, results: IntArray) {
        if (results.isNotEmpty()) toast(if (results[0] == 0) R.string.microphone_ready else R.string.microphone_refused)
    }

    companion object {
        const val ASK_MICROPHONE = "lk.singlish.keyboard.ASK_MICROPHONE"
    }
}
