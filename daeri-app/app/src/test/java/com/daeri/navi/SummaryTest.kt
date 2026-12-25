package com.daeri.navi

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
import java.util.Calendar

/**
 * 기사님: "탁송 순익이랑 대리 순익 합하면 430얼마인데 순익 385만은 어떻게 계산되는거니?" (12월 화면 숫자 그대로)
 * → 탁송·대리 줄은 '콜 순익', 맨 아래에 "콜 순익 4,384,964 − 고정비 527,655 = 순익 3,857,309"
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
            fare = if (k == 0) 62_300 else 30_000, commission = if (k == 0) 31_990 else 0))
    }

    private fun open(screen: String, name: String, w: Int, h: Int): List<TextView> {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", screen)).setup().get()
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

    private fun checkMonth(name: String, w: Int, h: Int) {
        seedMonth()
        val tv = open("log", name, w, h)
        val txt = tv.map { it.text.toString() }
        // 일고정비는 일을 하든 안 하든 날마다: 콜이 있는 1~24일 + 25일부터는 오늘까지
        val n = maxOf(24, Calendar.getInstance().get(Calendar.DAY_OF_MONTH))
        val fix = 306_855 + 76_800 + 6_000 * n
        for (s in listOf("135콜", "4,807,300", w(422_336 + fix), w(4_384_964 - fix), "지출에 고정비(교통비 306,855 + 월 60,000 + 카카오T 8,900 + 일레클 7,900 + 일 6,000×${n}일) ${w(fix)}원 포함")) assertTrue("$s 없음: " + txt.takeLast(15), s in txt)
        for (s in listOf("🚚 탁송 21콜 · 매출 1,355,000 · 콜 순익 964,654", "🚗 대리 114콜 · 매출 3,452,300 · 콜 순익 3,420,310", "콜 순익 4,384,964 − 고정비 ${w(fix)} = 순익 ${w(4_384_964 - fix)}", "🛣 톨비 110,000 · 수수료 299,600 · 원천징수 12,736")) {
            val t = tv.firstOrNull { it.text.toString() == s } ?: throw AssertionError("$s 없음: " + txt.filter { "순익" in it })
            // 숫자가 잘리지 않고 한 줄에 다 보이고, 화면 밖으로도 안 나감
            assertEquals("$name 두 줄로 넘침: $s", 1, t.layout.lineCount)
            val x = IntArray(2).also { t.getLocationInWindow(it) }[0]
            assertTrue("$name 화면 밖: $s", x + t.paddingLeft + t.layout.getLineWidth(0) <= w)
            assertTrue("$name 글씨가 너무 작음: $s", t.textSize / ctx.resources.displayMetrics.density >= 10f)
        }
    }

    /** 휴대폰 글씨를 크게(1.3배) 써도 숫자가 안 잘린다 — 기사님 폰은 굵은 글꼴이라 기본보다 넓게 나온다 */
    private fun bigFont() = RuntimeEnvironment.setFontScale(1.3f)
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun monthCoverBigFont() { bigFont(); checkMonth("sum_cover_big", 968, 2155) }
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun monthInnerBigFont() { bigFont(); checkMonth("sum_inner_big", 1856, 1940) }
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun monthSmallBigFont() { bigFont(); checkMonth("sum_320_big", 640, 1280) }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun sixRowsCoverBigFont() { bigFont(); checkSixRows("sum_six_cover_big", 968, 2155) }
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun sixRowsSmallBigFont() { bigFont(); checkSixRows("sum_six_320_big", 640, 1280) }

    /** 폴드 겉화면 (968px, 기사님 화면) */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun monthCover() = checkMonth("sum_cover", 968, 2155)
    /** 폴드 안쪽 화면 (탁송·대리 한 줄에 나란히) */
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun monthInner() = checkMonth("sum_inner", 1856, 1940)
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
        for (c in cells) for (k in 0 until 3) {
            val row = c.getChildAt(k); val t = all(row).filterIsInstance<TextView>().single()
            assertTrue("$name '${t.text}' 잘림: 칸 ${c.height} 줄 ${row.top}~${row.bottom} 글자칸 ${t.height} 글자 ${t.layout.height}",
                row.bottom <= c.height && (t === row || t.bottom <= row.height) && t.layout.height <= t.height && t.layout.lineCount == 1)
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

    /** 하루 화면도 같은 방식 / 고정비가 없으면 계산 줄도 없음 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun dayAndNoFixed() {
        with(Store) { ctx.dayStartHour = 0; ctx.monthFixed = 0; ctx.dayFixed = 6_000 }
        Store.upsertTrip(ctx, Store.Trip(id = 1L, time = System.currentTimeMillis(), origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 30_000, commission = 1_000))
        open("day", "sum_day", 968, 2155).map { it.text.toString() }.let { t ->
            assertTrue(t.filter { "순익" in it }.toString(), "콜 순익 29,000 − 고정비 6,000 = 순익 23,000" in t)
            assertTrue("23,000" in t)
        }
        with(Store) { ctx.dayFixed = 0 }
        open("day", "sum_day_nofix", 968, 2155).map { it.text.toString() }.let { t ->
            assertTrue(t.none { it.startsWith("콜 순익") })
            assertTrue("🚗 대리 1콜 · 매출 30,000 · 콜 순익 29,000" in t)
        }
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
    /** 달력 칸: 날짜 → 금액 글자 (빈칸은 "") */
    private fun cells(a: MainActivity): Map<Int, String> = all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount == 3 && it.getChildAt(2) is FitRow }
        .associate { (it.getChildAt(0) as TextView).text.toString().toInt() to ((it.getChildAt(2) as ViewGroup).getChildAt(0) as TextView).text.toString().trim() }
    /** 합계 칸의 큰 글씨 순익 */
    private fun monthNet(a: MainActivity): Int = texts(a).last { it.text.toString() == "순익" }.let { num(((it.parent as ViewGroup).getChildAt(1) as TextView).text.toString()) }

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
        all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount == 3 && it.getChildAt(2) is FitRow }.let { l ->
            fun y(d: String) = l.first { (it.getChildAt(0) as TextView).text.toString() == d }.getChildAt(2).top
            assertEquals(y("1"), y("3"))
        }
        // 칸을 다 더하면 월 순익과 1원도 안 틀린다
        assertEquals(200_000 - 76_800 - 6_000 * days - 3_000, monthNet(a))
        assertEquals(monthNet(a), c.values.sumOf { num(it) })
        assertTrue(texts(a).any { it.text.toString() == "콜 순익 200,000 − 고정비 ${w(76_800 + 6_000 * days + 3_000)} = 순익 ${w(monthNet(a))}" })
        // 쉰 날을 눌러 들어가도 같은 금액
        all(a.window.decorView).filterIsInstance<ViewGroup>().first { it.childCount == 3 && it.getChildAt(2) is FitRow && (it.getChildAt(0) as TextView).text == "3" }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(-6_000 - one, monthNet(a))
        texts(a).map { it.text.toString() }.let { t -> assertTrue(t.toString(), "지출에 일고정비·월고정비·자전거 하루몫 ${w(6_000 + one)}원 포함" in t) }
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

    /** 처음 기록하기 전 날·달, 아직 안 온 날은 안 뺀다 */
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
        click(a, "‹")
        assertTrue(cells(a).values.all { it.isEmpty() })
        assertEquals("기록을 시작하기 전 달", 0, monthNet(a))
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

    @Test fun calcWords() {
        fun j(t: Triple<String, String, String>) = t.first + t.second + t.third
        assertEquals("콜 순익 4,384,964 − 고정비 527,655 = 순익 3,857,309", j(netCalc(4_384_964, 527_655, "고정비(교통비 306,855 + 월 60,000 + 일 6,000×24일)")))
        assertEquals("콜 순익 105,000 − 고정비 19,677 = 순익 85,323", j(netCalc(105_000, 19_677, "일고정비·월고정비 하루몫·교통비")))
        assertEquals("콜 순익 50,000 − 고정비 542 = 순익 49,458", j(netCalc(50_000, 542, "자전거 하루몫")))
        assertEquals("콜 순익 50,000 − 교통비·식비 12,000 = 순익 38,000", j(netCalc(50_000, 12_000, "교통비·식비")))
        assertEquals("콜 순익 5,000 − 고정비 6,000 = 순익 -1,000", j(netCalc(5_000, 6_000, "일고정비")))
    }
}
