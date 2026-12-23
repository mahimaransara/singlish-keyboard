package lk.singlish.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The part of the day, from the phone's clock. */
enum class DayPart(val greeting: Int, val top: Int, val middle: Int, val bottom: Int, val hills: Int, val light: Int) {
    MORNING(R.string.good_morning, 0xFF2D6FA8.toInt(), 0xFFF2A65A.toInt(), 0xFFFFDDA6.toInt(), 0xFF1F5C4A.toInt(), 0xFFFFF0C2.toInt()),
    AFTERNOON(R.string.good_afternoon, 0xFF0F6FB5.toInt(), 0xFF4BAAD9.toInt(), 0xFFC6E9F2.toInt(), 0xFF1D6B45.toInt(), 0xFFFFF6D0.toInt()),
    EVENING(R.string.good_evening, 0xFF3A1E5C.toInt(), 0xFFC2475A.toInt(), 0xFFFFA94D.toInt(), 0xFF2A1B3D.toInt(), 0xFFFFD08A.toInt()),
    NIGHT(R.string.good_night, 0xFF050B1F.toInt(), 0xFF14264F.toInt(), 0xFF2F4A7A.toInt(), 0xFF070F22.toInt(), 0xFFF4F1DE.toInt());

    companion object {
        fun now(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) = when (hour) {
            in 5..11 -> MORNING
            in 12..15 -> AFTERNOON
            in 16..18 -> EVENING
            else -> NIGHT
        }
    }
}

/**
 * A drawn landscape for the part of the day: the sun or moon rises, then clouds, birds, stars and
 * palm leaves move gently. It is all shapes, so it needs no pictures and almost no memory.
 */
@SuppressLint("ViewConstructor")
class SkyView(context: Context, private val part: DayPart) : View(context) {
    private val dp = resources.displayMetrics.density
    private val sky = Paint()
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val hills = List(3) { Path() }
    private val path = Path()
    private val animate = Panel.canAnimate(context)
    private var start = 0L
    private var visible = false
    private var radius = 0f

