package lk.singlish.keyboard

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Runs the shrunk code taken back out of the finished APK, so it only touches Android types. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 34, 36], qualifiers = "w360dp-h720dp-xhdpi")
class ShippedApkTest {
    private fun touch(v: View, x: Float, y: Float) = listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach {
        val now = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(now, now, it, x, y, 0))
    }

    private fun clickables(v: View): List<View> =
        listOfNotNull(v.takeIf { it.hasOnClickListeners() }) + if (v is ViewGroup) (0 until v.childCount).flatMap { clickables(v.getChildAt(it)) } else emptyList()

    private fun saved(change: android.content.SharedPreferences.Editor.() -> Unit) =
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0).edit().apply(change).commit()

    private fun useEverything(type: Class<out Activity>) {
        val a = Robolectric.buildActivity(type).setup().get()
        val buttons = clickables(a.window.decorView)
        assertTrue(type.name, buttons.isNotEmpty())
        val bitmap = android.graphics.Bitmap.createBitmap(720, 1440, android.graphics.Bitmap.Config.ARGB_8888)
        for (b in buttons) {
            b.performClick()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
            a.window.decorView.draw(android.graphics.Canvas(bitmap))
        }
    }

    @Test fun firstOpening() = useEverything(MainActivity::class.java)

    @Test fun everyScreen() {
        saved { putString("language", "si") }
        listOf(MainActivity::class.java, ThemeActivity::class.java, SettingsActivity::class.java, ShortcutsActivity::class.java,
            WordsActivity::class.java, GuideActivity::class.java, AboutActivity::class.java).forEach { useEverything(it) }
    }

    @Test @Config(qualifiers = "+keysexposed-qwerty") fun showsWithHardwareKeyboard() {
        assertTrue(Robolectric.buildService(KeyboardService::class.java).create().get().onEvaluateInputViewShown())
    }

    @Test fun everyKeyWithMovingColours() {
        saved { putString("theme", "AURORA"); putBoolean("learn", true); putBoolean("sound", true) }
        everyKeyOnEveryPage()
    }

    @Test fun everyKeyOnEveryPage() {
        val service = Robolectric.buildService(KeyboardService::class.java).create().get()
        val field = EditText(Robolectric.buildActivity(Activity::class.java).setup().get()).apply { inputType = 0x20001 }
        val info = EditorInfo()
        val ic = field.onCreateInputConnection(info)
        service.onCreateInputMethodInterface().startInput(ic, info)
        val view = service.onCreateInputView()
        val group = android.widget.FrameLayout(field.context).apply { addView(view) }
        group.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.AT_MOST))
        group.layout(0, 0, group.measuredWidth, group.measuredHeight)
        service.onStartInputView(info, false)
        val bitmap = android.graphics.Bitmap.createBitmap(720, group.height, android.graphics.Bitmap.Config.ARGB_8888)
        val row = 108f
        val firstRow = view.height - 4.5f * row - 8
        // m a m a, counted from the bottom so a bar above the keys does not matter
        repeat(2) { touch(view, 576f, firstRow + 3 * row); touch(view, 72f, firstRow + 2 * row) }
        assertEquals("මම", field.text.toString())
        repeat(3) {
            for (r in 1..4) for (x in 20..700 step 24) {
                touch(view, x.toFloat(), firstRow + r * row)
                group.draw(android.graphics.Canvas(bitmap))
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
        // The bar: clipboard, settings, voice
        clickables(view).forEach { it.performClick(); shadowOf(Looper.getMainLooper()).idle() }
        group.draw(android.graphics.Canvas(bitmap))
    }
}
