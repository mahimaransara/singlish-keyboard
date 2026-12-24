package lk.singlish.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.provider.Settings
import java.io.File
import java.util.Locale
import org.json.JSONArray

enum class ExtraRow(val rows: Int) { NONE(0), NUMBERS(1), EMOJI(1), BOTH(2) }

/** Where the keys sit: across the whole width, gathered in one place, or in two halves. */
enum class Arrange(val title: Int) {
    FULL(R.string.arrange_full),
    LEFT(R.string.arrange_left),
    MIDDLE(R.string.arrange_middle),
    RIGHT(R.string.arrange_right),
    SPLIT(R.string.arrange_split),
}

enum class SinhalaFont(val file: String?) { PHONE(null), YALDEVI("yaldevi"), ABHAYA("abhaya"), GEMUNU("gemunu") }

class Shortcut(val short: String, val full: String)

/** Everything the user can change. The keyboard reads it each time it opens. */
class Prefs(private val context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun flag(key: String, default: Boolean) = store.getBoolean(key, default)
    private fun put(key: String, value: Boolean) = store.edit().putBoolean(key, value).apply()
    private fun put(key: String, value: String) = store.edit().putString(key, value).apply()
    private fun name(key: String) = store.getString(key, null)

    /** "si" or "en"; null until the user has chosen. */
    var language: String?
        get() = name("language")
        set(value) = put("language", value ?: "en")

    var singlish: Boolean
        get() = flag("singlish", true)
        set(value) = put("singlish", value)

    var theme: Theme
        get() = Theme.values().firstOrNull { it.name == name("theme") } ?: Theme.PHONE
        set(value) = put("theme", value.name)

    var extraRow: ExtraRow
        get() = ExtraRow.values().firstOrNull { it.name == name("extra_row") }
            ?: if (flag("number_row", false)) ExtraRow.NUMBERS else ExtraRow.NONE // the setting of version 0.2
        set(value) = put("extra_row", value.name)

    val lying get() = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** Kept apart for the phone held upright and lying on its side, because they suit different places. */
    fun arrange(lying: Boolean = this.lying) = Arrange.values().firstOrNull { it.name == name(arrangeKey(lying)) } ?: Arrange.FULL
    fun setArrange(value: Arrange, lying: Boolean = this.lying) = put(arrangeKey(lying), value.name)
    private fun arrangeKey(lying: Boolean) = if (lying) "arrange_lying" else "arrange"

    var font: SinhalaFont
        get() = SinhalaFont.values().firstOrNull { it.name == name("font") } ?: SinhalaFont.PHONE
        set(value) = put("font", value.name)

    /** The newest first. */
    var recentEmojis: List<String>
        get() = name("emojis").orEmpty().split(' ').filter { it.isNotEmpty() }
        set(value) = put("emojis", value.joinToString(" "))

    /** Until it is chosen here, it is what the phone does everywhere else. */
    var vibrate: Boolean
        get() = flag("vibrate", Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0)
        set(value) = put("vibrate", value)

    var doubleSpace: Boolean
        get() = flag("double_space", true)
        set(value) = put("double_space", value)

    var spaceCursor: Boolean
        get() = flag("space_cursor", true)
        set(value) = put("space_cursor", value)

    var gestures: Boolean
        get() = flag("gestures", true)
        set(value) = put("gestures", value)

    var sound: Boolean
        get() = flag("sound", false)
        set(value) = put("sound", value)

    var popup: Boolean
        get() = flag("popup", true)
        set(value) = put("popup", value)

    var clipboard: Boolean
        get() = flag("clipboard", true)
        set(value) = put("clipboard", value)

    var spelling: Boolean
        get() = flag("spelling", true)
        set(value) = put("spelling", value)

    var useShortcuts: Boolean
        get() = flag("use_shortcuts", true)
        set(value) = put("use_shortcuts", value)

    /** How strongly the photo shows over the theme colour, and how solid the keys on it are, in percent. */
    var pictureOpacity: Int
        get() = store.getInt("picture_opacity", 70)
        set(value) = store.edit().putInt("picture_opacity", value).apply()

    var keyOpacity: Int
        get() = store.getInt("key_opacity", 75)
        set(value) = store.edit().putInt("key_opacity", value).apply()

    var seasonal: Boolean
        get() = flag("seasonal", true)
        set(value) = put("seasonal", value)

    var suggest: Boolean
        get() = flag("suggest", true)
        set(value) = put("suggest", value)

    var learn: Boolean
        get() = flag("learn", false)
        set(value) = put("learn", value)

    var clips: String
        get() = name("clips") ?: "[]"
        set(value) = put("clips", value)

    var shortcuts: List<Shortcut>
        get() {
            val saved = name("shortcuts") ?: return DEFAULT_SHORTCUTS
            val a = JSONArray(saved)
            return (0 until a.length()).map { a.getJSONArray(it) }.map { Shortcut(it.getString(0), it.getString(1)) }
        }
        set(value) = put("shortcuts", JSONArray(value.map { JSONArray(listOf(it.short, it.full)) }).toString())

    val picture get() = File(context.filesDir, "picture.jpg")

    val palette: Palette
        get() = theme.palette ?: if (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) Palette.DARK else Palette.LIGHT

    /** Changes whenever the keyboard has to be drawn again from the start. */
    fun look() = listOf(palette, extraRow, arrange(), font, language, clipboard, pictureOpacity, keyOpacity, picture.lastModified())

    /** The context to take texts from, in the language chosen in the app and not the phone's. */
    fun localized(language: String = this.language ?: "en"): Context {
        val config = Configuration()
        config.fontScale = 0f // leave the phone's text size alone
        config.setLocale(Locale(language))
        return context.createConfigurationContext(config)
    }

    fun typeface(font: SinhalaFont = this.font): Typeface? = font.file?.let {
        fonts.getOrPut(font) { Typeface.createFromAsset(context.assets, "fonts/$it.ttf") }
    }

    companion object {
        private val fonts = HashMap<SinhalaFont, Typeface>()
        private val DEFAULT_SHORTCUTS = listOf(
            Shortcut("GM", "Good morning"),
            Shortcut("GN", "Good night"),
            Shortcut("BS", "බුදු සරණයි"),
            Shortcut("TS", "තෙරුවන් සරණයි"),
        )
    }
}
