package com.daeri.navi

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.daeri.navi.Store.breakStart
import com.daeri.navi.Store.dayStartHour
import com.daeri.navi.Store.detectPaused
import com.daeri.navi.Store.workStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 기사님: 출근 중간에 휴식 버튼 — 휴식 시간은 근무 시간에서 뺀다 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class BreakTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun texts(a: MainActivity) = all(a.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }

    @Test fun breakIsSubtracted() {
        val app = ctx
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "${app.packageName}/.CallReaderService")
        val now = System.currentTimeMillis()
        val ws = now - 3 * 3600_000L - 60_000L
        // 출근 시각과 지금이 같은 영업일이 되게 (시험을 몇 시에 돌려도) — 하루가 바뀌는 시각 = 출근한 시(時)
        val h = java.util.Calendar.getInstance().apply { timeInMillis = ws }.get(java.util.Calendar.HOUR_OF_DAY)
        app.dayStartHour = h
        app.workStart = ws
        app.detectPaused = false
        val ctl = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup(); val act = ctl.get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(texts(act).toString(), texts(act).any { it.startsWith("⏱ 근무 3시간") })
        // 휴식 시작
        all(act.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "☕ 휴식" }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(app.breakStart > 0)
        // 30분 쉰 것으로 하고 휴식 끝
        app.breakStart = System.currentTimeMillis() - 30 * 60_000L
        ctl.pause().resume(); shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(texts(act).toString(), texts(act).any { it.startsWith("☕ 휴식 중 · 30분째") })
        if (System.getenv("SCREENSHOTS") == "1") {
            val v = act.window.decorView; val w = 1233
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2600, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, 2600)
            val bmp = android.graphics.Bitmap.createBitmap(w, 2600, android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File("build/screens").apply { mkdirs() }.let { File(it, "home_break.png") }.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        all(act.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "▶ 휴식 끝" }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0L, app.breakStart)
        assertTrue(Store.breakMs(app, "s$ws") in 29 * 60_000L..31 * 60_000L)
        // 근무 = 3시간 1분 - 30분 = 2시간 31분쯤
        assertTrue(texts(act).toString(), texts(act).any { it.startsWith("⏱ 근무 2시간 3") })
        assertTrue(texts(act).any { it.startsWith("휴식 합계 30분") })
        // 출근한 날과 '오늘'이 달라도 (밤 12시를 넘겨 일함) 근무 시간이 이어진다
        app.dayStartHour = (h + 2) % 24
        ctl.pause().resume(); shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(texts(act).toString(), texts(act).any { it.startsWith("⏱ 근무 2시간 3") })
    }
}
