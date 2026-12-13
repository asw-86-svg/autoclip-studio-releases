package com.daeri.navi

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 출발지 도착지 정보를 보는 중에 새 콜이 수집돼도 화면이 저절로 바뀌지 않는다 (기사님 요청) */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PinnedCallTest {
    private fun texts(v: View, out: StringBuilder = StringBuilder()): String {
        if (v is TextView) out.append(v.text.toString().replace("\u2060", "")).append('\n')
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out.toString()
    }

    @Test fun newCallDoesNotReplaceShownCall() {
        val ctx = RuntimeEnvironment.getApplication()
        fun call(o: String, d: String, fare: String) = CallInfo("카카오T 대리", o, d, listOf(o), listOf(d), fare, pkg = "com.kakao.driver")
        Store.setCurrent(ctx, call("인계동 코지", "경기 오산시 내삼미로 142", "23,200"))
        val ctl = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "call")).setup()
        assertTrue(texts(ctl.get().window.decorView).contains("내삼미로"))
        // 보는 중에 새 콜 수집 → 대리 앱 갔다가 돌아와도(다시 그리기) 보던 콜 그대로, 위에 새 콜 알림만
        Store.setCurrent(ctx, call("율전동 국수파동", "경기 수원시 영통구 매영로 366", "18,000"))
        ctl.pause().resume()
        val t = texts(ctl.get().window.decorView)
        assertTrue(t, t.contains("내삼미로"))
        assertTrue(t, t.contains("🔔 새 콜"))
        if (System.getenv("SCREENSHOTS") == "1") {
            val root = ctl.get().window.decorView
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1080, 1200)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1080, 1200)
            val bmp = android.graphics.Bitmap.createBitmap(1080, 1200, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bmp))
            java.io.File(System.getProperty("user.dir"), "build/screens").apply { mkdirs() }.let { d ->
                java.io.File(d, "pinned_call.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        // 말풍선으로 열면 새 콜
        ctl.newIntent(Intent(ctx, MainActivity::class.java).putExtra("open", "call"))
        ctl.pause().resume()
        val t2 = texts(ctl.get().window.decorView)
        assertTrue(t2, t2.contains("매영로"))
        assertFalse(t2, t2.contains("🔔 새 콜"))
    }
}
