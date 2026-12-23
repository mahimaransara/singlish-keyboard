package lk.singlish.keyboard

import android.content.Context
import java.io.File

/**
 * Suggestions for the word being typed: common words that come with the app, and words the user
 * typed at least twice (only when learning is on). Everything stays on the phone.
 */
class Words(private val context: Context, private val engine: SinglishEngine) {
    private class Word(val text: String, val loose: String, var count: Int)

    private val file = File(context.filesDir, "words.txt")
    private val common by lazy {
        listOf("words.txt", "words-en.txt").flatMap { name -> context.assets.open(name).use { it.readBytes().decodeToString() }.lines() }
            .filter { it.isNotBlank() }.map { word(it, 0) }
    }
    private var learned = ArrayList<Word>()
    private var loadedAt = -1L
    private val seenOnce = HashSet<String>()

    private fun word(text: String, count: Int) = Word(text, if (isLatin(text)) text.lowercase() else loosen(engine.keysFor(text)), count)

    private fun isLatin(s: String) = s[0].code < 128

    /** The settings screen can change the file while the keyboard is running. */
    private fun refresh() {
        val stamp = file.lastModified()
        if (stamp == loadedAt) return
        loadedAt = stamp
        learned = if (!file.exists()) ArrayList() else file.readLines().mapNotNullTo(ArrayList()) { line ->
            val parts = line.split('\t')
            if (parts.size == 2 && parts[1].isNotEmpty()) word(parts[1], parts[0].toIntOrNull() ?: 1) else null
        }
    }

    private fun save() {
        if (learned.size > MAX) learned = ArrayList(learned.sortedByDescending { it.count }.take(MAX * 9 / 10))
        file.writeText(learned.joinToString("\n") { "${it.count}\t${it.text}" })
        loadedAt = file.lastModified()
    }

    fun saved(): List<String> { refresh(); return learned.sortedByDescending { it.count }.map { it.text } }
    fun remove(text: String) { refresh(); learned.removeAll { it.text == text }; save() }
    fun clear() { learned.clear(); seenOnce.clear(); save() }

    /** Loads the common words ahead of the first letter. */
    fun warm() { common.size }

    fun learn(text: String) {
        if (text.length !in 2..40) return
        refresh()
        val known = learned.firstOrNull { it.text == text }
        if (known != null) {
            known.count++
        } else {
            if (seenOnce.size > MAX) seenOnce.clear()
            if (seenOnce.add(text)) return
            seenOnce.remove(text)
            learned.add(word(text, 2))
        }
        save()
    }

    /** Words to keep in a backup file: how often each was used, and the word. */
    fun export(): List<Pair<Int, String>> { refresh(); return learned.map { it.count to it.text } }

    /** Adds the words of a backup to the ones already here. */
    fun import(list: List<Pair<Int, String>>) {
        refresh()
        for ((count, text) in list) {
            if (text.length !in 2..40 || text.any { it.isWhitespace() }) continue
            val known = learned.firstOrNull { it.text == text }
            if (known != null) known.count = maxOf(known.count, count) else learned.add(word(text, count.coerceAtLeast(1)))
        }
        save()
    }

    fun suggest(typed: String, shown: String, singlish: Boolean, spelling: Boolean): List<String> {
        val loose = if (singlish) loosen(typed) else typed.lowercase()
        if (loose.length < 2) return emptyList()
        refresh()
        val pool = (learned + common).filter { isLatin(it.text) != singlish }
        var found = pool.filter { it.loose.startsWith(loose) && it.text != shown }
            .sortedWith(compareBy({ it.loose != loose }, { -it.count }, { it.loose.length }))
        // Nothing starts like this, so it may be misspelt: offer words that are one letter different.
        if (spelling && found.isEmpty() && loose.length >= 4 && pool.none { it.text == shown }) found = pool.filter { oneApart(it.loose, loose) }
        return found.map { if (!singlish && typed[0].isUpperCase()) it.text.replaceFirstChar { c -> c.uppercaseChar() } else it.text }
            .filter { it != shown }.distinct().take(3)
    }

    companion object {
        private const val MAX = 2000

        // Spellings people mix up are folded together: long and short vowels, th/t, dh/d, N/n, L/l ...
        private val FOLD = listOf(
            "|" to "", "^" to "", "z" to "", "x" to "n", "w" to "v", "chh" to "ch", "gn" to "n", "kn" to "n", "jn" to "n",
            "th" to "t", "dh" to "d", "sh" to "s", "kh" to "k", "gh" to "g", "ph" to "p", "bh" to "b", "jh" to "j",
            "ch" to "c", "q" to "d",
            "ae" to "a", "ea" to "e", "ie" to "i", "oe" to "o",
        )

        /** True when one letter is wrong, missing or extra, or two neighbours are swapped. */
        fun oneApart(a: String, b: String): Boolean {
            if (a.length < b.length) return oneApart(b, a)
            if (a.length - b.length > 1) return false
            var i = 0
            while (i < b.length && a[i] == b[i]) i++
            if (a.length > b.length) return a.substring(i + 1) == b.substring(i)
            if (i == b.length || a.substring(i + 1) == b.substring(i + 1)) return true
            return i + 1 < b.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2)
        }

        fun loosen(keys: String): String {
            var s = keys.lowercase()
            for ((from, to) in FOLD) if (from in s) s = s.replace(from, to)
            val out = StringBuilder(s.length)
            for (c in s) if (out.isEmpty() || out.last() != c) out.append(c)
            return out.toString()
        }
    }
}
