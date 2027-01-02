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
    private fun has(key: String) = Holidays.name(ctx, key) != null
    private fun of(y: Int) = generateSequence(LocalDate.of(y, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == y }.filter { has(it.toString()) }.toList()
    private fun md(y: Int) = of(y).joinToString(" ") { "%d/%d".format(it.monthValue, it.dayOfMonth) }

    /** 지난해·올해는 실제 달력과 하루도 안 틀리게 */
    @Test fun knownYears() {
        assertEquals("1/1 1/27 1/28 1/29 1/30 3/1 3/3 5/5 5/6 6/3 6/6 8/15 10/3 10/5 10/6 10/7 10/8 10/9 12/25", md(2025))
        assertEquals("1/1 2/16 2/17 2/18 3/1 3/2 5/1 5/5 5/24 5/25 6/3 6/6 7/17 8/15 8/17 9/24 9/25 9/26 10/3 10/5 10/9 12/25", md(2026))
        assertEquals("1/1 2/6 2/7 2/8 2/9 3/1 5/1 5/3 5/5 5/13 6/6 7/17 7/19 8/15 8/16 9/14 9/15 9/16 10/3 10/4 10/9 10/11 12/25 12/27", md(2027))
        for (d in listOf("2026-05-04", "2026-06-08", "2026-12-24", "2027-06-07", "2025-05-01", "2025-07-17")) assertFalse(d, has(d))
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
    private fun dayColors(a: MainActivity) = all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount >= 3 && it.getChildAt(2) is FitRow }
        .map { c -> all(c).filterIsInstance<TextView>().first() }.associate { it.text.toString().toInt() to it.currentTextColor }

    private fun seed(ym: YearMonth) {
        with(Store) { ctx.dayStartHour = 0; ctx.dayFixed = 6_000 }
        for (d in 1..ym.lengthOfMonth()) for (k in 0 until 1 + d * 5 % 7) Store.upsertTrip(ctx, Store.Trip(id = ym.monthValue * 10_000L + d * 100 + k, origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 18_000 + (d * 37 + k * 53) % 24 * 1_000,
            time = Calendar.getInstance().apply { set(ym.year, ym.monthValue - 1, d, 12 + k, 0, 0) }.timeInMillis))
    }

    private fun checkMonth(ym: YearMonth, name: String, w: Int = 968, h: Int = 2155) {
        val a = month(ym); draw(a, name, w, h)
        val red = texts(a).first { it.text.toString() == "일" }.currentTextColor; val blue = texts(a).first { it.text.toString() == "토" }.currentTextColor
        val c = dayColors(a); assertEquals(ym.lengthOfMonth(), c.size)
        for ((d, color) in c) ym.atDay(d).let { day ->
            if (day == LocalDate.now()) return@let   // 오늘은 파란 동그라미에 흰 글씨
            val want = if (day.dayOfWeek == DayOfWeek.SUNDAY || has(day.toString())) red else if (day.dayOfWeek == DayOfWeek.SATURDAY) blue else -1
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

    // ---- 기사님(1/2): "공휴일이 무슨 날인지도 알려줘야 되는거 아니냐? 설날인지 추석인지 뭔지 모르잔아" ----
    @Test fun names() {
        fun n(y: Int) = of(y).joinToString(" ") { "%d/%d=%s".format(it.monthValue, it.dayOfMonth, Holidays.name(ctx, "$it")!!.replace(" ", "_")) }
        assertEquals("1/1=신정 2/16=설날_연휴 2/17=설날 2/18=설날_연휴 3/1=삼일절 3/2=삼일절_대체공휴일 5/1=노동절 5/5=어린이날 5/24=부처님오신날 5/25=부처님오신날_대체공휴일 6/3=지방선거 6/6=현충일 7/17=제헌절 " +
            "8/15=광복절 8/17=광복절_대체공휴일 9/24=추석_연휴 9/25=추석 9/26=추석_연휴 10/3=개천절 10/5=개천절_대체공휴일 10/9=한글날 12/25=성탄절", n(2026))
        assertEquals("1/1=신정 2/6=설날_연휴 2/7=설날 2/8=설날_연휴 2/9=설날_대체공휴일 3/1=삼일절 5/1=노동절 5/3=노동절_대체공휴일 5/5=어린이날 5/13=부처님오신날 6/6=현충일 7/17=제헌절 7/19=제헌절_대체공휴일 " +
            "8/15=광복절 8/16=광복절_대체공휴일 9/14=추석_연휴 9/15=추석 9/16=추석_연휴 10/3=개천절 10/4=개천절_대체공휴일 10/9=한글날 10/11=한글날_대체공휴일 12/25=성탄절 12/27=성탄절_대체공휴일", n(2027))
        assertEquals("어린이날·부처님오신날", Holidays.name(ctx, "2025-05-05")); assertEquals("어린이날", Holidays.short(ctx, "2025-05-05")); assertEquals("대체공휴일", Holidays.short(ctx, "2027-02-09"))
        assertEquals("대선", Holidays.name(ctx, "2025-06-03")); assertEquals("총선", Holidays.name(ctx, "2028-04-12")); assertEquals(null, Holidays.name(ctx, "2026-12-24"))
        for (y in 2020..2050) { val l = of(y).map { Holidays.name(ctx, "$it")!! }; assertEquals("$y", 1, l.count { it == "설날" }); assertEquals("$y", 1, l.count { it.startsWith("추석") && "연휴" !in it && "대체" !in it }); assertEquals("$y", 1, l.count { it == "성탄절" }) }
    }

    /** 달력 칸 안에 이름이 안 잘리고, 줄마다 칸 높이가 같고, 한 화면에 */
    private var last: MainActivity? = null
    private fun checkNames(ym: YearMonth, want: Map<Int, String>, name: String, w: Int, h: Int, scrollOk: Boolean = false) {
        val a = month(ym); last = a; draw(a, name, w, h); draw(a, name, w, h)
        val cells = all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount >= 3 && it.getChildAt(2) is FitRow }
        val got = HashMap<Int, TextView>()
        for (c in cells) {
            val t = all(c).filterIsInstance<TextView>(); val d = t[0].text.toString().toInt()
            t.drop(1).firstOrNull { it.text.isNotBlank() && it.text[0] !in "-0123456789" }?.let { got[d] = it }
            assertEquals("$name 칸 높이", cells[0].height, c.height)
            // 칸 안의 글자는 모두 안 잘리고(위아래·옆), 칸 밖으로 안 나가고, 서로 안 겹친다
            fun rect(v: View) = android.graphics.Rect(0, 0, v.width, v.height).also { c.offsetDescendantRectToMyCoords(v, it) }
            for (v in t) { val b = rect(v); val l = v.layout; val box = rect(v.parent as View)
                assertTrue("$name $d 일 '${v.text}' 위아래 잘림: 글자 ${l.height} 자리 ${v.height} 상자 ${box.height()}", v.height >= l.height + v.paddingTop + v.paddingBottom && b.top >= box.top && b.bottom <= box.bottom && b.bottom <= c.height)
                assertTrue("$name $d 일 '${v.text}' 옆 잘림: 글자 ${(0 until l.lineCount).map { l.getLineMax(it) }} 자리 ${v.width} 상자 $box 칸 ${c.width} $b", (0 until l.lineCount).all { l.getLineMax(it) <= v.width } && b.left >= 0 && b.right <= c.width && b.right <= box.right)
                assertTrue("$name $d 일 '${v.text}' 줄 수", l.lineCount == 1 + v.text.count { it == '\n' })
                for (o in t) if (o !== v) assertFalse("$name $d 일 '${v.text}' 와 '${o.text}' 겹침", android.graphics.Rect.intersects(b, rect(o)))
            }
            // 이름은 날짜 바로 옆 같은 줄
            got[d]?.let { n -> val a1 = rect(t[0]); val b1 = rect(n); assertTrue("$name $d 일 이름이 날짜 옆이 아님 $a1 $b1", b1.left >= a1.right && b1.left - a1.right <= 12 && kotlin.math.abs(a1.centerY() - b1.centerY()) <= 4) }
        }
        assertEquals(want.mapValues { it.value.replace(" ", "") }.toSortedMap(), got.mapValues { it.value.text.toString().replace(Regex("\\s"), "") }.toSortedMap())
        val sv = all(a.window.decorView).filterIsInstance<android.widget.ScrollView>().first()
        if (!scrollOk) assertTrue("$name 스크롤 생김 ${sv.getChildAt(0).height} > ${sv.height}", sv.getChildAt(0).height <= sv.height)
    }
    private val dec = mapOf(25 to "성탄절"); private val feb = mapOf(6 to "설날 연휴", 7 to "설날", 8 to "설날 연휴", 9 to "대체공휴일")
    private val may = mapOf(1 to "노동절", 3 to "대체공휴일", 5 to "어린이날", 13 to "부처님오신날")   // 6줄인 달
    private fun three(name: String, w: Int, h: Int, scrollOk: Boolean = false) {
        for (m in listOf(YearMonth.of(2026, 12), YearMonth.of(2027, 5))) seed(m)
        checkNames(YearMonth.of(2026, 12), dec, "${name}_12", w, h, scrollOk); checkNames(YearMonth.of(2027, 2), feb, "${name}_2", w, h, scrollOk); checkNames(YearMonth.of(2027, 5), may, "${name}_5", w, h, scrollOk)
    }
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun namesCover() = three("hname_cover", 968, 2155)
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun namesInner() = three("hname_inner", 1856, 1940)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun namesSmall() = three("hname_320", 640, 1280, scrollOk = true)
    @Config(qualifiers = "w369dp-h821dp-420dpi", fontScale = 1.3f) @Test fun namesBigFont() = three("hname_big", 968, 2155, scrollOk = true)

    /** 오늘이 공휴일이면 파란 동그라미 옆에 이름 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun nameBesideToday() {
        val today = LocalDate.now(); val ym = YearMonth.now(); val was = Holidays.short(ctx, "$today")
        if (was == null) ctx.getSharedPreferences("holidays", 0).edit().putStringSet("more", setOf("$today 임시공휴일")).commit()
        seed(ym); val want = (1..ym.lengthOfMonth()).mapNotNull { d -> Holidays.short(ctx, ym.atDay(d).toString())?.let { d to it } }.toMap()
        assertTrue(today.dayOfMonth in want); checkNames(ym, want, "hname_today", 968, 2155)
        val t = all(last!!.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount == 3 && it.getChildAt(2) is FitRow }.map { c -> all(c).filterIsInstance<TextView>().first() }.single { it.text.toString() == "${today.dayOfMonth}" }
        assertTrue(t.background != null && t.width == t.height)
    }
    @Test fun splitNames() = assertEquals(listOf("대체/공휴일", "부처님/오신날", "설날/연휴", "어린이/날", "지방/선거", "임시/공휴일", "국군의/날", "성탄절", "설날", "대통령/선거"),
        listOf("대체공휴일", "부처님오신날", "설날 연휴", "어린이날", "지방선거", "임시공휴일", "국군의날", "성탄절", "설날", "대통령 선거").map { Holidays.twoLines(it).replace('\n', '/') })

    /** 콜이 없는 날 (고정비만 나간 날) 도 날짜 옆에 이름 */
    @Config(qualifiers = "w707dp-h739dp-420dpi") @Test fun nameOnRestDay() {
        with(Store) { ctx.dayStartHour = 0; ctx.dayFixed = 6_000 }
        Store.upsertTrip(ctx, Store.Trip(id = 1L, origin = "인계동", dest = "망포동", program = "카카오대리", kind = "대리", fare = 18_000, time = Calendar.getInstance().apply { set(2026, 11, 20, 12, 0, 0) }.timeInMillis))
        checkNames(YearMonth.of(2026, 12), dec, "hname_rest", 1856, 1940)
        val a = last!!; val c = all(a.window.decorView).filterIsInstance<ViewGroup>().filter { it.childCount >= 3 && it.getChildAt(2) is FitRow }.map { x -> all(x).filterIsInstance<TextView>().map { it.text.toString().trim() } }
        assertEquals(listOf("25", "성탄절", "0콜", "-6,000"), c.single { it[0] == "25" }); assertEquals(listOf("24", "0콜", "-6,000"), c.single { it[0] == "24" })
    }

    /** 구글이 거절해도(429) 전에 받은 것 그대로, 1시간 안에는 다시 안 묻는다 */
    @Test fun refusedFeedKeepsOld() {
        val sp = ctx.getSharedPreferences("holidays", 0); sp.edit().putStringSet("more", setOf("2027-02-05 임시공휴일")).commit()
        val asked = java.util.concurrent.atomic.AtomicInteger()
        Holidays.fake = { asked.incrementAndGet(); throw java.io.IOException("Server returned HTTP response code: 429") }
        Holidays.refresh(ctx) { error("달라진 것이 없는데 다시 그림") }; waitFor("안 물음") { asked.get() == 1 }; Thread.sleep(50)
        repeat(3) { Holidays.refresh(ctx) {} }; Thread.sleep(50); assertEquals(1, asked.get())
        assertEquals("임시공휴일", Holidays.name(ctx, "2027-02-05")); assertTrue(sp.getLong("next", 0) - System.currentTimeMillis() in 1..3600_000L)
    }

    /** 하루 상세: 날짜 옆에 이름을 다 적는다. 공휴일이 아니면 예전 그대로 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun nameOnDayScreen() {
        fun day(ym: YearMonth, d: Int): List<String> { val a = month(ym)
            all(a.window.decorView).filterIsInstance<ViewGroup>().first { it.childCount >= 3 && it.getChildAt(2) is FitRow && all(it).filterIsInstance<TextView>().first().text.toString() == "$d" }.performClick(); idle(); draw(a, "hname_day_$d", 968, 2155); last = a
            return texts(a).map { it.text.toString() } }
        fun beside(a: MainActivity, date: String, n: String) { val t = texts(a); val x = t.first { it.text.toString() == date }; val y = t.first { it.text.toString() == n }; val p = x.parent as View
            assertTrue("$n: ${x.left}..${x.right} ${y.left}..${y.right} / ${p.width}", x.parent === y.parent && y.left >= x.right && y.right <= p.width && x.left >= 0)
            for (v in listOf(x, y)) assertTrue("${v.text} 잘림", v.lineCount == 1 && v.layout.getLineMax(0) <= v.width) }
        day(YearMonth.of(2027, 2), 9).let { t -> assertEquals("설날 대체공휴일", t[t.indexOf("2027-02-09 (화)") + 1]) }
        beside(last!!, "2027-02-09 (화)", "설날 대체공휴일")
        day(YearMonth.of(2026, 5), 25); beside(last!!, "2026-05-25 (월)", "부처님오신날 대체공휴일")   // 가장 긴 이름
        day(YearMonth.of(2025, 5), 5); beside(last!!, "2025-05-05 (월)", "어린이날·부처님오신날")
        day(YearMonth.of(2026, 12), 24).let { t -> assertEquals("›", t[t.indexOf("2026-12-24 (목)") + 1]) }
    }

    /** 목록 보기의 날짜도 같게 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun listCover() {
        seed(YearMonth.of(2026, 12)); val a = month(YearMonth.of(2026, 12), list = true); draw(a, "holiday_list", 968, 2155)
        val c = texts(a).filter { Regex("""\d\d\([일월화수목금토]\)""").matches(it.text) }.associate { it.text.toString() to it.currentTextColor }
        assertEquals(31, c.size)
        assertEquals(c["27(일)"], c["25(금)"]); assertEquals(-1, c["24(목)"]); assertTrue(c["26(토)"] !in listOf(-1, c["25(금)"]))
        val t = texts(a); val i = t.indexOfFirst { it.text.toString() == "25(금)" }; assertEquals(listOf("성탄절", "7콜", "수입:"), t.subList(i + 1, i + 4).map { it.text.toString() }); assertEquals(1, t.count { it.text.toString() == "성탄절" })
        t[i + 1].let { v -> assertTrue(v.layout.getLineWidth(0) <= v.width && v.lineCount == 1) }
        seed(YearMonth.of(2027, 5)); val b = month(YearMonth.of(2027, 5), list = true); draw(b, "holiday_list_5", 968, 2155)
        texts(b).filter { it.text.toString() in may.values }.let { l -> assertEquals(may.values.toList(), l.map { it.text.toString() }); for (v in l) assertTrue("${v.text} 잘림", v.layout.getLineWidth(0) <= v.width && v.right <= (v.parent as View).width) }
    }

    // ---- 기사님(1/2): "임시공휴일 생기면 ?" → "자동으로 나오게 만들어줘" ----
    private fun ev(a: String, b: String?, name: String, desc: String) = "BEGIN:VEVENT\r\nDTSTART;VALUE=DATE:$a\r\n" + (if (b == null) "" else "DTEND;VALUE=DATE:$b\r\n") + "DTSTAMP:20270102T000000Z\r\nUID:${a}_x@google.com\r\nDESCRIPTION:$desc\r\nSUMMARY:$name\r\nTRANSP:TRANSPARENT\r\nEND:VEVENT\r\n"
    private fun ics(vararg e: String) = "BEGIN:VCALENDAR\r\nX-WR-CALNAME:대한민국의 휴일\r\n" + e.joinToString("") + "END:VCALENDAR\r\n"
    private fun year(y: Int) = ev("${y}0101", "${y}0102", "새해 첫날", "공휴일") + ev("${y}0208", "${y}0209", "입춘대길", "기념일\\n기념일을 숨기려면 Google Calendar 설정 > 대한민국의 휴일로\r\n  이동하세요.") + ev("${y}1225", "${y}1226", "크리스마스", "공휴일")

    @Test fun parsesFeed() {
        val s = ics(year(2027), ev("20270205", null, "임시공휴일", "공휴일"), ev("20271001", "20271003", "임시공휴일", "공휴일"), ev("2027", "x", "깨진 줄", "공휴일"), ev("20270508", "20270509", "어버이날", "기념일"))
        assertEquals(mapOf("2027-01-01" to "새해 첫날", "2027-02-05" to "임시공휴일", "2027-10-01" to "임시공휴일", "2027-10-02" to "임시공휴일", "2027-12-25" to "크리스마스"), Holidays.parse(s).toSortedMap())
        assertEquals(mapOf("2027-07-19" to "대체공휴일", "2027-10-02" to "국군의날"), Holidays.parse(ics(ev("20270719", null, "쉬는 날 제헌절", "공휴일"), ev("20271002", null, "국군의날", "공휴일"))).toSortedMap())
        for (bad in listOf("", "<html>오류</html>", "BEGIN:VEVENT\nDESCRIPTION:공휴일")) assertEquals(bad, emptyMap<String, String>(), Holidays.parse(bad))
    }

    @Test fun mergesOnlyTrustedYears() {
        fun m(vararg d: String) = d.associateWith { "임시공휴일" }
        val y27 = m("2027-01-01", "2027-12-25")
        assertEquals(m("2027-02-05"), Holidays.merge(emptyMap(), y27 + m("2027-02-05", "2027-02-06"), 2027))
        // 취소되면 빠지고, 목록에 없는 해는 전에 받아 둔 것 그대로
        assertEquals(m("2025-07-04"), Holidays.merge(m("2027-02-05", "2025-07-04"), y27, 2027))
        // 한 해가 온전하지 않거나, 갑자기 너무 많이 다르면 (기념일까지 섞인 것) 안 쓴다
        assertEquals(m("2027-02-05"), Holidays.merge(m("2027-02-05"), m("2027-01-01", "2027-03-08"), 2027))
        assertEquals(m(), Holidays.merge(emptyMap(), y27 + (1..9).associate { "2027-04-0$it" to "기념일" }, 2027))
        // 2.01 이 이름 없이 저장해 둔 것도 읽는다
        ctx.getSharedPreferences("holidays", 0).edit().putStringSet("more", setOf("2027-02-05", "2027-10-02 국군의날")).commit()
        assertEquals("임시공휴일", Holidays.name(ctx, "2027-02-05")); assertEquals("국군의날", Holidays.short(ctx, "2027-10-02"))
    }

    private fun waitFor(what: String, ok: () -> Boolean) { val end = System.nanoTime() + 15_000_000_000L; while (!ok()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(10); idle() } }

    /** 달력을 보고 있을 때 새 임시공휴일이 들어오면 바로 빨갛게. 사흘 안에는 다시 안 묻고, 못 받으면 있던 그대로 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun newHolidayTurnsRed() {
        val ym = YearMonth.now(); val day = (10..20).map { ym.atDay(it) }.first { it.dayOfWeek == DayOfWeek.WEDNESDAY && it != LocalDate.now() && !has(it.toString()) }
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
        val c = month(ym); waitFor("안 물음") { asked.get() == 2 }; Thread.sleep(50); idle(); assertEquals(dayColors(a), dayColors(c)); assertTrue(has(day.toString()))
    }

    /** 실제 구글 달력 (NET=1 일 때만): 모양이 바뀌지 않았는지, 지난 임시공휴일이 들어 있는지 */
    @Test fun realFeed() {
        org.junit.Assume.assumeTrue(System.getenv("NET") == "1")
        // 짧은 사이에 여러 번 받으면 구글이 거절한다(429) → 한 번 받은 것을 반나절 다시 쓰고, 거절하면 조금 기다렸다 다시
        val kept = File("build/real_holidays.ics")
        if (!kept.exists() || System.currentTimeMillis() - kept.lastModified() > 12 * 3600_000L) {
            var left = 4
            while (true) try { Holidays.download().let { kept.parentFile.mkdirs(); kept.writeText(it) }; break } catch (e: java.io.IOException) { if (--left == 0) throw e; Thread.sleep(10_000) }
        }
        val body = kept.readText()
        val got = Holidays.parse(body); val now = LocalDate.now().year
        println("공휴일 ${got.size}일, 날짜표에 없어서 더하는 날: ${Holidays.merge(emptyMap(), got, now).toSortedMap()}")
        for (y in now - 1..now + 1) for (d in listOf("01-01", "03-01", "05-05", "08-15", "10-03", "12-25")) assertTrue("$y-$d", "$y-$d" in got)
        for (d in listOf("05-08", "12-24", "04-05")) assertFalse(d, "$now-$d" in got)   // 어버이날·성탄 전날·식목일은 쉬는 날이 아님
        if (now <= 2028) assertTrue("2025-01-27" in got)
        // 받은 것으로 저장까지
        Holidays.fake = { body }; Holidays.refresh(ctx) {}
        waitFor("받지 못함") { ctx.getSharedPreferences("holidays", 0).contains("more") }
        assertEquals(Holidays.merge(emptyMap(), got, now).map { "${it.key} ${it.value}" }.toSet(), ctx.getSharedPreferences("holidays", 0).getStringSet("more", null))
        // 날짜표의 이름이 구글 달력과 같은 날을 가리키는지 (설날은 해에 따라 중국 음력과 하루 달라서 올해까지만)
        for ((a, b) in listOf("설날" to "설날", "추석" to "추석", "부처님오신날" to "부처님오신날", "어린이날" to "어린이날", "성탄절" to "크리스마스", "제헌절" to "제헌절"))
            for (y in listOf(now - 1, now)) if (y <= 2027) assertEquals("$y $a", got.filter { it.key.startsWith("$y") && it.value == b }.keys, of(y).map { "$it" }.filter { Holidays.name(ctx, it) == a }.toSet())
    }
}
