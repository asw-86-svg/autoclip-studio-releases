package com.daeri.navi

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.NumberPicker
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.util.Calendar

/** 기사님: 운행일지 '2026년 12월'을 누르면 원하는 년·월로 이동 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class LogMonthPickTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    @Test fun tapTitleMovesToPickedMonth() {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "log")).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val title = all(act.window.decorView).filterIsInstance<TextView>().first { it.text.endsWith("월 ▾") }
        title.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dlg = ShadowAlertDialog.getLatestAlertDialog()
        val pickers = all(dlg.window!!.decorView).filterIsInstance<NumberPicker>()
        assertEquals(2, pickers.size)
        pickers[0].value = pickers[0].displayedValues.indexOf("2025년"); pickers[1].value = 3
        if (System.getenv("SCREENSHOTS") == "1") {
            val v = dlg.window!!.decorView; val w = 1080
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            v.layout(0, 0, w, v.measuredHeight)
            val bmp = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp); c.drawColor(0xFF111111.toInt()); v.draw(c)
            File("build/screens").apply { mkdirs() }.let { File(it, "log_month_pick.png") }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val now = all(act.window.decorView).filterIsInstance<TextView>().first { it.text.endsWith("월 ▾") }.text.toString()
        assertEquals("2025년 3월 ▾", now)
    }
}
