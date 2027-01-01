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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Calendar

/** 기사님(1/2): "날짜에 공휴일은 빨간표시 안하는거야?" — 운행일지 달력·목록에서 공휴일도 빨갛게 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HolidayTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun of(y: Int) = generateSequence(LocalDate.of(y, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == y }.filter { Holidays.has(ctx, it.toString()) }.toList()
    private fun md(y: Int) = of(y).joinToString(" ") { "%d/%d".format(it.monthValue, it.dayOfMonth) }

    /** 지난해·올해는 실제 달력과 하루도 안 틀리게 */
    @Test fun knownYears() {
        assertEquals("1/1 1/27 1/28 1/29 1/30 3/1 3/3 5/5 5/6 6/3 6/6 8/15 10/3 10/5 10/6 10/7 10/8 10/9 12/25", md(2025))
        assertEquals("1/1 2/16 2/17 2/18 3/1 3/2 5/1 5/5 5/24 5/25 6/3 6/6 7/17 8/15 8/17 9/24 9/25 9/26 10/3 10/5 10/9 12/25", md(2026))
        assertEquals("1/1 2/6 2/7 2/8 2/9 3/1 5/1 5/3 5/5 5/13 6/6 7/17 7/19 8/15 8/16 9/14 9/15 9/16 10/3 10/4 10/9 10/11 12/25 12/27", md(2027))
        for (d in listOf("2026-05-04", "2026-06-08", "2026-12-24", "2027-06-07", "2025-05-01", "2025-07-17")) assertFalse(d, Holidays.has(ctx, d))
    }

    /** 표를 잘못 적지 않았는지: 해마다 빠짐없이, 날짜가 정해진 공휴일은 다 있고, 나머지는 명절·부처님오신날·대체공휴일이 나올 수 있는 때에만 */
    @Test fun tableIsSane() {
        for (y in 2020..2050) {
            val h = of(y)
            assertTrue("$y ${h.size}", h.size in 15..26)
            val fixed = listOf(1 to 1, 3 to 1, 5 to 5, 6 to 6, 8 to 15, 10 to 3, 10 to 9, 12 to 25) + if (y >= 2026) listOf(5 to 1, 7 to 17) else emptyList()
            for ((m, d) in fixed) assertTrue("$y-$m-$d", LocalDate.of(y, m, d) in h)
            // 설날·추석은 사흘 이상 잇달아
            fun run(months: IntRange) = h.any { it.monthValue in months && it.plusDays(1) in h && it.plusDays(2) in h }
            assertTrue("$y 설날", run(1..2)); assertTrue("$y 추석", run(9..10))
            assertTrue("$y 부처님오신날", h.any { (it.monthValue == 4 && it.dayOfMonth >= 28) || (it.monthValue == 5 && it.dayOfMonth !in listOf(1, 5)) })
            // 국경일이 일요일이면 그 주에 쉬는 평일이 있다 (2022년부터)
            if (y >= 2022) for ((m, d) in listOf(3 to 1, 8 to 15, 10 to 3, 10 to 9)) LocalDate.of(y, m, d).let { s ->
                if (s.dayOfWeek == DayOfWeek.SUNDAY) assertTrue("$s 대체공휴일", (1L..4L).any { k -> s.plusDays(k).let { it in h && it.dayOfWeek != DayOfWeek.SATURDAY } })
            }
        }
    }

    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun texts(a: MainActivity) = all(a.window.decorView).filterIsInstance<TextView>()
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    /** 운행일지를 열고 ‹ › 로 그 달까지 간다 */
    private fun month(ym: YearMonth, list: Boolean = false): MainActivity {
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "log").putExtra("list", list)).setup().get(); idle()
        var k = YearMonth.now().until(ym, java.time.temporal.ChronoUnit.MONTHS)
        while (k != 0L) { texts(a).last { it.text.toString() == if (k > 0) "›" else "‹" }.performClick(); idle(); k += if (k > 0) -1 else 1 }
        assertTrue(texts(a).any { it.text.startsWith("${ym.year}년 ${ym.monthValue}월") })
        return a
    }
    private fun draw(a: MainActivity, name: String, w: Int, h: Int) {
        val v = a.window.decorView
        repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h); idle() }
        if (System.getenv("SCREENSHOTS") == "1") {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
            File("build/screens").mkdirs(); File("build/screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun dayColors(a: MainActivity) = all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount == 3 && it.getChildAt(2) is FitRow }
        .map { it.getChildAt(0) as TextView }.associate { it.text.toString().toInt() to it.currentTextColor }

    private fun seed(ym: YearMonth) {
        with(Store) { ctx.dayStartHour = 0; ctx.dayFixed = 6_000 }
        for (d in 1..ym.lengthOfMonth()) for (k in 0 until 1 + d * 5 % 7) Store.upsertTrip(ctx, Store.Trip(id = d * 100L + k, origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 18_000 + (d * 37 + k * 53) % 24 * 1_000,
            time = Calendar.getInstance().apply { set(ym.year, ym.monthValue - 1, d, 12 + k, 0, 0) }.timeInMillis))
    }

    private fun checkMonth(ym: YearMonth, name: String, w: Int = 968, h: Int = 2155) {
        val a = month(ym); draw(a, name, w, h)
        val red = texts(a).first { it.text.toString() == "일" }.currentTextColor; val blue = texts(a).first { it.text.toString() == "토" }.currentTextColor
        val c = dayColors(a); assertEquals(ym.lengthOfMonth(), c.size)
        for ((d, color) in c) ym.atDay(d).let { day ->
            if (day == LocalDate.now()) return@let   // 오늘은 파란 동그라미에 흰 글씨
            val want = if (day.dayOfWeek == DayOfWeek.SUNDAY || Holidays.has(ctx, day.toString())) red else if (day.dayOfWeek == DayOfWeek.SATURDAY) blue else -1
            assertEquals("$day", Integer.toHexString(want), Integer.toHexString(color))
        }
        fun isRed(vararg d: Int) = d.forEach { if (ym.atDay(it) != LocalDate.now()) assertEquals("$ym-$it", red, c[it]) }
        when (ym.toString()) { "2026-12" -> isRed(25); "2027-02" -> isRed(6, 8, 9); "2026-10" -> isRed(3, 5, 9); "2027-07" -> isRed(17, 19) }
    }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun calendarCover() {
        seed(YearMonth.of(2026, 12)); checkMonth(YearMonth.of(2026, 12), "holiday_cover")
        for (m in listOf(YearMonth.of(2026, 10), YearMonth.of(2027, 2), YearMonth.of(2027, 7), YearMonth.of(2027, 1))) checkMonth(m, "holiday_$m")
    }
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun calendarInner() { seed(YearMonth.of(2026, 12)); checkMonth(YearMonth.of(2026, 12), "holiday_inner", 1856, 1940) }

    /** 목록 보기의 날짜도 같게 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun listCover() {
        seed(YearMonth.of(2026, 12)); val a = month(YearMonth.of(2026, 12), list = true); draw(a, "holiday_list", 968, 2155)
        val c = texts(a).filter { Regex("""\d\d\([일월화수목금토]\)""").matches(it.text) }.associate { it.text.toString() to it.currentTextColor }
        assertEquals(31, c.size)
        assertEquals(c["27(일)"], c["25(금)"]); assertEquals(-1, c["24(목)"]); assertTrue(c["26(토)"] !in listOf(-1, c["25(금)"]))
    }

    // ---- 기사님(1/2): "임시공휴일 생기면 ?" → "자동으로 나오게 만들어줘" ----
    private fun ev(a: String, b: String?, name: String, desc: String) = "BEGIN:VEVENT\r\nDTSTART;VALUE=DATE:$a\r\n" + (if (b == null) "" else "DTEND;VALUE=DATE:$b\r\n") + "DTSTAMP:20270102T000000Z\r\nUID:${a}_x@google.com\r\nDESCRIPTION:$desc\r\nSUMMARY:$name\r\nTRANSP:TRANSPARENT\r\nEND:VEVENT\r\n"
    private fun ics(vararg e: String) = "BEGIN:VCALENDAR\r\nX-WR-CALNAME:대한민국의 휴일\r\n" + e.joinToString("") + "END:VCALENDAR\r\n"
    private fun year(y: Int) = ev("${y}0101", "${y}0102", "새해 첫날", "공휴일") + ev("${y}0208", "${y}0209", "입춘대길", "기념일\\n기념일을 숨기려면 Google Calendar 설정 > 대한민국의 휴일로\r\n  이동하세요.") + ev("${y}1225", "${y}1226", "크리스마스", "공휴일")

    @Test fun parsesFeed() {
        val s = ics(year(2027), ev("20270205", null, "임시공휴일", "공휴일"), ev("20271001", "20271003", "임시공휴일", "공휴일"), ev("2027", "x", "깨진 줄", "공휴일"), ev("20270508", "20270509", "어버이날", "기념일"))
        assertEquals(setOf("2027-01-01", "2027-02-05", "2027-10-01", "2027-10-02", "2027-12-25"), Holidays.parse(s))
        for (bad in listOf("", "<html>오류</html>", "BEGIN:VEVENT\nDESCRIPTION:공휴일")) assertEquals(bad, emptySet<String>(), Holidays.parse(bad))
    }

    @Test fun mergesOnlyTrustedYears() {
        val y27 = setOf("2027-01-01", "2027-12-25")
        assertEquals(setOf("2027-02-05"), Holidays.merge(emptySet(), y27 + "2027-02-05" + "2027-02-06", 2027))
        // 취소되면 빠지고, 목록에 없는 해는 전에 받아 둔 것 그대로
        assertEquals(setOf("2025-07-04"), Holidays.merge(setOf("2027-02-05", "2025-07-04"), y27, 2027))
        // 한 해가 온전하지 않거나, 갑자기 너무 많이 다르면 (기념일까지 섞인 것) 안 쓴다
        assertEquals(setOf("2027-02-05"), Holidays.merge(setOf("2027-02-05"), setOf("2027-01-01", "2027-03-08"), 2027))
        assertEquals(emptySet<String>(), Holidays.merge(emptySet(), y27 + (1..9).map { "2027-04-0$it" }, 2027))
    }

    private fun waitFor(what: String, ok: () -> Boolean) { val end = System.nanoTime() + 15_000_000_000L; while (!ok()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(10); idle() } }

    /** 달력을 보고 있을 때 새 임시공휴일이 들어오면 바로 빨갛게. 사흘 안에는 다시 안 묻고, 못 받으면 있던 그대로 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun newHolidayTurnsRed() {
        val ym = YearMonth.now(); val day = (10..20).map { ym.atDay(it) }.first { it.dayOfWeek == DayOfWeek.WEDNESDAY && it != LocalDate.now() && !Holidays.has(ctx, it.toString()) }
        val asked = java.util.concurrent.atomic.AtomicInteger(); val go = java.util.concurrent.CountDownLatch(1)
        Holidays.fake = { asked.incrementAndGet(); assertEquals(Holidays.FEED, it); go.await(); ics(year(ym.year), ev(day.toString().replace("-", ""), day.plusDays(1).toString().replace("-", ""), "임시공휴일", "공휴일")) }
        val a = month(ym); draw(a, "holiday_temp_before", 968, 2155)
        assertEquals(-1, dayColors(a)[day.dayOfMonth])
        go.countDown(); waitFor("빨갛게 안 바뀜") { dayColors(a)[day.dayOfMonth] == texts(a).first { it.text.toString() == "일" }.currentTextColor }
        draw(a, "holiday_temp", 968, 2155); assertEquals(1, asked.get())
        // 다시 열어도 그대로, 다시 묻지 않음
        Holidays.fake = { asked.incrementAndGet(); throw java.io.IOException() }
        val b = month(ym); assertEquals(dayColors(a), dayColors(b)); assertEquals(1, asked.get())
        // 나흘 뒤 다시 묻다가 실패해도 지워지지 않는다
        ctx.getSharedPreferences("holidays", 0).edit().putLong("next", System.currentTimeMillis() - 1).commit()
        val c = month(ym); waitFor("안 물음") { asked.get() == 2 }; Thread.sleep(50); idle(); assertEquals(dayColors(a), dayColors(c)); assertTrue(Holidays.has(ctx, day.toString()))
    }

    /** 실제 구글 달력 (NET=1 일 때만): 모양이 바뀌지 않았는지, 지난 임시공휴일이 들어 있는지 */
    @Test fun realFeed() {
        org.junit.Assume.assumeTrue(System.getenv("NET") == "1")
        val body = (java.net.URL(Holidays.FEED).openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 10_000 }.inputStream.bufferedReader().use { it.readText() }
        val got = Holidays.parse(body); val now = LocalDate.now().year
        println("공휴일 ${got.size}일, 날짜표에 없어서 더하는 날: ${Holidays.merge(emptySet(), got, now).sorted()}")
        for (y in now - 1..now + 1) for (d in listOf("01-01", "03-01", "05-05", "08-15", "10-03", "12-25")) assertTrue("$y-$d", "$y-$d" in got)
        for (d in listOf("05-08", "12-24", "04-05")) assertFalse(d, "$now-$d" in got)   // 어버이날·성탄 전날·식목일은 쉬는 날이 아님
        if (now <= 2028) assertTrue("2025-01-27" in got)
        // 실제로 받아 와 저장까지
        Holidays.fake = null; Holidays.refresh(ctx) {}
        waitFor("받지 못함") { ctx.getSharedPreferences("holidays", 0).contains("more") }
        assertEquals(Holidays.merge(emptySet(), got, now), ctx.getSharedPreferences("holidays", 0).getStringSet("more", null))
    }
}
