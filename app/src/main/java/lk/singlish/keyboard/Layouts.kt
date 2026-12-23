package lk.singlish.keyboard

class Key(val code: Int, val text: String = "", val weight: Float = 1f)

object Code {
    const val TEXT = 0
    const val SHIFT = 1
    const val DELETE = 2
    const val ENTER = 3
    const val SPACE = 4
    const val LANGUAGE = 5
    const val LETTERS = 6
    const val SYMBOLS = 7
    const val SYMBOLS_MORE = 8

    // Beside keys that are gathered in one place.
    const val TO_LEFT = 9
    const val TO_RIGHT = 10
    const val FULL = 11
}

enum class Page { LETTERS, SYMBOLS, SYMBOLS_MORE }

object Layouts {
    private fun row(chars: String) = chars.map { Key(Code.TEXT, it.toString()) }

    private fun bottom(switch: Key) = listOf(
        switch,
        Key(Code.LANGUAGE, weight = 1.3f),
        Key(Code.TEXT, ","),
        Key(Code.SPACE, " ", 3.9f),
        Key(Code.TEXT, "."),
        Key(Code.ENTER, weight = 1.4f),
    )

    private val delete = Key(Code.DELETE, weight = 1.5f)
    private val toLetters = Key(Code.LETTERS, "abc", 1.4f)

    private val pages = mapOf(
        Page.LETTERS to listOf(
            row("qwertyuiop"),
            row("asdfghjkl"),
            listOf(Key(Code.SHIFT, weight = 1.5f)) + row("zxcvbnm") + delete,
            bottom(Key(Code.SYMBOLS, "?123", 1.4f)),
        ),
        Page.SYMBOLS to listOf(
            row("1234567890"),
            row("@#%&-+()/_"),
            listOf(Key(Code.SYMBOLS_MORE, "=\\<", 1.5f)) + row("*\"':;!?") + delete,
            bottom(toLetters),
        ),
        Page.SYMBOLS_MORE to listOf(
            row("~`|^•°÷×={"),
            row("$€£¥©®[]<>"),
            listOf(Key(Code.SYMBOLS, "?123", 1.5f)) + row("}\\…“”‘’") + delete,
            bottom(toLetters),
        ),
    )

    private val numbers = row("1234567890")
    private val emoji = listOf("😂", "❤️", "😍", "🙏", "😊", "👍", "😭", "🔥", "🥰", "🎉").map { Key(Code.TEXT, it) }

    /** The symbol pages already have the numbers, so the extra rows are only for the letters. */
    fun rows(page: Page, extra: ExtraRow): List<List<Key>> {
        val rows = pages.getValue(page)
        if (page != Page.LETTERS) return rows
        return when (extra) {
            ExtraRow.NONE -> rows
            ExtraRow.NUMBERS -> listOf(numbers) + rows
            ExtraRow.EMOJI -> listOf(emoji) + rows
            ExtraRow.BOTH -> listOf(emoji, numbers) + rows
        }
    }
}
