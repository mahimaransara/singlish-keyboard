package lk.singlish.keyboard

import android.view.inputmethod.InputConnection

/** Holds the word being typed and writes it to the text field. */
class Typist(private val engine: SinglishEngine, private val connection: () -> InputConnection?) {
    var singlish = true

    /** Write every key straight to the field, with no current word: passwords, addresses. */
    var plain = false

    /** Called with each word the user completes. */
    var onWord: (String) -> Unit = {}

    private val keys = StringBuilder()
    private var expanded: Pair<String, String>? = null

    /** The current word: as typed, and as it looks in the field. */
    val typed get() = keys.toString()
    var shown = ""
        private set

    fun type(text: String) {
        val ic = connection() ?: return
        expanded = null
        if (!plain && isWordKey(text)) {
            keys.append(text)
            show(ic)
        } else {
            val word = shown
            insert(text)
            if (word.isNotEmpty()) onWord(word)
        }
    }

    /** Writes text as it is, after the current word. */
    fun insert(text: String) {
        val ic = connection() ?: return
        ic.beginBatchEdit()
        finish()
        ic.commitText(text, 1)
        ic.endBatchEdit()
    }

    /** Puts another word, and a space, in place of the current one. */
    fun replace(text: String) {
        connection()?.commitText("$text ", 1) ?: return
        forget()
    }

    /** Like [replace], but the next backspace brings back what was typed. */
    fun expand(text: String) {
        val original = shown
        replace(text)
        expanded = "$text " to original
    }

    private fun isWordKey(text: String): Boolean {
        val c = text.singleOrNull() ?: return false
        if (c in 'a'..'z' || c in 'A'..'Z') return true
        return keys.isNotEmpty() && if (singlish) c == '|' || c == '^' else c == '\''
    }

    /** Removes the last typed key of the current word. Returns false when there is no current word. */
    fun backspace(): Boolean {
        val ic = connection() ?: return false
        expanded?.let { (now, original) ->
            expanded = null
            if (ic.getTextBeforeCursor(now.length, 0)?.toString() == now) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(now.length, 0)
                ic.commitText(original, 1)
                ic.endBatchEdit()
                return true
            }
        }
        if (keys.isEmpty()) return false
        keys.setLength(keys.length - 1)
        show(ic)
        return true
    }

    /** Removes the current word, or the last word before the cursor. */
    fun deleteWord() {
        val ic = connection() ?: return
        if (keys.isNotEmpty()) {
            ic.commitText("", 1)
            return forget()
        }
        expanded = null
        val before = ic.getTextBeforeCursor(60, 0) ?: return
        val word = before.trimEnd().dropLastWhile { !it.isWhitespace() }
        ic.deleteSurroundingText(before.length - word.length, 0)
    }

    private fun show(ic: InputConnection) {
        shown = if (singlish) engine.convertWord(typed) else typed
        ic.setComposingText(shown, 1)
    }

    /** Turns the space after a word into a full stop. Returns false when there is nothing to turn. */
    fun fullStop(): Boolean {
        val ic = connection() ?: return false
        if (keys.isNotEmpty()) return false
        val before = ic.getTextBeforeCursor(2, 0) ?: return false
        // Sinhala vowel signs are marks, not letters.
        if (before.length != 2 || before[1] != ' ' || before[0].isWhitespace() || before[0] in ".,!?:;") return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(1, 0)
        ic.commitText(". ", 1)
        ic.endBatchEdit()
        return true
    }

    /** Keeps the current word as it is and starts a new one. */
    fun finish() {
        if (keys.isEmpty()) return
        connection()?.finishComposingText()
        forget()
    }

    fun forget() {
        keys.setLength(0)
        shown = ""
        expanded = null
    }

    fun onSelectionChanged(selStart: Int, selEnd: Int, wordStart: Int, wordEnd: Int) {
        if (keys.isEmpty()) return
        if (wordStart >= 0) {
            if (selStart != wordEnd || selEnd != wordEnd) finish()
        } else {
            // Either a late report of the previous word, or the app removed our word (message sent).
            val before = connection()?.getTextBeforeCursor(shown.length, 0)?.toString()
            if (before != shown) forget()
        }
    }
}