    private val next = Runnable { invalidate() }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        if (w == 0 || h == 0) return
        sky.shader = LinearGradient(0f, 0f, 0f, h * 0.9f, intArrayOf(part.top, part.middle, part.bottom), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        radius = minOf(w, h) * 0.11f
        glow.shader = RadialGradient(0f, 0f, radius * 4, intArrayOf(alpha(part.light, 0x90), alpha(part.light, 0x30), alpha(part.light, 0)), floatArrayOf(0.2f, 0.5f, 1f), Shader.TileMode.CLAMP)
        hills.forEachIndexed { i, hill ->
            val base = h * (0.72f + 0.09f * i)
            val wave = h * (0.05f - 0.008f * i)
            hill.rewind()
            hill.moveTo(0f, h.toFloat())
            var x = 0f
            while (x <= w + 8 * dp) {
                hill.lineTo(x, base + wave * sin(x / w * (4f + i * 1.7f) + i * 2.1f) + wave * 0.4f * sin(x / w * 11f + i))
                x += 8 * dp
            }
            hill.lineTo(w + 8 * dp, h.toFloat())
            hill.close()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        if (start == 0L) start = now
        val t = if (animate) (now - start) / 1000f else 60f
        canvas.drawRect(0f, 0f, w, h, sky)
        if (part == DayPart.NIGHT) stars(canvas, w, h, t)

        // Rises into place in the first seconds, slowing down at the end.
        val rise = 1 - (1 - (t / 2.2f).coerceAtMost(1f)).let { it * it * it }
        val low = h * 0.8f
        val high = h * when (part) { DayPart.MORNING -> 0.52f; DayPart.AFTERNOON -> 0.2f; DayPart.EVENING -> 0.55f; DayPart.NIGHT -> 0.2f }
        val x = w * 0.76f
        val y = if (part == DayPart.EVENING) h * 0.36f + (high - h * 0.36f) * rise else low + (high - low) * rise
        canvas.save()
        canvas.translate(x, y)
        val breath = 1 + 0.05f * sin(t * 1.3f)
        canvas.scale(breath, breath)
        canvas.drawCircle(0f, 0f, radius * 4, glow)
        canvas.restore()
        paint.color = part.light
        canvas.drawCircle(x, y, radius, paint)
        if (part == DayPart.NIGHT) {
            paint.color = 0x22304A7A
            canvas.drawCircle(x - radius * 0.35f, y - radius * 0.25f, radius * 0.22f, paint)
            canvas.drawCircle(x + radius * 0.3f, y + radius * 0.2f, radius * 0.3f, paint)
            canvas.drawCircle(x - radius * 0.2f, y + radius * 0.5f, radius * 0.15f, paint)
        }

        for (i in 0 until 4) cloud(canvas, w, h, t, i)
        if (part != DayPart.NIGHT) for (i in 0 until 5) bird(canvas, w, h, t, i)
        hills.forEachIndexed { i, hill ->
            paint.color = mix(part.hills, part.bottom, 0.45f - 0.225f * i)
            canvas.drawPath(hill, paint)
        }
        palm(canvas, w * 0.13f, h, h * 0.34f, t, 1f)
        palm(canvas, w * 0.25f, h, h * 0.24f, t + 1.7f, -0.6f)
        if (part == DayPart.NIGHT) fireflies(canvas, w, h, t)
        if (animate && visible) postDelayed(next, if (t < 2.2f) 16 else 40)
    }

    private fun stars(canvas: Canvas, w: Float, h: Float, t: Float) {
        for (i in 0 until 46) {
            val x = w * ((i * 73 + 19) % 100) / 100f
            val y = h * 0.62f * ((i * 41 + 7) % 97) / 97f
            paint.color = alpha(0xFFFFFF, (120 + 110 * sin(t * (0.8f + i % 5 * 0.25f) + i)).toInt())
            canvas.drawCircle(x, y, (0.7f + i % 3 * 0.45f) * dp, paint)
        }
        // A shooting star now and then.
        val p = t % 7f
        if (p in 3f..3.7f) {
            val q = (p - 3f) / 0.7f
            val x = w * (0.15f + 0.4f * q)
            val y = h * (0.1f + 0.14f * q)
            line.strokeWidth = 1.6f * dp
            line.color = alpha(0xFFFFFF, ((1 - q) * 220).toInt())
            canvas.drawLine(x - w * 0.1f, y - h * 0.035f, x, y, line)
        }
    }

    private fun cloud(canvas: Canvas, w: Float, h: Float, t: Float, i: Int) {
        val size = (26 + 8 * (i % 3)) * dp
        val span = w + size * 6
        val x = (w * (0.1f + 0.31f * i) + t * (5 + 2 * i) * dp) % span - size * 3
        val y = h * (0.12f + 0.1f * ((i * 2) % 4))
        paint.color = alpha(0xFFFFFF, if (part == DayPart.NIGHT) 22 else if (part == DayPart.EVENING) 45 else 130)
        path.rewind()
        path.addCircle(x, y, size * 0.6f, Path.Direction.CW)
        path.addCircle(x + size * 0.8f, y - size * 0.3f, size * 0.75f, Path.Direction.CW)
        path.addCircle(x + size * 1.7f, y, size * 0.55f, Path.Direction.CW)
        path.addRect(x, y, x + size * 1.7f, y + size * 0.55f, Path.Direction.CW)
        canvas.drawPath(path, paint)
    }

    private fun bird(canvas: Canvas, w: Float, h: Float, t: Float, i: Int) {
        val span = w * 1.5f
        val x = (w * 0.2f + t * 22 * dp - (i % 3) * 20 * dp + i * 9 * dp + span) % span - w * 0.2f
        val y = h * 0.34f + (i * 13 % 37) * dp + 5 * dp * sin(t + i)
        val wing = (6 + i % 2 * 2) * dp
        val flap = wing * 0.7f * sin(t * 7 + i * 1.3f)
        line.strokeWidth = 1.7f * dp
        line.color = alpha(part.hills, 200)
        path.rewind()
        path.moveTo(x - wing, y - flap)
        path.quadTo(x - wing * 0.4f, y - flap * 0.5f - 2 * dp, x, y)
        path.quadTo(x + wing * 0.4f, y - flap * 0.5f - 2 * dp, x + wing, y - flap)
        canvas.drawPath(path, line)
    }

    private fun palm(canvas: Canvas, x: Float, h: Float, tall: Float, t: Float, lean: Float) {
        val sway = 3 * dp * sin(t * 0.9f)
        val topX = x + lean * tall * 0.18f + sway
        val topY = h * 0.93f - tall
        line.color = part.hills
        line.strokeWidth = tall * 0.032f
        path.rewind()
        path.moveTo(x, h)
        path.quadTo(x - lean * tall * 0.05f, h * 0.93f - tall * 0.5f, topX, topY)
        canvas.drawPath(path, line)
        paint.color = part.hills
        for (i in 0 until 8) {
            // Four leaves on each side, from hanging to nearly upright.
            val up = 0.42f * (i / 2) - 0.12f + 0.04f * sin(t * 1.4f + i)
            val a = if (i % 2 == 0) -up else -PI.toFloat() + up
            val reach = tall * 0.36f
            val endX = topX + reach * cos(a)
            val endY = topY + reach * sin(a) * 0.55f + reach * 0.42f
            val midX = topX + reach * 0.55f * cos(a)
            val midY = topY + reach * 0.8f * sin(a)
            path.rewind()
            path.moveTo(topX, topY)
            path.quadTo(midX, midY - reach * 0.06f, endX, endY)
            path.quadTo(midX, midY + reach * 0.16f, topX, topY)
            canvas.drawPath(path, paint)
        }
    }

    private fun fireflies(canvas: Canvas, w: Float, h: Float, t: Float) {
        for (i in 0 until 9) {
            val x = w * ((i * 29 + 11) % 100) / 100f + 14 * dp * sin(t * 0.6f + i * 2)
            val y = h * (0.78f + 0.02f * (i % 8)) + 8 * dp * cos(t * 0.8f + i)
            paint.color = alpha(0xFFE27A, (110 + 110 * sin(t * 1.8f + i * 1.7f)).toInt())
            canvas.drawCircle(x, y, 1.8f * dp, paint)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        visible = visibility == VISIBLE
        removeCallbacks(next)
        if (visible) invalidate()
    }

    override fun onDetachedFromWindow() {
        visible = false
        removeCallbacks(next)
        super.onDetachedFromWindow()
    }

    private companion object {
        fun alpha(color: Int, a: Int) = color and 0xFFFFFF or (a.coerceIn(0, 255) shl 24)

        fun mix(a: Int, b: Int, t: Float): Int {
            fun part(s: Int) = ((a shr s and 255) * (1 - t) + (b shr s and 255) * t).toInt() shl s
            return 0xFF shl 24 or part(16) or part(8) or part(0)
        }
    }
}
