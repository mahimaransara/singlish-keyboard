package lk.singlish.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** The emojis of each group that this phone can draw. Read once, away from the keys, because the list is long. */
object Emojis {
    class Emoji(val text: String, val tones: Boolean)

    @Volatile
    var groups: List<List<Emoji>>? = null
        private set

    fun load(context: Context): List<List<Emoji>> = groups ?: synchronized(this) {
        groups ?: read(context).also { groups = it }
    }

    private fun read(context: Context): List<List<Emoji>> {
        val paint = Paint()
        val normal = paint.measureText("😀")
        // Newer emojis are empty boxes, or fall apart into several pictures, on older phones.
        fun drawable(s: String) = if (Build.VERSION.SDK_INT >= 23) paint.hasGlyph(s) else paint.measureText(s) == normal
        return context.assets.open("emoji.txt").use { it.readBytes().decodeToString() }.trim().lines().map { line ->
            line.split(' ').map { Emoji(it.removeSuffix("+"), it.endsWith('+')) }.filter { drawable(it.text) }
        }
    }

    /** The emoji itself and its five skin tones. */
    fun tones(emoji: String): List<Emoji> {
        val first = Character.charCount(emoji.codePointAt(0))
        val rest = emoji.substring(first).removePrefix("\uFE0F")
        return listOf(Emoji(emoji, false)) + (0x1F3FB..0x1F3FF).map { Emoji(emoji.substring(0, first) + String(Character.toChars(it)) + rest, false) }
    }
}

/** All emojis in groups, in the place of the keys. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class EmojiBoard(
    context: Context,
    private val palette: Palette,
    private val names: Names,
    private val recent: () -> List<String>,
    private val actions: Actions,
) : LinearLayout(context) {
    /** What screen readers say for the buttons. */
    class Names(val letters: String, val delete: String, val groups: List<String>, val noRecent: String)

    interface Actions {
        fun onEmoji(emoji: String)
        fun onLetters()
        fun onDelete()
    }

    private val dp = resources.displayMetrics.density
    private var shown = emptyList<Emojis.Emoji>()

    /** 0 is the group of the emojis used last, the others are the lines of the list. */
    private var group = if (recent().isEmpty()) 1 else 0
    private var backTo = -1 // where the group was, while skin tones are shown

    private val cells = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val cell = old as TextView? ?: TextView(context).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                setTextColor(palette.ink or (0xFF shl 24))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 27 * dp)
                layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (44 * dp).toInt())
            }
            cell.text = shown[position].text
            return cell
        }
    }

    internal val grid = GridView(context).apply {
        numColumns = GridView.AUTO_FIT
        columnWidth = (43 * dp).toInt()
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        isVerticalScrollBarEnabled = false
        // Only while pressed: a plain colour would stay on the emoji after the tap.
        selector = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_pressed), shape(palette.pressed)) }
        adapter = cells
        setOnItemClickListener { _, _, i, _ ->
            shown.getOrNull(i)?.let { actions.onEmoji(it.text) }
            if (backTo >= 0) open(group, backTo)
        }
        setOnItemLongClickListener { _, _, i, _ ->
            val emoji = shown.getOrNull(i)?.takeIf { it.tones }
            if (emoji != null) {
                backTo = firstVisiblePosition
                show(Emojis.tones(emoji.text))
            }
            emoji != null
        }
    }
    private val empty = TextView(context).apply {
        text = names.noRecent
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(palette.faint)
    }

    private val tabs = listOf("🕘", "😀", "🐻", "🍔", "🚗", "⚽", "💡", "❤️", "🏁").mapIndexed { i, icon ->
        TextView(context).apply {
            text = icon
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            setTextColor(palette.ink or (0xFF shl 24))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 17 * dp)
            contentDescription = names.groups[i]
            setOnClickListener { open(i) }
        }
    }

    /** Deletes at once, and goes on while it is held. */
    private val repeat = object : Runnable {
        override fun run() {
            actions.onDelete()
            postDelayed(this, 60)
        }
    }

    init {
        orientation = VERTICAL
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            fun wide(v: View) = addView(v, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.5f).apply { val m = (3 * dp).toInt(); setMargins(m, m, m, m) })
            wide(TextView(context).apply {
                text = "ABC"
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.ink)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 14 * dp)
                background = shape(palette.special)
                contentDescription = names.letters
                setOnClickListener { actions.onLetters() }
            })
            for (tab in tabs) addView(tab, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { topMargin = (3 * dp).toInt(); bottomMargin = topMargin })
            wide(ImageView(context).apply {
                setImageResource(R.drawable.ic_delete)
                setColorFilter(palette.ink)
                scaleType = ImageView.ScaleType.CENTER
                background = shape(palette.special)
                contentDescription = names.delete
                setOnClickListener { actions.onDelete() }
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { v.isPressed = true; actions.onDelete(); postDelayed(repeat, 400) }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; removeCallbacks(repeat) }
                    }
                    true
                }
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, (38 * dp).toInt()))
        open(group)
        if (Emojis.groups == null) Thread {
            Emojis.load(context)
            post { open(group) }
        }.start()
    }

    private fun shape(color: Int) = GradientDrawable().apply { cornerRadius = 9 * dp; setColor(color) }

    /** Called each time the board is opened, so the emojis used last are up to date. */
    fun open() = open(if (group == 0 && recent().isEmpty()) 1 else group)

    private fun open(next: Int, position: Int = 0) {
        group = next
        backTo = -1
        tabs.forEachIndexed { i, tab ->
            tab.isSelected = i == next
            tab.background = if (i == next) shape(palette.pressed) else null
        }
        show(if (next == 0) recent().map { Emojis.Emoji(it, false) } else Emojis.groups?.get(next - 1).orEmpty())
        grid.setSelection(position)
    }

    private fun show(list: List<Emojis.Emoji>) {
        shown = list
        cells.notifyDataSetChanged()
        val nothing = group == 0 && list.isEmpty()
        grid.visibility = if (nothing) View.GONE else View.VISIBLE
        empty.visibility = if (nothing) View.VISIBLE else View.GONE
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(repeat)
        super.onDetachedFromWindow()
    }
}
