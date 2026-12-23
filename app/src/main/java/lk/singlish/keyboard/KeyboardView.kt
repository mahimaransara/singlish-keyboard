package lk.singlish.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

enum class Shift { OFF, ONCE, LOCKED }

/** What happens when a key is pressed, as chosen in the settings. */
class KeyOptions(
    val vibrate: Boolean = false,
    val sound: Boolean = false,
    val popup: Boolean = false,
    val gestures: Boolean = false,
    val spaceCursor: Boolean = false,
)

enum class Gesture { CAPITAL, DELETE_WORD, HIDE }

/** Draws the keys on one plain canvas (no child views), which keeps memory and start-up time low. */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    private val palette: Palette,
    private val seeThrough: Boolean,
    private val extraRow: ExtraRow,
    private val sinhalaFont: Typeface?,
    keyOpacity: Int,
    private val hint: (String) -> String?,
) : View(context) {
    interface Listener {
        fun onKey(key: Key)
        fun onLongPress(key: Key): Boolean
        fun onGesture(gesture: Gesture, key: Key)
        fun onCursor(step: Int)
    }

    private class Box(val key: Key, val touch: RectF, val face: RectF)

    var listener: Listener? = null
    var options = KeyOptions()
    var keyOpacity = keyOpacity
        set(value) { field = value; invalidate() }

    var page = Page.LETTERS
        set(value) { if (field != value) { field = value; releaseAll(); build(); invalidate() } }
    var shift = Shift.OFF
        set(value) { if (field != value) { field = value; invalidate() } }
    var singlish = true
        set(value) { if (field != value) { field = value; invalidate() } }

    private val dp = resources.displayMetrics.density
    private val boxes = ArrayList<Box>()

    // One key is down at a time: a second finger finishes the first key.
    private var down: Box? = null
    private var pointer = -1
    private var startKey: Key? = null
    private var startX = 0f
    private var startY = 0f
    private var downTime = 0L // when the finger touched, which can be earlier than when a busy phone tells us
    private var startTime = 0L
    private var repeating = false
    private var sliding = false
    private var swiped = false
    private var slideX = 0f

    // The key that was just let go fades back to its own colour.
    private var fading: Box? = null
    private var fadeStart = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val popup = RectF()
    private val audio by lazy { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    private val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** The same on every page, so the keyboard does not jump. */
    val bodyHeight = ((if (landscape) 42 else 54) * (4f + 0.8f * extraRow.rows) * dp + 2 * PADDING * dp).toInt()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), bodyHeight)

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = build()

    private fun build() {
        boxes.clear()
        if (width == 0) return
        val rows = Layouts.rows(page, extraRow)
        val rowHeight = (bodyHeight - 2 * PADDING * dp) / rows.size
        val unit = width / 10f
        val gapX = 2.5f * dp
        val gapY = 4f * dp
        rows.forEachIndexed { r, keys ->
            val top = PADDING * dp + r * rowHeight
            var x = (width - keys.sumOf { it.weight.toDouble() }.toFloat() * unit) / 2
            keys.forEachIndexed { i, key ->
                val right = x + key.weight * unit
                // Edge keys also take the empty space beside them.
                val touch = RectF(if (i == 0) 0f else x, top, if (i == keys.lastIndex) width.toFloat() else right, top + rowHeight)
                boxes.add(Box(key, touch, RectF(x + gapX, top + gapY, right - gapX, top + rowHeight - gapY)))
                x = right
            }
        }
    }

    /** The character this key types right now. */
    fun output(key: Key): String =
        if (page == Page.LETTERS && shift != Shift.OFF && key.code == Code.TEXT) key.text.uppercase() else key.text

    override fun onDraw(canvas: Canvas) {
        for (box in boxes) drawKey(canvas, box)
        down?.let { if (options.popup && it.key.code == Code.TEXT) drawPopup(canvas, it) }
        if (fading != null) postInvalidateOnAnimation()
    }

    private fun drawPopup(canvas: Canvas, box: Box) {
        val grow = 0.7f + 0.3f * (SystemClock.uptimeMillis() - startTime).coerceAtMost(POPUP) / POPUP
        if (grow < 1f) postInvalidateOnAnimation()
        val half = maxOf(box.face.width() * 0.7f, 24 * dp)
        val cx = box.face.centerX().coerceIn(half + 2 * dp, width - half - 2 * dp)
        val bottom = box.face.top - 3 * dp
        canvas.save()
        canvas.scale(grow, grow, cx, bottom)
        popup.set(cx - half, bottom - 52 * dp, cx + half, bottom)
        fill.color = palette.accent
        canvas.drawRoundRect(popup, 12 * dp, 12 * dp, fill)
        label(canvas, output(box.key), cx, popup.centerY(), 28f, palette.onAccent)
        canvas.restore()
    }

    /** The middle of the first key that matches. */
    internal fun centre(match: (Key) -> Boolean) = boxes.first { match(it.key) }.face.let { it.centerX() to it.centerY() }

    private fun drawKey(canvas: Canvas, box: Box) {
        val key = box.key
        val face = box.face
        val pressed = down === box
        val enter = key.code == Code.ENTER
        val plain = when {
            enter -> palette.accent
            key.code == Code.TEXT || key.code == Code.SPACE -> palette.key
            else -> palette.special
        }
        var color = plain
        if (pressed) {
            color = palette.pressed
        } else if (fading === box) {
            val t = (SystemClock.uptimeMillis() - fadeStart) / FADE
            if (t >= 1f) fading = null else color = blend(palette.pressed, plain, t)
        }
        if (seeThrough && !enter) {
            // On a photo every key gets a solid colour first, so letters stay readable on bright pictures.
            val solid = blend(palette.back, color or (0xFF shl 24), (color ushr 24) / 255f)
            color = solid and 0xFFFFFF or (255 * keyOpacity / 100 shl 24)
        } else if (color ushr 24 == 255) {
            fill.color = 0x26000000
            canvas.drawRoundRect(face.left, face.top + dp, face.right, face.bottom + 1.5f * dp, 9 * dp, 9 * dp, fill)
        }
        fill.color = color
        canvas.drawRoundRect(face, 9 * dp, 9 * dp, fill)
        val cx = face.centerX()
        val cy = face.centerY()
        icon.color = if (enter && !pressed) palette.onAccent else palette.ink
        when (key.code) {
            Code.SHIFT -> drawShift(canvas, cx, cy)
            Code.DELETE -> drawDelete(canvas, cx, cy)
            Code.ENTER -> drawEnter(canvas, cx, cy)
            Code.LANGUAGE -> label(canvas, if (singlish) "සිං" else "EN", cx, cy, 16f, palette.ink, true)
            Code.SPACE -> label(canvas, if (sliding) "◀    ▶" else if (singlish) "සිංහල" else "English", cx, cy, 14f, palette.faint)
            Code.TEXT -> {
                val out = output(key)
                val sinhala = if (singlish && page == Page.LETTERS) hint(out) else null
                if (sinhala != null) {
                    label(canvas, out, cx, cy + 5 * dp, 21f, palette.ink)
                    label(canvas, sinhala, face.right - 10 * dp, face.top + 10 * dp, 12f, palette.faint)
                } else {
                    label(canvas, out, cx, cy, 22f, palette.ink)
                }
            }
            else -> label(canvas, key.text, cx, cy, 15f, palette.ink)
        }
    }

    private fun label(canvas: Canvas, s: String, cx: Float, cy: Float, size: Float, color: Int, bold: Boolean = false) {
        text.textSize = size * dp
        text.color = color
        text.typeface = when {
            sinhalaFont != null && s[0].code in 0xD80..0xDFF -> sinhalaFont
            bold -> Typeface.DEFAULT_BOLD
            else -> Typeface.DEFAULT
        }
        canvas.drawText(s, cx, cy + size * dp * 0.36f, text)
    }

    private fun drawShift(canvas: Canvas, cx: Float, cy: Float) {
        val u = dp
        path.rewind()
        path.moveTo(cx, cy - 9 * u)
        path.lineTo(cx + 9 * u, cy + 1 * u)
        path.lineTo(cx + 4 * u, cy + 1 * u)
        path.lineTo(cx + 4 * u, cy + 7 * u)
        path.lineTo(cx - 4 * u, cy + 7 * u)
        path.lineTo(cx - 4 * u, cy + 1 * u)
        path.lineTo(cx - 9 * u, cy + 1 * u)
        path.close()
        icon.style = if (shift == Shift.OFF) Paint.Style.STROKE else Paint.Style.FILL_AND_STROKE
        canvas.drawPath(path, icon)
        icon.style = Paint.Style.STROKE
        if (shift == Shift.LOCKED) canvas.drawLine(cx - 5 * u, cy + 12 * u, cx + 5 * u, cy + 12 * u, icon)
    }

    private fun drawDelete(canvas: Canvas, cx: Float, cy: Float) {
        val u = dp
        path.rewind()
        path.moveTo(cx - 11 * u, cy)
        path.lineTo(cx - 4 * u, cy - 7 * u)
        path.lineTo(cx + 10 * u, cy - 7 * u)
        path.lineTo(cx + 10 * u, cy + 7 * u)
        path.lineTo(cx - 4 * u, cy + 7 * u)
        path.close()
        canvas.drawPath(path, icon)
        canvas.drawLine(cx, cy - 3 * u, cx + 6 * u, cy + 3 * u, icon)
        canvas.drawLine(cx, cy + 3 * u, cx + 6 * u, cy - 3 * u, icon)
    }

    private fun drawEnter(canvas: Canvas, cx: Float, cy: Float) {
        val u = dp
        path.rewind()
        path.moveTo(cx + 9 * u, cy - 7 * u)
        path.lineTo(cx + 9 * u, cy + 2 * u)
        path.lineTo(cx - 9 * u, cy + 2 * u)
        path.moveTo(cx - 4 * u, cy - 3 * u)
        path.lineTo(cx - 9 * u, cy + 2 * u)
        path.lineTo(cx - 4 * u, cy + 7 * u)
        canvas.drawPath(path, icon)
    }

    // ---- touch ----

    private val hold = object : Runnable {
        override fun run() {
            val box = down ?: return
            if (box.key.code == Code.DELETE) {
                repeating = true
                feedback(box.key)
                listener?.onKey(box.key)
                postDelayed(this, 50)
            } else if (listener?.onLongPress(box.key) == true) {
                releaseAll()
            }
        }
    }

    private fun feedback(key: Key) {
        if (options.vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (options.sound) {
            audio.playSoundEffect(
                when (key.code) {
                    Code.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                    Code.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                    Code.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                    else -> AudioManager.FX_KEYPRESS_STANDARD
                },
                0.4f,
            )
        }
    }

    private fun find(x: Float, y: Float): Box? {
        val cy = y.coerceIn(PADDING * dp, bodyHeight - PADDING * dp - 1)
        return boxes.firstOrNull { it.touch.contains(x.coerceIn(0f, width - 1f), cy) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // Fast typing: a second finger finishes the key under the first one.
                release(startX, startY, downTime)
                startX = event.getX(i)
                startY = event.getY(i)
                downTime = event.eventTime
                startTime = SystemClock.uptimeMillis()
                val box = find(startX, startY) ?: return true
                down = box
                startKey = box.key
                pointer = event.getPointerId(i)
                feedback(box.key)
                postDelayed(hold, 400)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> event.findPointerIndex(pointer).let { if (it >= 0) move(event.getX(it), event.getY(it)) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(i) == pointer) release(event.getX(i), event.getY(i), event.eventTime)
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        return true
    }

    private fun move(x: Float, y: Float) {
        val old = down ?: return
        if (startKey?.code == Code.SPACE && options.spaceCursor) {
            if (!sliding && abs(x - startX) > 14 * dp) {
                sliding = true
                slideX = x
                removeCallbacks(hold)
                invalidate()
            }
            while (sliding && abs(x - slideX) > SLIDE * dp) {
                val step = if (x > slideX) 1 else -1
                slideX += step * SLIDE * dp
                listener?.onCursor(step)
            }
            return
        }
        if (startKey?.code == Code.DELETE && options.gestures) {
            if (!repeating && x - startX < -28 * dp) {
                swiped = true
                removeCallbacks(hold)
            }
            return
        }
        val now = find(x, y) ?: return
        if (now !== old && !repeating) {
            down = now
            removeCallbacks(hold)
            postDelayed(hold, 400)
            invalidate()
        }
    }

    /** A quick straight movement that means something else than the key under the finger. */
    private fun gesture(x: Float, y: Float, time: Long): Gesture? {
        val start = startKey
        if (swiped) return Gesture.DELETE_WORD
        if (!options.gestures || start == null || time - downTime > 350) return null
        val dx = x - startX
        val dy = y - startY
        val row = boxes[0].touch.height()
        return when {
            dy > 1.6f * row && abs(dx) < dy / 2 -> Gesture.HIDE
            page == Page.LETTERS && start.code == Code.TEXT && start.text[0] in 'a'..'z' && dy < -0.5f * row && abs(dx) < -dy / 2 -> Gesture.CAPITAL
            else -> null
        }
    }

    private fun release(x: Float, y: Float, time: Long) {
        val box = down ?: return
        val start = startKey ?: return
        val typed = !repeating && !sliding
        val gesture = if (typed) gesture(x, y, time) else null
        fading = box
        fadeStart = SystemClock.uptimeMillis()
        releaseAll()
        if (gesture != null) listener?.onGesture(gesture, start) else if (typed) listener?.onKey(box.key)
    }

    private fun releaseAll() {
        down = null
        startKey = null
        pointer = -1
        removeCallbacks(hold)
        repeating = false
        sliding = false
        swiped = false
        invalidate()
    }

    override fun onDetachedFromWindow() {
        releaseAll()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val PADDING = 4
        const val SLIDE = 9
        const val FADE = 140f
        const val POPUP = 70L

        fun blend(from: Int, to: Int, t: Float): Int {
            fun part(shift: Int) = ((from ushr shift and 255) * (1 - t) + (to ushr shift and 255) * t).toInt() shl shift
            return part(24) or part(16) or part(8) or part(0)
        }
    }
}
