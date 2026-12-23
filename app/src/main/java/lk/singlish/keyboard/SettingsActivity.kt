package lk.singlish.keyboard

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

class SettingsActivity : Screen() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page(R.string.settings) {
            heading(R.string.languages)
            card {
                choice(listOf("English", "සිංහල"), if (prefs.language == "si") 1 else 0) { i ->
                    val now = if (i == 0) "en" else "si"
                    if (now != prefs.language) { prefs.language = now; recreate(); fade() }
                }
            }
            heading(R.string.extra_row)
            card {
                choice(listOf(R.string.row_none, R.string.row_numbers, R.string.row_emoji, R.string.row_both).map { getString(it) }, prefs.extraRow.ordinal) { prefs.extraRow = ExtraRow.values()[it] }
            }
            val arrangements = Arrange.values().map { getString(it.title) }
            for ((title, lying) in listOf(R.string.arrange_lying to true, R.string.arrange_upright to false)) {
                heading(title)
                card { choice(arrangements, prefs.arrange(lying).ordinal, perRow = 3) { prefs.setArrange(Arrange.values()[it], lying) } }
            }
            heading(R.string.sinhala_font)
            card {
                val fonts = SinhalaFont.values().toList()
                choice(listOf(getString(R.string.font_phone), "යල්දෙවි", "අභය", "ගැමුණු"), prefs.font.ordinal, faces = fonts.map { prefs.typeface(it) }) { prefs.font = fonts[it] }
                add(text(getString(R.string.font_note), 13f, faint = true).apply { setPadding(px(16), 0, px(16), px(8)) })
            }
            heading(R.string.typing)
            card {
                toggle(R.string.suggest, R.string.suggest_note, prefs.suggest) { prefs.suggest = it }
                toggle(R.string.spelling, R.string.spelling_note, prefs.spelling) { prefs.spelling = it }
                toggle(R.string.learn, R.string.learn_note, prefs.learn) { prefs.learn = it }
                link(R.string.words) { open(WordsActivity::class.java) }
                toggle(R.string.use_shortcuts, R.string.use_shortcuts_note, prefs.useShortcuts) { prefs.useShortcuts = it }
                link(R.string.shortcuts) { open(ShortcutsActivity::class.java) }
                toggle(R.string.double_space, R.string.double_space_note, prefs.doubleSpace) { prefs.doubleSpace = it }
                toggle(R.string.space_cursor, R.string.space_cursor_note, prefs.spaceCursor) { prefs.spaceCursor = it }
                toggle(R.string.gestures, R.string.gestures_note, prefs.gestures) { prefs.gestures = it }
                toggle(R.string.clipboard, R.string.clipboard_note, prefs.clipboard) { prefs.clipboard = it; if (!it) prefs.clips = "[]" }
            }
            heading(R.string.key_press)
            card {
                val buzz = Buzz(this@SettingsActivity)
                toggle(R.string.vibrate, if (buzz.works) null else R.string.no_motor, prefs.vibrate) { prefs.vibrate = it; if (it) buzz.play() }
                toggle(R.string.sound, null, prefs.sound) { prefs.sound = it }
                toggle(R.string.popup, R.string.popup_note, prefs.popup) { prefs.popup = it }
                toggle(R.string.seasonal, R.string.seasonal_note, prefs.seasonal) { prefs.seasonal = it }
            }
            heading(R.string.try_title)
            tryBox()
            heading(R.string.about)
            card {
                link(R.string.guide, R.string.guide_note) { open(GuideActivity::class.java) }
                link(R.string.about) { open(AboutActivity::class.java) }
            }
            add(copyright(), top = 12)
        }
    }
}

/** A list with a delete button on each line, and buttons above it. */
abstract class ListScreen : Screen() {
    protected fun LinearLayout.item(title: String, note: String?, edit: (() -> Unit)?, delete: () -> Unit) = add(LinearLayout(context).apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        minimumHeight = px(56)
        setPadding(px(16), px(6), px(4), px(6))
        addView(column().apply {
            addView(text(title, bold = note != null))
            if (note != null) addView(text(note, 15f, faint = true))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(icon(R.drawable.ic_close, R.string.delete, delete).apply { contentDescription = "${getString(R.string.delete)} $title" }, LinearLayout.LayoutParams(px(48), px(48)))
        if (edit != null) { background = ripple(); setOnClickListener { edit() } }
    })

    protected fun LinearLayout.empty(id: Int) = add(text(getString(id), faint = true).apply { setPadding(px(16), px(14), px(16), px(14)) })
}

class ShortcutsActivity : ListScreen() {
    private lateinit var list: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page(R.string.shortcuts) {
            add(text(getString(R.string.shortcuts_note), 14f, faint = true))
            add(button(R.string.shortcut_add) { edit(null) }, top = 14)
            list = card {}
        }
        fill()
        if (state == null && intent.action == ADD) edit(null)
    }

