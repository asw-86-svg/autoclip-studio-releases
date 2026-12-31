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
    @org.junit.After fun hideShare() { Share.ready = false; Demand.clock = { System.currentTimeMillis() } }
    private fun pt(area: String, t: Long, fare: Int = 20000, takson: Boolean = false, wait: String = "수원시 영통구 영통동", lat: Double = 37.25, lng: Double = 127.07) =
        CallPoints.Point("$area 어딘가 ${seq++}|도착", t, 37.2516, 127.0730, wait, lat, lng, area, fare, "카카오대리", takson)

    /** 대리는 기다린 동네, 탁송은 출발 동네로 따로 (기사님: "대리는 손님은 기다려 주지 않으니까, 탁송은 기다려 줄 수는 있어도") */
    @Test fun daeriByWaitTaksonByOrigin() {
        val l = List(5) { pt("수원시 팔달구 인계동", at(1 + it, 22), wait = "수원시 영통구 영통동") } + List(4) { pt("수원시 권선구 고색동", at(1 + it, 10), 60000, takson = true, wait = "오산시 궐동") }
        val d = Demand.of(l, takson = false); val t = Demand.of(l, takson = true)
        assertEquals(listOf("영통동"), (d.graded + d.few).map { it.short }); assertEquals(20000, d.graded[0].avg); assertEquals(5, d.total)
        assertEquals(listOf("고색동"), (t.graded + t.few).map { it.short }); assertEquals(60000, t.graded[0].avg); assertEquals(4, t.total)
    }

    @Test fun taksonGradesByCountTimesFare() {
        // 콜 수 × 평균 요금: 가동 10×20000 > 나동 5×30000 > 다동 6×20000 > … , 3콜 아래는 등급 없음
        val n = listOf("가나동" to (10 to 20000), "다라동" to (5 to 30000), "마바동" to (6 to 20000), "사아동" to (4 to 20000), "자차동" to (3 to 20000))
        val l = n.flatMap { (a, v) -> List(v.first) { pt("수원시 $a", at(1 + it, 22), v.second, takson = true) } } + List(2) { pt("수원시 카타동", at(3, 23), 90000, takson = true) }
        val r = Demand.of(l, true)
        assertEquals(listOf("가나동" to 'S', "다라동" to 'A', "마바동" to 'B', "사아동" to 'C', "자차동" to 'C'), r.graded.map { it.short to it.grade })
        assertEquals(listOf("카타동"), r.few.map { it.short }); assertNull(r.few[0].grade)
        // 견줄 동네가 4곳이 안 되면 등급을 안 매긴다
        assertTrue(Demand.of(l.filter { "가나" in it.oArea || "다라" in it.oArea }, true).graded.all { it.grade == null })
    }

    @Test fun waitingPlaceIsPerHour() {
        // 오래 있던 곳(영통 12시간 12콜 = 1시간에 1콜)보다 잠깐 있어도 잘 뜨는 곳(인계 3시간 9콜)이 위로
        val l = List(12) { pt("수원시 x동", at(1 + it, 22), wait = "수원시 영통구 영통동") } + List(9) { pt("수원시 x동", at(1 + it / 3, 23, it % 3 * 10), wait = "수원시 팔달구 인계동") } +
            List(4) { pt("수원시 x동", at(5, 23, it), wait = "오산시 궐동") }
        val r = Demand.of(l, false)
        assertEquals(listOf("인계동", "영통동"), r.graded.map { it.short }); assertEquals(3.0, r.graded[0].perHour, 0.01); assertEquals(1.0, r.graded[1].perHour, 0.01)
        assertEquals(listOf("궐동"), r.few.map { it.short })   // 한 시간에만 몰린 곳은 자료 부족
        assertTrue(r.graded[0].more, "손님까지 0." in r.graded[0].more); assertFalse("손님까지" in r.graded[0].sub)
    }

    /** 손님이 멀어 못 가는 콜은 빼되, 거기 있던 시간으로는 센다 → 먼 콜만 뜨는 자리는 등급이 내려간다 */
    @Test fun farCustomersDoNotCount() {
        val far = 37.31   // 6km 넘게 먼 손님
        val l = List(6) { pt("수원시 x동", at(1 + it, 22), wait = "수원시 영통구 영통동") } + List(6) { pt("수원시 y동", at(10 + it, 22), wait = "수원시 영통구 영통동", lat = far) } +
            List(6) { pt("수원시 x동", at(1 + it, 23), wait = "수원시 팔달구 인계동") } + List(3) { pt("수원시 고색동", at(20 + it, 10), 50000, takson = true, wait = "수원시 팔달구 인계동", lat = far) }
        val r = Demand.of(l, false)
        assertEquals(6, r.far); assertEquals(12, r.total)
        assertEquals(0.5, r.graded.first { it.short == "영통동" }.perHour, 0.01)      // 12시간에 갈 만한 콜 6개
        assertEquals(6 / 9.0, r.graded.first { it.short == "인계동" }.perHour, 0.01)  // 낮에 탁송 콜만 받은 3시간도 있던 시간
        assertEquals("인계동", r.graded[0].short)
        assertEquals(3, Demand.of(l, true).total); assertEquals(0, Demand.of(l, true).far)   // 탁송은 멀어도 센다
        // 거리는 설정에서 바꾼다: 0 = 제한 없음
        assertEquals(12 + 6, Demand.of(l, false, reach = 0.0).total); assertEquals(18, Demand.of(l, false, reach = 10.0).total); assertEquals(0, Demand.of(l, false, reach = 0.1).total)
        with(Store) { assertEquals(0.7, ctx.reachKm, 0.0); ctx.reachKm = 1.5; assertEquals(1.5, ctx.reachKm, 0.0); ctx.reachKm = 0.0; assertEquals(0.0, ctx.reachKm, 0.0) }
        assertEquals("0.7km", Demand.kmText(0.7)); assertEquals("2km", Demand.kmText(2.0))
        // 손님 위치를 모르는 콜은 버리지 않는다
        assertEquals(5, Demand.of(List(5) { pt("", at(1 + it, 22), lat = 0.0) }, false).total)
    }

    /** 손님 자리를 동네까지만 아는 콜은 동네 가운데까지 잰 거리로 빼지 않는다: 콜카드에 적힌 거리 → 같은 동네인지 순서로 */
    @Test fun roughPlaceUsesCardDistance() {
        val p = CallPoints.Point("영통동|망포동", at(1, 22), 37.2500, 127.0700, "수원시 영통구 영통동", 37.2620, 127.0700, "수원시 영통구 영통동", 20000)   // 1.3km
        assertEquals(1.33, Demand.km(p)!!, 0.02)
        assertNull(Demand.km(p.copy(rough = true)))                                       // 같은 동네 → 모름 (안 뺌)
        assertEquals(0.4, Demand.km(p.copy(rough = true, near = 0.4))!!, 0.0)             // 콜카드 거리
        assertEquals(1.33, Demand.km(p.copy(rough = true, recvArea = "수원시 영통구 망포동"))!!, 0.02)
        assertEquals(1.33, Demand.km(p.copy(near = 0.4))!!, 0.02)                         // 정확한 자리를 알면 직선으로 잰다
        // 콜카드 "도보 0.9km" → 직선 0.69km 로 저장되고, 껐다 켜도 남는다
        CallPoints.upsert(ctx, CallInfo("카카오T 대리", "영통동 가", "망포동 나", listOf("영통동 가"), listOf("망포동 나"), "20,000", capturedAt = at(1, 22), walkKm = 0.9)) { it.copy(rough = true) }
        CallPoints.all(ctx).single().let { assertEquals(0.69, it.near, 0.001); assertTrue(it.rough) }
    }

    @Test fun timeAndWeekday() {
        // 12월 5일(토) 새벽 1시 = 금요일 밤 장사
        val l = listOf(pt("수원시 가동", at(4, 23)), pt("수원시 가동", at(5, 1)), pt("수원시 가동", at(5, 14)))
        assertEquals(2, Demand.of(l, false, week = Demand.Week.FRI).total)
        assertEquals(1, Demand.of(l, false, week = Demand.Week.SAT).total)
        // 두 시간 단위 (기사님: "두시간 단위로 했으면 좋겠어"): 하루가 빠짐없이 겹치지 않게 나뉜다
        assertEquals(listOf(1, 1, 1, 0), listOf(Demand.Slot.H22, Demand.Slot.H0, Demand.Slot.H14, Demand.Slot.H20).map { Demand.of(l, false, slot = it).total })
        assertEquals(listOf("하루 전체", "6~8시", "8~10시"), Demand.Slot.values().take(3).map { it.label }); assertEquals("22~24시", Demand.Slot.H22.label); assertEquals("0~2시", Demand.Slot.H0.label)
        (0..23).forEach { h -> assertEquals(1, Demand.Slot.values().count { it != Demand.Slot.ALL && it.has(h) }) }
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
    private fun waitFor(d: Dong, r: Random): Dong = if (r.nextInt(10) == 0) dongs[r.nextInt(9)] else
        dongs.sortedBy { Geo.kmBetween(Geo.Pt(it.lat, it.lng, "", ""), Geo.Pt(d.lat, d.lng, "", "")) }.let { it[if (r.nextInt(4) == 0) 1 else 0] }
    private fun sample(times: Int = 1): List<CallPoints.Point> {
        val r = Random(7); val out = ArrayList<CallPoints.Point>()
        for (d in dongs) for (k in 0 until (d.daeri + d.takson) * times) {
            val tak = k >= d.daeri * times
            val h = if (tak) 8 + r.nextInt(10) else listOf(19, 20, 21, 21, 22, 22, 22, 23, 23, 23, 0, 0, 1, 2)[r.nextInt(14)]
            val w = waitFor(d, r)
            out += CallPoints.Point("${d.name} 어딘가 ${out.size}|도착", at(1 + r.nextInt(24), h, r.nextInt(60)), w.lat + r.nextGaussian() * 0.003, w.lng + r.nextGaussian() * 0.003, w.name,
                d.lat + r.nextGaussian() * 0.002, d.lng + r.nextGaussian() * 0.002, d.name, ((d.fare * (if (tak) 2.1 else 1.0)).toInt() + r.nextInt(9) * 1000 - 4000) / 1000 * 1000, if (tak) "로지" else "카카오대리", tak, checked = true)
        }
        return out
    }

    // ---------------- 콜 같이 보기 ----------------
    /** 밖으로 나가는 글자에 주소·도착지·전화·정확한 위치가 없어야 한다 */
    @Test fun sharedCallHidesCustomer() {
        val p = CallPoints.Point("영통동 신나무실5단지 501동 010-1234-5678|서울 동작구 사당동 라온하우스 302호", at(3, 22, 17) + 12_345, 37.251634, 127.073021, "수원시 영통구 영통동", 37.264991, 127.032044, "수원시 팔달구 인계동", 23000, "카카오대리", solo = "프로 단독배정", accepted = true)
        val w = Share.wire("48271935", p); val s = w.toString()
        for (bad in listOf("신나무실", "501", "1234", "사당", "라온", "카카오", "단독", "37.2516", "127.0730", "48271935")) assertFalse("$bad 가 나감: $s", bad in s)
        assertEquals(setOf("s", "t", "o", "oy", "ox", "r", "ry", "rx", "f", "d", "k"), w.keys().asSequence().toSet())
        assertEquals(37.26, w.getDouble("oy"), 1e-9); assertEquals(0L, w.getLong("t") % 60_000)
        // 모임이 다르면 암호 번호도 다르다
        assertTrue(Share.sig("48271935", p.key) != Share.sig("11112222", p.key))
        assertEquals("48271935", Share.cleanCode("4827 1935")); assertNull(Share.cleanCode("4827"))
    }

    /** 같은 콜이 여러 폰에 떠도 1콜, 다음 날 같은 자리 콜은 따로 */
    @Test fun sameCallCountsOnce() {
        fun p(key: String, t: Long, tak: Boolean = false) = CallPoints.Point(key, t, oArea = "수원시 팔달구 인계동", oLat = 37.26, oLng = 127.03, fare = 20000, takson = tak)
        val code = "48271935"
        val mine = listOf(p("인계동 가|영통동 나", at(3, 22)))
        fun remote(p: CallPoints.Point) = Share.wire(code, p)
        val a = org.json.JSONArray(listOf(remote(p("인계동 가|영통동 나", at(3, 22, 1))), remote(p("인계동  가|영통동 나", at(3, 22, 2))), remote(p("인계동 가|영통동 나", at(4, 22))), remote(p("고색동 다|평동 라", at(4, 10), true))))
        Share.saveOthers(ctx, a)
        val all = Share.merge(code, mine, Share.others(ctx))
        assertEquals(3, all.size); assertEquals(1, all.count { it.takson })
        Share.save(ctx, Share.Group(code, "모임", 3, 4)); assertEquals("4827 1935", Share.group(ctx)!!.codeText)
        Share.save(ctx, null); assertNull(Share.group(ctx)); assertTrue(Share.others(ctx).isEmpty())
    }

    private val group = Share.Group("48271935", "수원 기사 모임", 5, 1284, true, at(24, 23, 40))
    private fun joinSample() {
        Share.save(ctx, group)
        val r = Random(11); val a = org.json.JSONArray()
        for (d in dongs) for (k in 0 until ((d.daeri + d.takson) * (2.0 + r.nextDouble() * 1.6)).toInt()) {
            val tak = r.nextInt(d.daeri + d.takson) >= d.daeri; val w = waitFor(d, r)
            a.put(Share.wire(group.code, CallPoints.Point("${d.name} 다른 기사 $k", at(1 + r.nextInt(24), if (tak) 8 + r.nextInt(10) else listOf(19, 20, 21, 22, 22, 23, 23, 0, 1, 2)[r.nextInt(10)], r.nextInt(60)),
                w.lat, w.lng, w.name, d.lat + r.nextGaussian() * 0.002, d.lng + r.nextGaussian() * 0.002, d.name, ((d.fare * (if (tak) 2.1 else 1.0)).toInt() + r.nextInt(9) * 1000 - 4000) / 1000 * 1000, takson = tak)))
        }
        Share.saveOthers(ctx, a)
    }
    @Test fun sharePreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        Share.ready = true
        shareShot("share_join", 1152, 2496)
        joinSample(); shareShot("share_group", 1152, 2496)
        shot("demand_together", false, 1152, 2496, together = true)
    }
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) @Test fun shareSmall() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        Share.ready = true; joinSample(); shareShot("share_group_small", 640, 1500); shot("demand_together_small", true, 640, 1700, together = true)
    }
    private fun texts(v: View): List<String> = listOfNotNull((v as? android.widget.TextView)?.text?.toString()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { texts(g.getChildAt(it)) } } ?: emptyList())
    /** 고르는 단추에 적힌 것: 반경, 시간, 요일 순서 */
    private fun picked(v: View) = texts(v).filter { it.endsWith(" ▼") || it.endsWith(" ▲") }.map { it.dropLast(2) }
    private fun tab(v: View, t: String): View? = (v as? android.widget.TextView)?.takeIf { it.text.toString() == t && it.hasOnClickListeners() } ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { tab(g.getChildAt(it), t) } }
    private fun tapOn(v: View, t: String): Boolean {
        if ((v as? android.widget.TextView)?.text?.toString()?.contains(t) == true) {
            var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View
            x?.performClick(); return x != null
        }
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).any { tapOn(g.getChildAt(it), t) } } ?: false
    }

    /** 기사님: "이런 설명은 안넣어도 될것 같은데" — 동네 목록 아래에 셈법 설명 글이 없다. 내 위치를 모를 때만 까닭 한 줄 */
    @Test fun noExplanationUnderList() {
        val bad = listOf("견준 거", "작은 점으로", "뺐어요", "등급 =", "셈에 안")
        val t = texts(demandScreen(Geo.Pt(37.2570, 127.0470, "", "")).second)
        assertTrue(t.toString(), t.any { "인계동" in it })
        assertTrue(t.filter { x -> bad.any { it in x } }.toString(), t.none { x -> bad.any { it in x } })
        val no = texts(demandScreen(null).second)
        assertTrue(no.none { x -> bad.any { it in x } })
        assertEquals(1, no.count { "내 위치를 아직 몰라서" in it })
    }

    private fun demandScreen(here: Geo.Pt?, auto: Boolean = false, times: Int = 1): Pair<MainActivity, View> {
        CallPoints::class.java.declaredMethods.first { it.name == "save" }.apply { isAccessible = true }.invoke(CallPoints, ctx, sample(times))
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup().get()
        MainActivity::class.java.getDeclaredField("memoHere").apply { isAccessible = true }.set(act, here)
        MainActivity::class.java.getDeclaredField("demandAuto").apply { isAccessible = true }.set(act, auto)
        MainActivity::class.java.getDeclaredMethod("handleIntent", Intent::class.java).apply { isAccessible = true }.invoke(act, Intent(ctx, MainActivity::class.java).putExtra("open", "demand"))
        MainActivity::class.java.getDeclaredMethod("render").apply { isAccessible = true }.invoke(act)
        return act to act.window.decorView
    }
    private fun rows(root: View) = texts(root).filter { Regex("""^[가-힣]+[동읍면]  """).containsMatchIn(it) }
    private fun kms(root: View) = rows(root).map { r -> Regex("""  ([\d.]+)(km|m)( ·|$)""").find(r)!!.let { it.groupValues[1].toDouble() * if (it.groupValues[2] == "m") 0.001 else 1.0 } }

    /** 처음에는 내 위치에서 반경 3km 안의 동네만 (기사님: "너무 넓게 표시됨 반경 3km로 해줘") */
    @Test fun onlyWithin3km() {
        val (_, root) = demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", ""))
        val near = rows(root); assertTrue("$near", near.any { it.startsWith("인계동") } && near.none { it.startsWith("반송동") })
        assertTrue("${kms(root)}", kms(root).all { it <= 3.0 })
        assertEquals("반경 3km", picked(root).first())
        // 전체 보기로 바꾸면 먼 동네도
        with(Store) { ctx.demandKm = 0.0 }
        assertTrue(rows(demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", "")).second).any { it.startsWith("반송동") })
    }
    // ---- 기사님(1/1): "내 위치가 이동이 안되니?" ----
    /** 위치 장치는 화면(Activity)마다 따로라서, 시험할 화면의 것에 넣어야 한다 */
    private var gpsOf: android.content.Context? = null
    private val lm get() = shadowOf((gpsOf ?: ctx).getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager)
    private fun render(act: MainActivity) { MainActivity::class.java.getDeclaredMethod("render").apply { isAccessible = true }.invoke(act); shadowOf(android.os.Looper.getMainLooper()).idle() }
    private fun gpsOn(of: android.content.Context) { gpsOf = of; shadowOf(ctx).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION); lm.setProviderEnabled("gps", true); lm.setProviderEnabled("network", true) }
    private fun fix(lat: Double, lng: Double, by: String = "gps", acc: Float = 8f, sec: Long = 10) {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(sec))
        lm.simulateLocation(android.location.Location(by).apply { latitude = lat; longitude = lng; accuracy = acc; time = System.currentTimeMillis(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() })
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }
    private fun listeners() = lm.getLocationUpdateListeners("gps").size + lm.getLocationUpdateListeners("network").size
    private fun <T> priv(act: MainActivity, f: String): T = @Suppress("UNCHECKED_CAST") (MainActivity::class.java.getDeclaredField(f).apply { isAccessible = true }.get(act) as T)
    private fun web(act: MainActivity, f: String = "demandWeb") = priv<android.webkit.WebView>(act, f)
    private fun lastJs(act: MainActivity, f: String = "demandWeb") = shadowOf(web(act, f)).lastEvaluatedJavascript.orEmpty()

    /** 걸어가면 점·반경·거리·목록이 다 따라온다. 화면을 떠나거나 앱이 뒤로 가면 GPS 를 끈다 */
    @Test fun myPlaceFollowsMe() {
        val (act, root) = demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", "")); gpsOn(act); render(act)
        web(act).let { shadowOf(it).webViewClient.onPageFinished(it, "") }
        fix(37.2655, 127.0325)
        fun row() = rows(root).firstOrNull { it.startsWith("인계동") }
        val r0 = row(); assertTrue("${rows(root)}", r0 != null)
        // 60m: 점만 움직이고 목록은 그대로
        fix(37.26604, 127.0325); assertTrue(lastJs(act), lastJs(act) == "moveMe(37.26604,127.0325);"); assertEquals(r0, row())
        // 1km 넘게: 거리도 다시, 동네 동그라미는 다시 그리지 않음
        for (i in 1..12) fix(37.26604 + i * 0.001, 127.0325)
        assertTrue("$r0 → ${row()}", row() != null && row() != r0); assertTrue(lastJs(act), lastJs(act).startsWith("around(37.27")); assertTrue("지도를 억지로 옮김", lastJs(act).endsWith(",false);"))
        // 다른 도시로: 목록이 그 동네들로
        fix(37.2050, 127.0700); assertTrue("${rows(root)}", rows(root).none { it.startsWith("인계동") } && rows(root).any { it.startsWith("반송동") })
        assertTrue(listeners() > 0)
        MainActivity::class.java.getDeclaredMethod("onPause").apply { isAccessible = true }.invoke(act); assertEquals("뒤로 가도 GPS 가 켜져 있음", 0, listeners())
    }

    /** 고르는 목록을 펼쳐 둔 동안은 그대로 있다가, 접으면 지금 자리로 */
    @Test fun openPickListIsNotDisturbed() {
        val (act, root) = demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", "")); gpsOn(act); render(act); fix(37.2655, 127.0325); val r0 = rows(root)
        tab(root, "반경 3km ▼")!!.performClick(); val v = tab(root, "반경 5km"); assertTrue(v != null)
        fix(37.2750, 127.0325); assertTrue("펼친 목록을 다시 그림", tab(root, "반경 5km") === v)
        tab(root, "반경 3km ▲")!!.performClick(); shadowOf(android.os.Looper.getMainLooper()).idle(); assertTrue(rows(root) != r0)
        MainActivity::class.java.getDeclaredMethod("goBack").apply { isAccessible = true }.invoke(act)
        assertEquals("화면을 떠났는데 실시간 GPS 가 켜져 있음", 0, lm.getLocationUpdateListeners("gps").size)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(40)); assertEquals("한 번 읽기도 30초 안에 끝나야 함", 0, listeners())
    }

    /** 전에 다른 곳에서 열어 봤어도 지금 자리부터. 위치를 몰랐다가 잡히면 지도를 그리로 맞춘다 */
    @Test fun startsFromWhereIAmNow() {
        val (act, root) = demandScreen(Geo.Pt(37.2050, 127.0700, "현재 위치", "")); assertTrue(rows(root).any { it.startsWith("반송동") })
        gpsOn(act); fix(37.2655, 127.0325); render(act); assertTrue("${rows(root)}", rows(root).any { it.startsWith("인계동") } && rows(root).none { it.startsWith("반송동") })
    }
    @Test fun firstFixMovesTheMap() {
        val (act, root) = demandScreen(null); gpsOn(act); render(act); web(act).let { shadowOf(it).webViewClient.onPageFinished(it, "") }
        assertTrue(texts(root).any { "내 위치를 아직 몰라서" in it }); fix(37.2655, 127.0325)
        assertTrue(lastJs(act), lastJs(act).startsWith("around(37.2655,127.0325,") && lastJs(act).endsWith(",true);")); assertTrue(texts(root).none { "내 위치를 아직 몰라서" in it })
    }

    /** 기지국 위치는 어긋나서 GPS 가 있으면 무시, GPS 자리에서 정말 멀어졌을 때만 */
    @Test fun networkJitterDoesNotMoveDot() {
        gpsOn(ctx); val got = ArrayList<Geo.Pt>(); val stop = Loc.watch(ctx) { got += it }
        fix(37.2655, 127.0325); fix(37.2700, 127.0325, "network", 30f, sec = 5); assertEquals(1, got.size)               // GPS 5초 뒤
        fix(37.2670, 127.0325, "network", 400f, sec = 60); assertEquals(1, got.size)                                      // 오차 400m 안
        fix(37.2800, 127.0325, "network", 100f, sec = 60); assertEquals(37.28, got.last().lat, 1e-9); fix(37.2810, 127.0325); assertEquals(3, got.size)
        stop(); fix(37.3, 127.0325); assertEquals(3, got.size)
    }

    /** 지도 메모: 화면을 켜 둔 채 이동한 뒤 [현재위치에 글쓰기] 는 지금 자리에 저장 */
    @Test fun memoIsWrittenWhereIAmNow() {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "memo")).setup().get(); gpsOn(act); fix(37.2655, 127.0325); render(act)
        web(act, "memoWeb").let { shadowOf(it).webViewClient.onPageFinished(it, "") }
        fix(37.2800, 127.0500); assertEquals("setMe(37.28,127.05,false);", lastJs(act, "memoWeb"))
        assertEquals(37.28, priv<Geo.Pt>(act, "memoHere").lat, 1e-9)
    }

    /** 들어가면 지금 요일·시간이 골라져 있다 (기사님: "현재 요일 시간 맞춰서"). 새벽은 전날 요일로 */
    @Test fun slotAndWeekFollowNow() {
        fun now(d: Int, h: Int) { Demand.clock = { at(d, h, 30) } }
        now(26, 17); assertEquals(Demand.Slot.H16 to Demand.Week.SAT, Demand.nowSlot() to Demand.nowWeek(6))
        now(26, 18); assertEquals(Demand.Slot.H18, Demand.nowSlot()); now(26, 19); assertEquals(Demand.Slot.H18, Demand.nowSlot()); now(26, 20); assertEquals("20~22시", Demand.nowSlot().label)
        (0..23).forEach { h -> now(26, h); assertTrue(Demand.nowSlot().has(h)) }
        now(27, 1); assertEquals(Demand.Slot.H0 to Demand.Week.SAT, Demand.nowSlot() to Demand.nowWeek(6))   // 토요일 밤 1시 반
        now(27, 3); assertEquals(Demand.Slot.H2 to Demand.Week.SAT, Demand.nowSlot() to Demand.nowWeek(6))
        now(27, 7); assertEquals(Demand.Slot.H6 to Demand.Week.SUN, Demand.nowSlot() to Demand.nowWeek(6))
        now(23, 22); assertEquals(Demand.Slot.H22 to Demand.Week.WED, Demand.nowSlot() to Demand.nowWeek(6))
        // 화면: 고른 칸에 그대로 나온다
        val root = demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", ""), auto = true, times = 8).second
        val t = texts(root)
        assertEquals(listOf("반경 3km", "22~24시", "수요일"), picked(root))
        assertTrue("$t", t.none { "매긴 등급이에요" in it })
    }
    /** 요일은 하나씩 (기사님: "월~목 하지말고 요일별로"), 고르는 칸은 창이 아니라 바로 아래로 펼쳐진다 ("탭설정은 이런식으로", "모든 탭설정") */
    @Test fun picksFoldOutUnderButtons() {
        assertEquals(listOf("모든 요일", "월요일", "화요일", "수요일", "목요일", "금요일", "토요일", "일요일"), Demand.Week.values().map { it.label })
        // 12월 7일(월)부터 이레 동안 하루 한 콜 → 요일마다 딱 그날 것만
        val week = (7..13).map { pt("수원시 가동", at(it, 20)) }
        Demand.Week.values().drop(1).forEachIndexed { i, w ->
            assertEquals(w.label, 1, Demand.of(week, false, week = w).total)
            Demand.clock = { at(7 + i, 20) }; assertEquals(w, Demand.nowWeek(6))
        }
        Demand.clock = { at(23, 22, 30) }   // 수요일 밤
        val root = demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", ""), auto = true, times = 8).second
        fun tap(t: String) { (tab(root, t) ?: error("$t 없음: ${texts(root)}")).performClick(); shadowOf(android.os.Looper.getMainLooper()).idle() }
        assertTrue(texts(root).none { "✓" in it || "월~목" in it })
        tap("수요일 ▼"); assertTrue(texts(root).any { it == "수요일 (오늘)  ✓" } && tab(root, "일요일") != null)
        tap("22~24시 ▼"); assertNull(tab(root, "일요일")); assertTrue(texts(root).any { it == "22~24시 (지금)  ✓" })   // 한 번에 하나만 펼친다
        tap("22~24시 ▲"); assertTrue(texts(root).none { "  ✓" in it })                                                       // 다시 누르면 닫힌다
        tap("수요일 ▼"); tap("화요일"); assertEquals(listOf("반경 3km", "22~24시", "화요일"), picked(root)); assertTrue(texts(root).none { "  ✓" in it })
        tap("22~24시 ▼"); tap("20~22시"); assertEquals(listOf("반경 3km", "20~22시", "화요일"), picked(root))
        tap("반경 3km ▼"); tap("반경 10km"); assertEquals(listOf("반경 10km", "20~22시", "화요일"), picked(root)); assertEquals(10.0, with(Store) { ctx.demandKm }, 0.0)
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
    }

    /** 설정에서 하나만 고르는 칸은 모두 펼침 목록 (기사님: "여기도 바꿔줘"). 다른 칸에 쓰던 글은 안 지워진다 */
    @Test fun settingsPicksFoldOut() {
        val root = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "settings")).setup().get().window.decorView
        fun tap(t: String) { (tab(root, t) ?: error("$t 없음: ${texts(root)}")).performClick(); shadowOf(android.os.Looper.getMainLooper()).idle() }
        fun edits(v: View): List<android.widget.EditText> = listOfNotNull(v as? android.widget.EditText) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { edits(g.getChildAt(it)) } } ?: emptyList())
        assertTrue(texts(root).none { "  ✓" in it })
        edits(root).first().setText("123456")   // 저장 누르기 전
        with(Store) {
            tap("0.7km  ▼"); assertTrue("0.7km  ✓" in texts(root)); assertTrue(tab(root, "제한없음") != null)
            tap("5분  ▼"); assertNull(tab(root, "제한없음")); assertTrue("0.7km  ▼" in texts(root))      // 한 번에 하나만
            tap("30초"); assertEquals(30, ctx.bubbleKeepSec); assertTrue("30초  ▼" in texts(root))
            tap("0.7km  ▼"); tap("1km"); assertEquals(1.0, ctx.reachKm, 0.0); assertTrue("1km  ▼" in texts(root))
            tap("1km  ▼"); tap("1km  ▲"); assertTrue(texts(root).none { "  ✓" in it })                          // 다시 누르면 닫힌다
            val days = if (ctx.callKeepDays == 0) "끔" else "${ctx.callKeepDays}일"
            tap("$days  ▼"); tap("30일"); assertEquals(30, ctx.callKeepDays)
            tap("%02d시  ▼".format(ctx.dayStartHour)); tap("09시"); assertEquals(9, ctx.dayStartHour)
            assertEquals("123456", edits(root).first().text.toString())
            tap("30초  ▼"); tap("5분"); assertEquals(300, ctx.bubbleKeepSec)
        }
    }

    /** 몰라도 되는 설명 글은 두지 않는다 (기사님: "굳이 사용자가 몰라도 되는 문구 다빼"). 돈·기록을 잃을 수 있는 것만 짧게 */
    @Test fun noNeedlessSentences() {
        for (scr in listOf("settings", "log", "edit", "search", "trash", "paste", "memo", "auto", "calls", "demand", "")) {
            val root = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", scr)).setup().get().window.decorView
            val long = texts(root).filter { t -> t.length > 34 && !t.startsWith("1)") && Regex("(요|세요|돼요|예요)[.)]?$").containsMatchIn(t.trim()) }
            assertEquals("$scr 화면", emptyList<String>(), long)
        }
    }

    /** 일지 입력의 프로그램 칸도 아래로 펼쳐진다. 쓰던 글은 그대로 */
    @Test fun programFoldsOutInEditor() {
        Store.upsertTrip(ctx, Store.Trip(id = 1, time = at(5, 20), origin = "인계동", dest = "망포동", program = "로지", fare = 20000))
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "edit").putExtra("trip", 1L)).setup().get()
        val root = act.window.decorView
        fun edits(v: View): List<android.widget.EditText> = listOfNotNull(v as? android.widget.EditText) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { edits(g.getChildAt(it)) } } ?: emptyList())
        edits(root).first { it.text.toString() == "망포동" }.setText("영통동")
        edits(root).first { it.text.toString() == "로지" }.performClick()
        assertTrue("${texts(root)}", texts(root).any { it == "로지  ✓" } && texts(root).any { it == "▲" })
        tab(root, "콜마너")!!.performClick()
        assertTrue(texts(root).none { "  ✓" in it } && texts(root).any { it == "▼" })
        assertTrue(edits(root).any { it.text.toString() == "콜마너" } && edits(root).any { it.text.toString() == "영통동" })
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
    }

    /** 콜이 모자라면 더 넓은 기록으로 등급을 매기되, 버튼은 지금 요일·시간 그대로 (기사님: "이건 왜 안바껴?") */
    @Test fun autoWidensWhenFewCalls() {
        val dongs = listOf("가나동", "다라동", "마바동", "사아동", "자차동")
        fun calls(days: List<Int>, h: Int) = dongs.flatMap { d -> days.flatMap { day -> List(2) { pt("수원시 x동", at(day, h, it * 20), wait = "수원시 $d") } } }
        fun auto(l: List<CallPoints.Point>) = Demand.best(l, false, Demand.Slot.H18, Demand.Week.SAT, 6, 0.0) { true }.let { it.slot to it.week }   // 토요일 저녁
        assertEquals(Demand.Slot.H18 to Demand.Week.SAT, auto(calls(listOf(5, 12, 19), 19)))
        assertEquals(Demand.Slot.H18 to Demand.Week.ALL, auto(calls(listOf(7, 8, 9), 19)))
        assertEquals(Demand.Slot.ALL to Demand.Week.SAT, auto(calls(listOf(5, 12, 19), 23) + calls(listOf(7, 8, 9), 23)))
        assertEquals(Demand.Slot.ALL to Demand.Week.ALL, auto(calls(listOf(7, 8, 9), 23)))
        assertEquals(Demand.Slot.ALL to Demand.Week.ALL, auto(emptyList()))
        // 토요일 저녁 콜이 충분한 동네는 모자란 동네와 섞여 있어도 그 콜로 매긴다 (기사님 화면: 50콜이나 있는데 모든 요일로 매김)
        val sat = List(9) { pt("수원시 x동", at(listOf(5, 12, 19)[it / 3], 19, it % 3 * 10), 30000, wait = "수원시 가나동") }   // 3시간 9콜 × 3만원
        val r = Demand.best(calls(listOf(7, 8, 9), 19) + sat, false, Demand.Slot.H18, Demand.Week.SAT, 6, 0.0) { true }.r
        assertEquals("가나동", r.graded[0].short); assertEquals('S', r.graded[0].grade); assertEquals(9, r.graded[0].n); assertEquals(3.0, r.graded[0].perHour, 1e-9)
        assertEquals(listOf(true, false, false, false, false), r.graded.map { it.own })
        // 화면에도 한 줄로
        Demand.clock = { at(26, 10) }   // 토요일 낮: 대리 콜이 거의 없다
        val root = demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", ""), auto = true).second; val t = texts(root)
        assertEquals(listOf("반경 3km", "10~12시", "토요일"), picked(root))
        assertTrue("$t", t.any { it.startsWith("콜이 모자라서 모든 요일·시간으로 매긴 등급") })
    }
    /** 반경 안에 등급 난 곳이 없으면 가장 가까운 세 곳, 내 위치를 모르면 전체 */
    @Test fun nothingNearShowsClosest() {
        val far = demandScreen(Geo.Pt(37.40, 127.25, "현재 위치", "")).second
        assertTrue("${texts(far)}", texts(far).any { "반경 3km 안에는 등급 난 동네가 없어요" in it })
        assertEquals(3, rows(far).size); assertEquals(kms(far).sorted(), kms(far))
        val unknown = demandScreen(null).second
        assertTrue(rows(unknown).size > 5 && texts(unknown).any { "내 위치를 아직 몰라서 전체를" in it })
    }
    /** 세종은 구·군이 없어 동 이름만 저장된다 → "세종시"로 */
    @Test fun sejongHasCityName() {
        assertEquals("세종시", Demand.of(List(3) { pt("나성동", at(1 + it, 20), takson = true, lat = 36.487, lng = 127.258) }, true).graded[0].city)
        assertEquals("", Demand.of(List(3) { pt("가나동", at(1 + it, 20), takson = true) }, true).graded[0].city)
    }

    /** 동네를 누르면 길찾기 칸이 나오고, 지도앱을 누르면 지금 위치 → 콜이 가장 몰린 자리로 열린다. 가까우면 도보, 멀면 대중교통 */
    @Test fun tapAreaOpensRoute() {
        with(Store) { ctx.demandKm = 0.0 }   // 멀리 있는 동네까지 보기
        val (act, root) = demandScreen(Geo.Pt(37.2655, 127.0325, "현재 위치", ""))   // 인계동
        assertTrue(texts(root).none { "길찾기" in it })
        fun open(dong: String, app: String): String {
            assertTrue(tapOn(root, "$dong  ")); assertTrue(texts(root).any { it == "$dong 길찾기" })
            assertTrue(tapOn(root, app)); return shadowOf(act).nextStartedActivity.data.toString()
        }
        val near = open("인계동", "🚶카카오")
        assertTrue(near, near.startsWith("kakaomap://route?ep=37.26") && near.endsWith("by=FOOT") && "sp=" !in near)
        val far = open("반송동", "🚌네이버")
        assertTrue(far, far.startsWith("nmap://route/public?dlat=37.20") && "dlng=127.07" in far)
        // 가까운순: 내가 있는 인계동이 맨 위
        assertTrue(tapOn(root, "⇅ 등급순"))
        val l = rows(root); assertTrue("$l", l.size > 5 && l[0].startsWith("인계동"))
        assertEquals(kms(root).sorted(), kms(root))
        assertTrue(texts(root).any { it == "반송동 길찾기" })   // 순서를 바꿔도 고른 동네는 그대로
    }

    /** 길찾기로 갈 자리: 동네 가운데가 아니라 콜이 몰린 곳. 멀리 떨어진 한두 콜에 끌려가지 않는다 */
    @Test fun spotIsWhereCallsCluster() {
        val hot = List(8) { 37.2650 + it * 0.0001 to 127.0320 }; val else1 = List(5) { 37.2500 + it * 0.003 to 127.0100 + it * 0.004 }
        val s = Demand.spot(hot + else1)
        assertEquals(37.26535, s.first, 0.0004); assertEquals(127.0320, s.second, 0.0004)
        assertEquals(37.1 to 127.1, Demand.spot(listOf(37.1 to 127.1)))
    }

    /** 서버를 만들기 전에는 [내 콜만]·모임 화면이 안 보이고, 대리·탁송 칸에 콜 수를 안 쓴다 */
    @Test fun shareHiddenUntilServer() {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "demand")).setup().get()
        val t = texts(act.window.decorView)
        assertTrue("$t", "대리" in t && "탁송" in t)
        assertTrue("$t", t.none { "내 콜만" in it || "다 같이" in it || "모임" in it })
    }

    private fun shareShot(name: String, w: Int, h: Int) {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "share")).setup().get()
        val root = act.window.decorView
        repeat(2) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp))
        File("build/screens").mkdirs(); File("build/screens/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun demandPreview() {
        shot("demand_daeri", false, 1152, 2496); shot("demand_takson", true, 1152, 2496, all = true); shot("demand_takson3", true, 1152, 2496)
        shot("demand_now", false, 1152, 2496, now = at(26, 22, 10), times = 8); shot("demand_nowtak", true, 1152, 2496, now = at(26, 17, 10), times = 4); shot("demand_widen", false, 1152, 2496, now = at(26, 10))
        shot("demand_long", false, 1152, 5200, all = true)
        shot("demand_pick", false, 1152, 2496, pick = "수원시 팔달구 인계동"); shot("demand_near", false, 1152, 2496, pick = "수원시 영통구 망포동", near = true)
    }
    @Test fun demandFolds() {
        shot("demand_fold_week", false, 1152, 2496, now = at(26, 22, 10), times = 5, open = "토요일")
        shot("demand_fold_slot", true, 1152, 2496, now = at(26, 10, 10), times = 5, open = "10~12시")
        shot("demand_fold_km", false, 1152, 2496, now = at(26, 22, 10), times = 5, open = "반경")
        shot("demand_closed", false, 1152, 3300, now = at(26, 22, 10), times = 5)
    }
    /** 기사님 폰 겉화면: 동네가 하나뿐이면 지도가 남는 자리를 다 쓴다 / 여럿이면 두 줄까지 보인다 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun demandCover() {
        shot("demand_fill1", false, 968, 2155, now = at(26, 7, 10), times = 5, rad = 1.15)
        shot("demand_fill2", false, 968, 2155, now = at(26, 22, 10), times = 5)
        shot("demand_fill9", false, 968, 2155, now = at(26, 22, 10), times = 5, rad = 20.0)
        shot("demand_fill0", true, 968, 2155, now = at(26, 22, 10), times = 5, rad = 3.0, pick = "수원시 팔달구 인계동")
    }
    /** 불필요한 글을 뺀 만큼 지도가 커진다 (기사님: "불필요한거 지웠으면 지도를 늘려야지"). 목록을 펼쳐도 지도 크기는 그대로 */
    @Config(qualifiers = "w369dp-h821dp-420dpi") @Test fun mapFillsRoom() = mapRoom(2155) { root, lay ->
        fun map() = find(root)!!.height
        // 동네 하나: 내용이 화면을 딱 채운다 (아래에 빈자리도, 밀어야 보이는 것도 없다)
        val page = find(root)!!.parent as ViewGroup; val one = map()
        assertEquals("${texts(root)}", (page.parent as View).height, page.height)
        assertEquals(page.height - page.paddingBottom, page.getChildAt(page.childCount - 1).bottom)
        assertTrue("지도 $one", one > 2155 * 0.56)
        // 목록을 펼치면 지도 크기는 그대로, 닫아도 그대로
        tab(root, texts(root).first { it.startsWith("반경") && it.endsWith("▼") })!!.performClick(); lay(); assertEquals(one, map())
        tab(root, texts(root).first { it.startsWith("반경") && it.endsWith("▲") })!!.performClick(); lay(); assertEquals(one, map())
        // 동네가 많아도 예전(53%)보다 크다
        tab(root, texts(root).first { it.startsWith("반경") && it.endsWith("▼") })!!.performClick(); lay(); tab(root, "반경 20km")!!.performClick(); lay()
        assertTrue("지도 ${map()}", map() > 2155 * 0.53)
    }
    /** 분할 화면처럼 짧은 화면: 지도가 화면을 다 가리지 않고 아래 제목이 보인다 */
    @Config(qualifiers = "w369dp-h457dp-420dpi") @Test fun mapFitsShortScreen() = mapRoom(1200) { root, _ ->
        val m = find(root)!!; val page = m.parent as ViewGroup
        assertTrue("지도 끝 ${m.bottom} / ${(page.parent as View).height}", m.bottom < (page.parent as View).height)
    }
    private fun mapRoom(h: Int, check: (View, () -> Unit) -> Unit) {
        CallPoints::class.java.declaredMethods.first { it.name == "save" }.apply { isAccessible = true }.invoke(CallPoints, ctx, sample(5))
        Demand.clock = { at(26, 7, 10) }
        with(Store) { ctx.demandKm = 1.15 }   // 동네 하나만 든다
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup().get()
        MainActivity::class.java.getDeclaredField("memoHere").apply { isAccessible = true }.set(act, Geo.Pt(37.2570, 127.0420, "현재 위치", ""))
        MainActivity::class.java.getDeclaredMethod("handleIntent", Intent::class.java).apply { isAccessible = true }.invoke(act, Intent(ctx, MainActivity::class.java).putExtra("open", "demand"))
        MainActivity::class.java.getDeclaredMethod("render").apply { isAccessible = true }.invoke(act)
        val root = act.window.decorView
        val lay = { repeat(3) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(968, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 968, h)
        } }
        lay(); check(root, lay)
    }
    /** 펼친 화면 / 작은 화면 + 큰 글씨 */
    @Config(qualifiers = "w673dp-h841dp-420dpi") @Test fun demandWide() = shot("demand_wide", false, 1767, 2208, now = at(26, 19, 10), times = 5)
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) @Test fun demandSmall() = shot("demand_small", false, 640, 1700, pick = "수원시 팔달구 인계동")

    private fun shot(name: String, tak: Boolean, w: Int, h: Int, together: Boolean = false, pick: String = "", near: Boolean = false, all: Boolean = false, now: Long = 0L, times: Int = 1, open: String = "", rad: Double = 3.0) {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        with(Store) { ctx.demandKm = if (all) 0.0 else rad }
        CallPoints::class.java.declaredMethods.first { it.name == "save" }.apply { isAccessible = true }.invoke(CallPoints, ctx, sample(times))
        val out = File("build/screens").apply { mkdirs() }
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup().get()
        fun set(f: String, v: Any) = MainActivity::class.java.getDeclaredField(f).apply { isAccessible = true }.set(act, v)
        set("demandTakson", tak); set("demandTogether", together); set("demandPick", pick); set("demandNear", near); set("demandAuto", now > 0); if (now > 0) Demand.clock = { now }; set("memoHere", Geo.Pt(37.2570, 127.0420, "현재 위치", ""))
        MainActivity::class.java.getDeclaredMethod("handleIntent", Intent::class.java).apply { isAccessible = true }.invoke(act, Intent(ctx, MainActivity::class.java).putExtra("open", "demand"))
        MainActivity::class.java.getDeclaredMethod("render").apply { isAccessible = true }.invoke(act)
        val root = act.window.decorView
        if (open.isNotEmpty()) assertTrue(tab(root, texts(root).first { it.startsWith(open) && it.endsWith("▼") })!!.performClick())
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
            .put("js", Demand.js(CallPoints.all(ctx).let { if (together) Share.merge(group.code, it, Share.others(ctx)) else it }.let { l -> if (now > 0) Demand.best(l, tak, Demand.nowSlot(), Demand.nowWeek(6), 6, 0.7) { Geo.kmBetween(Geo.Pt(37.2570, 127.0420, "", ""), Geo.Pt(it.lat, it.lng, "", "")) <= 3 }.r else Demand.of(l, tak) }, tak, all) + (if (all) "" else "around(37.2570,127.0420,3.0,true);") + "setMe(37.2570,127.0420,false);" + if (pick.isEmpty()) "" else "keepArea(${Demand.quote(pick)});").toString())
        assertTrue(m.width > 0 && m.height > 0)
    }
    private fun find(v: View): View? = if (v.tag == "demandMap") v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
}
