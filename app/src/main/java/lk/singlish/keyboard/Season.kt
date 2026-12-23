package lk.singlish.keyboard

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator
import java.util.Calendar
import kotlin.math.sin

/** Small falling shapes for the time of year. */
enum class Season {
    AVURUDU, VESAK, CHRISTMAS;

    companion object {
        fun now(date: Calendar = Calendar.getInstance()): Season? {
            val day = date.get(Calendar.DAY_OF_MONTH)
            return when (date.get(Calendar.MONTH)) {
                Calendar.APRIL -> if (day in 7..21) AVURUDU else null
                Calendar.MAY -> VESAK
                Calendar.DECEMBER -> CHRISTMAS
                else -> null
            }
        }
    }
}

class SeasonPainter(private val season: Season, private val dp: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    /** [t] runs from 0 to 1; every shape falls from above the top to below the bottom. */
    fun draw(canvas: Canvas, w: Float, h: Float, t: Float) {
        for (i in 0 until COUNT) {
            val start = (i * i * 7 % 23) / 22f * 0.45f // looks random, and is the same each time
            val p = (t - start) / 0.55f
            if (p !in 0f..1f) continue
            val x = w * (i + 0.5f) / COUNT + sin(p * 6 + i) * 10 * dp
            val y = -16 * dp + (h + 32 * dp) * p
            val r = (3 + i % 3) * dp
            when (season) {
                Season.CHRISTMAS -> {
                    paint.color = if (i % 4 == 0) 0xE6FFC145.toInt() else 0xD9FFFFFF.toInt()
                    canvas.drawCircle(x, y, r, paint)
                    paint.color = 0x33506070
                    paint.style = Paint.Style.STROKE
                    canvas.drawCircle(x, y, r, paint) // so white is visible on light themes
                    paint.style = Paint.Style.FILL
                }
                Season.AVURUDU -> {
                    paint.color = if (i % 3 == 0) 0xE6FFB300.toInt() else 0xE6D8372B.toInt()
                    canvas.save()
                    canvas.rotate(p * 360 + i * 40, x, y)
                    canvas.drawOval(x - r * 1.8f, y - r * 0.8f, x + r * 1.8f, y + r * 0.8f, paint)
                    canvas.restore()
                }
                Season.VESAK -> {
                    paint.color = LANTERNS[i % LANTERNS.size]
                    path.rewind()
                    path.moveTo(x, y - r * 2); path.lineTo(x + r * 1.6f, y); path.lineTo(x, y + r * 2); path.lineTo(x - r * 1.6f, y)
                    path.close()
                    canvas.drawPath(path, paint)
                    canvas.drawRect(x - r * 0.3f, y + r * 2, x + r * 0.3f, y + r * 3.4f, paint)
                }
            }
        }
    }

    private companion object {
        const val COUNT = 18
        val LANTERNS = intArrayOf(0xE6F4B400.toInt(), 0xE6E4572E.toInt(), 0xE62E86AB.toInt(), 0xE6F7F7F7.toInt())
    }
}

/** Plays the shapes once over the keyboard, then disappears and costs nothing. */
class SeasonView(context: Context, season: Season) : View(context) {
    private val painter = SeasonPainter(season, resources.displayMetrics.density)
    private var t = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 4000
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            if (t >= 1f) visibility = GONE else invalidate()
        }
    }

    fun play() {
        visibility = VISIBLE
        animator.start()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.clipRect(0, 0, width, height)
        painter.draw(canvas, width.toFloat(), height.toFloat(), t)
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        visibility = GONE
        super.onDetachedFromWindow()
    }
}
