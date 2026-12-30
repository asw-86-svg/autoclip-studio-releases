package com.daeri.navi

import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowAlertDialog

/** 기사님(12/30): 일지 수정에서 원천징수를 "입력하고 홈으로 나갔다 들어오면 0으로 됨" — 저장 전에 적던 내용이 사라지지 않게 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class KeepTypedTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun MainActivity.screen(): String = javaClass.getDeclaredField("screen").let { it.isAccessible = true; it.get(this).toString() }
    private fun MainActivity.go(s: String) {
        val enumCls = Class.forName("com.daeri.navi.MainActivity\$Screen")
        val v = enumCls.enumConstants.first { it.toString() == s }
        javaClass.getDeclaredMethod("go", enumCls).let { it.isAccessible = true; it.invoke(this, v) }
    }
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun texts(a: MainActivity) = all(a.window.decorView).filterIsInstance<TextView>()
    /** 이름표가 [label] 인 줄의 입력칸 */
    private fun field(a: MainActivity, label: String): EditText {
        val l = texts(a).last { it !is EditText && it.text.toString() == label }
        return all(l.parent as View).filterIsInstance<EditText>().first()
    }
    private fun press(a: MainActivity, s: String) { texts(a).last { it.text.toString() == s }.performClick(); idle() }
    private fun open(screen: String, trip: Long = -1L): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", screen).putExtra("trip", trip)).setup().also { idle() }
    /** 휴대폰 홈으로 나갔다가 다시 들어온다 */
    private fun home(c: ActivityController<MainActivity>) { c.pause().stop(); idle(); c.start().resume(); idle() }
    private fun trip(id: Long = 1L) = Store.trips(ctx).single { it.id == id }
    private val t0 = System.currentTimeMillis() - 3600_000L

    @Before fun setUp() {
        Http.fake = { throw java.io.IOException("시험에서는 인터넷을 안 쓴다") }
        with(Store) { ctx.dayStartHour = 0; ctx.commissionRate = 20; ctx.netApps = setOf("카카오대리") }
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = t0, origin = "본오동 가나식당", dest = "인계동 다라아파트", program = "로지", fare = 38_000, commission = 7_600, kind = "대리", pkg = "com.logi"))
    }
    @After fun tearDown() { Http.fake = null }

    private val typed = listOf("● 출발" to "본오동 마바사", "● 경유" to "내손동", "● 도착" to "세류동 자차카", "요금" to "40000", "경유비" to "1000", "팁" to "2000",
        "수수료" to "7000", "보험료" to "500", "톨비" to "900", "교통비" to "1500", "원천징수" to "1000")
    private fun type(a: MainActivity) {
        for ((l, v) in typed) field(a, l).setText(v)
        texts(a).filterIsInstance<EditText>().last().setText("대기 20분"); press(a, "탁송"); idle()
    }
    private fun check(a: MainActivity, why: String) {
        assertEquals(why, typed.map { it.second }, typed.map { field(a, it.first).text.toString() })
        assertEquals(why, "대기 20분", texts(a).filterIsInstance<EditText>().last().text.toString())
        // 정산: 수입 43,000 · 지출 10,900 · 순익 32,100
        assertTrue(why, texts(a).map { it.text.toString() }.containsAll(listOf("43,000", "10,900", "32,100")))
    }
    private fun saved() = trip().let { listOf(it.origin, it.via, it.dest, it.kind, it.memo, it.fare, it.commission, it.ride, it.tax, it.net) }
    private val want = listOf("본오동 마바사", "내손동", "세류동 자차카", "탁송", "대기 20분", 40_000, 7_000, 1_500, 1_000, 32_100)

    @Test fun taxStaysAfterGoingHome() {
        val c = open("edit", 1L); field(c.get(), "원천징수").setText("1000"); home(c)
        assertEquals("1000", field(c.get(), "원천징수").text.toString())
        assertEquals(0, trip().tax)              // 아직 저장은 안 됨
        press(c.get(), "저장"); assertEquals(1_000, trip().tax); assertEquals(29_400, trip().net)
    }

    @Test fun everyFieldStaysAfterGoingHome() {
        val c = open("edit", 1L); type(c.get()); home(c); home(c); check(c.get(), "홈에 나갔다 옴")
        // 앱 아이콘으로 다시 들어와도
        c.pause(); c.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)); c.resume(); idle(); check(c.get(), "앱 아이콘")
        press(c.get(), "저장"); assertEquals(want, saved())
    }

    /** 휴대폰이 뒤에서 앱을 꺼 버린 뒤 다시 들어와도 (화면을 처음부터 다시 만듦) */
    @Test fun everyFieldStaysWhenAppWasKilled() {
        val c = open("edit", 1L); type(c.get()); c.recreate(); idle(); check(c.get(), "앱이 꺼졌다 켜짐")
        press(c.get(), "저장"); assertEquals(want, saved())
    }

    /** 수수료를 손대지 않았으면 다시 만든 화면에서도 요금에 맞춰 자동 계산, 손댔으면 그대로 */
    @Test fun autoCommissionStillWorksAfterRestore() {
        val c = open("edit", 1L); field(c.get(), "팁").setText("1000"); c.recreate(); idle()
        field(c.get(), "요금").setText("50000"); assertEquals("10000", field(c.get(), "수수료").text.toString())
        field(c.get(), "수수료").setText("3000"); c.recreate(); idle()
        field(c.get(), "요금").setText("60000"); assertEquals("3000", field(c.get(), "수수료").text.toString())
    }

    /** 적는 중에 콜이 와서 말풍선을 눌러도: 콜 화면 → 뒤로 → 적던 그대로 */
    @Test fun fieldsStayAfterOpeningCallFromBubble() {
        val c = open("edit", 1L); type(c.get())
        Store.setCurrent(ctx, CallInfo("로지", "수원시 인계동 가나상가", "수원시 우만동 다라빌라", listOf("수원시 인계동 가나상가"), listOf("수원시 우만동 다라빌라"), "20,000", pkg = "com.logi"))
        fun bubble() { c.pause(); c.newIntent(Intent(ctx, MainActivity::class.java).putExtra("open", "call")); c.resume(); idle() }
        bubble(); assertEquals("CALL", c.get().screen()); bubble(); assertEquals("CALL", c.get().screen())
        c.recreate(); idle(); assertEquals("CALL", c.get().screen())
        c.get().onBackPressed(); idle(); assertEquals("EDIT", c.get().screen()); check(c.get(), "말풍선")
        press(c.get(), "저장"); assertEquals(want, saved()); assertTrue(c.get().screen() != "EDIT")
        // 적은 게 없으면 예전처럼 뒤로 = 홈
        val d = open("edit", 1L); d.pause(); d.newIntent(Intent(ctx, MainActivity::class.java).putExtra("open", "call")); d.resume(); idle()
        d.get().onBackPressed(); assertEquals("HOME", d.get().screen())
    }

    /** 저장하지 않고 뒤로 가면 한 번 묻는다. 고친 게 없으면 묻지 않는다 */
    @Test fun backAsksOnlyWhenSomethingWasTyped() {
        fun dialog() = ShadowAlertDialog.getLatestAlertDialog()?.takeIf { it.isShowing }
        val a = open("edit", 1L).get(); a.onBackPressed(); idle(); assertEquals(null, dialog()); assertTrue(a.screen() != "EDIT")
        val b = open("edit", 1L).get(); field(b, "원천징수").setText("1000"); field(b, "원천징수").setText(""); field(b, "팁").setText("0")
        b.onBackPressed(); idle(); assertEquals(null, dialog()); assertTrue(b.screen() != "EDIT")   // 고쳤다가 되돌린 것
        val c = open("edit", 1L).get(); field(c, "원천징수").setText("1000"); c.onBackPressed(); idle()
        assertEquals("EDIT", c.screen()); dialog()!!.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); idle()
        assertTrue(c.screen() != "EDIT"); assertEquals(0, trip().tax)
        val e = open("edit", 1L).get(); assertEquals("", field(e, "원천징수").text.toString())        // 버린 내용이 다시 나오지 않음
        field(e, "원천징수").setText("1000"); e.onBackPressed(); idle(); dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle()
        assertTrue(e.screen() != "EDIT"); assertEquals(1_000, trip().tax); assertEquals(1, Store.trips(ctx).size)
    }

    /** 수정 화면을 열어 둔 사이 운행 종료가 기록돼도 저장할 때 지우지 않는다 */
    @Test fun driveTimeRecordedMeanwhileIsKept() {
        val c = open("edit", 1L); field(c.get(), "원천징수").setText("1000"); c.pause().stop()
        Store.upsertTrip(ctx, trip().copy(startAt = t0 + 600_000L, endAt = t0 + 1800_000L)); c.start().resume(); idle()
        press(c.get(), "저장"); assertEquals(20, trip().driveMin); assertEquals(1_000, trip().tax)
    }

    @Test fun settingsAndPasteStay() {
        val c = open("settings"); val hint = "예) 경기 수원시 팔달구 효원로 241"
        fun et(a: MainActivity, h: String) = texts(a).filterIsInstance<EditText>().first { h in it.hint.toString() }
        fun month(a: MainActivity) = field(a, "월고정비 (원)")
        et(c.get(), hint).setText("수원시 가나로 1"); month(c.get()).setText("70000"); home(c)
        assertEquals("수원시 가나로 1", et(c.get(), hint).text.toString()); assertEquals("70000", month(c.get()).text.toString())
        c.recreate(); idle()
        assertEquals("수원시 가나로 1", et(c.get(), hint).text.toString()); assertEquals("70000", month(c.get()).text.toString())
        val p = open("settings"); p.get().go("PASTE"); et(p.get(), "출발:").setText("출발: 가나\n도착: 다라"); home(p)
        assertEquals("출발: 가나\n도착: 다라", et(p.get(), "출발:").text.toString()); p.recreate(); idle()
        assertEquals("출발: 가나\n도착: 다라", et(p.get(), "출발:").text.toString())
    }

    /** 새일지 등록도 같다. 아무것도 안 적었으면 앱이 다시 켜진 뒤에도 묻지 않고 나간다 */
    @Test fun newDiaryStaysToo() {
        val c = open("day"); press(c.get(), "+ 일지입력"); assertEquals("EDIT", c.get().screen())
        type(c.get()); home(c); check(c.get(), "새일지 홈"); c.recreate(); idle(); check(c.get(), "새일지 다시 켜짐")
        press(c.get(), "저장"); assertEquals(2, Store.trips(ctx).size)
        assertEquals(32_100, Store.trips(ctx).single { it.id != 1L }.net); assertEquals(7_600, trip().commission)
        press(c.get(), "+ 일지입력"); assertEquals("", field(c.get(), "● 출발").text.toString())     // 다음 새일지는 빈칸부터
        Thread.sleep(5); c.recreate(); idle(); c.get().onBackPressed(); idle()
        assertTrue("빈 새일지인데 물어봄", ShadowAlertDialog.getLatestAlertDialog()?.isShowing != true); assertEquals("DAY", c.get().screen())
    }

    /** 다른 기록을 열면 앞에서 적던 내용이 섞이지 않는다 */
    @Test fun typedValuesDoNotLeakIntoOtherTrip() {
        Store.upsertTrip(ctx, Store.Trip(id = 2L, time = t0 - 1000, origin = "매탄동", dest = "우만동", program = "카카오대리", fare = 20_000, kind = "대리"))
        val c = open("edit", 1L); type(c.get())
        c.pause(); c.newIntent(Intent(ctx, MainActivity::class.java).putExtra("open", "edit").putExtra("trip", 2L)); c.resume(); idle()
        assertEquals("20000", field(c.get(), "요금").text.toString()); assertEquals("", field(c.get(), "원천징수").text.toString()); assertEquals("매탄동", field(c.get(), "● 출발").text.toString())
        press(c.get(), "저장"); assertEquals(20_000, trip(2L).net); assertEquals(30_400, trip().net)
    }

    /** 설정: 적던 칸만 남고, 그 사이 저장값이 바뀐 다른 칸은 새 값 */
    @Test fun settingsKeepsOnlyEditedFields() {
        val c = open("settings"); field(c.get(), "월고정비 (원)").setText("70000")
        with(Store) { ctx.dayFixed = 5_000 }; home(c)
        assertEquals("70000", field(c.get(), "월고정비 (원)").text.toString()); assertEquals("5000", field(c.get(), "일고정비 (원)").text.toString())
        press(c.get(), "고정비 저장"); with(Store) { assertEquals(70_000, ctx.monthFixed); assertEquals(5_000, ctx.dayFixed) }
    }

    /** 펼친 화면 그림: 홈에 나갔다 온 뒤의 일지 수정, 저장하지 않고 뒤로 갈 때의 창 */
    @Test @org.robolectric.annotation.Config(qualifiers = "w705dp-h820dp-xxhdpi") fun pictures() {
        val w = 2115; val h = 2460
        fun lay(v: View, ww: Int, hh: Int, exact: Boolean) = repeat(2) {
            v.measure(View.MeasureSpec.makeMeasureSpec(ww, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, if (exact) View.MeasureSpec.EXACTLY else View.MeasureSpec.AT_MOST)); v.layout(0, 0, ww, v.measuredHeight); idle()
        }
        val c = open("edit", 1L); val v = c.get().window.decorView; lay(v, w, h, true)
        val sv = all(v).filterIsInstance<android.widget.ScrollView>().first(); val y = sv.getChildAt(0).height - sv.height; assertTrue(y > 0); sv.scrollTo(0, y); field(c.get(), "원천징수").setText("1000"); home(c); lay(v, w, h, true)
        assertEquals("보던 자리도 그대로", y, sv.scrollY)
        c.get().onBackPressed(); idle(); val d = ShadowAlertDialog.getLatestAlertDialog()!!.window!!.decorView; lay(d, 1240, h, false)
        for (b in all(d).filterIsInstance<android.widget.Button>().filter { it.visibility == View.VISIBLE }) assertTrue("단추 글자가 잘림: ${b.text}", b.width > 0 && b.layout.lineCount == 1)
        if (System.getenv("SCREENSHOTS") != "1") return
        fun save(name: String, pop: Boolean) {
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); val g = android.graphics.Canvas(bmp); v.draw(g)
            if (pop) { g.drawColor(0x99000000.toInt()); g.translate((w - d.width) / 2f, (h - d.height) / 2f); d.draw(g) }
            java.io.File("build/screens").apply { mkdirs() }.let { java.io.File(it, "$name.png") }.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        save("keep_typed", false); save("keep_typed_back", true)
    }
}
