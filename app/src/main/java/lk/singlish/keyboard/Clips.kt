package lk.singlish.keyboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import org.json.JSONArray

/** The last copied texts, newest first. They stay on the phone. */
class Clips(private val context: Context, private val prefs: Prefs) : ClipboardManager.OnPrimaryClipChangedListener {
    private val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    fun start() = manager.addPrimaryClipChangedListener(this)
    fun stop() = manager.removePrimaryClipChangedListener(this)

    override fun onPrimaryClipChanged() {
        if (!prefs.clipboard) return
        val clip = manager.primaryClip ?: return
        // Password managers mark what they copy; never keep that.
        if (Build.VERSION.SDK_INT >= 24 && clip.description.extras?.getBoolean(SENSITIVE) == true) return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).text?.toString() ?: return
        if (text.isNotBlank() && text.length <= MAX_LENGTH) add(text)
    }

    fun all(): List<String> = JSONArray(prefs.clips).let { a -> (0 until a.length()).map { a.getString(it) } }
    fun add(text: String) = save(listOf(text) + all().filter { it != text })
    fun remove(text: String) = save(all().filter { it != text })
    fun clear() = save(emptyList())

    private fun save(list: List<String>) {
        prefs.clips = JSONArray(list.take(MAX_ITEMS)).toString()
    }

    private companion object {
        const val SENSITIVE = "android.content.extra.IS_SENSITIVE"
        const val MAX_ITEMS = 20
        const val MAX_LENGTH = 5000
    }
}
