package com.daeri.navi

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Calendar

/** 로지 안내(12/31): 원천징수율 3.3% → 2.2%, 2027년 1월 1일부터 '지급하는' 금액 (운행일 아님) */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TaxRateTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, mi: Int = 0) = Calendar.getInstance().apply { set(y, m - 1, d, h, mi, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private fun line(a: MainActivity): List<View> {
        val l = all(a.window.decorView).filterIsInstance<TextView>().last { it.text.toString() == "원천징수" }
        return all(l.parent as View).filter { (it is Button || it is EditText) && it.visibility == View.VISIBLE }
    }
    private fun rates(a: MainActivity) = line(a).filterIsInstance<Button>().map { it.text.toString() }
    private fun tax(a: MainActivity) = line(a).filterIsInstance<EditText>().single().text.toString()
    private fun tap(a: MainActivity, s: String) { line(a).filterIsInstance<Button>().single { it.text.toString() == s }.performClick(); idle() }
    private fun save(a: MainActivity) { all(a.window.decorView).filterIsInstance<Button>().last { it.text.toString() == "저장" }.performClick(); idle() }
    private fun ctl(time: Long, tax: Int = 0) = run {
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = time, origin = "본오동 가나식당", dest = "인계동 다라아파트", program = "로지", fare = 38_000, viaFee = 2_000, commission = 7_600, tax = tax, kind = "대리"))
        Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "edit").putExtra("trip", 1L)).setup().also { idle() }
    }
    private fun trip() = Store.trips(ctx).single { it.id == 1L }
    @Before fun setUp() { Http.fake = { throw java.io.IOException("시험에서는 인터넷을 안 쓴다") }; with(Store) { ctx.dayStartHour = 7; ctx.commissionRate = 20 } }
    @After fun tearDown() { Http.fake = null }

    @Test fun rateFollowsPaymentRule() {
        assertEquals(listOf("3.3%", "0원"), rates(ctl(at(2026, 11, 30, 23, 59)).get()))
        // 12월 운행은 언제 받았는지에 따라 다르므로 둘 다
        assertEquals(listOf("3.3%", "2.2%", "0원"), rates(ctl(at(2026, 12, 1, 0, 0)).get()))
        assertEquals(listOf("3.3%", "2.2%", "0원"), rates(ctl(at(2026, 12, 31, 23, 59)).get()))
        // 하루가 바뀌는 시각(07시) 전이라 12/31 일지에 들어가도, 1월 1일에 한 운행은 2.2%
        assertEquals(listOf("2.2%", "0원"), rates(ctl(at(2027, 1, 1, 0, 0)).get()))
        assertEquals(listOf("2.2%", "0원"), rates(ctl(at(2028, 5, 3)).get()))
    }

    @Test fun amountsAreRight() {
        // (38,000 + 2,000 − 7,600) = 32,400 → 3.3% 1,069 · 2.2% 713
        val a = ctl(at(2026, 12, 31)).get(); tap(a, "3.3%"); assertEquals("1069", tax(a)); tap(a, "2.2%"); assertEquals("713", tax(a)); save(a)
        assertEquals(713, trip().tax); assertEquals(40_000 - 7_600 - 713, trip().net)
        val b = ctl(at(2027, 1, 2)).get(); tap(b, "2.2%"); assertEquals("713", tax(b)); tap(b, "0원"); assertEquals("0", tax(b))
    }

    /** 이미 넣은 세금은 열어 보거나 저장해도 바뀌지 않는다 */
    @Test fun savedTaxIsNeverRecalculated() {
        for (t in listOf(at(2026, 10, 5), at(2026, 12, 20), at(2027, 1, 5))) { val a = ctl(t, tax = 1_069).get(); assertEquals("1069", tax(a)); save(a); assertEquals(1_069, trip().tax) }
    }

    /** 날짜를 바꾸면 단추도 바로 바뀌고, 앱을 나갔다 와도 그대로 */
    @Test fun changingDateChangesButtons() {
        val c = ctl(at(2026, 11, 20)); val a = c.get(); val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date(at(2026, 11, 20)))
        all(a.window.decorView).filterIsInstance<Button>().single { it.text.toString() == day }.performClick(); idle()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog() as DatePickerDialog
        d.updateDate(2027, 0, 3); d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle()
        assertEquals(listOf("2.2%", "0원"), rates(a)); c.recreate(); idle(); assertEquals(listOf("2.2%", "0원"), rates(c.get()))
    }

    /** I-Driver 콜 카드의 "원천징수 3.3% 차감" 이 1월부터 2.2% 로 바뀌어도 콜은 똑같이 읽힌다 */
    @Test fun callCardWithNewRateReadsTheSame() {
        fun card(r: String) = CallParser.parse(listOf("배차 하시겠습니까?", "출발", "SK)T)후불)탁)30일9시/용인.금어로276", "도착", "●[교통비포함]천안.3공단1로96☆",
            "요금", "55,000", "기타", "원천징수 $r 차감", "고객님과의 직선 거리는 15.2KM 입니다.", "제한시간", "2초", "배 차", "취 소"), "I-Driver", allowFreeText = false)!!
        val o = card("3.3%"); val n = card("2.2%")
        assertEquals(listOf(o.originQueries, o.destQueries, o.fare, o.isTakson, o.accepted), listOf(n.originQueries, n.destQueries, n.fare, n.isTakson, n.accepted)); assertEquals("55,000", n.fare)
    }

    /** 로지의 세율 변경 안내문은 콜이 아니다 */
    @Test fun noticeIsNotACall() {
        assertNull(CallParser.parse(listOf("닫기", "[읽은시각: 12/31 15:25]", "[원천징수] 원천징수세율 변경 안내 (3.3% → 2.2%) (2027년 1월 1일부터 적용)", "안녕하세요. 로지소프트입니다.",
            "소득세법 개정(소득세법 제129조 제1항 제3호)에 따라 원천징수세율이 아래와 같이 변경됩니다.", "※ 프로그램 원천징수 변경 내용", "- 적용 기준 : 2027년 1월 1일 이후 지급하는 금액부터",
            "- 변경 전 : 3.3% (소득세 3% + 지방소득세 0.3%)", "- 변경 후 : 2.2% (소득세 2% + 지방소득세 0.2%)", "※ 운행일이 아닌 지급일 기준입니다."), "로지", allowFreeText = false))
    }

    private fun draw(a: MainActivity, name: String, w: Int, h: Int) {
        val v = a.window.decorView
        repeat(2) {
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
            all(v).filterIsInstance<android.widget.ScrollView>().forEach { it.scrollTo(0, it.getChildAt(0).height) }; idle()
        }
        val x = IntArray(2)
        for (b in line(a).filterIsInstance<TextView>()) { b.getLocationInWindow(x); assertTrue("$name ${b.text} 칸 밖", x[0] >= 0 && x[0] + b.width <= w); assertTrue("$name ${b.text} 두 줄", b.layout.lineCount == 1)
            assertTrue("$name ${b.text} 잘림", b.layout.getLineWidth(0) <= b.width - b.paddingLeft - b.paddingRight + 1) }
        assertEquals("높이가 다름", 1, line(a).map { it.height }.toSet().size)
        if (System.getenv("SCREENSHOTS") != "1") return
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(bmp))
        java.io.File("build/screens").apply { mkdirs() }.let { java.io.File(it, "$name.png") }.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun pics(n: String, w: Int, h: Int) {
        val a = ctl(at(2026, 12, 31)).get(); line(a).filterIsInstance<EditText>().single().setText("10690"); draw(a, "tax_dec_$n", w, h); tap(a, "3.3%"); draw(a, "tax_dec_$n", w, h)
        val b = ctl(at(2027, 1, 2)).get(); tap(b, "2.2%"); draw(b, "tax_jan_$n", w, h)
    }
    @Test @Config(qualifiers = "w705dp-h820dp-xxhdpi") fun picturesUnfolded() = pics("in", 2115, 2460)
    @Test @Config(qualifiers = "w369dp-h821dp-420dpi") fun picturesFolded() = pics("out", 968, 2155)
    @Test @Config(qualifiers = "w320dp-h860dp-xxhdpi") fun picturesNarrow() = pics("narrow", 960, 2580)
}
