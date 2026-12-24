package lk.singlish.keyboard

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/** What is shown instead of the keys. */
enum class Sheet { NONE, EMOJI, CLIPBOARD, TOOLS, SHORTCUTS, GESTURES, WORDS }

/** The whole keyboard: a small bar on top, and below it the keys or one of the sheets. */
@SuppressLint("ViewConstructor")
class Panel(
    context: Context,
    private val prefs: Prefs,
    private val clips: Clips,
    hint: (String) -> String?,
    private val actions: Actions?,
) : LinearLayout(context) {
    interface Actions {
        fun onHome()
        fun onLanguage()
        fun onVoice()
        fun onSettings()
        fun onPaste(text: String)
        fun onSuggestion(text: String)
        fun onEmoji(emoji: String)
        fun onDelete()
        fun onOpen(screen: Class<*>, action: String? = null)

        /** A setting changed inside the keyboard. */
        fun onChanged()
        fun savedWords(): List<String>
    }

    private val dp = resources.displayMetrics.density
    private val texts = prefs.localized()
    private val palette = prefs.palette
    private val font = prefs.typeface()
    private val pictureFile = prefs.picture.takeIf { it.exists() }
    private var picture: Bitmap? = pictureFile?.let { Picture.ready(it) }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val backPaint = Paint()
    private val drift = Matrix()
    private var shader: LinearGradient? = null
    private var driftTime = 0L

    /** Moving colours stay still where they would cost too much. */
    private val moves = palette.moving != null && pictureFile == null && canAnimate(context)
    private val step = object : Runnable {
        override fun run() {
            driftTime += FRAME
            invalidate()
            postDelayed(this, FRAME)
        }
    }

    var pictureOpacity = prefs.pictureOpacity
        set(value) { field = value; invalidate() }
    private val from = Rect()
    private val to = Rect()

    val keys = KeyboardView(context, palette, pictureFile != null, prefs.extraRow, prefs.arrange(), font, prefs.keyOpacity, hint)
    private val list = LinearLayout(context).apply { orientation = VERTICAL }
    private val body = FrameLayout(context).apply { clipChildren = false }
    private var board: EmojiBoard? = null // made when it is first opened
    private val scroll = ScrollView(context).apply { addView(list); visibility = View.GONE }
    private val message = label(13f, palette.faint).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private val logo = label(12f, palette.onAccent).apply {
        text = "MR"
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        contentDescription = texts.getString(R.string.about)
        val badge = GradientDrawable().apply { cornerRadius = 9 * dp; setColor(palette.accent) }
        background = RippleDrawable(ColorStateList.valueOf(palette.pressed), InsetDrawable(badge, (8 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt()), null)
        setOnClickListener { actions?.onHome() }
    }
    private val language = label(14f, palette.ink).apply {
        gravity = Gravity.CENTER
        typeface = font ?: Typeface.DEFAULT_BOLD
        maxLines = 1
        contentDescription = texts.getString(R.string.switch_language)
        val edge = GradientDrawable().apply { cornerRadius = 14 * dp; setStroke((1.2f * dp).toInt(), palette.faint) }
        background = RippleDrawable(ColorStateList.valueOf(palette.pressed), InsetDrawable(edge, (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt()), null)
        setOnClickListener { actions?.onLanguage() }
    }
    private val emoji = button(R.drawable.ic_emoji, R.string.emoji) { show(if (sheet == Sheet.EMOJI) Sheet.NONE else Sheet.EMOJI) }
    private val clipboard = button(R.drawable.ic_clipboard, R.string.clipboard) { show(if (sheet == Sheet.CLIPBOARD) Sheet.NONE else Sheet.CLIPBOARD) }
    private val tools = button(R.drawable.ic_tools, R.string.tools) { show(if (sheet == Sheet.NONE || sheet == Sheet.CLIPBOARD || sheet == Sheet.EMOJI) Sheet.TOOLS else Sheet.NONE) }
    private val settings = button(R.drawable.ic_settings, R.string.settings) { actions?.onSettings() }
    private val voice = button(R.drawable.ic_mic, R.string.voice) { actions?.onVoice() }
    private val chips = List(3) {
        label(17f, palette.ink).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            typeface = font
            setPadding((8 * dp).toInt(), 0, (8 * dp).toInt(), 0)
            background = ripple()
            visibility = View.GONE
            setOnClickListener { actions?.onSuggestion(text.toString()) }
        }
    }
    private val season = Season.now()?.let { SeasonView(context, it).apply { visibility = View.GONE } }

    private val hasClipboard = prefs.clipboard
    private var voiceVisible = true
    private var suggesting = false
    var sheet = Sheet.NONE
        private set

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        clipChildren = false // the letter pop-up of the top row reaches over the bar
        // Narrow phones get narrower buttons, so all five stay on the bar.
        val wide = ((resources.configuration.screenWidthDp - 48 - 68) / 5).coerceIn(36, 48)
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(logo, size(48, 44))
            addView(language, size(68, 44))
            for (button in listOf(emoji, clipboard, tools)) addView(button, size(wide, 44))
            for (chip in chips) addView(chip, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(message, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            for (button in listOf(voice, settings)) addView(button, size(wide, 44))
        }
        refreshBar()
        showLanguage(true)
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, (44 * dp).toInt()))
        body.addView(keys)
        // Takes the height of the keys, so the keyboard does not jump when the list opens.
        body.addView(scroll, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, keys.bodyHeight))
        season?.let { body.addView(it, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, keys.bodyHeight)) }
        addView(body)
        if (pictureFile != null && picture == null) loadPicture(pictureFile)
    }

    private fun loadPicture(file: File) = Thread {
        val loaded = Picture.load(file)
        post { picture = loaded; invalidate() }
    }.start()

    fun playSeason() = season?.play()

    fun showLanguage(singlish: Boolean) {
        keys.singlish = singlish
        language.text = if (singlish) "සිංහල" else "English"
    }

    /** While a word is being typed the suggestions take the place of the buttons. */
    fun showSuggestions(list: List<String>) {
        val show = list.isNotEmpty() && sheet == Sheet.NONE
        chips.forEachIndexed { i, chip ->
            val visible = show && i < list.size
            if (visible) {
                if (chip.text.toString() != list[i]) chip.text = list[i]
                if (chip.visibility != View.VISIBLE) {
                    chip.alpha = 0f
                    chip.animate().alpha(1f).duration = 120
                }
            }
            chip.visibility = if (visible) View.VISIBLE else View.GONE
        }
        suggesting = show
        refreshBar()
    }

    /** Suggestions and messages need the room of the buttons. */
    private fun refreshBar() {
        val talking = !message.text.isNullOrEmpty()
        fun View.visible(on: Boolean) { visibility = if (on) View.VISIBLE else View.GONE }
        for (v in listOf(language, emoji, tools)) v.visible(!suggesting && !talking)
        clipboard.visible(!suggesting && !talking && hasClipboard)
        message.visible(!suggesting)
        voice.visible(!suggesting && voiceVisible)
        settings.visible(!suggesting)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        drift(visibility == View.VISIBLE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Android does not repeat the insets for a view that is added to an open window, as after a theme change.
        requestApplyInsets()
        drift(true)
    }

    override fun onDetachedFromWindow() {
        drift(false)
        super.onDetachedFromWindow()
    }

    private fun drift(on: Boolean) {
        if (!moves) return
        removeCallbacks(step)
        if (on) postDelayed(step, FRAME)
    }

    private fun size(w: Int, h: Int) = LayoutParams((w * dp).toInt(), (h * dp).toInt())

    private fun label(sp: Float, color: Int) = TextView(context).apply {
        textSize = sp
        setTextColor(color)
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun ripple() = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, null)

    private fun button(icon: Int, name: Int, action: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        setColorFilter(palette.ink)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = texts.getString(name)
        background = ripple()
        setOnClickListener { action() }
    }

    fun showMessage(text: Int?, listening: Boolean) {
        message.text = text?.let { texts.getString(it) }
        voice.setColorFilter(if (listening) palette.accent else palette.ink)
        refreshBar()
    }

    fun setVoiceVisible(visible: Boolean) {
        voiceVisible = visible
        refreshBar()
    }

    fun show(next: Sheet) {
        sheet = next
        val open = next != Sheet.NONE
        val emojis = next == Sheet.EMOJI
        board?.visibility = if (emojis) View.VISIBLE else View.GONE
        scroll.visibility = if (open && !emojis) View.VISIBLE else View.GONE
        keys.visibility = if (open) View.INVISIBLE else View.VISIBLE
        fun mark(button: ImageView, on: Boolean, icon: Int, name: Int) {
            button.setImageResource(if (on) R.drawable.ic_keyboard else icon)
            button.contentDescription = texts.getString(if (on) R.string.back_to_keys else name)
        }
        mark(emoji, emojis, R.drawable.ic_emoji, R.string.emoji)
        mark(clipboard, next == Sheet.CLIPBOARD, R.drawable.ic_clipboard, R.string.clipboard)
        mark(tools, open && !emojis && next != Sheet.CLIPBOARD, R.drawable.ic_tools, R.string.tools)
        if (!open) return
        showSuggestions(emptyList())
        if (emojis) return appear(openBoard())
        when (next) {
            Sheet.CLIPBOARD -> fillClipboard()
            Sheet.SHORTCUTS -> fillShortcuts()
            Sheet.GESTURES -> fillGestures()
            Sheet.WORDS -> fillWords()
            else -> fillTools()
        }
        scroll.scrollTo(0, 0)
        appear(scroll)
    }

    private fun appear(v: View) {
        v.alpha = 0f
        v.translationY = 12 * dp
        v.animate().alpha(1f).translationY(0f).duration = 140
    }

    private fun openBoard(): EmojiBoard {
        board?.let { it.open(); return it }
        val names = EmojiBoard.Names(texts.getString(R.string.back_to_keys), texts.getString(R.string.delete), texts.getString(R.string.emoji_groups).split(','), texts.getString(R.string.emoji_none))
        return EmojiBoard(context, palette, names, { prefs.recentEmojis }, object : EmojiBoard.Actions {
            override fun onEmoji(emoji: String) { actions?.onEmoji(emoji) }
            override fun onDelete() { actions?.onDelete() }
            override fun onLetters() = show(Sheet.NONE)
        }).also {
            board = it
            body.addView(it, 1, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, keys.bodyHeight))
        }
    }

    // ---- tools ----

    private fun fillTools() {
        list.removeAllViews()
        list.addView(title(R.string.arrange))
        tiles(5, Arrange.values().map { a ->
            tile(ArrangeIcon(a, palette.ink, dp), a.title, a == prefs.arrange()) {
                prefs.setArrange(a)
                show(Sheet.NONE)
                actions?.onChanged()
            }
        })
        list.addView(title(R.string.tools))
        fun icon(id: Int) = context.getDrawable(id)!!.mutate().apply { setTint(palette.ink) }
        tiles(5, listOf(
            tile(icon(R.drawable.ic_shortcuts), R.string.use_shortcuts) { show(Sheet.SHORTCUTS) },
            tile(icon(R.drawable.ic_gestures), R.string.gestures_short) { show(Sheet.GESTURES) },
            tile(icon(R.drawable.ic_words), R.string.words_short) { show(Sheet.WORDS) },
            tile(icon(R.drawable.ic_themes), R.string.themes) { actions?.onOpen(ThemeActivity::class.java) },
            tile(icon(R.drawable.ic_settings), R.string.settings) { actions?.onSettings() },
        ))
    }

    private fun title(id: Int) = label(13f, palette.faint).apply {
        text = texts.getString(id)
        typeface = Typeface.DEFAULT_BOLD
        setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (2 * dp).toInt())
    }

    private fun solid(color: Int, radius: Float) = GradientDrawable().apply { cornerRadius = radius * dp; setColor(color) }

    private fun pressable(back: GradientDrawable) = RippleDrawable(ColorStateList.valueOf(palette.pressed), back, null)

    private fun tile(icon: Drawable, name: Int, chosen: Boolean = false, action: () -> Unit) = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding((2 * dp).toInt(), (8 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt())
        background = pressable(solid(palette.key, 12f).apply { if (chosen) setStroke((2 * dp).toInt(), palette.accent) })
        addView(ImageView(context).apply { setImageDrawable(icon) }, size(34, 24))
        addView(label(12f, palette.ink).apply { text = texts.getString(name); gravity = Gravity.CENTER; maxLines = 1; setPadding(0, (4 * dp).toInt(), 0, 0) })
        isSelected = chosen
        setOnClickListener { action() }
    }

    private fun tiles(perRow: Int, all: List<View>) {
        val m = (4 * dp).toInt()
        for (group in all.chunked(perRow)) list.addView(LinearLayout(context).apply {
            setPadding(m, 0, m, 0)
            for (v in group) addView(v, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(m, m, m, m) })
        })
    }

    /** One line of a sheet. */
    private fun entry(s: String, note: String? = null, color: Int = palette.ink, action: () -> Unit) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = (46 * dp).toInt()
        setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
        background = ripple()
        addView(label(16f, color).apply { text = s; maxLines = 1; if (note != null) typeface = Typeface.DEFAULT_BOLD }, if (note == null) LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f) else size(84, 24))
        if (note != null) addView(label(16f, palette.ink).apply { text = note; maxLines = 1 }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { action() }
    }

    private fun fillShortcuts() {
        list.removeAllViews()
        list.addView(entry("+ " + texts.getString(R.string.shortcut_add), color = palette.accent) { actions?.onOpen(ShortcutsActivity::class.java, ShortcutsActivity.ADD) })
        for (s in prefs.shortcuts) list.addView(entry(s.short, s.full) { actions?.onPaste(s.full); show(Sheet.NONE) })
        list.addView(entry(texts.getString(R.string.change), color = palette.accent) { actions?.onOpen(ShortcutsActivity::class.java) })
    }

    private fun fillWords() {
        list.removeAllViews()
        val words = actions?.savedWords().orEmpty()
        if (words.isEmpty()) list.addView(note(R.string.words_empty))
        for (word in words.take(60)) list.addView(entry(word) { actions?.onPaste("$word "); show(Sheet.NONE) })
        list.addView(entry(texts.getString(R.string.words_manage), color = palette.accent) { actions?.onOpen(WordsActivity::class.java) })
    }

    private fun note(id: Int) = label(14f, palette.ink).apply {
        text = texts.getString(id)
        setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
    }

    private fun fillGestures() {
        list.removeAllViews()
        fun toggle(name: Int, about: Int, on: Boolean, change: (Boolean) -> Unit) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; background = ripple(); setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt()) }
            row.addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(label(16f, palette.ink).apply { text = texts.getString(name) })
                addView(label(13f, palette.faint).apply { text = texts.getString(about) })
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val state = label(14f, palette.onAccent).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
            var now = on
            fun mark() {
                state.text = if (now) "ON" else "OFF"
                state.setTextColor(if (now) palette.onAccent else palette.ink)
                state.background = solid(if (now) palette.accent else palette.special, 14f)
            }
            mark()
            row.addView(state, size(56, 28).apply { marginStart = (10 * dp).toInt() })
            row.setOnClickListener { now = !now; mark(); change(now); actions?.onChanged() }
            list.addView(row)
        }
        toggle(R.string.gestures, R.string.gestures_note, prefs.gestures) { prefs.gestures = it }
        toggle(R.string.space_cursor, R.string.space_cursor_note, prefs.spaceCursor) { prefs.spaceCursor = it }
        toggle(R.string.double_space, R.string.double_space_note, prefs.doubleSpace) { prefs.doubleSpace = it }
    }

    private fun fillClipboard() {
        list.removeAllViews()
        val items = clips.all()
        val pad = (14 * dp).toInt()
        if (items.isEmpty()) {
            list.addView(label(15f, palette.ink).apply { text = texts.getString(R.string.clipboard_empty); setPadding(pad, pad, pad, pad) })
            return
        }
        for (text in items) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(palette.key) }
            row.addView(label(16f, palette.ink).apply {
                this.text = text
                maxLines = 2
                minHeight = (48 * dp).toInt()
                gravity = Gravity.CENTER_VERTICAL
                setPadding(pad, pad / 2, pad, pad / 2)
                background = ripple()
                setOnClickListener { actions?.onPaste(text); show(Sheet.NONE) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(button(R.drawable.ic_close, R.string.delete) { clips.remove(text); fillClipboard() }, size(48, 48))
            list.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins((6 * dp).toInt(), (3 * dp).toInt(), (6 * dp).toInt(), (3 * dp).toInt())
            })
        }
        list.addView(label(15f, palette.accent).apply {
            text = texts.getString(R.string.clear_all)
            gravity = Gravity.CENTER
            minHeight = (48 * dp).toInt()
            background = ripple()
            setOnClickListener { clips.clear(); fillClipboard() }
        })
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        val colors = palette.moving
        shader = if (colors == null) LinearGradient(0f, 0f, 0f, h.toFloat(), palette.back, palette.back2, Shader.TileMode.CLAMP)
        else LinearGradient(0f, 0f, w * 1.6f, h * 1.6f, colors, null, Shader.TileMode.MIRROR)
        backPaint.shader = shader
    }

    override fun onDraw(canvas: Canvas) {
        if (moves) {
            // The mirrored colours repeat after twice their length.
            val t = driftTime % DRIFT / DRIFT.toFloat() * 2
            drift.setTranslate(width * 1.6f * t, height * 1.6f * t)
            shader?.setLocalMatrix(drift)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backPaint)
        val p = picture ?: return
        // Fill the keyboard with the middle of the picture.
        val scale = maxOf(width / p.width.toFloat(), height / p.height.toFloat())
        val w = (width / scale).toInt()
        val h = (height / scale).toInt()
        from.set((p.width - w) / 2, (p.height - h) / 2, (p.width + w) / 2, (p.height + h) / 2)
        to.set(0, 0, width, height)
        paint.alpha = pictureOpacity * 255 / 100
        canvas.drawBitmap(p, from, to, paint)
        // The bar has no keys behind its icons, so it needs its own tint to stay readable.
        paint.color = palette.back and 0xFFFFFF or (0x99 shl 24)
        canvas.drawRect(0f, 0f, width.toFloat(), 44 * dp, paint)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (actions == null) return insets // a preview inside a page
        // With gesture navigation Android draws a hide arrow and a keyboard switcher under the keys. It reports
        // their height as a caption bar, which is taller than the navigation bar itself.
        @Suppress("DEPRECATION")
        val bottom = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.captionBar()).bottom
        else insets.systemWindowInsetBottom
        // Lying on its side, a phone can have the camera hole beside the keys.
        val hole = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.displayCutout()) else null
        setPadding(hole?.left ?: 0, 0, hole?.right ?: 0, bottom)
        return insets
    }

    companion object {
        private const val FRAME = 66L // about 15 pictures a second is enough for slow colours
        private const val DRIFT = 24000L

        /** Not on phones with very little memory, in battery saver, or when animations are turned off. */
        fun canAnimate(context: Context): Boolean {
            val activities = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return !activities.isLowRamDevice && !power.isPowerSaveMode &&
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        }
    }
}

/** A tiny keyboard that shows where the keys go. */
class ArrangeIcon(private val arrange: Arrange, color: Int, private val dp: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val gap = if (arrange == Arrange.SPLIT) w * 0.28f else 0f
        val span = if (arrange == Arrange.FULL || arrange == Arrange.SPLIT) w else w * 0.58f
        val start = bounds.left + when (arrange) { Arrange.RIGHT -> w - span; Arrange.MIDDLE -> (w - span) / 2; else -> 0f }
        val cell = (span - gap) / 6
        for (y in 0 until 3) for (x in 0 until 6) {
            val left = start + x * cell + if (x >= 3) gap else 0f
            val top = bounds.top + y * h / 3
            canvas.drawRoundRect(left + 0.6f * dp, top + dp, left + cell - 0.6f * dp, top + h / 3 - dp, dp, dp, paint)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
