package lk.singlish.keyboard

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Colours and photo of the keyboard, with a live keyboard below that shows each change at once. */
class ThemeActivity : Screen() {
    private lateinit var preview: FrameLayout
    private lateinit var photo: LinearLayout
    private val swatches = ArrayList<Swatch>()
    private var panel: Panel? = null
    private val engine by lazy { KeyboardService.loadEngine(this) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        preview = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(event: MotionEvent) = true
        }
        // Lying down there is no room for the page and the keyboard, so the keyboard scrolls with the page.
        val lying = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        page(R.string.themes, if (lying) null else preview) {
            if (lying) add(preview)
            for (group in Group.values()) {
                heading(group.title)
                grid(Theme.values().filter { it.group == group })
            }
            heading(R.string.picture_title)
            photo = card {}
        }
        fillPhoto()
        refresh()
    }

    private fun LinearLayout.grid(themes: List<Theme>) {
        for (three in themes.chunked(3)) add(LinearLayout(context).apply {
            for (i in 0 until 3) {
                val theme = three.getOrNull(i)
                val cell = if (theme == null) View(context) else column().apply {
                    val swatch = Swatch(context, theme).also { swatches.add(it) }
                    add(swatch, height = px(66))
                    add(text(getString(theme.title), 13f).apply { gravity = Gravity.CENTER; setPadding(0, px(4), 0, px(4)) })
                    background = ripple(radius = 14)
                    contentDescription = getString(theme.title)
                    setOnClickListener { prefs.theme = theme; refresh() }
                }
                addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(4), px(4), px(4), px(4)) })
            }
        })
    }

    private fun refresh() {
        for (swatch in swatches) swatch.chosen = swatch.theme == prefs.theme
        panel = Panel(this, prefs, Clips(this, prefs), engine::hint, null).also {
            it.showLanguage(prefs.singlish)
            preview.removeAllViews()
            preview.addView(it)
            it.alpha = 0.3f
            it.animate().alpha(1f).duration = 220
        }
    }

    private fun fillPhoto(): Unit = photo.run {
        removeAllViews()
        link(if (prefs.picture.exists()) R.string.picture_change else R.string.picture) {
            launch(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICTURE)
        }
        if (prefs.picture.exists()) {
            slider(R.string.picture_opacity, prefs.pictureOpacity, 10) { prefs.pictureOpacity = it; panel?.pictureOpacity = it }
            slider(R.string.key_opacity, prefs.keyOpacity, 0) { prefs.keyOpacity = it; panel?.keys?.keyOpacity = it }
            link(R.string.picture_remove) { prefs.picture.delete(); fillPhoto(); refresh() }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (request != PICTURE || result != RESULT_OK || uri == null) return
        photo.removeAllViews()
        photo.add(text(getString(R.string.picture_working)).apply { setPadding(px(16), px(14), px(16), px(14)) })
        Thread {
            val saved = try {
                Picture.save(applicationContext, uri, prefs.picture)
                true
            } catch (e: Exception) { // Unreadable file, or access refused by the app that owns it.
                false
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (!saved) toast(R.string.picture_failed)
                fillPhoto()
                refresh()
            }
        }.start()
    }

    /** A tiny keyboard in the colours of one theme. */
    private class Swatch(context: Context, val theme: Theme) : View(context) {
        private val dp = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val back = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * dp }
        private val palette = theme.palette ?: Palette.LIGHT
        var chosen = false
            set(value) { field = value; invalidate() }

        override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
            val colors = palette.moving ?: intArrayOf(palette.back, palette.back2)
            back.shader = if (palette.moving != null) LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors, null, Shader.TileMode.CLAMP)
            else LinearGradient(0f, 0f, 0f, h.toFloat(), colors, null, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = 14 * dp
            val m = 3 * dp
            canvas.drawRoundRect(m, m, w - m, h - m, r, r, back)
            keys(canvas, w, h, palette)
            if (theme == Theme.PHONE) { // half light, half dark
                canvas.save()
                canvas.clipRect(w / 2, 0f, w, h)
                paint.color = Palette.DARK.back
                canvas.drawRoundRect(m, m, w - m, h - m, r, r, paint)
                keys(canvas, w, h, Palette.DARK)
                canvas.restore()
            }
            if (chosen) {
                @Suppress("DEPRECATION")
                ring.color = resources.getColor(R.color.accent)
                canvas.drawRoundRect(m / 2, m / 2, w - m / 2, h - m / 2, r, r, ring)
            }
        }

        private fun keys(canvas: Canvas, w: Float, h: Float, p: Palette) {
            val cell = (w - 20 * dp) / 6
            val row = (h - 20 * dp) / 3
            for (y in 0 until 3) for (x in 0 until 6) {
                if (y == 2 && x in 2..3) continue
                paint.color = if (y == 2 && x == 5) p.accent else if (y == 2 && x != 1 && x != 4) p.special else p.key
                val right = if (y == 2 && x == 1) 4 else x + 1 // the space bar
                canvas.drawRoundRect(10 * dp + x * cell + dp, 10 * dp + y * row + dp, 10 * dp + right * cell - dp, 10 * dp + (y + 1) * row - dp, 3 * dp, 3 * dp, paint)
            }
        }
    }

    private companion object {
        const val PICTURE = 2
    }
}
