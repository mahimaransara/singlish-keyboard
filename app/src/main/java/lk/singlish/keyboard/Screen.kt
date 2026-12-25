package lk.singlish.keyboard

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Every screen of the app: the chosen language, the system bars, and the parts the screens are made of. */
abstract class Screen : Activity() {
    protected val prefs by lazy { Prefs(this) }
    protected val dp by lazy { resources.displayMetrics.density }
    private var shownLanguage: String? = null

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Prefs(base).localized())

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        shownLanguage = prefs.language
    }

    override fun onResume() {
        super.onResume()
        if (shownLanguage != prefs.language) recreate()
    }

    fun px(v: Int) = (v * dp).toInt()

    @Suppress("DEPRECATION")
    fun colour(id: Int) = resources.getColor(id)

    fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    fun open(screen: Class<out Activity>) {
        startActivity(Intent(this, screen))
        fade()
    }

    @Suppress("DEPRECATION")
    fun fade() = overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)

    fun launch(intent: Intent, request: Int? = null) = try {
        if (request == null) startActivity(intent) else startActivityForResult(intent, request)
    } catch (e: ActivityNotFoundException) {
        toast(R.string.no_app)
    }

    // ---- parts ----

    fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    fun LinearLayout.add(view: View, top: Int = 0, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) = view.also {
        addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply { topMargin = px(top) })
    }

    /** A scrolling page with a title and a back arrow. Its parts slide in one after the other. */
    fun page(title: Int, below: View? = null, fill: LinearLayout.() -> Unit) {
        val content = column().apply {
            setPadding(px(16), 0, px(16), px(24))
            fill()
        }
        val root = column()
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4), px(4), px(16), px(4))
            addView(icon(R.drawable.ic_back, R.string.back) { finish() }, LinearLayout.LayoutParams(px(48), px(48)))
            addView(text(getString(title), 22f, bold = true).apply { setPadding(px(4), 0, 0, 0) })
        })
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (below != null) root.addView(below)
        show(root)
        arrive(content)
    }

    fun show(root: View) {
        setContentView(root)
        fitSystemBars(root)
    }

    fun arrive(content: ViewGroup) {
        for (i in 0 until minOf(content.childCount, 8)) content.getChildAt(i).apply {
            alpha = 0f
            translationY = 18 * dp
            animate().alpha(1f).translationY(0f).setStartDelay(35L * i).duration = 220
        }
    }

    fun text(s: CharSequence, size: Float = 16f, faint: Boolean = false, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(colour(if (faint) R.color.faint else R.color.ink))
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(0f, 1.1f)
    }

    fun LinearLayout.heading(id: Int) = add(text(getString(id), 14f, bold = true).apply { setTextColor(colour(R.color.accent)); setPadding(px(4), 0, 0, 0) }, top = 22)

    fun LinearLayout.card(fill: LinearLayout.() -> Unit) = add(column().apply {
        background = shape(colour(R.color.card), 18)
        clipToOutline = true
        setPadding(0, px(6), 0, px(6))
        fill()
    }, top = 8) as LinearLayout

    fun shape(color: Int, radius: Int, edge: Int = 0) = GradientDrawable().apply {
        cornerRadius = radius * dp
        setColor(color)
        if (edge != 0) setStroke(px(2), edge)
    }

    fun ripple(over: GradientDrawable? = null, radius: Int = 0) =
        RippleDrawable(ColorStateList.valueOf(0x33808890), over, shape(-1, radius))

    fun icon(image: Int, name: Int, action: () -> Unit) = ImageView(this).apply {
        setImageResource(image)
        setColorFilter(colour(R.color.ink))
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = getString(name)
        background = RippleDrawable(ColorStateList.valueOf(0x33808890), null, null)
        setOnClickListener { action() }
    }

    fun button(label: Int, main: Boolean = true, action: () -> Unit) = text(getString(label), 16f, bold = true).apply {
        gravity = Gravity.CENTER
        minHeight = px(54)
        setPadding(px(16), px(8), px(16), px(8))
        setTextColor(colour(if (main) R.color.on_accent else R.color.accent))
        background = ripple(if (main) shape(colour(R.color.accent), 27) else shape(0, 27, colour(R.color.accent)), 27)
        setOnClickListener { action() }
    }

    private fun LinearLayout.line(title: String, note: String?, side: View?, action: () -> Unit) = add(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(56)
        setPadding(px(16), px(10), px(16), px(10))
        background = ripple()
        addView(column().apply {
            addView(text(title))
            if (note != null) addView(text(note, 13f, faint = true))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (side != null) addView(side, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(12) })
        setOnClickListener { action() }
    })

    fun LinearLayout.link(title: String, note: String? = null, action: () -> Unit) =
        line(title, note, ImageView(context).apply { setImageResource(R.drawable.ic_next); setColorFilter(colour(R.color.faint)) }, action)

    fun LinearLayout.link(title: Int, note: Int? = null, action: () -> Unit) = link(getString(title), note?.let { getString(it) }, action)

    fun LinearLayout.toggle(title: Int, note: Int?, on: Boolean, change: (Boolean) -> Unit) {
        val switch = Switch(context).apply { isChecked = on; contentDescription = getString(title); setOnCheckedChangeListener { _, now -> change(now) } }
        line(getString(title), note?.let { getString(it) }, switch) { switch.toggle() }
    }

    /** One choice out of a few, side by side. */
    fun LinearLayout.choice(names: List<String>, chosen: Int, perRow: Int = 2, faces: List<Typeface?>? = null, change: (Int) -> Unit) {
        val chips = names.mapIndexed { i, name -> text(name, 15f).apply { gravity = Gravity.CENTER; minHeight = px(46); setPadding(px(6), px(4), px(6), px(4)); typeface = faces?.get(i) } }
        fun mark(now: Int) = chips.forEachIndexed { i, chip ->
            chip.isSelected = i == now
            chip.setTextColor(colour(if (i == now) R.color.on_accent else R.color.ink))
            chip.background = ripple(shape(colour(if (i == now) R.color.accent else R.color.page), 14), 14)
        }
        chips.forEachIndexed { i, chip ->
            chip.setOnClickListener {
                mark(i)
                chip.scaleX = 0.94f
                chip.scaleY = 0.94f
                chip.animate().scaleX(1f).scaleY(1f).duration = 160
                change(i)
            }
        }
        mark(chosen)
        val box = column().apply { setPadding(px(12), px(4), px(12), px(6)) }
        for (group in chips.chunked(perRow)) {
            box.addView(LinearLayout(context).apply {
                for (i in 0 until perRow) addView(group.getOrNull(i) ?: View(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(px(4), px(4), px(4), px(4)) })
            })
        }
        add(box)
    }

    fun LinearLayout.slider(title: Int, value: Int, min: Int, change: (Int) -> Unit) {
        val label = text("${getString(title)}  $value%").apply { setPadding(px(16), px(8), px(16), 0) }
        add(label)
        add(SeekBar(context).apply {
            max = 100 - min
            progress = value - min
            contentDescription = getString(title)
            setPadding(px(24), px(10), px(24), px(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, now: Int, byUser: Boolean) {
                    label.text = "${getString(title)}  ${now + min}%"
                    if (byUser) change(now + min)
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        })
    }

    /** A place to try the keyboard. */
    fun LinearLayout.tryBox() = add(field(R.string.try_here).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; maxLines = 4 }, top = 8)

    fun field(hint: Int) = EditText(this).apply {
        setHint(hint)
        textSize = 17f
        setTextColor(colour(R.color.ink))
        setHintTextColor(colour(R.color.faint))
        background = shape(colour(R.color.card), 18, colour(R.color.edge))
        setPadding(px(16), px(14), px(16), px(14))
    }

    /** "© 2026 MR digital", which opens the maker's page. */
    fun copyright(color: Int = colour(R.color.faint)) = text(getString(R.string.copyright), 13f).apply {
        gravity = Gravity.CENTER
        minHeight = px(48)
        setTextColor(color)
        background = ripple()
        setOnClickListener { openMaker() }
    }

    fun openMaker() = browse(MAKER)

    fun browse(address: String) = launch(Intent(Intent.ACTION_VIEW, Uri.parse(address)))

    fun sky(height: Int, fill: FrameLayout.() -> Unit) = FrameLayout(this).apply {
        addView(SkyView(context, DayPart.now()), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        fill()
    }

    companion object {
        const val MAKER = "https://github.com/mahimaransara"
        const val SOURCE = "$MAKER/singlish-keyboard"
        const val PRIVACY = "$SOURCE/blob/main/PRIVACY.md"
    }
}

/** Android 15 and later draw apps behind the system bars. */
fun fitSystemBars(root: View, top: Boolean = true) {
    if (Build.VERSION.SDK_INT < 30) return
    root.setOnApplyWindowInsetsListener { v, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
        v.setPadding(bars.left, if (top) bars.top else 0, bars.right, bars.bottom)
        insets
    }
}
