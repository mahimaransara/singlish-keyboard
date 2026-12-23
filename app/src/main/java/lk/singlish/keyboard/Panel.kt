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

/** The whole keyboard: a small bar on top, and below it the keys or the clipboard list. */
@SuppressLint("ViewConstructor")
class Panel(
    context: Context,
    prefs: Prefs,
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

    val keys = KeyboardView(context, palette, pictureFile != null, prefs.extraRow, font, prefs.keyOpacity, hint)
    private val list = LinearLayout(context).apply { orientation = VERTICAL }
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
    private val clipboard = button(R.drawable.ic_clipboard, R.string.clipboard) { showClipboard(!clipboardOpen) }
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
    val clipboardOpen get() = scroll.visibility == View.VISIBLE

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        clipChildren = false // the letter pop-up of the top row reaches over the bar
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(logo, size(48, 44))
            addView(language, size(68, 44))
            addView(clipboard, size(48, 44))
            for (chip in chips) addView(chip, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(message, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(voice, size(48, 44))
            addView(settings, size(48, 44))
        }
        clipboard.visibility = if (hasClipboard) View.VISIBLE else View.GONE
        showLanguage(true)
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, (44 * dp).toInt()))
        val body = FrameLayout(context).apply { clipChildren = false }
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
        val show = list.isNotEmpty() && !clipboardOpen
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
        val others = if (show) View.GONE else View.VISIBLE
        language.visibility = others
        clipboard.visibility = if (hasClipboard) others else View.GONE
        settings.visibility = others
        message.visibility = others
        voice.visibility = if (!show && voiceVisible) View.VISIBLE else View.GONE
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
    }

    fun setVoiceVisible(visible: Boolean) {
        voiceVisible = visible
        voice.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun showClipboard(open: Boolean) {
        scroll.visibility = if (open) View.VISIBLE else View.GONE
        keys.visibility = if (open) View.INVISIBLE else View.VISIBLE
        clipboard.setImageResource(if (open) R.drawable.ic_keyboard else R.drawable.ic_clipboard)
        clipboard.contentDescription = texts.getString(if (open) R.string.back_to_keys else R.string.clipboard)
        if (!open) return
        showSuggestions(emptyList())
        fillClipboard()
        scroll.alpha = 0f
        scroll.translationY = 12 * dp
        scroll.animate().alpha(1f).translationY(0f).duration = 140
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
                setOnClickListener { actions?.onPaste(text); showClipboard(false) }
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
        if (bottom != paddingBottom) setPadding(0, 0, 0, bottom)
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
