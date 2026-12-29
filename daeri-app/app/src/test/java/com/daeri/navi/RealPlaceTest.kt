package com.daeri.navi

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.net.HttpURLConnection
import java.net.URL

/**
 * 기사님이 "위치 틀림"이라고 알려준 주소들 — 실제 카카오 지도로 찾아서 맞는 동네에 찍히는지 전부 확인.
 * 하나를 고치다 예전 것이 다시 틀어지면 여기서 걸린다 (올리기 전 check.sh 에서 NET=1 로 돈다).
 */
@RunWith(RobolectricTestRunner::class)
class RealPlaceTest {
    private val suwon = Geo.Pt(37.2636, 127.0286, "", "")
    private val yongin = Geo.Pt(37.2747, 127.1157, "", "")
    private val uiwang = Geo.Pt(37.3447, 126.9683, "", "")

    /** 주소 원문, 찍힌 곳 동네 이름에 모두 들어 있어야 하는 낱말, 그때 기사님 위치 */
    private data class Case(val raw: String, val want: List<String>, val near: Geo.Pt? = null)

    private val cases = listOf(
        Case("율전동 국수파동", listOf("수원", "장안구")),
        Case("인계동 무더위쉼터 NH농협은행문화로지점", listOf("수원", "팔달구", "인계동")),
        Case("인계동 코지", listOf("수원", "팔달구"), suwon),
        Case("중동 미향포차", listOf("용인"), yongin),
        Case("봉담읍 대박고기집", listOf("화성", "봉담")),
        Case("청계동 457", listOf("의왕"), uiwang),
        Case("인천 영종구 중산동)영종도하늘도시KCC", listOf("인천", "중산동")),
        Case("종로6가 JW메리어트동대문스퀘어서울", listOf("서울", "종로구")),
        Case("경기 수원시 평동 수원평동", listOf("수원", "권선구")),
        Case("부천 삼정동 366-1", listOf("부천")),
        Case("충북 청주시 성화동)청주구룡산로24", listOf("청주")),
        Case("30일9시/용인 금어로276", listOf("용인")),
        Case("대전.송강동 176-9", listOf("대전", "유성구")),
        Case("충남 당진시 대덕동)당진시대덕1로 102-57", listOf("당진")),
        Case("경기 수원 영통구 영통동 신나무실5단지주공아파트 514동", listOf("수원", "영통구")),
        Case("탁송)매송고색로882", listOf("수원", "권선구"), suwon),
        Case("강원 춘천시 석사동)춘천시 스무숲3길 6/톨포", listOf("춘천")),
        Case("(진도군)지산면길은리·톨포]진도군길은길50-2", listOf("진도")),
        Case("(성동구)+옥수동한남하이츠", listOf("서울", "성동구")),
        Case("경기 오산시 내삼미로 142", listOf("오산")),
        Case("서울 중구 쌍림동", listOf("서울", "중구")),
        Case("수원kcar [홍길동]", listOf("수원", "권선구", "서둔동"), suwon),
        Case("수원 벌터로29-1 성능장", listOf("수원", "권선구", "서둔동"), suwon),
    )