    private fun fill(): Unit = list.run {
        removeAllViews()
        val all = prefs.shortcuts
        if (all.isEmpty()) empty(R.string.shortcuts_empty)
        for (s in all) item(s.short, s.full, { edit(s) }) { prefs.shortcuts = all - s; fill() }
    }

    private fun edit(old: Shortcut?) {
        val short = field(R.string.shortcut_short).apply { setText(old?.short); setSingleLine() }
        val full = field(R.string.shortcut_full).apply { setText(old?.full); maxLines = 4 }
        val box = column().apply { setPadding(px(20), px(12), px(20), 0); add(short); add(full, top = 10) }
        AlertDialog.Builder(this).setTitle(R.string.shortcut_add).setView(box).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val key = short.text.toString().trim()
                val text = full.text.toString().trim()
                // Only letters: that is what the keyboard treats as one word.
                if (key.isEmpty() || text.isEmpty() || !key.all { it in 'a'..'z' || it in 'A'..'Z' }) {
                    toast(R.string.shortcut_wrong)
                } else {
                    prefs.shortcuts = prefs.shortcuts.filter { it.short != old?.short && !it.short.equals(key, true) } + Shortcut(key, text)
                    fill()
                }
            }.show()
    }

    companion object {
        /** Opens the box for a new shortcut at once. */
        const val ADD = "lk.singlish.keyboard.ADD_SHORTCUT"
    }
}

class WordsActivity : ListScreen() {
    private val words by lazy { Words(this, KeyboardService.loadEngine(this)) }
    private lateinit var list: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page(R.string.words) {
            add(text(getString(R.string.words_note), 14f, faint = true))
            card {
                link(R.string.backup, R.string.backup_note) {
                    launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "singlish-keyboard-backup.json"), BACKUP)
                }
                link(R.string.restore, R.string.restore_note) {
                    launch(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), RESTORE)
                }
            }
            list = card {}
        }
        fill()
    }

    private fun fill(): Unit = list.run {
        removeAllViews()
        val all = words.saved()
        if (all.isEmpty()) {
            empty(R.string.words_empty)
            return@run
        }
        for (word in all.take(SHOWN)) item(word, null, null) { words.remove(word); fill() }
        link(R.string.clear_all) {
            AlertDialog.Builder(this@WordsActivity).setMessage(R.string.words_clear_ask).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear_all) { _, _ -> words.clear(); fill() }.show()
        }
        Unit
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (result != RESULT_OK || uri == null) return
        val done = try {
            if (request == BACKUP) write(uri) else read(uri)
            true
        } catch (e: Exception) { // A file that is not our backup, or that cannot be reached.
            false
        }
        toast(if (!done) R.string.backup_failed else if (request == BACKUP) R.string.backup_done else R.string.restore_done)
        fill()
    }

    internal fun write(uri: Uri) {
        val file = JSONObject()
            .put("words", JSONArray(words.export().map { (count, text) -> JSONArray(listOf(count, text)) }))
            .put("shortcuts", JSONArray(prefs.shortcuts.map { JSONArray(listOf(it.short, it.full)) }))
        contentResolver.openOutputStream(uri, "wt")!!.use { it.write(file.toString().toByteArray()) }
    }

    /** Adds to what is already on the phone and never removes anything. */
    internal fun read(uri: Uri) {
        val file = JSONObject(contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
        fun pairs(name: String) = file.getJSONArray(name).let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
        val restored = pairs("words").map { it.getInt(0) to it.getString(1) }
        val shortcuts = pairs("shortcuts").map { Shortcut(it.getString(0), it.getString(1)) }
        words.import(restored)
        val mine = prefs.shortcuts
        prefs.shortcuts = mine + shortcuts.filter { s -> mine.none { it.short.equals(s.short, true) } }
    }

    private companion object {
        const val BACKUP = 3
        const val RESTORE = 4
        const val SHOWN = 300
    }
}
