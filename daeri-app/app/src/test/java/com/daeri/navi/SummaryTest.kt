package com.daeri.navi

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.Calendar

/**
 * 기사님: "탁송 순익이랑 대리 순익 합하면 430얼마인데 순익 385만은 어떻게 계산되는거니?" (12월 화면 숫자 그대로)
 * 기사님: "이 밑에 있는 상세는 상세보기로 해서 넣어주면 어때? 지금은 너무 조잡해"
 * → 화면 아래에는 수입·지출·순익만, [상세보기]를 누르면 수입에서 순익까지 영수증처럼 한 줄씩
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SummaryTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun w(n: Int) = String.format(java.util.Locale.KOREA, "%,d", n)
    private fun num(s: String) = s.replace(",", "").trim().toInt()
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    /** 이번 달 1~24일에 탁송 21콜·대리 114콜, 고정비는 기사님 12월 것과 같게 */
    private fun seedMonth() {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 60_000; ctx.dayFixed = 6_000 }
        Store.setBikeFee(ctx, "카카오T", 8_900); Store.setBikeFee(ctx, "일레클", 7_900)
        val cal = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0) }
        fun at(k: Int) = cal.timeInMillis + (k % 24) * 86_400_000L + (k / 24) * 3_600_000L
        val ym = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.KOREA).format(cal.time)
        Store.addTransit(ctx, "$ym-03", 306_855, "버스")
        for (k in 0 until 21) Store.upsertTrip(ctx, Store.Trip(id = 1000L + k, time = at(k), origin = "출발 $k", dest = "도착 $k", program = "로지", kind = "탁송",
            fare = if (k == 0) 155_000 else 60_000, commission = if (k == 0) 27_610 else 12_000, transport = if (k == 0) 10_000 else 5_000, tax = if (k == 0) 12_736 else 0))
        for (k in 0 until 114) Store.upsertTrip(ctx, Store.Trip(id = 5000L + k, time = at(21 + k), origin = "출발 $k", dest = "도착 $k", program = "카카오대리", kind = "대리",
            fare = when (k) { 0 -> 62_300; 1 -> 27_900; 100 -> 32_100; else -> 30_000 }, commission = if (k == 0) 31_990 else 0,
            startAt = if (k in 1..92) at(21 + k) else 0, endAt = if (k in 1..92) at(21 + k) + (if (k <= 81) 32 else 31) * 60_000L else 0))
    }

    private var last: MainActivity? = null
    private fun open(screen: String, name: String, w: Int, h: Int): List<TextView> {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", screen)).setup().get()
        last = act
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val v = act.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        if (System.getenv("SCREENSHOTS") == "1") {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
            File("build/screens").apply { mkdirs() }.let { File(it, "$name.png") }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return all(v).filterIsInstance<TextView>()
    }

    /** [상세보기]를 눌러 창을 띄우고, 휴대폰에서 보이는 모습(어두워진 화면 위 가운데)으로 그림도 남긴다 */
    private fun detail(act: MainActivity, name: String? = null, w: Int = 968, h: Int = 2155): android.app.Dialog {
        val more = all(act.window.decorView).filterIsInstance<TextView>().last { it.text.toString() == "상세보기 ›" }
        var v: View = more
        while (!v.hasOnClickListeners()) v = v.parent as View
        v.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(dlg.isShowing)
        val dv = dlg.window!!.decorView
        val dw = if (act.resources.configuration.screenWidthDp > 600) (540 * act.resources.displayMetrics.density).toInt() else w
        val room = h - (72 * act.resources.displayMetrics.density).toInt()   // 위 상태 표시줄·아래 버튼 자리를 뺀 높이
        dv.measure(View.MeasureSpec.makeMeasureSpec(dw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(room, View.MeasureSpec.AT_MOST))
        dv.layout(0, 0, dw, dv.measuredHeight)
        if (name != null && System.getenv("SCREENSHOTS") == "1") {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
            act.window.decorView.draw(c); c.drawColor(0x99000000.toInt())
            c.translate((w - dw) / 2f, (h - dv.measuredHeight) / 2f); dv.draw(c)
            File("build/screens").apply { mkdirs() }.let { File(it, "$name.png") }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return dlg
    }
    private fun dtexts(d: android.app.Dialog) = all(d.window!!.decorView).filterIsInstance<TextView>()
    /** 상세보기의 한 줄: 이름 → 금액 */
    private fun rows(d: android.app.Dialog): List<Pair<String, String>> = all(d.window!!.decorView).filterIsInstance<ViewGroup>()
        .filter { it.childCount == 2 && it.getChildAt(0) is TextView && it.getChildAt(1) is TextView && it.getChildAt(1).background == null }
        .map { (it.getChildAt(0) as TextView).text.toString() to (it.getChildAt(1) as TextView).text.toString() }
    /** 글자가 잘리거나 두 줄로 넘치거나 화면 밖으로 나가지 않았는지 */
    private fun fits(name: String, tv: List<TextView>, w: Int) = tv.filter { it.text.isNotBlank() }.forEach { t ->
        val x = IntArray(2).also { t.getLocationInWindow(it) }[0]
        assertEquals("$name 두 줄로 넘침: ${t.text}", 1, t.layout.lineCount)
        assertEquals("$name 말줄임: ${t.text}", 0, t.layout.getEllipsisCount(0))
        assertTrue("$name 칸 밖: ${t.text}", t.layout.getLineWidth(0) <= t.width - t.paddingLeft - t.paddingRight + 1)
        assertTrue("$name 화면 밖: ${t.text}", x >= 0 && x + t.width <= w)
        assertTrue("$name 글씨가 너무 작음: ${t.text}", t.textSize / ctx.resources.displayMetrics.density >= 9f)
    }

    /** [oneView] = 상세보기가 스크롤 없이 한눈에 다 보여야 하는 화면 (폴드 겉·안쪽) */
    private fun checkMonth(name: String, w: Int, h: Int, oneView: Boolean = false) {
        seedMonth()
        val tv = open("log", name, w, h)
        val act = last!!
        // 일고정비는 일을 하든 안 하든 말일까지 (기사님: "말일까지 했으면 좋겠는데")
        val n = Calendar.getInstance().getActualMaximum(Calendar.DAY_OF_MONTH)
        val fix = 306_855 + 76_800 + 6_000 * n
        // 화면 아래: 수입·지출·순익만 (자잘한 글은 하나도 없음)
        val foot = tv.dropWhile { !it.text.endsWith("월 합계") }
        assertEquals(listOf("135콜", "상세보기 ›", "수입", "4,807,300", "지출", w(422_336 + fix), "순익", w(4_384_964 - fix)), foot.drop(1).map { it.text.toString() })
        fits(name, foot, w)
        // 상세보기
        val d = detail(act, "${name}_detail", w, h); val dt = dtexts(d); val t = dt.map { it.text.toString() }
        for (s in listOf("135콜", "매출", "콜 순익", "🚚 탁송 21콜", "1,355,000", "964,654", "🚗 대리 114콜", "3,452,300", "3,420,310")) assertTrue("$s 없음: $t", s in t)
        assertEquals(listOf("수입" to "4,807,300", "톨비" to "-110,000", "수수료" to "-299,600", "원천징수" to "-12,736", "콜 순익" to "4,384,964",
            "일고정비 6,000×${n}일" to w(-6_000 * n), "월고정비" to "-60,000", "카카오T 구독료" to "-8,900", "일레클 구독료" to "-7,900", "교통비" to "-306,855", "순익" to w(4_384_964 - fix),
            "⏱ 실제 운행 (92콜)" to "48시간 53분", "⏱ 시간당" to "56,418원"), rows(d))
        fits("$name 상세", dt, w)
        val dv = d.window!!.decorView
        all(dv).filterIsInstance<android.widget.ScrollView>().single().let { if (oneView) assertTrue("$name 상세가 한눈에 안 들어옴: ${it.getChildAt(0).height} > ${it.height}", it.getChildAt(0).height <= it.height) }
        val x = IntArray(2)
        // 표의 숫자끼리 붙지 않게, 스크롤 막대가 숫자를 가리지 않게
        fun left(s: String) = dt.first { it.text.toString() == s }.let { it.getLocationInWindow(x); x[0] }
        assertTrue("$name 표 숫자가 붙음", left("3,420,310") - (left("3,452,300") + dt.first { it.text.toString() == "3,452,300" }.width) >= 6 * act.resources.displayMetrics.density)
        all(dv).filterIsInstance<android.widget.ScrollView>().single().let { assertTrue(it.paddingRight >= it.verticalScrollbarWidth) }
        dt.last { it.text.toString() == "닫기" }.let { b -> b.getLocationInWindow(x); assertTrue("$name [닫기]가 화면 밖: ${x[1] + b.height} > ${dv.height}", b.height > 0 && x[1] + b.height <= dv.height) }
        dt.last { it.text.toString() == "닫기" }.performClick()
        org.junit.Assert.assertFalse("닫기", d.isShowing)
    }

    /** 휴대폰 글씨를 크게(1.3배) 써도 숫자가 안 잘린다 — 기사님 폰은 굵은 글꼴이라 기본보다 넓게 나온다 */
    private fun bigFont() = RuntimeEnvironment.setFontScale(1.3f)
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun monthCoverBigFont() { bigFont(); checkMonth("sum_cover_big", 968, 2155) }
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun monthInnerBigFont() { bigFont(); checkMonth("sum_inner_big", 1856, 1940) }
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun monthSmallBigFont() { bigFont(); checkMonth("sum_320_big", 640, 1280) }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun sixRowsCoverBigFont() { bigFont(); checkSixRows("sum_six_cover_big", 968, 2155) }
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun sixRowsSmallBigFont() { bigFont(); checkSixRows("sum_six_320_big", 640, 1280) }

    /** 폴드 겉화면 (968px, 기사님 화면) */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun monthCover() = checkMonth("sum_cover", 968, 2155, oneView = true)
    /** 폴드 안쪽 화면 (탁송·대리 한 줄에 나란히) */
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun monthInner() = checkMonth("sum_inner", 1856, 1940, oneView = true)
    /** 나란히 놓기엔 조금 좁은 화면, 아주 작은 폰 */
    @Config(qualifiers = "w560dp-h800dp-xhdpi") @Test fun monthNarrowTablet() = checkMonth("sum_560", 1120, 1600)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun monthSmall() = checkMonth("sum_320", 640, 1280)

    /** 합계 칸이 길어져도(6줄인 달 = 2027년 1월) 달력 칸의 "N콜"·금액이 잘리지 않는다 */
    private fun checkSixRows(name: String, w: Int, h: Int, fits: Boolean = false) {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 60_000; ctx.dayFixed = 6_000 }
        val cal = Calendar.getInstance().apply { set(2027, 0, 1, 1, 0, 0) }
        Store.addTransit(ctx, "2027-01-03", 306_855, "버스")
        for (k in 0 until 93) {
            val t = cal.timeInMillis + (k % 31) * 86_400_000L + (k / 31) * 3_600_000L
            Store.upsertTrip(ctx, Store.Trip(id = 1000L + k, time = t, origin = "출발 $k", dest = "도착 $k", program = if (k % 4 == 0) "로지" else "카카오대리", kind = if (k % 4 == 0) "탁송" else "대리",
                fare = 45_000, commission = if (k % 4 == 0) 9_000 else 0, transport = if (k % 4 == 0) 5_000 else 0, startAt = t, endAt = t + 1_800_000L))
        }
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "log")).setup().get()
        val v = act.window.decorView
        fun lay() = repeat(2) {
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        lay()
        val now = Calendar.getInstance()
        val diff = (2027 - now.get(Calendar.YEAR)) * 12 - now.get(Calendar.MONTH)
        repeat(kotlin.math.abs(diff)) { all(v).filterIsInstance<TextView>().last { it.text.toString() == (if (diff > 0) "›" else "‹") }.performClick(); lay() }
        lay()
        if (System.getenv("SCREENSHOTS") == "1") {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
            File("build/screens").apply { mkdirs() }.let { File(it, "$name.png") }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // 폴드 겉·안쪽 화면에서는 스크롤 없이 한 화면에 다 들어온다
        if (fits) all(v).filterIsInstance<android.widget.ScrollView>().first().let { assertTrue("$name 넘침: ${it.getChildAt(0).height} > ${it.height}", it.getChildAt(0).height <= it.height) }
        val cells = all(v).filterIsInstance<TextView>().filter { it.text.toString() == "3콜" }.map { it.parent as ViewGroup }
        assertEquals(31, cells.size)
        // 공휴일(1일 신정)은 날짜 옆에 이름이 하나 더 있다
        for (c in cells) for (k in 0 until 3) for (t in all(c.getChildAt(k)).filterIsInstance<TextView>().also { assertEquals(if (k == 0 && Holidays.name(ctx, "2027-01-%02d".format(dateOf(c).toInt())) != null) 2 else 1, it.size) }) {
            val row = c.getChildAt(k)
            assertTrue("$name '${t.text}' 잘림: 칸 ${c.height} 줄 ${row.top}~${row.bottom} 글자칸 ${t.height} 글자 ${t.layout.height}",
                row.bottom <= c.height && (t === row || t.bottom <= (t.parent as View).height) && t.layout.height <= t.height && t.layout.lineCount == 1)
            // 칸이 넉넉하면 금액 글씨를 줄이지 않는다 (원래 11sp 그대로)
            if (k == 2) {
                val sp = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 11f, t.resources.displayMetrics)
                val natural = android.graphics.Paint(t.paint).apply { textSize = sp }.measureText(t.text.toString())
                if (natural < c.width * 0.95f) assertEquals("$name '${t.text}' 글씨가 괜히 작아짐", sp, t.textSize, 0.6f)
            }
        }
    }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun sixRowsCover() = checkSixRows("sum_six_cover", 968, 2155, fits = true)
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun sixRowsInner() = checkSixRows("sum_six_inner", 1856, 1940, fits = true)
    @Config(qualifiers = "w360dp-h700dp-xxhdpi") @Test fun sixRowsA() = checkSixRows("sum_six_a", 1080, 2100)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun sixRowsSmall() = checkSixRows("sum_six_320", 640, 1280)

    /** 하루 화면도 같은 방식 / 고정비가 없으면 '콜 순익' 중간 줄도 없음 / 기록도 고정비도 없으면 상세보기도 없음 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun dayAndNoFixed() {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 0; ctx.dayFixed = 0 }
        assertTrue(open("day", "sum_day_empty", 968, 2155).none { it.text.toString() == "상세보기 ›" })
        with(Store) { ctx.dayFixed = 6_000 }
        val now = System.currentTimeMillis()
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = now, origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 30_000, commission = 1_000, startAt = now - 2_400_000L, endAt = now))
        val day = open("day", "sum_day", 968, 2155)
        assertTrue("23,000" in day.map { it.text.toString() })
        detail(last!!, "sum_day_detail").let { d ->
            assertEquals(listOf("수입" to "30,000", "수수료" to "-1,000", "콜 순익" to "29,000", "일고정비" to "-6,000", "순익" to "23,000", "⏱ 실제 운행 (1콜)" to "40분", "⏱ 시간당" to "43,500원"), rows(d))
            fits("하루 상세", dtexts(d), 968)
            assertTrue("탁송이 없으면 탁송 줄도 없음", dtexts(d).none { "탁송" in it.text })
        }
        with(Store) { ctx.dayFixed = 0 }
        open("day", "sum_day_nofix", 968, 2155)
        assertEquals(listOf("수입" to "30,000", "수수료" to "-1,000", "순익" to "29,000"), rows(detail(last!!)).take(3))
    }

    /** 퇴근 리포트도 같은 창을 쓴다: [계속 운행]은 닫기만, [퇴근]을 눌러야 퇴근 상태가 된다 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun clockOutReport() {
        with(Store) { ctx.dayStartHour = 0; ctx.dayFixed = 6_000; ctx.detectPaused = false }
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = System.currentTimeMillis(), origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 30_000))
        open("home", "sum_clockout_home", 968, 2155)
        val act = last!!; val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date())
        fun report() = act.javaClass.getDeclaredMethod("showReport", String::class.java).apply { isAccessible = true }.invoke(act, today)
            .let { shadowOf(android.os.Looper.getMainLooper()).idle(); org.robolectric.shadows.ShadowDialog.getLatestDialog() }
        fun press(d: android.app.Dialog, s: String) { dtexts(d).last { it.text.toString() == s }.performClick(); shadowOf(android.os.Looper.getMainLooper()).idle() }
        report().let { d ->
            assertTrue(d.isShowing)
            assertTrue("좁은 화면에서도 끝까지 보이게 스크롤", all(d.window!!.decorView).any { it is android.widget.ScrollView })
            assertTrue(dtexts(d).toString(), dtexts(d).any { "30,000" in it.text })
            press(d, "계속 운행"); org.junit.Assert.assertFalse(d.isShowing)
        }
        with(Store) { org.junit.Assert.assertFalse("계속 운행인데 꺼짐", ctx.detectPaused) }
        report().let { d -> press(d, "퇴근"); org.junit.Assert.assertFalse(d.isShowing) }
        with(Store) { assertTrue("퇴근인데 안 꺼짐", ctx.detectPaused) }
    }

    // ---- 기사님: "고정비는 일을 하든 안하든 빼야되" ----
    /** 지난달(다 지나간 달) 1·2·6일만 일함 */
    private fun seedRest(): Calendar {
        with(Store) { ctx.dayStartHour = 7; ctx.monthFixed = 60_000; ctx.dayFixed = 6_000 }
        Store.setBikeFee(ctx, "카카오T", 8_900); Store.setBikeFee(ctx, "일레클", 7_900)
        val prev = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, -1); set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0) }
        for ((i, d) in listOf(1, 1, 2, 6).withIndex()) Store.upsertTrip(ctx, Store.Trip(id = 10L + i, time = prev.timeInMillis + (d - 1) * 86_400_000L + i * 60_000L, origin = "출발 $i", dest = "도착 $i", program = "카카오대리", kind = "대리", fare = 50_000))
        Store.addTransit(ctx, java.text.SimpleDateFormat("yyyy-MM-04", java.util.Locale.KOREA).format(prev.time), 3_000, "버스")
        return prev
    }
    private fun openLog(list: Boolean = false) = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "log").putExtra("list", list)).setup().get()
        .also { shadowOf(android.os.Looper.getMainLooper()).idle() }
    private fun texts(a: MainActivity) = all(a.window.decorView).filterIsInstance<TextView>()
    private fun click(a: MainActivity, s: String) { texts(a).last { it.text.toString() == s }.performClick(); shadowOf(android.os.Looper.getMainLooper()).idle() }
    /** 달력 칸의 날짜 (공휴일 칸은 날짜 옆에 이름이 붙어 있다) */
    private fun dateOf(c: View) = all(c).filterIsInstance<TextView>().first().text.toString()
    /** 달력 칸: 날짜 → 금액 글자 (빈칸은 "") */
    private fun cells(a: MainActivity): Map<Int, String> = all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount >= 3 && it.getChildAt(2) is FitRow }
        .associate { dateOf(it).toInt() to ((it.getChildAt(2) as ViewGroup).getChildAt(0) as TextView).text.toString().trim() }
    /** 합계 칸의 큰 글씨 순익 */
    private fun monthNet(a: MainActivity): Int = texts(a).last { it.text.toString() == "순익" }.let { num(all((it.parent as ViewGroup).getChildAt(1)).filterIsInstance<TextView>().single().text.toString()) }

    @Test fun restDaysPayFixedCost() {
        val prev = seedRest(); val days = prev.getActualMaximum(Calendar.DAY_OF_MONTH)
        val a = openLog(); click(a, "‹")
        val c = cells(a)
        assertEquals(days, c.size)
        val one = dayShare(76_800, 3, days)
        assertEquals("일한 날", w(100_000 - 6_000 - one), c[1])
        assertEquals("쉰 날도 일고정비 + 월고정비 하루 몫", w(-6_000 - one), c[3])
        assertEquals("쉰 날 교통비도", w(-6_000 - one - 3_000), c[4])
        assertEquals("말일은 반올림 차이까지", w(-6_000 - dayShare(76_800, days, days)), c[days])
        // 쉰 날 금액도 일한 날과 같은 높이에
        all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount >= 3 && it.getChildAt(2) is FitRow }.let { l ->
            fun y(d: String) = l.first { dateOf(it) == d }.getChildAt(2).top
            assertEquals(y("1"), y("3"))
        }
        // 칸을 다 더하면 월 순익과 1원도 안 틀린다
        assertEquals(200_000 - 76_800 - 6_000 * days - 3_000, monthNet(a))
        assertEquals(monthNet(a), c.values.sumOf { num(it) })
        assertEquals(listOf("수입" to "200,000", "콜 순익" to "200,000", "일고정비 6,000×${days}일" to w(-6_000 * days), "월고정비" to "-60,000",
            "카카오T 구독료" to "-8,900", "일레클 구독료" to "-7,900", "교통비" to "-3,000", "순익" to w(monthNet(a))), detail(a).let { d -> rows(d).also { d.dismiss() } })
        // 쉰 날을 눌러 들어가도 같은 금액
        all(a.window.decorView).filterIsInstance<ViewGroup>().first { it.childCount >= 3 && it.getChildAt(2) is FitRow && dateOf(it) == "3" }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(-6_000 - one, monthNet(a))
        assertEquals(listOf("수입" to "0", "일고정비" to "-6,000", "월고정비·자전거 하루몫" to w(-one), "순익" to w(-6_000 - one)), rows(detail(a)))
    }

    /** 목록 보기도 쉰 날까지 나오고, 다 더하면 월 순익 */
    @Test fun restDaysInList() {
        val prev = seedRest(); val days = prev.getActualMaximum(Calendar.DAY_OF_MONTH)
        val a = openLog(list = true); click(a, "‹")
        val nets = texts(a).filter { it.text.toString() == "순익:" }.map { num(((it.parent as ViewGroup).getChildAt(1) as TextView).text.toString()) }
        assertEquals(days, nets.size)
        assertEquals(monthNet(a), nets.sum())
        assertEquals(days - 3, texts(a).count { it.text.toString() == "0콜" })
    }

    /** 처음 기록하기 전 날·달, 아직 안 온 날(달력 칸)·달은 안 뺀다. 이번 달 합계의 일고정비는 말일까지 */
    @Test fun notBeforeFirstRecordNorFuture() {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 76_800; ctx.dayFixed = 6_000 }
        val now = Calendar.getInstance(); val today = now.get(Calendar.DAY_OF_MONTH)
        val first = (today - 2).coerceAtLeast(1)
        val t = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, first); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 1) }
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = t.timeInMillis, origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 30_000))
        val a = openLog(); val c = cells(a); val days = now.getActualMaximum(Calendar.DAY_OF_MONTH)
        for (d in 1..days) {
            val want = if (d < first || d > today) "" else w((if (d == first) 30_000 else 0) - 6_000 - dayShare(76_800, d, days))
            assertEquals("${d}일", want, c[d])
        }
        assertEquals("이번 달은 처음 기록한 날부터 말일까지", 30_000 - 76_800 - 6_000 * (days - first + 1), monthNet(a))
        click(a, "›")
        assertTrue(cells(a).values.all { it.isEmpty() })
        assertEquals("아직 안 온 달", 0, monthNet(a))
        click(a, "‹"); click(a, "‹")
        assertTrue(cells(a).values.all { it.isEmpty() })
        assertEquals("기록을 시작하기 전 달", 0, monthNet(a))
    }

    /** 기사님: "30일까지 있으면 30일치 되어 있는거 맞아?" → 그 달 날수만큼 (2월은 28일, 윤년은 29일) */
    @Test fun daysOfEachMonth() {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 0; ctx.dayFixed = 6_000 }
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = Calendar.getInstance().apply { set(2023, 11, 5, 12, 0, 0) }.timeInMillis, origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 30_000))
        val a = openLog()
        val month = a.javaClass.getDeclaredField("logMonth").apply { isAccessible = true }
        val render = a.javaClass.getDeclaredMethod("render").apply { isAccessible = true }
        val days = mapOf(1 to 31, 2 to 28, 3 to 31, 4 to 30, 5 to 31, 6 to 30, 7 to 31, 8 to 31, 9 to 30, 10 to 31, 11 to 30, 12 to 31).map { Triple(2025, it.key, it.value) } + Triple(2024, 2, 29) + Triple(2023, 12, 27)   // 마지막은 처음 기록한 달 (5일~31일)
        for ((y, m, n) in days) {
            month.set(a, Calendar.getInstance().apply { set(y, m - 1, 1, 12, 0, 0) }); render.invoke(a)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            val d = detail(a)
            assertTrue("$y-$m: ${rows(d)}", ("일고정비 6,000×${n}일" to w(-6_000 * n)) in rows(d))
            d.dismiss()
        }
    }

    /** 홈: 출근 전(콜 0개)에도 오늘 고정비가 빠져 있다 */
    @Test fun homeBeforeWork() {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 76_800; ctx.dayFixed = 6_000 }
        val now = Calendar.getInstance()
        val fee = 6_000 + dayShare(76_800, now.get(Calendar.DAY_OF_MONTH), now.getActualMaximum(Calendar.DAY_OF_MONTH))
        val t = open("home", "sum_home", 968, 2155).map { it.text.toString() }
        assertTrue(t.toString(), "지출에 일고정비·월고정비 하루몫 ${w(fee)}원 포함" in t)
        assertTrue(w(-fee) in t)
        // 자동운행기록의 오늘 합계도
        assertTrue(w(-fee) in open("auto", "sum_auto", 968, 2155).map { it.text.toString() })
    }

    @Test fun dayShareAddsUp() {
        for (m in listOf(60_000, 76_800, 300_000, 99_999, 12_345, 1_000)) for (days in 28..31) {
            assertEquals("$m / $days", m, (1..days).sumOf { dayShare(m, it, days) })
            assertTrue((1..days).all { dayShare(m, it, days) >= 0 })
        }
        assertEquals(2_477, dayShare(76_800, 1, 31)); assertEquals(2_490, dayShare(76_800, 31, 31)); assertEquals(2_560, dayShare(76_800, 30, 30))
        assertEquals(0, dayShare(0, 3, 30))
    }

    // ---- 콜마다 교통비 (기사님: 일지 수정 화면 "여기에 교통비 넣어줘") ----

    private fun editTrip(id: Long, name: String): MainActivity {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "edit").putExtra("trip", id)).setup().get()
        lay(act, name); return act
    }
    private fun lay(act: MainActivity, name: String? = null, w: Int = 968, h: Int = 2155) {
        val v = act.window.decorView
        repeat(2) {
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
            all(v).filterIsInstance<android.widget.ScrollView>().forEach { it.scrollTo(0, it.getChildAt(0).height) }
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        if (name != null && System.getenv("SCREENSHOTS") == "1") {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
            File("build/screens").apply { mkdirs() }.let { File(it, "$name.png") }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    /** 이름이 [label] 인 줄의 칸과 버튼들 */
    private fun line(act: MainActivity, label: String): List<TextView> {
        val l = all(act.window.decorView).filterIsInstance<TextView>().single { it.text.toString() == label }
        return all(l.parent as View).filterIsInstance<TextView>().filter { it !== l }
    }
    private fun totals(act: MainActivity) = all(act.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.let { t -> t.drop(t.indexOf("정산") + 1).take(6) }
    private fun tap(act: MainActivity, s: String) = all(act.window.decorView).filterIsInstance<TextView>().last { it.text.toString() == s }.performClick()

    @Test @Config(qualifiers = "w369dp-h821dp-420dpi") fun rideCostPerCall() {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 0; ctx.dayFixed = 0 }
        val now = System.currentTimeMillis()
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = now, origin = "본오동 가나식당", dest = "수원시 인계동 다라아파트", program = "카카오대리", fare = 32_800, kind = "대리", recvArea = "안산시 상록구 본오동", corp = true, startAt = now, endAt = now + 30 * 60_000))
        Store.upsertTrip(ctx, Store.Trip(id = 2L, time = now - 1000, origin = "매탄동", dest = "우만동", program = "카카오대리", fare = 20_000, kind = "대리"))
        // 교통비 칸은 톨비 바로 아래, 처음에는 비어 있다
        var act = editTrip(1L, "edit_ride_before")
        val labels = all(act.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        assertEquals(listOf("수수료", "보험료", "톨비", "교통비", "원천징수"), labels.filter { it in setOf("수수료", "보험료", "톨비", "교통비", "원천징수") })
        assertEquals(listOf("수입", "32,800", "지출", "0", "순익", "32,800"), totals(act))
        // 누를 때마다 더해지고 정산에 바로 반영
        line(act, "교통비").single { it.text.toString() == "+5000" }.performClick(); line(act, "교통비").single { it.text.toString() == "+1000" }.performClick()
        assertEquals("6000", line(act, "교통비").first().text.toString())
        assertEquals(listOf("수입", "32,800", "지출", "6,000", "순익", "26,800"), totals(act))
        lay(act, "edit_ride")
        val x = IntArray(2); line(act, "교통비").forEach { b -> b.getLocationInWindow(x); assertTrue("칸이 화면 밖", x[0] >= 0 && x[0] + b.width <= 968 && b.width > 0) }
        tap(act, "저장")
        fun t(id: Long) = Store.trips(ctx).single { it.id == id }
        assertEquals(6_000, t(1).ride); assertEquals(26_800, t(1).net); assertEquals(0, t(1).transport)
        assertTrue("다른 기록이 지워짐", t(1).corp && t(1).startAt == now && t(1).recvArea.isNotEmpty()); assertEquals(20_000, t(2).net)
        // 다시 열어 다른 칸만 고쳐도 그대로 남는다
        act = editTrip(1L, "edit_ride_again"); assertEquals("6000", line(act, "교통비").first().text.toString())
        line(act, "팁").single { it.text.toString() == "+1000" }.performClick(); tap(act, "저장")
        assertEquals(6_000, t(1).ride); assertEquals(27_800, t(1).net)
        // 상세보기에는 하루 교통비와 헷갈리지 않게 따로
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date(now))
        Store.addTransit(ctx, day, 1_650, "버스")
        open("log", "log_ride", 968, 2155)
        val r = rows(detail(last!!, "log_ride_detail"))
        assertTrue(r.toString(), r.containsAll(listOf("수입  팁 1,000 포함" to "53,800", "콜 교통비" to "-6,000", "콜 순익" to "47,800", "교통비" to "-1,650", "순익" to "46,150")))
        // 예전 기록에는 교통비가 없다 = 0원. 0원으로 고치면 줄도 사라진다
        assertEquals(0, t(2).ride)
        act = editTrip(1L, "edit_ride_again"); line(act, "교통비").first().text = ""; tap(act, "저장")
        assertEquals(0, t(1).ride); assertEquals(33_800, t(1).net)
    }

    // ---- 기사님(1/2): "여기서는 순익으로 표시해줘야지" — 하루 카드의 큰 금액은 손님 결제 금액이 아니라 순익 ----
    private fun checkCardNet(name: String, w: Int, h: Int) {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 0; ctx.dayFixed = 0 }
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        fun at(hh: Int, m: Int) = c + (hh * 60 + m) * 60_000L
        fun put(id: Long, t: Long, program: String, fare: Int, out: Int, ride: Int = 0) = Store.upsertTrip(ctx, Store.Trip(id = id, time = t, origin = "영통동 가나식당", dest = "서울 강서구 공항대로 1", program = program,
            kind = "대리", fare = fare, commission = out, ride = ride, pkg = if (program == "로지") "com.logi" else "com.kakao.driver", startAt = t + 300_000L, endAt = t + 3_660_000L))
        put(1L, at(18, 10), "카카오대리", 20_800, 0); put(2L, at(20, 2), "로지", 10_000, 2_000, ride = 9_500); put(3L, at(21, 43), "카카오대리", 63_000, 12_600)
        val tv = open("day", name, w, h); val t = tv.map { it.text.toString() }; val at = t.indices.filter { t[it] == "순익" }
        // 카드 3장 + 아래 일일 합계
        assertEquals(listOf("50,400", "-1,500", "20,800", "69,700").sorted(), at.map { t[it + 1] }.sorted())
        fun under(net: String) = t[t.indexOf(net) + 1]
        assertEquals("지출 12,600", under("50,400")); assertEquals("지출 11,500", under("-1,500")); assertFalse(under("20,800").startsWith("지출"))
        // 결제 금액은 카드에 안 나오고, 수입은 아래 합계에만
        assertFalse("63,000" in t); assertEquals(1, t.count { it == "수입" }); assertEquals("93,800", t[t.indexOf("수입") + 1])
        fits(name, tv.filter { it.text.toString() in listOf("50,400", "-1,500", "20,800", "지출 12,600", "지출 11,500") }, w)
    }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun cardNetCover() = checkCardNet("cardnet_cover", 968, 2155)
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun cardNetInner() = checkCardNet("cardnet_inner", 1856, 1940)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun cardNetSmall() = checkCardNet("cardnet_320", 640, 1280)

    // ---- 기사님(1/1): "팁 받은건 표시가 안되네?" — 일지 카드와 상세보기(일일·월)에 받은 팁 ----
    private fun checkTips(name: String, w: Int, h: Int) {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 60_000; ctx.dayFixed = 6_000 }
        Store.setBikeFee(ctx, "카카오T", 8_900); Store.setBikeFee(ctx, "일레클", 7_900)
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        fun at(hh: Int, m: Int) = c + (hh * 60 + m) * 60_000L
        fun put(id: Long, t: Long, fare: Int, tip: Int, more: (Store.Trip) -> Store.Trip = { it }) = Store.upsertTrip(ctx, more(Store.Trip(id = id, time = t, origin = "영통동 가나식당", dest = "경기 화성 병점구 반월동 다라아파트", program = "카카오대리",
            kind = "대리", solo = "프로 단독배정", rec = true, fare = fare, tip = tip, pkg = "com.kakao.driver", startAt = t + 360_000L, endAt = t + 1_680_000L)))
        put(1L, at(20, 2), 20_800, 5_000); put(2L, at(21, 1), 85_200, 0)
        put(3L, at(22, 23), 39_200, 10_000) { it.copy(kind = "탁송", program = "로지", pkg = "com.logi", commission = 7_800, transport = 3_000, ride = 1_500, tax = 1_000) }
        Store.addTransit(ctx, java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date(c)), 8_800, "버스")
        val tv = open("day", "${name}_day", w, h); val t = tv.map { it.text.toString() }
        // 카드: 순익 바로 아래 "팁 5,000". 안 받은 콜에는 없다
        assertEquals(listOf("팁 5,000", "팁 10,000"), t.filter { it.startsWith("팁") })
        assertEquals("25,800", t[t.indexOf("팁 5,000") - 1]); assertEquals("35,900", t[t.indexOf("팁 10,000") - 1]); assertEquals("지출 13,300", t[t.indexOf("팁 10,000") + 1])
        fits(name, tv.filter { it.text.startsWith("팁") || it.text.toString() in listOf("25,800", "35,900", "지출 13,300") }, w)
        val high = ArrayList<Int>()
        for ((d, n) in listOf(detail(last!!, "${name}_day_detail", w, h) to 3, open("log", "${name}_log", w, h).let { detail(last!!, "${name}_log_detail", w, h) } to 3)) {
            val r = rows(d); assertEquals("${r.map { it.first }}", 1, r.count { "팁" in it.first }); assertTrue("$r", ("수입  팁 15,000 포함" to "160,200") in r && "${n}콜" in dtexts(d).map { it.text.toString() })
            assertEquals("팁이 순익에 두 번 들어감", w(160_200 - 13_300), r.single { it.first == "콜 순익" }.second)
            fits("$name 상세", dtexts(d), w)
            all(d.window!!.decorView).filterIsInstance<android.widget.ScrollView>().single().let { high += it.getChildAt(0).height }
            d.dismiss()
        }
        // 팁이 없으면 예전 그대로
        for (id in 1L..3L) Store.trips(ctx).single { it.id == id }.let { Store.upsertTrip(ctx, it.copy(tip = 0)) }
        assertTrue(open("day", "${name}_notip", w, h).none { "팁" in it.text })
        // 팁 글자 때문에 창이 길어지지 않는다
        for ((i, d) in listOf(detail(last!!, null, w, h), open("log", "${name}_notip", w, h).let { detail(last!!, null, w, h) }).withIndex()) {
            assertTrue(rows(d).let { r -> r.any { it.first == "수입" } && r.none { "팁" in it.first } })
            assertEquals("$name 창 높이", all(d.window!!.decorView).filterIsInstance<android.widget.ScrollView>().single().getChildAt(0).height, high[i]); d.dismiss()
        }
    }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun tipsCover() = checkTips("tip_cover", 968, 2155)
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun tipsInner() = checkTips("tip_inner", 1856, 1940)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun tipsSmallBigFont() { bigFont(); checkTips("tip_320_big", 640, 1280) }

    // ---- 기사님(12/29): 하루 카드에서 운행 시간은 앱 이름 옆 빈 곳에, 대기위치 줄은 빼기 ----
    private fun checkDayCards(name: String, w: Int, h: Int, shrink: Boolean = false) {
        with(Store) { ctx.dayStartHour = 7; ctx.monthFixed = 0; ctx.dayFixed = 0 }
        val spm = shadowOf(ctx.packageManager)
        for ((pkg, icon) in listOf("com.logi.test" to "logi", "com.kakao.driver" to "kakaodriver")) {
            spm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            spm.setApplicationIcon(pkg, android.graphics.drawable.BitmapDrawable(ctx.resources, android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/icons/$icon.png"))))
        }
        val c = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, -7); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        fun at(hh: Int, m: Int) = c + (hh * 60 + m) * 60_000L
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = at(10, 45), origin = "경기 수원시 권선구 고색동 12", dest = "전남 무안군 무안읍 가나로 34", program = "로지", kind = "탁송", fare = 100_000, commission = 20_000, transport = 16_600, pkg = "com.logi.test", recvArea = "수원시 권선구 평동", endAt = at(14, 24)))
        Store.upsertTrip(ctx, Store.Trip(id = 2L, time = at(15, 42), origin = "평택시 비전동 56", dest = "서울 서초구 방배동 다라아파트", program = "카카오대리", kind = "대리", solo = "프로 단독배정", rec = true, fare = 158_400, commission = 1_000, pkg = "com.kakao.driver", recvArea = "평택시 비전동", startAt = at(15, 55), endAt = at(17, 57)))
        Store.upsertTrip(ctx, Store.Trip(id = 3L, time = at(18, 10), origin = "방배동 마바빌라", dest = "수원시 영통구 망포동", program = "카카오대리", kind = "대리", fare = 40_000, pkg = "com.kakao.driver", recvArea = "서초구 방배동"))
        val tv = open("day", name, w, h); val t = tv.map { it.text.toString() }
        assertTrue(t.toString(), t.none { "대기위치" in it })
        assertEquals(listOf("⏱ ? ~ 14:24", "⏱ 15:55 ~ 17:57 (122분)"), t.filter { it.startsWith("⏱") })
        assertTrue("⏳ 콜 잡고 운행 시작까지 13분" in t)
        // 앱 이름과 같은 줄, 이름과 금액 사이 — 서로 겹치거나 잘리지 않는다
        val x = IntArray(2)
        fun box(v: TextView): android.graphics.Rect { v.getLocationInWindow(x); return android.graphics.Rect(x[0], x[1], x[0] + v.width, x[1] + v.height) }
        for ((time, amount) in listOf("⏱ ? ~ 14:24" to "63,400", "⏱ 15:55 ~ 17:57 (122분)" to "157,400")) {
            val i = t.indexOf(time); val v = tv[i]; val b = box(v); val app = box(tv[i - 1]); val won = box(tv[t.indexOf(amount)])
            assertTrue("$name 이름 옆이 아님", b.left > app.right && b.centerY() in app.top..app.bottom)
            assertTrue("$name 금액과 겹침: ${b.right} > ${won.left}", b.right <= won.left)
            assertTrue("$name 잘림: $time", v.layout.getLineWidth(0) <= v.width && v.lineCount == 1 && v.layout.getEllipsisCount(0) == 0)
            // 휴대폰 화면에서는 글씨를 줄이지 않고도 들어간다 (운행 시간이 없는 카드의 이름, 아래 ⏳ 줄과 같은 크기)
            if (!shrink) { assertEquals("$name 시간 글씨가 줄어듦", tv.first { it.text.startsWith("⏳") }.textSize, v.textSize, 0.1f)
                assertEquals("$name 이름 글씨가 줄어듦", tv.last { it.text.toString() == "카카오대리" }.textSize, tv[i - 1].textSize, 0.1f) }
        }
    }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun dayCardsCover() = checkDayCards("day_card_cover", 968, 2155)
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun dayCardsInner() = checkDayCards("day_card_inner", 1856, 1940)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun dayCardsSmall() = checkDayCards("day_card_320", 640, 1280, shrink = true)
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun dayCardsBigFont() { bigFont(); checkDayCards("day_card_big", 968, 2155, shrink = true) }

    /** 기사님(12/29): 출발지 도착지 정보 화면 "여기도 대기 위치 빼줘" — 빈 자리는 지도가 쓴다. 받은 곳 기록은 그대로 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun callScreenWithoutWaitingPlace() {
        Http.fake = { throw java.io.IOException("시험에서는 인터넷을 안 쓴다") }
        try {
            fun mapHeight(area: String, name: String): Int {
                Store.setCurrent(ctx, CallInfo("카카오T 대리", "사당동 가나원룸텔", "서울 동작구 다라로4길 5", listOf("사당동 가나원룸텔"), listOf("서울 동작구 다라로4길 5"), "22,400",
                    pkg = "com.kakao.driver", solo = "프로 단독배정", via = "봉천동", recvArea = area, recvLat = 37.4766, recvLng = 126.9816, walkMin = 5, walkKm = 0.31, driveMin = 17, pay = "카드"))
                val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "call")).setup().get()
                lay(act, name)
                val v = act.window.decorView
                val t = all(v).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(t.toString(), t.none { "대기위치" in it } && t.any { "경유: 봉천동" in it } && t.any { "22,400" in it })
                return (all(v).filterIsInstance<android.webkit.WebView>().single().parent as View).height
            }
            val without = mapHeight("", "call_nowait0"); Store.clearHistory(ctx); val with = mapHeight("동작구 사당동", "call_nowait")
            println("지도 높이 $with / $without")
            assertEquals(without, with); assertTrue(with > 0)
            assertEquals("동작구 사당동", Store.current(ctx)!!.recvArea)
        } finally { Http.fake = null }
    }

    /** 기사님(12/29): 받은 콜 목록·자동운행기록·운행일지 검색·일지 수정에서도 대기위치 "거기도 빼". 저장된 값은 수정해도 그대로 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun noWaitingPlaceOnOtherScreens() {
        Http.fake = { throw java.io.IOException("시험에서는 인터넷을 안 쓴다") }
        try {
            val now = System.currentTimeMillis()
            Store.setCurrent(ctx, CallInfo("카카오T 대리", "사당동 가나원룸텔", "서울 동작구 다라로4길 5", listOf("사당동 가나원룸텔"), listOf("서울 동작구 다라로4길 5"), "22,400",
                pkg = "com.kakao.driver", via = "봉천동", recvArea = "동작구 사당동", recvLat = 37.4766, recvLng = 126.9816))
            fun trip(id: Long, ok: Boolean) = Store.upsertTrip(ctx, Store.Trip(id = id, time = now - id, origin = "사당동 가나원룸텔", dest = "서울 동작구 다라로4길 5", via = "봉천동", program = "카카오대리", kind = "대리",
                fare = 22_400, pkg = "com.kakao.driver", recvArea = "동작구 사당동", recvLat = 37.4766, recvLng = 126.9816, confirmed = ok))
            trip(1, true); trip(2, false)
            for ((screen, name) in listOf("calls" to "nowait_calls", "auto" to "nowait_auto", "search" to "nowait_search", "edit" to "nowait_edit")) {
                val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", screen).putExtra("q", "가나원룸텔").putExtra("trip", 1L)).setup().get()
                val v = act.window.decorView
                v.measure(View.MeasureSpec.makeMeasureSpec(968, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2155, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 968, 2155)
                if (System.getenv("SCREENSHOTS") == "1") Bitmap.createBitmap(968, 2155, Bitmap.Config.ARGB_8888).let { b -> v.draw(Canvas(b)); File("build/screens").apply { mkdirs() }; File("build/screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                val t = all(v).filterIsInstance<TextView>().map { it.text.toString().replace("\u2060", "") }
                assertTrue("$screen 화면이 안 열림: $t", t.any { "가나원룸텔" in it })
                assertTrue("$screen: $t", t.none { "대기위치" in it || "동작구 사당동" in it })
                if (screen == "edit") tap(act, "저장")
            }
            val saved = Store.trips(ctx).single { it.id == 1L }
            assertEquals("동작구 사당동", saved.recvArea); assertEquals(37.4766, saved.recvLat, 0.0); assertEquals(126.9816, saved.recvLng, 0.0)
            assertEquals("동작구 사당동", Store.history(ctx).first().recvArea)
        } finally { Http.fake = null }
    }
}
