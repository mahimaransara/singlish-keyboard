package lk.singlish.keyboard

import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns Singlish (English letters) into Sinhala Unicode.
 * The letter map lives in assets/singlish_rules.json, so it can be changed without touching this code.
 */
class SinglishEngine(rulesJson: String) {
    class Vowel(val letter: String, val sign: String)

    val vowels = LinkedHashMap<String, Vowel>()
    val consonants = LinkedHashMap<String, String>()
    val marks = LinkedHashMap<String, String>()
    private val maxKey: Int
    private val shBefore: Set<String>
    private val shAfter: Set<String>
    private val nToAnusvara: Set<String>
    private val nToRetroflex: Set<String>
    private val noJoinAfter: Set<String>
    private val vocalicRuAfter: Set<String>

    init {
        val root = JSONObject(rulesJson)
        val v = root.getJSONObject("vowels")
        for (k in v.keys()) v.getJSONArray(k).let { vowels[k] = Vowel(it.getString(0), it.getString(1)) }
        val c = root.getJSONObject("consonants")
        for (k in c.keys()) consonants[k] = c.getString(k)
        val m = root.getJSONObject("marks")
        for (k in m.keys()) marks[k] = m.getString(k)
        val ctx = root.getJSONObject("context_rules")
        shBefore = ctx.getJSONArray("sh_to_Sh_before").toSet()
        shAfter = ctx.getJSONArray("sh_to_Sh_after").toSet()
        nToAnusvara = ctx.getJSONArray("n_to_x_before").toSet()
        nToRetroflex = ctx.getJSONArray("n_to_N_before").toSet()
        noJoinAfter = ctx.getJSONArray("no_join_after").toSet()
        vocalicRuAfter = ctx.getJSONArray("ru_to_vocalic_after").toSet()
        maxKey = (vowels.keys + consonants.keys + marks.keys).maxOf { it.length }
    }

    private fun JSONArray.toSet() = (0 until length()).mapTo(HashSet()) { getString(it) }

    private fun isKey(s: String) =
        s in vowels || s in consonants || s in marks || s == SEPARATE || s == JOIN

    /** Splits a word into keys, longest match first. */
    private fun tokens(word: String): MutableList<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < word.length) {
            var key: String? = null
            for (len in minOf(maxKey, word.length - i) downTo 1) {
                val s = word.substring(i, i + len)
                if (isKey(s)) { key = s; break }
            }
            if (key == null) {
                // A capital with no meaning of its own (M, X ...) acts as the small letter.
                val ch = word[i]
                val lower = if (ch in 'A'..'Z') (ch + 32).toString() else ""
                key = if (lower in consonants || lower in marks) lower else ch.toString()
            }
            out.add(key)
            i += key.length
        }
        return out
    }

    fun convertWord(word: String): String {
        val t = tokens(word)
        val out = ArrayList<String>()
        var pending: String? = null // last consonant, still waiting for a vowel
        var i = 0
        while (i < t.size) {
            val k = t[i]
            val next = t.getOrElse(i + 1) { "" }
            val prevKey = t.getOrElse(i - 1) { "" }
            val consonant = consonants[k]
            val vowel = vowels[k]
            if (consonant != null) {
                if (k == "gn" && (out.isNotEmpty() || pending != null)) {
                    // Inside a word gn is two letters (agni).
                    t[i] = "g"
                    t.add(i + 1, "n")
                    continue
                }
                var c: String = consonant
                val n = consonants[next] ?: ""
                if (k == "sh" && (n in shBefore || (pending in shAfter && prevKey != SEPARATE))) c = "ෂ"
                if (k == "n" && n in nToAnusvara && pending == null && out.isNotEmpty()) {
                    out.add(ANUSVARA)
                    i++
                    continue
                }
                if (k == "n" && n in nToRetroflex) c = "ණ"
                val before = pending
                if (before != null) {
                    out.add(HAL)
                    if (prevKey == JOIN) {
                        out.add(ZWJ)
                    } else if (prevKey != SEPARATE && (c == "ර" || c == "ය") && before !in noJoinAfter) {
                        if (c == "ර" && next == "u" && before in vocalicRuAfter) {
                            out[out.size - 1] = "ෘ"
                            pending = null
                            i += 2
                            continue
                        }
                        out.add(ZWJ)
                    }
                }
                out.add(c)
                pending = c
            } else if (vowel != null) {
                if (pending == null) {
                    out.add(vowel.letter)
                } else if (prevKey == SEPARATE || prevKey == JOIN) {
                    out.add(HAL)
                    out.add(vowel.letter)
                } else {
                    out.add(vowel.sign)
                }
                pending = null
            } else if (k == SEPARATE || (k == JOIN && pending != null)) {
                // Only changes how the letters around it join.
            } else {
                if (pending != null) out.add(HAL)
                pending = null
                out.add(marks[k] ?: k)
            }
            i++
        }
        if (pending != null) out.add(HAL)
        return out.joinToString("")
    }

    /** The Sinhala letter to print on a key, or null when the key has none by itself. */
    fun hint(key: String): String? =
        consonants[key] ?: vowels[key]?.letter ?: marks[key] ?: key.lowercase().takeIf { it != key }?.let { consonants[it] }

    private val keyOf by lazy {
        val map = HashMap<Char, String>()
        for ((k, v) in vowels) {
            if (v.letter[0] !in map) map[v.letter[0]] = k
            if (v.sign.isNotEmpty() && v.sign[0] !in map) map[v.sign[0]] = k
        }
        for ((k, c) in consonants) if (c[0] !in map) map[c[0]] = k
        for ((k, m) in marks) if (m[0] !in map) map[m[0]] = k
        map
    }

    /** Roughly how a Sinhala word is typed. Good enough to compare words, not to type them exactly. */
    fun keysFor(word: String): String {
        val out = StringBuilder()
        for (c in word) {
            val key = keyOf[c]
            val sign = c in '\u0dcf'..'\u0df3'
            if ((sign || c == HAL[0]) && out.isNotEmpty()) out.setLength(out.length - 1) // drop the built-in "a"
            if (key != null) out.append(key)
            if (c in '\u0d9a'..'\u0dc6') out.append('a')
        }
        return out.toString()
    }

    companion object {
        const val SEPARATE = "|"
        const val JOIN = "^"
        private const val HAL = "\u0dca"
        private const val ZWJ = "\u200d"
        private const val ANUSVARA = "\u0d82"
    }
}
