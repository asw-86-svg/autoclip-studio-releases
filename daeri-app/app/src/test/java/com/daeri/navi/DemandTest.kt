package com.daeri.navi

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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
import java.util.Random

/** 콜 수요지도: 쌓인 콜로 동네 등급 (기사님: "니가 저장을 해야 콜 수요지도를 만들어서 지역 등급", "탁송과 대리도 나눠야돼") */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class DemandTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun at(day: Int, h: Int, m: Int = 0) = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, day, h, m, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private var seq = 0
    private fun pt(area: String, t: Long, fare: Int = 20000, takson: Boolean = false, wait: String = "수원시 영통구 영통동", lat: Double = 37.25, lng: Double = 127.07) =
        CallPoints.Point("$area 어딘가 ${seq++}|도착", t, 37.2516, 127.0730, wait, lat, lng, area, fare, "카카오대리", takson)

    @Test fun daeriAndTaksonNeverMix() {
        val l = List(5) { pt("수원시 영통구 영통동", at(1 + it, 22)) } + List(4) { pt("수원시 권선구 고색동", at(1 + it, 10), 60000, takson = true) }
        val d = Demand.of(l, takson = false, wait = false); val t = Demand.of(l, takson = true, wait = false)
        assertEquals(listOf("영통동"), (d.graded + d.few).map { it.short }); assertEquals(20000, d.graded[0].avg); assertEquals(5, d.total)
        assertEquals(listOf("고색동"), (t.graded + t.few).map { it.short }); assertEquals(60000, t.graded[0].avg); assertEquals(4, t.total)
    }

    @Test fun gradesByCountTimesFare() {
        // 콜 수 × 평균 요금: 가동 10×20000 > 나동 5×30000 > 다동 6×20000 > … , 3콜 아래는 등급 없음
        val n = listOf("가나동" to (10 to 20000), "다라동" to (5 to 30000), "마바동" to (6 to 20000), "사아동" to (4 to 20000), "자차동" to (3 to 20000))
        val l = n.flatMap { (a, v) -> List(v.first) { pt("수원시 $a", at(1 + it, 22), v.second) } } + List(2) { pt("수원시 카타동", at(3, 23), 90000) }
        val r = Demand.of(l, false, false)
        assertEquals(listOf("가나동" to 'S', "다라동" to 'A', "마바동" to 'B', "사아동" to 'C', "자차동" to 'C'), r.graded.map { it.short to it.grade })
        assertEquals(listOf("카타동"), r.few.map { it.short }); assertNull(r.few[0].grade)
        // 견줄 동네가 4곳이 안 되면 등급을 안 매긴다
        assertTrue(Demand.of(l.filter { "가나" in it.oArea || "다라" in it.oArea }, false, false).graded.all { it.grade == null })
    }

    @Test fun waitingPlaceIsPerHour() {
        // 오래 있던 곳(영통 12시간 12콜 = 1시간에 1콜)보다 잠깐 있어도 잘 뜨는 곳(인계 3시간 9콜)이 위로
        val l = List(12) { pt("수원시 x동", at(1 + it, 22), wait = "수원시 영통구 영통동") } + List(9) { pt("수원시 x동", at(1 + it / 3, 23, it % 3 * 10), wait = "수원시 팔달구 인계동") } +
            List(4) { pt("수원시 x동", at(5, 23, it), wait = "오산시 궐동") }
        val r = Demand.of(l, false, true)
        assertEquals(listOf("인계동", "영통동"), r.graded.map { it.short }); assertEquals(3.0, r.graded[0].perHour, 0.01); assertEquals(1.0, r.graded[1].perHour, 0.01)
        assertEquals(listOf("궐동"), r.few.map { it.short })   // 한 시간에만 몰린 곳은 자료 부족
    }

    @Test fun timeAndWeekday() {
        // 12월 5일(토) 새벽 1시 = 금요일 밤 장사
        val l = listOf(pt("수원시 가동", at(4, 23)), pt("수원시 가동", at(5, 1)), pt("수원시 가동", at(5, 14)))
        assertEquals(2, Demand.of(l, false, false, week = Demand.Week.FRI).total)
        assertEquals(1, Demand.of(l, false, false, week = Demand.Week.SAT).total)
        assertEquals(2, Demand.of(l, false, false, slot = Demand.Slot.NIGHT).total)
        assertEquals(1, Demand.of(l, false, false, slot = Demand.Slot.DAY).total)
        assertEquals("22~24시", Demand.peak(listOf(22, 22, 23, 23, 23, 9)))
        assertEquals("", Demand.peak(listOf(22, 23)))
    }

    /** 받은 콜 목록에만 있는 콜도 넣되 같은 콜은 한 번만, 안 잡은 콜도 센다 */
    @Test fun importsCallsOnPhone() {
        fun call(o: String, t: Long, ok: Boolean = false, src: String = "카카오T 대리") = CallInfo(src, o, "수원시 권선구 권선동 964", listOf(o), listOf("수원시 권선구 권선동 964"), "20,000", capturedAt = t, accepted = ok)
        val a = call("영통동 토야주차장", at(1, 22)); val b = call("인계동 블룸앤프룻", at(2, 23), ok = true); val t = call("탁송)매송고색로882", at(3, 10), src = "로지")
        CallPoints.upsert(ctx, a)
        assertEquals(2, CallPoints.importCalls(ctx, listOf(a, b, t)))
        assertEquals(0, CallPoints.importCalls(ctx, listOf(a, b, t)))
        val all = CallPoints.all(ctx)
        assertEquals(3, all.size); assertEquals(listOf(false, true, false), all.map { it.accepted }); assertEquals(listOf(false, false, true), all.map { it.takson })
        assertEquals(listOf(20000, 20000, 20000), all.map { it.fare }); assertTrue(all.all(Demand::needsFix))   // 위치는 화면을 열면 찾는다
    }

    @Test fun wrongPlacesAreFound() {
        val ok = CallPoints.Point("영통동 토야주차장|x", 1, oLat = 37.25, oLng = 127.07, oArea = "수원시 영통구 영통동")
        val bad = CallPoints.Point("영통동 호텔발리 2|x", 1, oLat = 37.7486, oLng = 126.9583, oArea = "양주시 장흥면")
        assertFalse(Demand.needsFix(ok)); assertTrue(Demand.needsFix(bad)); assertFalse(Demand.needsFix(bad.copy(checked = true)))
        assertTrue(Demand.needsFix(ok.copy(oLat = 0.0, oArea = "")))
        assertFalse(Demand.needsFix(CallPoints.Point("영통3동 어딘가|x", 1, oLat = 37.25, oLng = 127.07, oArea = "수원시 영통구 영통동")))
        // 도로명만 있는 주소는 동네 이름으로 견줄 수 없으니 그대로
        assertFalse(Demand.needsFix(CallPoints.Point("수원시 권선구 매송고색로 882|x", 1, oLat = 37.25, oLng = 126.98, oArea = "수원시 권선구 고색동")))
    }

    /** 양주로 저장된 "영통동 호텔발리 2"가 화면을 열면 영통동으로 바로잡히고, 다른 기록은 그대로 */
    @Test fun fixesWrongPlace() {
        assumeTrue(System.getenv("NET") == "1")
        val save = CallPoints::class.java.declaredMethods.first { it.name == "save" }.apply { isAccessible = true }
        val bad = CallPoints.Point("영통동 호텔발리 2|수원시 영통구 매탄동 GS25매탄공단점", at(20, 23), 37.2516, 127.0730, "수원시 영통구 영통동", 37.7486, 126.9583, "양주시 장흥면", 15000, "T맵대리")
        val ok = pt("수원시 팔달구 인계동", at(20, 22), lat = 37.264, lng = 127.033)
        save.invoke(CallPoints, ctx, listOf(bad, ok))
        val done = java.util.concurrent.CountDownLatch(1); var n = -1
        Demand.fixPlaces(ctx, { _, _ -> }) { n = it; done.countDown() }
        assertTrue(done.await(60, java.util.concurrent.TimeUnit.SECONDS)); assertEquals(1, n)
        val after = CallPoints.all(ctx).associateBy { it.program to it.fare }
        val p = after.getValue("T맵대리" to 15000)
        assertEquals("수원시 영통구 영통동", p.oArea); assertTrue(p.checked); assertEquals(37.2516, p.oLat, 0.002); assertEquals("수원시 영통구 영통동", p.recvArea)
        assertEquals(ok, after.getValue("카카오대리" to 20000))
        assertTrue(CallPoints.all(ctx).none(Demand::needsFix))
    }

    // ---------------- 미리보기 (가짜 숫자) ----------------
    private data class Dong(val name: String, val lat: Double, val lng: Double, val daeri: Int, val takson: Int, val fare: Int)
    private val dongs = listOf(
        Dong("수원시 팔달구 인계동", 37.2650, 127.0320, 46, 1, 23000), Dong("수원시 영통구 영통동", 37.2520, 127.0740, 38, 2, 21000), Dong("화성시 동탄구 반송동", 37.2050, 127.0720, 31, 0, 26000),
        Dong("수원시 권선구 권선동", 37.2560, 127.0300, 22, 6, 20000), Dong("수원시 영통구 망포동", 37.2440, 127.0540, 17, 1, 19000), Dong("화성시 병점구 진안동", 37.2130, 127.0380, 14, 1, 21000),
        Dong("오산시 궐동", 37.1590, 127.0600, 13, 2, 22000), Dong("수원시 권선구 고색동", 37.2480, 126.9800, 5, 27, 24000), Dong("용인시 기흥구 구갈동", 37.2760, 127.1160, 12, 0, 24000),
        Dong("수원시 영통구 매탄동", 37.2650, 127.0480, 11, 0, 18000), Dong("수원시 장안구 정자동", 37.2990, 126.9930, 9, 0, 21000), Dong("화성시 동탄구 영천동", 37.2040, 127.1010, 8, 1, 25000),
        Dong("수원시 권선구 평동", 37.2560, 126.9880, 1, 14, 20000), Dong("화성시 효행구 봉담읍", 37.2180, 126.9480, 7, 3, 24000), Dong("수원시 영통구 이의동", 37.2910, 127.0480, 7, 0, 22000),
        Dong("오산시 누읍동", 37.1530, 127.0480, 1, 9, 20000), Dong("평택시 비전동", 36.9950, 127.1130, 4, 4, 27000), Dong("용인시 처인구 김량장동", 37.2360, 127.2040, 4, 2, 26000),
        Dong("오산시 지곶동", 37.1720, 127.0220, 0, 8, 20000), Dong("화성시 만세구 팔탄면", 37.1600, 126.9000, 0, 5, 22000), Dong("안산시 단원구 원곡동", 37.3290, 126.7930, 0, 5, 24000),
        Dong("성남시 분당구 서현동", 37.3840, 127.1230, 2, 0, 30000), Dong("당진시 대덕동", 36.8790, 126.6300, 0, 2, 40000), Dong("대전 유성구 봉명동", 36.3600, 127.3450, 1, 0, 25000),
    )
    private fun sample(): List<CallPoints.Point> {
        val r = Random(7); val out = ArrayList<CallPoints.Point>()
        val waits = listOf(dongs[1], dongs[0], dongs[1], dongs[3], dongs[7], dongs[2], dongs[6], dongs[8])
        for (d in dongs) for (k in 0 until d.daeri + d.takson) {
            val tak = k >= d.daeri
            val h = if (tak) 8 + r.nextInt(10) else listOf(19, 20, 21, 21, 22, 22, 22, 23, 23, 23, 0, 0, 1, 2)[r.nextInt(14)]
            val w = waits[r.nextInt(waits.size)]
            out += CallPoints.Point("${d.name} 어딘가 ${out.size}|도착", at(1 + r.nextInt(24), h, r.nextInt(60)), w.lat, w.lng, w.name,
                d.lat + r.nextGaussian() * 0.002, d.lng + r.nextGaussian() * 0.002, d.name, ((d.fare * (if (tak) 2.1 else 1.0)).toInt() + r.nextInt(9) * 1000 - 4000) / 1000 * 1000, if (tak) "로지" else "카카오대리", tak, checked = true)
        }
        return out
    }

    @Test fun demandPreview() {
        for ((name, tak, wait) in listOf(Triple("demand_daeri", false, false), Triple("demand_takson", true, false), Triple("demand_wait", false, true))) shot(name, tak, wait, 1152, 2496)
        shot("demand_long", false, false, 1152, 5200)
    }
    /** 펼친 화면 / 작은 화면 + 큰 글씨 */
    @Config(qualifiers = "w673dp-h841dp-420dpi") @Test fun demandWide() = shot("demand_wide", false, false, 1767, 2208)
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) @Test fun demandSmall() = shot("demand_small", false, true, 640, 1700)

    private fun shot(name: String, tak: Boolean, wait: Boolean, w: Int, h: Int) {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        CallPoints::class.java.declaredMethods.first { it.name == "save" }.apply { isAccessible = true }.invoke(CallPoints, ctx, sample())
        val out = File("build/screens").apply { mkdirs() }
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup().get()
        fun set(f: String, v: Any) = MainActivity::class.java.getDeclaredField(f).apply { isAccessible = true }.set(act, v)
        set("demandTakson", tak); set("demandWait", wait)
        MainActivity::class.java.getDeclaredMethod("handleIntent", Intent::class.java).apply { isAccessible = true }.invoke(act, Intent(ctx, MainActivity::class.java).putExtra("open", "demand"))
        MainActivity::class.java.getDeclaredMethod("render").apply { isAccessible = true }.invoke(act)
        val root = act.window.decorView
        repeat(3) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // 지도 칸 자리와 지도에 보낼 말 (지도는 tools/demand_check.js 가 실제 카카오 지도로 그려 붙임)
        val m = find(root) ?: error("지도 칸 없음"); val p = IntArray(2); m.getLocationInWindow(p)
        File("build/demand").mkdirs()
        File("build/demand/$name.json").writeText(org.json.JSONObject().put("x", p[0]).put("y", p[1]).put("w", m.width).put("h", m.height)
            .put("js", Demand.js(Demand.of(CallPoints.all(ctx), tak, wait), wait, true)).toString())
        assertTrue(m.width > 0 && m.height > 0)
    }
    private fun find(v: View): View? = if (v.tag == "demandMap") v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
}
