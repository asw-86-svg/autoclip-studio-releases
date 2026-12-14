package com.daeri.navi

import com.daeri.navi.Store.autoToLog
import com.daeri.navi.Store.detectPaused
import com.daeri.navi.Store.kakaoJsKey
import com.daeri.navi.Store.kakaoKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 운행일지 데이터가 사라지지 않는지, 기본 설정이 맞는지 — 버전 올릴 때마다 확인 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()

    private fun call(o: String, d: String, fare: String, accepted: Boolean, src: String = "카카오T 대리") =
        CallInfo(src, o, d, listOf(o), listOf(d), fare, accepted = accepted, capturedAt = now, pkg = "com.kakao.driver")

    @Before fun clean() { Store.clearHistory(ctx) }

    @Test fun 출근_전에는_퇴근_상태() {
        assertTrue(ctx.detectPaused)
    }

    @Test fun 카카오_키_내장() {
        assertEquals(32, ctx.kakaoKey.length)
        assertEquals(32, ctx.kakaoJsKey.length)
    }

    @Test fun 수락한_콜은_자동운행기록에() {
        assertTrue(!ctx.autoToLog)                // 기본: 자동운행기록에 먼저
        Store.setCurrent(ctx, call("가락동 다농마트", "경기 수원시 영통구 매영로 366", "32,000", accepted = true))
        val t = Store.trips(ctx).single()
        assertTrue(!t.confirmed)                  // 자동운행기록에 들어감 (운행일지엔 아직)
        assertEquals(32000, t.fare)
        assertEquals(0, t.commission)            // 카카오 '실제수익'은 이미 수수료 빠진 금액
        assertEquals("카카오대리", t.program)
    }

    @Test fun 같은_콜은_한번만_기록() {
        val c = call("가락동 다농마트", "매영로 366", "32,000", accepted = true)
        Store.setCurrent(ctx, c); Store.setCurrent(ctx, c.copy(capturedAt = now + 60_000))
        assertEquals(1, Store.trips(ctx).size)
    }

    @Test fun 수락_전_콜은_일지에_안들어감() {
        Store.setCurrent(ctx, call("고덕동", "오산시 누읍로 20", "36,800", accepted = false))
        assertEquals(0, Store.trips(ctx).size)
        assertEquals(1, Store.history(ctx).size)
    }

    @Test fun 너무_싼_요금은_기록_안함() {
        Store.setCurrent(ctx, call("인계동", "망포동", "500", accepted = true))
        assertEquals(0, Store.trips(ctx).size)
    }

    @Test fun 자동_청소가_운행일지를_지우지_않음() {
        Store.upsertTrip(ctx, Store.Trip(id = 1, time = now, origin = "a", dest = "b", program = "로지", fare = 20000, confirmed = true))
        Store.upsertTrip(ctx, Store.Trip(id = 2, time = now, origin = "c", dest = "d", program = "", fare = 30000, confirmed = true))
        Store.cleanupJunk(ctx)
        assertEquals(2, Store.trips(ctx).size)
    }

    @Test fun 삭제하면_휴지통으로_되살리기_가능() {
        Store.upsertTrip(ctx, Store.Trip(id = 5, time = now, origin = "a", dest = "b", program = "로지", fare = 20000, confirmed = true))
        Store.deleteTrip(ctx, 5)
        assertEquals(0, Store.trips(ctx).size)
        assertEquals(1, Store.trash(ctx).size)
        Store.restoreTrip(ctx, 5)
        assertEquals(1, Store.trips(ctx).size)
    }

    @Test fun 바뀔_때마다_백업() {
        Store.upsertTrip(ctx, Store.Trip(id = 7, time = now, origin = "a", dest = "b", program = "로지", fare = 20000, confirmed = true))
        Store.upsertTrip(ctx, Store.Trip(id = 8, time = now, origin = "c", dest = "d", program = "로지", fare = 25000, confirmed = true))
        assertTrue(Store.backups(ctx).isNotEmpty())
    }

    @Test fun 탁송_대리_구분() {
        val takson = CallInfo("로지", "탁송)매송고색로882", "강원 춘천시 석사동)춘천시 스무숲3길 6", listOf("a"), listOf("b"), "55,000",
            accepted = true, capturedAt = now, pkg = "com.logi")
        assertTrue(takson.isTakson)
        assertTrue(!call("가락동 다농마트", "매영로 366", "32,000", accepted = true).isTakson)
        Store.setCurrent(ctx, takson)
        assertEquals("탁송", Store.trips(ctx).single().kind)
        Store.setCurrent(ctx, call("가락동 다농마트", "매영로 366", "32,000", accepted = true).copy(capturedAt = now + 1))
        assertEquals(setOf("탁송", "대리"), Store.trips(ctx).map { it.kind }.toSet())
    }

    @Test fun 예전_기록은_대리() {
        Store.upsertTrip(ctx, Store.Trip(id = 9, time = now, origin = "a", dest = "b", program = "로지", fare = 20000))
        assertTrue(!Store.trips(ctx).single().isTakson)
    }

    @Test fun 콜_받은_곳_저장() {
        val c = call("가락동 다농마트", "매영로 366", "32,000", accepted = true)
        Store.setCurrent(ctx, c)
        Store.setRecvLoc(ctx, c.key, "송파구 가락동", 37.49, 127.11)
        assertEquals("송파구 가락동", Store.current(ctx)!!.recvArea)
        assertEquals("송파구 가락동", Store.history(ctx).first().recvArea)
        assertEquals("송파구 가락동", Store.trips(ctx).single().recvArea)
        // 이미 저장된 곳은 덮어쓰지 않음
        Store.setRecvLoc(ctx, c.key, "다른 곳", 1.0, 1.0)
        assertEquals("송파구 가락동", Store.trips(ctx).single().recvArea)
    }

    /** 콜 포인트는 받은 콜 목록을 지워도 남는다 (테스트 이름은 영어: 안에 람다가 있으면 한글 이름 파일이 생겨 빌드가 깨짐) */
    @Test fun callPointsSurviveListDelete() {
        val c = call("가락동 다농마트", "매영로 366", "32,000", accepted = false)
        Store.setCurrent(ctx, c)
        CallPoints.upsert(ctx, c) { it.copy(recvLat = 37.49, recvLng = 127.11, recvArea = "송파구 가락동", oArea = "송파구 가락동") }
        Store.setCurrent(ctx, c.copy(accepted = true))           // 같은 콜 수락 → 한 건, 수락 표시
        Store.clearHistory(ctx)                                    // 받은 콜 목록 삭제
        val p = CallPoints.all(ctx).single { it.key == c.key }
        assertTrue(p.accepted)
        assertEquals("송파구 가락동", p.recvArea)
        assertEquals(32000, p.fare)
        assertTrue(CallPoints.csv(ctx).contains("송파구 가락동"))
    }

    @Test fun 프로그램_이름() {
        assertEquals("I-Driver", Store.programName("아이드라이브"))   // 같은 앱
        assertEquals("I-Driver", Store.programName("I-Driver"))
        assertEquals("카카오대리", Store.programName("카카오T 대리"))
    }

    @Test fun 받은_콜_목록은_시간순_고정() {
        val a = call("A동", "가", "20,000", accepted = false).copy(capturedAt = now - 3_600_000)
        val b = call("B동", "나", "20,000", accepted = false).copy(capturedAt = now - 1_800_000)
        val c = call("C동", "다", "20,000", accepted = false).copy(capturedAt = now)
        Store.setCurrent(ctx, a); Store.setCurrent(ctx, b); Store.setCurrent(ctx, c)
        assertEquals(listOf("C동", "B동", "A동"), Store.history(ctx).map { it.originRaw })
        Store.setCurrent(ctx, a)                                   // 맨 아래 콜을 열어봄
        assertEquals(listOf("C동", "B동", "A동"), Store.history(ctx).map { it.originRaw })
        Store.setCurrent(ctx, a.copy(capturedAt = now + 60_000))   // 같은 콜을 또 읽음 → 처음 받은 시각 유지
        assertEquals(listOf("C동", "B동", "A동"), Store.history(ctx).map { it.originRaw })
    }

    @Test fun geoCacheIsReusedWithoutNetwork() {
        // 저장해 둔 위치는 인터넷 없이 바로
        val prefs = ctx.getSharedPreferences("geo4", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("가락동 다농마트", org.json.JSONObject().put("lat", 37.49).put("lng", 127.11).put("label", "다농마트").put("q", "가락동 다농마트").toString()).commit()
        val p = Geo.resolve(ctx, listOf("가락동 다농마트"))!!
        assertEquals(37.49, p.lat, 0.0001)
        assertEquals("다농마트", p.label)
    }

    @Test fun 수수료_빠진_앱과_아닌_앱() {
        Store.setCurrent(ctx, call("A동", "B동", "30,000", accepted = true, src = "T맵대리"))
        Store.setCurrent(ctx, call("C동", "D동", "30,000", accepted = true, src = "콜마너").copy(capturedAt = now + 1))
        val byProg = Store.trips(ctx).associateBy { it.program }
        assertEquals(0, byProg.getValue("T맵대리").commission)
        assertEquals(6000, byProg.getValue("콜마너").commission)   // 20%
    }

    @Test fun 요금없고_주소아닌_글자는_기록안함() {
        // 실제로 잡혔던 로지 안내 글자
        Store.setCurrent(ctx, CallInfo("로지", "우선배차 소속회사그룹 상생얼라이언스", "자배 도착지 상태 프로필사진 촬영완료",
            listOf("우선배차"), listOf("자배"), "", accepted = true, capturedAt = now, pkg = "com.logi"))
        assertEquals(0, Store.trips(ctx).size)
        // 요금을 못 읽었어도 주소면 기록
        Store.setCurrent(ctx, call("가락동 다농마트", "경기 수원시 영통구 매영로 366", "", accepted = true).copy(capturedAt = now + 1))
        assertEquals(1, Store.trips(ctx).size)
    }

    @Test fun 휴지통은_30일() {
        Store.upsertTrip(ctx, Store.Trip(id = 77, time = now, origin = "a", dest = "b", program = "로지", fare = 20000))
        Store.deleteTrip(ctx, 77)
        assertEquals(1, Store.trash(ctx).size)
    }

    /** 콜 받을 때 계산한 시간은 저장되고, 나중에 같은 콜을 다시 읽어도 바뀌지 않는다 */
    @Test fun timesAtCallKept() {
        val c = call("인계동 영포화로 인계점", "경기 화성 병점구 기산동 행복마을참누리에듀파크아파트", "24,800", accepted = false)
        Store.setCurrent(ctx, c)
        Store.setTimesAtCall(ctx, c.key, "도보 150m(약2분)", "약 20분 운행 · 9.8km")
        Store.setTimesAtCall(ctx, c.key, "🚗 약 13분 · 6.2km", "약 35분 운행 · 9.8km")   // 나중 값은 무시
        assertEquals("도보 150m(약2분)", Store.current(ctx)!!.oInfoAtCall)
        assertEquals("약 20분 운행 · 9.8km", Store.history(ctx).first().dInfoAtCall)
        Store.setCurrent(ctx, c.copy(capturedAt = now + 1000))   // 같은 콜 다시 읽음
        assertEquals("도보 150m(약2분)", Store.current(ctx)!!.oInfoAtCall)
    }

    /** 집방향 표시: 끔 / 항상 / 시간 지정(자정 넘김 포함) */
    @Test fun homeDirWindow() {
        fun at(h: Int) = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, 30) }.timeInMillis
        with(Store) {
            ctx.homeDirMode = 0; assertTrue(!homeDirActive(ctx, at(2)))
            ctx.homeDirMode = 1; assertTrue(homeDirActive(ctx, at(14)))
            ctx.homeDirMode = 2; ctx.homeDirFrom = 1; ctx.homeDirTo = 5
            assertTrue(homeDirActive(ctx, at(3))); assertTrue(!homeDirActive(ctx, at(5))); assertTrue(!homeDirActive(ctx, at(23)))
            ctx.homeDirFrom = 22; ctx.homeDirTo = 4
            assertTrue(homeDirActive(ctx, at(23))); assertTrue(homeDirActive(ctx, at(2))); assertTrue(!homeDirActive(ctx, at(12)))
            ctx.homeDirMode = 0; assertEquals(2, ctx.homeDirLastOn)   // 홈에서 다시 켜면 시간 지정으로
        }
    }

    @Test fun trashPurgeSelectedAndAll() {
        for (i in 1L..4L) { Store.upsertTrip(ctx, Store.Trip(id = 500 + i, time = now, origin = "a$i", dest = "b", program = "로지", fare = 20000)); Store.deleteTrip(ctx, 500 + i) }
        assertEquals(4, Store.trash(ctx).size)
        Store.purgeTrash(ctx, setOf(501L, 503L))
        assertEquals(listOf(502L, 504L), Store.trash(ctx).map { it.trip.id }.sorted())
        Store.emptyTrash(ctx)
        assertEquals(0, Store.trash(ctx).size)
    }

    @Test fun bareDongAddress() {
        assertTrue(Geo.bareDong("청계동 457"))
        assertTrue(Geo.bareDong("보통리 76-1"))
        assertTrue(!Geo.bareDong("화성시 청계동 457"))
        assertTrue(!Geo.bareDong("경기 수원 권선동 964"))
        assertTrue(!Geo.bareDong("인계동공영주차장"))
        assertTrue(!Geo.bareDong("가락동 다농마트"))
    }

    @Test fun transitCostPerDay() {
        Store.addTransit(ctx, "2026-11-30", 1500, "버스")
        Store.addTransit(ctx, "2026-11-30", 12000, "택시")
        Store.addTransit(ctx, "2026-11-29", 3000, "킥보드")
        Store.addTransit(ctx, "2026-11-30", 0, "버스")   // 0원은 안 넣음
        assertEquals(13500, Store.transitSum(ctx, "2026-11-30"))
        assertEquals(16500, Store.transitMonthSum(ctx, "2026-11"))
        Store.removeTransit(ctx, "2026-11-30", 0)
        assertEquals(listOf("택시"), Store.transit(ctx, "2026-11-30").map { it.mode })
        assertEquals(0, Store.transitSum(ctx, "2026-12-01"))
    }

    @Test fun `원천징수는 지출에 들어가고 저장된다`() {
        Store.upsertTrip(ctx, Store.Trip(id = 9901, time = System.currentTimeMillis(), origin = "가", dest = "나", fare = 75000, commission = 15000, tax = 1980))
        val t = Store.trips(ctx).first { it.id == 9901L }
        assertEquals(1980, t.tax)
        assertEquals(16980, t.expense)
        assertEquals(58020, t.net)
    }

    @Test fun `지도 메모 저장 고치기 지우기`() {
        Store.saveMemo(ctx, Store.Memo(11, 37.1, 127.1, "화장실", "1층", 1000))
        Store.saveMemo(ctx, Store.Memo(12, 37.2, 127.2, "쪽문", "뒷문", 2000))
        Store.saveMemo(ctx, Store.Memo(11, 37.1, 127.1, "기타", "고침", 1000))
        val list = Store.memos(ctx).filter { it.id in setOf(11L, 12L) }
        assertEquals(2, list.size)
        assertEquals("고침", list.first { it.id == 11L }.text)
        assertEquals("기타", list.first { it.id == 11L }.kind)
        Store.deleteMemo(ctx, 11)
        assertTrue(Store.memos(ctx).none { it.id == 11L })
        assertEquals(37.2, Store.memos(ctx).first { it.id == 12L }.lat, 0.0001)
    }

    /** 인터넷 확인용 (NET=1 일 때만): 앱 코드로 카카오 길찾기를 실제로 불러, 예약 시각(내일 08시·03시) 값이 서로 다르게 오는지 */
    @Test fun `미래 길찾기 실제 호출`() {
        org.junit.Assume.assumeTrue(System.getenv("NET") == "1")
        val o = Geo.Pt(37.2486, 127.0106, "", ""); val d = Geo.Pt(36.6166, 127.4270, "", "")
        fun tomorrow(h: Int) = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Seoul")).apply { add(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, 0) }.timeInMillis
        val now = Route.drive(ctx, o, d); val am8 = Route.drive(ctx, o, d, tomorrow(8)); val am3 = Route.drive(ctx, o, d, tomorrow(3))
        println("NETCHK now=${now.sec / 60}분 est=${now.estimated} toll=${now.toll} | 08시=${am8.sec / 60}분 est=${am8.estimated} | 03시=${am3.sec / 60}분 est=${am3.estimated} | label=" + Route.destLabel(ctx, o, d, emptyList(), tomorrow(8)))
        assertTrue(!am8.estimated && !am3.estimated)
        assertTrue(am8.sec > am3.sec)
        // 하이패스 요금: 수원 평동 → 남양주 오남 (기사님 카카오내비 3,700원 / 일반 3,800원)
        val o2 = Geo.Pt(37.2580664, 126.9941382, "", ""); val d2 = Geo.Pt(37.6905930, 127.2131740, "", "")
        with(Store) { ctx.hipass = true }; val hp = Route.drive(ctx, o2, d2).toll
        with(Store) { ctx.hipass = false }; val cash = Route.drive(ctx, o2, d2).toll
        println("NETCHK hipass=$hp cash=$cash")
        // 왕복: 갔다 오는 길 = 편도의 약 두 배 (시간·거리·톨비)
        with(Store) { ctx.hipass = false }
        val one = Route.driveVia(ctx, o2, emptyList(), d2); val rt = Route.driveVia(ctx, o2, emptyList(), d2, null, true)
        println("NETCHK oneway=${one.sec / 60}분 ${one.meters / 1000}km toll=${one.toll} | round=${rt.sec / 60}분 ${rt.meters / 1000}km toll=${rt.toll} | " + Route.destLabel(ctx, o2, d2, emptyList(), null, true))
        assertTrue(rt.sec > one.sec * 3 / 2 && rt.meters > one.meters * 3 / 2 && rt.toll >= one.toll)
        assertTrue("하이패스 $hp ≤ 일반 $cash", hp in 1..cash)
    }

    /** 같은 콜을 다른 화면에서 다시 읽어 원문 글자가 달라도(키가 달라도) 주소·요금이 같으면 한 번만 기록 */
    @Test fun `같은 콜을 다른 화면에서 다시 읽어도 한 번만 기록`() {
        val before = Store.trips(ctx).size
        val a = CallInfo("로지", "탁송)후불/고색동1191 상세:경기 수원시 권선구 고색동 1191", "남양주)오남읍 진건오남로 596-18", listOf("경기 수원시 권선구 고색동 1191"), listOf("오남읍 진건오남로 596-18"),
            "45,000", accepted = true, capturedAt = now, pkg = "com.logisoft.driver")
        val b = a.copy(originRaw = "탁송)ⓓ탁/고색동1191\n상세:경기 수원시 권선구 고색동 1191\n고색동 1191", capturedAt = now + 110 * 60_000L)
        assertTrue(a.key != b.key)
        assertEquals(a.originDisplay, b.originDisplay)
        Store.setCurrent(ctx, a); Store.setCurrent(ctx, b)
        assertEquals(before + 1, Store.trips(ctx).size)
        // 장거리 운행 중(5시간 뒤) 다시 읽혀도 같은 콜
        Store.setCurrent(ctx, b.copy(capturedAt = now + 5 * 3600_000L))
        assertEquals(before + 1, Store.trips(ctx).size)
        // 9시간 뒤 같은 길을 또 받으면 새 콜
        Store.setCurrent(ctx, b.copy(originRaw = b.originRaw + " ", capturedAt = now + 9 * 3600_000L))
        assertEquals(before + 2, Store.trips(ctx).size)
    }

    /** 기사님이 지운 자동운행기록은 같은 콜 화면을 다시 봐도 되살아나지 않는다 (기사님: 왜 자꾸 들어오니) */
    @Test fun `직접 지운 기록은 다시 들어오지 않는다`() {
        val a = CallInfo("로지", "탁송)고현로38 상세:경기 수원시 권선구 고현로 38", "경북 안동시 남후면 남일로 1476", listOf("경기 수원시 권선구 고현로 38"), listOf("경북 안동시 남후면 남일로 1476"),
            "90,000", accepted = true, capturedAt = now, pkg = "com.logisoft.driver")
        Store.setCurrent(ctx, a)
        val t = Store.trips(ctx).first { it.origin == "경기 수원시 권선구 고현로 38" && it.fare == 90000 }
        Store.deleteTrip(ctx, t.id)
        // 운행 중 상세배차정보 화면이 다시 읽힘 (글자가 달라 키가 다름)
        Store.setCurrent(ctx, a.copy(originRaw = "탁송)ⓓ탁/고현로38\n상세:경기 수원시 권선구 고현로 38", capturedAt = now + 3 * 3600_000L))
        Store.setCurrent(ctx, a.copy(capturedAt = now + 3 * 3600_000L + 5000))
        assertTrue(Store.trips(ctx).none { it.origin == "경기 수원시 권선구 고현로 38" && it.fare == 90000 })
    }

    /** 받은 콜 목록 자동 정리: 정한 날수가 지난 콜만 지우고, 운행일지는 그대로 */
    @Test fun `받은 콜 목록 자동 정리`() {
        val day = 24 * 3600_000L
        with(Store) { ctx.callKeepDays = 0 }
        Store.setCurrent(ctx, call("오래된 출발 1-1", "오래된 도착 1-1", "20,000", accepted = true).copy(capturedAt = now - 10 * day))
        Store.setCurrent(ctx, call("최근 출발 2-2", "최근 도착 2-2", "20,000", accepted = false).copy(capturedAt = now - day))
        val trips0 = Store.trips(ctx).size
        assertEquals(0, Store.pruneOldCalls(ctx, now))           // 끔이면 안 지움
        with(Store) { ctx.callKeepDays = 7 }
        assertEquals(1, Store.pruneOldCalls(ctx, now))
        assertTrue(Store.history(ctx).none { "오래된" in it.originRaw })
        assertTrue(Store.history(ctx).any { "최근" in it.originRaw })
        assertEquals(trips0, Store.trips(ctx).size)               // 운행일지는 그대로
        with(Store) { ctx.callKeepDays = 0 }
    }

    @Test fun `운행 시각 저장과 운행 분`() {
        Store.upsertTrip(ctx, Store.Trip(id = 9911, time = now, origin = "가", dest = "나", fare = 30000, startAt = now + 60_000, endAt = now + 36 * 60_000))
        val t = Store.trips(ctx).first { it.id == 9911L }
        assertEquals(now + 60_000, t.startAt); assertEquals(35, t.driveMin)
    }

    // 기사님: 오늘 쓴 비용에 식비도 (순익에서 뺌) — 교통비와 따로 저장
    @Test fun foodSeparateFromTransit() {
        val c = org.robolectric.RuntimeEnvironment.getApplication()
        Store.addTransit(c, "2026-12-13", 1650, "버스")
        Store.addTransit(c, "2026-12-13", 9000, "저녁", "food")
        Store.addTransit(c, "2026-12-14", 2000, "커피·음료", "food")
        org.junit.Assert.assertEquals(1650, Store.transitSum(c, "2026-12-13"))
        org.junit.Assert.assertEquals(9000, Store.foodSum(c, "2026-12-13"))
        org.junit.Assert.assertEquals(11000, Store.foodMonthSum(c, "2026-12"))
        org.junit.Assert.assertEquals(1650, Store.transitMonthSum(c, "2026-12"))
        Store.removeTransit(c, "2026-12-13", 0, "food")
        org.junit.Assert.assertEquals(0, Store.foodSum(c, "2026-12-13"))
        org.junit.Assert.assertEquals(1650, Store.transitSum(c, "2026-12-13"))
    }

    // 기사님: 식비 넣을지 말지 설정 — 끄면 순익에서 안 빼고, 넣어 둔 식비는 남아 있다가 다시 켜면 그대로
    @Test fun foodSettingOff() {
        val c = org.robolectric.RuntimeEnvironment.getApplication()
        Store.addTransit(c, "2026-12-14", 9000, "점심", "food")
        org.junit.Assert.assertEquals(9000, Store.foodSum(c, "2026-12-14"))
        with(Store) { c.useFood = false }
        org.junit.Assert.assertEquals(0, Store.foodSum(c, "2026-12-14"))
        org.junit.Assert.assertEquals(0, Store.foodMonthSum(c, "2026-12"))
        with(Store) { c.useFood = true }
        org.junit.Assert.assertEquals(9000, Store.foodSum(c, "2026-12-14"))
    }
}