    private fun region(lat: Double, lng: Double): String {
        val con = URL("https://dapi.kakao.com/v2/local/geo/coord2regioncode.json?x=$lng&y=$lat").openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "KakaoAK ${BuiltIn.rest}")
        val d = JSONObject(con.inputStream.bufferedReader().readText()).getJSONArray("documents")
        return (0 until d.length()).joinToString(" / ") { i ->
            val o = d.getJSONObject(i); "${o.optString("address_name")}"
        }
    }

    @Test fun allReportedPlaces() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        val bad = ArrayList<String>()
        for (c in cases) {
            Geo.testNear = c.near
            val q = CallParser.candidates(c.raw).ifEmpty { listOf(c.raw) }
            val p = runCatching { Geo.resolve(app, q) ?: Geo.resolve(app, q, allowArea = true) }.getOrNull()
            val r = p?.let { runCatching { region(it.lat, it.lng) }.getOrDefault("?") } ?: "못 찾음"
            val ok = p != null && c.want.all { it in r }
            println("NETCHK ${if (ok) "OK " else "XX "} ${c.raw} → $r  [${p?.label}]")
            if (!ok) bad += "${c.raw} → $r (원했던 곳: ${c.want.joinToString(" ")})"
        }
        Geo.testNear = null
        assertTrue("위치 틀림:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** 같은 동네에 같은 이름이 두 곳 (매탄동 성일아파트 1199 / 810-4): 내 위치(영통구청 근처)에서 가까운 810-4 로 */
    @Test fun sameNameNearest() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(37.2597, 127.0466, "", "")   // 영통구청 근처 (기사님 대기 위치)
        val p = Geo.resolve(app, CallParser.candidates("매탄동 성일아파트 204동"))
        Geo.testNear = null
        assertTrue("매탄동 성일아파트 → $p", p != null && Math.abs(p.lat - 37.2653) < 0.003 && Math.abs(p.lng - 127.0441) < 0.004)
    }

    /** 카카오 배정 완료 "영통동 / 수원영통동 노상주차장 - 가로등형 전기차충전소" → 영통동 안 (동 이름만으로 잡히지 않게) */
    @Test fun chargerOrigin() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(37.2516, 127.0730, "", "")
        val p = Geo.resolve(app, CallParser.candidates("영통동 수원영통동 노상주차장 - 가로등형 전기차충전소"))
        Geo.testNear = null
        println("CHARGER " + p)
        assertTrue("충전소 → $p", p != null && "충전" in (p.label + p.query))
    }

    /** 카카오에 없는 가게 "인계동 청화대": 동 기준점(경계 쪽) 말고 번화가(나혜석거리 근처)로 대략 */
    @Test fun unknownShopBusyArea() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(37.2636, 127.0286, "", "")
        val p = Geo.resolve(app, CallParser.candidates("인계동 청화대"), allowArea = true)
        Geo.testNear = null
        println("CHH " + p)
        // 나혜석거리 (인계동 1140) 37.2640, 127.0330 에서 600m 안
        assertTrue("인계동 청화대 → $p", p != null && Math.abs(p.lat - 37.2640) < 0.005 && Math.abs(p.lng - 127.0330) < 0.006)
    }

    /** 카카오 배정 완료 "궐동 / 궐동제3공영주차장" (오산) */
    @Test fun gwoldongParking() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(37.1585, 127.0590, "", "")   // 오산 궐동
        val p = Geo.resolve(app, CallParser.candidates("궐동 궐동제3공영주차장"))
        Geo.testNear = null
        println("GWOL " + p)
        assertTrue("궐동제3공영주차장 → $p", p != null && "공영주차장" in p.label && Math.abs(p.lat - 37.158) < 0.02)
    }

    /** 이름 끝이 잘려 온 콜 "경기 평택 용이동 평택비전에듀포레푸르" (← 평택비전에듀포레푸르지오아파트) — 서울에서 받았어도 평택으로 */
    @Test fun truncatedAptName() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(37.5262, 126.8756, "", "")   // 양천구 목동
        val p = Geo.resolve(app, CallParser.candidates("경기 평택 용이동 평택비전에듀포레푸르"))
        Geo.testNear = null
        println("TRUNC " + p)
        assertTrue("평택비전에듀포레푸르 → $p", p != null && "에듀포레" in p.label && Math.abs(p.lat - 37.0) < 0.06)
    }

    /** "충남 천안 서북구 쌍용동 쌍용마을 편한커피 간식박스" (카카오에 없음) — 아산 '디저트박스'가 아니라 천안 쌍용동으로 대략 */
    @Test fun cheonanSsangyongArea() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(36.7980, 127.1200, "", "")
        val q = CallParser.candidates("충남 천안 서북구 쌍용동 쌍용마을 편한커피 간식박스")
        assertTrue(q.none { it == "충남 간식박스" })
        val t0 = System.currentTimeMillis()
        val p = Geo.resolve(app, q) ?: Geo.resolve(app, q, allowArea = true)
        val ms = System.currentTimeMillis() - t0
        Geo.testNear = null
        println("SSY " + p + " " + ms + "ms")
        // 휴대폰 기본 찾기가 답이 없어도 오래 붙잡히지 않게 (전에는 60초씩 여섯 번 = 6분)
        assertTrue("$ms ms", ms < 20_000)
        assertTrue("쌍용동 → $p", p != null && Math.abs(p.lat - 36.797) < 0.01 && Math.abs(p.lng - 127.125) < 0.015)
    }

    /** 콜마너 "장군면봉안리토바우안심한우마을" (나성동 대기) — 세종 장군면 봉안리 */
    @Test fun sejongJanggunGlued() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(36.4830, 127.2600, "", "")
        val q = CallParser.candidates("장군면봉안리토바우안심한우마을")
        val p = Geo.resolve(app, q) ?: Geo.resolve(app, q, allowArea = true)
        val d = Geo.resolve(app, CallParser.candidates("(세종시)조치원남리/법인(주소확인필요)"), allowArea = true)
        Geo.testNear = null
        println("JG $q $p / $d")
        assertTrue("장군면 → $p", p != null && Math.abs(p.lat - 36.50) < 0.06 && Math.abs(p.lng - 127.20) < 0.08)
        assertTrue("조치원 → $d", d != null && Math.abs(d.lat - 36.60) < 0.05 && Math.abs(d.lng - 127.30) < 0.05)
    }

    /** 카카오 제휴 "세종시 금남면신촌리 명품한우타운 천사" — 끝의 '천사'는 대리 업체 이름 → 명품한우타운 */
    @Test fun trailingCompanyName() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = Geo.Pt(36.4830, 127.2600, "", "")
        val p = Geo.resolve(app, CallParser.candidates("세종시 금남면신촌리 명품한우타운 천사"))
        Geo.testNear = null
        println("CS $p")
        assertTrue("명품한우타운 → $p", p != null && Math.abs(p.lat - 36.4731) < 0.003 && Math.abs(p.lng - 127.2906) < 0.003)
    }

    /** 대전 궁동에서 받은 "봉명동 판태네정육식당"(카카오에 없음)을 홍성에서 열어도 대전 유성구 봉명동 — 대기위치 기준 */
    @Test fun nearCallPlaceNotPhone() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        Geo.testNear = null
        val q = CallParser.candidates("봉명동 판태네정육식당")
        val gung = Geo.resolve(app, q, allowArea = true, near = Geo.Pt(36.3600, 127.3450, "", ""))
        val hong = Geo.resolve(app, q, allowArea = true, near = Geo.Pt(36.8100, 127.1000, "", ""))
        println("BM $gung / $hong")
        assertTrue("궁동 기준 → $gung", gung != null && "유성구" in gung.label)
        assertTrue("천안 기준 → $hong", hong != null && "천안" in hong.label)
    }

    /** T맵대리 "영통동 호텔발리 2" (수원 영통에서 받음, 6분 운행) — 양주 장흥숲길이 아니라 영통동 발리호텔 */
    @Test fun hotelBaliTrailingNumber() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        val near = Geo.Pt(37.2516, 127.0730, "", "")
        for (raw in listOf("영통동 호텔발리 2", "영통동 호텔발리 2층", "영통동 호텔발리")) {
            val p = Geo.resolve(app, CallParser.candidates(raw), near = near)
            println("BALI $raw → $p")
            assertTrue("$raw → $p", p != null && Geo.kmBetween(p, Geo.Pt(37.25155, 127.07649, "", "")) < 0.2)
        }
    }

    /** 콜에 동네가 적혀 있으면 다른 도시의 같은 이름은 절대 쓰지 않는다 */
    @Test fun neverOtherTown() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        val near = Geo.Pt(37.2516, 127.0730, "", "")
        val bad = ArrayList<String>()
        for ((raw, want) in listOf("권선동 투다리 3호점 2" to "권선동", "인계동 명가 2" to "인계동", "망포동 스타벅스 2" to "망포동", "영통동 별빛나라호프 2" to "영통동",
            "영통동 중앙로 12" to "영통동", "권선동 가구거리 3" to "권선동", "오산 원동 롯데마트 1" to "오산", "봉담읍 상리 45" to "상리", "중동 스타벅스 2" to "수원")) {
            val q = CallParser.candidates(raw)
            val p = Geo.resolve(app, q, near = near) ?: Geo.resolve(app, q, allowArea = true, near = near)
            val r = p?.let { region(it.lat, it.lng) } ?: "못 찾음"
            println("TOWN $raw → $r [${p?.label}]")
            if (want !in r) bad += "$raw → $r [${p?.label}]"
        }
        assertTrue("다른 동네:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** "약 6분 운행"인데 출발지 핀이 55km 떨어진 곳이면 도착지 근처에서 다시 찾는다 */
    @Test fun driveMinutesCheck() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        val near = Geo.Pt(37.2516, 127.0730, "", "")
        val oq = CallParser.candidates("영통동 호텔발리 2"); val dq = CallParser.candidates("수원시 영통구 매탄동 GS25매탄공단점")
        val d = Geo.resolve(app, dq, near = near)!!
        val wrong = Geo.Pt(37.7486, 126.9583, "장흥숲길 2코스", "호텔발리 2")
        val (o2, d2) = Geo.checkPair(app, oq, dq, wrong, d, near, 6)
        println("PAIR $o2 / $d2")
        assertTrue("출발 → $o2", o2 != null && Geo.kmBetween(o2, Geo.Pt(37.25155, 127.07649, "", "")) < 0.2)
        assertTrue("도착은 그대로", d2 == d)
        // 거리가 맞으면 건드리지 않는다
        assertTrue(Geo.checkPair(app, oq, dq, o2, d, near, 6) == (o2 to d))
        // 동네 이름도 없이 찾은 핀이 말이 안 되게 멀고 다시 찾아도 없으면 찍지 않는다
        val (o3, _) = Geo.checkPair(app, listOf("없는가게이름ㅋㅋ"), dq, wrong, d, near, 6)
        assertTrue("$o3", o3 == null)
    }

    /** 기사님 읽기 기록(12월 27일): 동네 이름 뒤 아파트 이름 속 '동' 에서 잘라 읽던 것 — "신동 백서해그랑블", "꿈마을동 아아파트", "현대동 궁아파트" */
    @Test fun dongInsideApartmentName() {
        assumeTrue(System.getenv("NET") == "1")
        val app = RuntimeEnvironment.getApplication()
        val near = Geo.Pt(37.4770, 126.9880, "", "")   // 사당역
        val bad = ArrayList<String>()
        for ((raw, want) in listOf("용인시 기흥구 중동 신동백서해그랑블2차아파트" to "서해그랑블", "경기 안양 동안구 평촌동 꿈마을동아아파트" to "동아", "반포동 반포 현대동궁아파트 전기차충전소" to "동궁")) {
            val p = Geo.resolve(app, CallParser.candidates(raw), allowArea = true, near = near)
            println("INNER $raw → $p / ${p?.let { region(it.lat, it.lng) }}")
            if (p == null || want !in p.toString().replace(" ", "")) bad += "$raw → $p"
        }
        assertTrue("엉뚱한 곳:\n" + bad.joinToString("\n"), bad.isEmpty())
    }
}
