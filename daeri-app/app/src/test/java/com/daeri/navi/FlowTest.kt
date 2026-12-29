package com.daeri.navi

import com.daeri.navi.Store.detectPaused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertNotNull
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 실제 휴대폰에서 읽힌 화면 글자 순서 그대로 넣어서, 콜 → 수락 → 배정 → 운행일지 기록까지 끝까지 확인.
 * (화면 글자는 기사님이 보내준 '읽은 글자 보기' 그대로)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val KAKAO = "com.kakao.driver"
    private val LOGI = "com.logi.daeri"
    private val TMAP = "com.tmap.driver"
    private val IDRIVE = "com.idrive.driver"
    private lateinit var svc: CallReaderService

    @Before fun setUp() {
        val spm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        for ((pkg, label) in listOf(KAKAO to "카카오T 대리", LOGI to "로지", TMAP to "T맵 대리", IDRIVE to "I-Driver")) {
            spm.installPackage(android.content.pm.PackageInfo().apply {
                packageName = pkg
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label }
            })
        }
        ctx.detectPaused = false
        Store.clearHistory(ctx)
        Http.fake = { throw java.io.IOException("시험에서는 인터넷을 안 쓴다") }; restMs = Geo.retryMs; Geo.retryMs = 0
        made = Robolectric.buildService(CallReaderService::class.java).create(); svc = made.get()
    }
    private lateinit var made: org.robolectric.android.controller.ServiceController<CallReaderService>

    @org.junit.After fun tearDown() {   // 뒤에서 하던 일을 다 끝내고 닫는다
        settle(); made.destroy(); settle()
        Http.fake = null; Geo.retryMs = restMs
    }
    private var restMs = 0L

    private val waiting = listOf("경기 용인시 기흥구 구갈동 380 한양공인중개사사무소", "프로 단독배정 적용중", "...", "남은시간 30분 35초",
        "귀가지원콜", "서구 외 4곳 자동수락 꺼짐", "단독배정권", "적용 중", "선호도착지", "30개", "이벤트", "참여가능", "콜 수요 지도",
        "나의 예약", "0건", "콜 리스트", "콜 찾기 종료", "메뉴")
    private val soloCard = listOf("프로 단독배정", "출발", "구갈동 구갈풍림아파트", "도착", "� 경기 오산시 지곶길 33-12", "약 26분 운행",
        "실제 \n 수익", "카드 | 확정 | 27,200�", "넘기기", "단독배정 수락")
    private val assigned = listOf("배정 완료", "배정취소", "메뉴", "구갈동", "구갈풍림아파트", "경기 오산시 지곶길 33-12", "카드 | 확정", "27,200",
        "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림")

    private fun trips() = Store.trips(ctx)

    @Test fun kakaoSoloAcceptThenAssigned() {
        svc.handleScreen(KAKAO, waiting)
        svc.handleScreen(KAKAO, soloCard)
        assertEquals(0, trips().size)                       // 수락 전엔 기록 안 함
        svc.handleClick(KAKAO, listOf("단독배정 수락"))
        svc.handleScreen(KAKAO, assigned)
        svc.handleScreen(KAKAO, waiting)
        val t = trips().single()
        assertEquals(27200, t.fare)
        assertEquals("프로 단독배정", t.solo)
        assertEquals("카카오대리", t.program)
        assertTrue(!t.confirmed)   // 자동운행기록에 먼저
    }

    @Test fun kakaoAssignedWithoutClick() {
        svc.handleScreen(KAKAO, soloCard)
        svc.handleScreen(KAKAO, assigned)
        assertEquals(27200, trips().single().fare)
    }

    @Test fun kakaoSkipIsNotRecorded() {
        svc.handleScreen(KAKAO, soloCard)
        svc.handleClick(KAKAO, listOf("넘기기"))
        svc.handleScreen(KAKAO, waiting)
        assertEquals(0, trips().size)
    }

    @Test fun kakaoListPopupAccept() {
        val popup = listOf("프로 단독배정 적용중", "...", "출발", "구갈동 구갈풍림아파트", "도착", "� 경기 오산시 지곶길 33-12", "약 26분 운행",
            "실제 \n 수익", "카드 | 확정 | 25,600�", "닫기", "수락", "콜 대기", "콜 수요 지도", "리스트 설정")
        svc.handleScreen(KAKAO, popup)
        svc.handleClick(KAKAO, listOf("수락"))
        svc.handleScreen(KAKAO, assigned)
        assertEquals(1, trips().size)
    }

    @Test fun kakaoAssignedScreenWithDifferentLines() {
        // 인계동 콜: 카드와 배정 완료 화면의 줄 나눔이 달라도 한 건
        val card = listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 480m / 약 7분", "인계동", "한국예술문화단체총연합회 경기도연합회", "♥",
            "경기 용인 기흥구 구갈동", "한성1차아파트", "약 17분 운행", "추천가", "카드 | 확정", "실제수익", "20,000")
        val done = listOf("배정 완료", "배정취소", "메뉴", "인계동", "한국예술문화단체총연합회", "경기도연합회", "경기 용인 기흥구 구갈동", "한성1차아파트",
            "카드 | 확정", "20,000", "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "밀어서 고객에게 도착알림")
        svc.handleScreen(KAKAO, card)
        svc.handleClick(KAKAO, listOf("단독배정 확인"))
        svc.handleScreen(KAKAO, done)
        assertEquals(20000, trips().single().fare)
    }

    @Test fun assignedScreenUnreadableStillRecords() {
        // 배정 완료 화면 주소를 못 읽어도 방금 본 콜로 기록
        svc.handleScreen(KAKAO, soloCard)
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "카드 | 확정", "27,200", "고객과 통화", "고객과 메시지"))
        assertEquals(1, trips().size)
    }

    /** 화면이 바뀌었다는 알림이 왔을 때 정말 읽는지 (scanEnd = 마지막 읽기가 끝난 때) */
    private fun noticed(pkg: String): Boolean {
        val f = svc.javaClass.getDeclaredField("scanEnd").apply { isAccessible = true }
        f.set(svc, -1000L)
        val e = android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        e.packageName = pkg; e.eventTime = 777L
        svc.onAccessibilityEvent(e)
        repeat(400) { if ((f.get(svc) as Long) >= 0L) return true; Thread.sleep(5) }
        return false
    }

    /** 출근을 누르든 안 누르든 콜 화면이 바뀌면 읽는다 (기사님: "그냥 출근을 누르던 말던 콜 울리면 수집") */
    @Test fun readsWhetherClockedInOrNot() {
        assertTrue(noticed(LOGI))
        ctx.detectPaused = true
        assertTrue("퇴근이라고 안 읽음", noticed(LOGI))
        // 0.5초 안전망도 퇴근 중에 돈다
        val from = svc.javaClass.getDeclaredField("scanFrom").apply { isAccessible = true }
        from.set(svc, 0L)
        (svc.javaClass.getDeclaredField("pollTask").apply { isAccessible = true }.get(svc) as Runnable).run()
        assertTrue("퇴근이라고 안전망이 쉼", (from.get(svc) as Long) > 0L)
    }

    /** 퇴근 중에 모으면: 목록·콜 포인트에는 쌓이고, 말풍선·진동·근무 시간은 없다. 잡은 콜은 자동운행기록에 */
    @Test fun offDutyCollectsQuietly() = with(Store) {
        ctx.detectPaused = true; ctx.kakaoBubble = true; ctx.bubbleVibrate = true
        val vib = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as android.os.Vibrator)
        fun main() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        svc.handleScreen(KAKAO, soloCard); main(); Store.flush()
        assertEquals(1, Store.history(ctx).size); assertEquals(1, CallPoints.all(ctx).size)
        assertNull("퇴근인데 말풍선", svc.javaClass.getDeclaredField("bubble").apply { isAccessible = true }.get(svc))
        assertFalse("퇴근인데 진동", vib.isVibrating); assertEquals(0L, vib.milliseconds)
        assertEquals(0L, ctx.workStart); assertTrue(ctx.detectPaused)
        svc.handleClick(KAKAO, listOf("단독배정 수락")); svc.handleScreen(KAKAO, assigned)
        val t = trips().single(); assertEquals(27200, t.fare); assertFalse("일지에 바로 들어감", t.confirmed)
        // 출근하면 다음 새 콜부터 예전처럼 말풍선·진동
        ctx.detectPaused = false
        svc.handleScreen(LOGI, listOf("상세배차정보", "출발지", "탁송)수원오목천로121-3", "도착지", "분당현대글로비스/톨포", "요금", "25,000")); main()
        assertNotNull("출근 중 말풍선", svc.javaClass.getDeclaredField("bubble").apply { isAccessible = true }.get(svc))
        assertTrue("출근 중 진동", vib.milliseconds > 0L)
    }

    /** T맵 대리 콜카드 (기사님 화면 사진 기준) → [콜 수락하기] → 자동운행기록 1건, 수수료 0원(실수익) */
    @Test fun tmapCardAccept() {
        val card = listOf("약 31분 운행", "도착", "도보 20분", "출발", "경로", "현위치", "티맵콜", "카드", "실수익", "28,000", "이동", "도보 20분", "약 1.6km",
            "출발", "십정동 이화더샵음악학원", "약 31분 운행", "도착", "영종구 중산동 영종국제도시서한이다음아파트", "닫기", "콜 수락하기")
        svc.handleScreen(TMAP, card)
        assertEquals(0, trips().size)
        val cur = Store.current(ctx)!!
        assertEquals(20, cur.walkMin); assertEquals(31, cur.driveMin)
        svc.handleClick(TMAP, listOf("콜 수락하기"))
        val t = trips().single()
        assertEquals(28000, t.fare)
        assertEquals("T맵대리", t.program)
        assertEquals(0, t.commission)
        assertTrue(!t.confirmed)
    }

    @Test fun tmapClosedIsNotRecorded() {
        val card = listOf("오픈콜", "현금", "실수익", "24,000", "이동", "도보 10분", "약 835m", "출발", "십정동 417", "약 32분 운행", "도착",
            "검단구 당하동 검단.원당대로840번길 22", "닫기", "콜 수락하기")
        svc.handleScreen(TMAP, card)
        svc.handleClick(TMAP, listOf("닫기"))
        assertEquals(0, trips().size)
        assertEquals(24000, CallParser.won(Store.current(ctx)!!.fare))
    }

    /** 받은 콜 목록을 보고 있는 동안 카카오 팝업 콜이 오면 목록이 바로 늘어난다 */
    @Test fun listRefreshesWhileOpen() {
        val act = Robolectric.buildActivity(MainActivity::class.java, android.content.Intent(ctx, MainActivity::class.java).putExtra("open", "calls")).setup().get()
        fun title(): String {
            val top = act.javaClass.getDeclaredField("topBar").apply { isAccessible = true }.get(act) as android.view.ViewGroup
            return (0 until top.childCount).map { top.getChildAt(it) }.filterIsInstance<android.widget.TextView>().joinToString(" ") { it.text.toString() }
        }
        val before = Store.history(ctx).size
        svc.handleScreen(KAKAO, listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 1.7km / 약 28분", "구월동", "가방팔이소녀", "인천 서해구 청라동",
            "청라리치아노오피스텔", "약 27분 운행", "카드 | 확정", "실제수익", "24,000"))
        // 말풍선이 먼저 뜨게 목록은 0.2초 뒤에 다시 그린다
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        assertEquals(before + 1, Store.history(ctx).size)
        assertTrue(title(), "(${before + 1})" in title())
    }

    /** T맵 '2) 콜 수락하기' 처럼 남은 시간이 붙은 버튼 (기사님 화면 사진) */
    @Test fun tmapCountdownAccept() {
        val card = listOf("티맵콜", "카드", "실수익", "32,800", "이동", "도보 3분", "약 308m", "출발", "구월동 제은교회", "약 39분 운행", "도착",
            "수원시 권선구 고색동 수원금호리첸시아퍼스티지1단지오피스텔", "거절", "2) 콜 수락하기")
        svc.handleScreen(TMAP, card)
        val cur = Store.current(ctx)!!
        assertEquals(3, cur.walkMin); assertEquals(39, cur.driveMin)
        svc.handleClick(TMAP, listOf("2) 콜 수락하기"))
        val t = trips().single()
        assertEquals(32800, t.fare); assertEquals(0, t.commission)
    }

    @Test fun tmapRejectIsNotRecorded() {
        val card = listOf("티맵콜", "카드", "실수익", "32,800", "이동", "도보 3분", "약 308m", "출발", "구월동 제은교회", "약 39분 운행", "도착",
            "수원시 권선구 고색동 수원금호리첸시아퍼스티지1단지오피스텔", "거절", "2) 콜 수락하기")
        svc.handleScreen(TMAP, card)
        svc.handleClick(TMAP, listOf("거절"))
        assertEquals(0, trips().size)
    }

    /** 카카오 귀가지원콜 (카드 글자는 추정 — 기사님 '읽은 글자'로 확인 필요) */
    @Test fun kakaoHomeCall() {
        val card = listOf("귀가지원콜", "넘기기", "단독배정 확인", "프로 단독배정", "도보 300m / 약 5분", "원동", "CU 오산르마레시티점",
            "경기 수원 영통구 망포동", "영통SK뷰아파트", "약 18분 운행", "카드 | 확정", "실제수익", "24,800")
        svc.handleScreen(KAKAO, card)
        assertTrue(Store.current(ctx)!!.homeCall)
        svc.handleClick(KAKAO, listOf("단독배정 확인"))
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "카드 | 확정", "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "밀어서 고객에게 도착알림"))
        val t = trips().single()
        assertTrue(t.homeCall); assertEquals("프로 단독배정", t.solo)
    }

    /** 대기 화면 메뉴의 '귀가지원콜' 글자가 같이 읽혀도 귀가지원콜로 보지 않음 */
    @Test fun kakaoMenuIsNotHomeCall() {
        val popup = listOf("귀가지원콜", "서구 외 4곳 자동수락 꺼짐", "단독배정권", "출발", "구갈동 구갈풍림아파트", "도착", "경기 오산시 지곶길 33-12",
            "약 26분 운행", "실제 \n 수익", "카드 | 확정 | 25,600", "닫기", "수락")
        svc.handleScreen(KAKAO, popup)
        assertTrue(!Store.current(ctx)!!.homeCall)
    }

    // ---- T맵: 콜카드가 뜨는 순간엔 요금이 아직 안 그려져 있다가 조금 뒤에 나오는 경우 ----
    private val tmapNoFare = listOf("티맵콜", "카드", "이동", "도보 3분", "약 308m", "출발", "구월동 제은교회", "약 39분 운행", "도착",
        "수원시 권선구 고색동 수원금호리첸시아퍼스티지1단지오피스텔", "거절", "2) 콜 수락하기")
    private val tmapFull = listOf("티맵콜", "카드", "실수익", "32,800", "이동", "도보 3분", "약 308m", "출발", "구월동 제은교회", "약 39분 운행", "도착",
        "수원시 권선구 고색동 수원금호리첸시아퍼스티지1단지오피스텔", "거절", "1) 콜 수락하기")

    @Test fun tmapFareArrivesLater() {
        svc.handleScreen(TMAP, tmapNoFare)
        assertEquals("", Store.current(ctx)!!.fare)
        svc.handleScreen(TMAP, tmapFull)
        assertEquals(32800, CallParser.won(Store.current(ctx)!!.fare))
        assertEquals(32800, CallParser.won(Store.history(ctx).first().fare))
        assertEquals(1, Store.history(ctx).count { it.originRaw == "구월동 제은교회" })
        svc.handleClick(TMAP, listOf("1) 콜 수락하기"))
        assertEquals(32800, trips().single().fare)
    }

    @Test fun tmapAcceptedBeforeFareThenFareFills() {
        svc.handleScreen(TMAP, tmapNoFare)
        svc.handleClick(TMAP, listOf("2) 콜 수락하기"))
        assertEquals(0, trips().single().fare)
        svc.handleScreen(TMAP, tmapFull)
        val t = trips().single()
        assertEquals(32800, t.fare); assertEquals(0, t.commission)
    }

    /** 요금이 있던 콜을 다시 읽었는데 이번엔 요금이 안 보여도 지우지 않는다 */
    @Test fun rereadWithoutFareKeepsFare() {
        svc.handleScreen(TMAP, tmapFull)
        Store.setCurrent(ctx, null)
        svc.handleScreen(TMAP, tmapNoFare)
        assertEquals(32800, CallParser.won(Store.current(ctx)!!.fare))
        assertEquals(32800, CallParser.won(Store.history(ctx).first().fare))
    }

    /** "실수익 32,800원" 처럼 한 칸에 붙어 온 요금 */
    @Test fun tmapFareInOneNode() {
        svc.handleScreen(TMAP, listOf("티맵콜", "카드", "실수익 32,800원", "이동", "도보 3분", "약 308m", "출발", "구월동 제은교회", "약 39분 운행", "도착",
            "수원시 권선구 고색동 수원금호리첸시아퍼스티지1단지오피스텔", "거절", "2) 콜 수락하기"))
        assertEquals(32800, CallParser.won(Store.current(ctx)!!.fare))
    }

    /** 앱을 고치기 전에 요금 없이 저장된 콜: 콜 상세를 열면 저장된 '읽은 글자'에서 요금을 다시 찾는다 */
    @Test fun fareRecoveredFromSavedScreenText() {
        Store.addDump(ctx, "T맵대리", tmapFull)
        val c = CallParser.parse(tmapNoFare, "T맵대리", allowFreeText = false)!!.copy(pkg = TMAP)
        assertEquals("", c.fare)
        assertEquals(32800, CallParser.won(Store.fillFromDumps(ctx, c).fare))
    }

    /** 로지 밤 12시 넘어 뜨는 안내 글자 — 받은 콜 목록에 넣지 않는다 */
    @Test fun logiMidnightNoticeIgnored() {
        val before = Store.history(ctx).size
        svc.handleScreen(LOGI, listOf("출발지", "우선배차 소속회사그룹 상생얼라이언스", "도착지", "자배 도착지 상태 프로필사진 촬영완료", "확인"))
        svc.handleScreen(LOGI, listOf("출발", "우선배차 소속회사그룹 상생얼라이언스", "도착", "자배 도착지 상태 프로필사진 촬영완료"))
        // 주소처럼 안 보이는 다른 안내 글자도
        svc.handleScreen(LOGI, listOf("출발지", "안전운행 하세요", "도착지", "좋은 하루 되세요"))
        assertEquals(before, Store.history(ctx).size)
        assertEquals(0, trips().size)
    }

    /** I-Driver '배차 하시겠습니까?' 탁송 콜 (기사님 화면 사진) → 주소 찾기 글자 / 배차 누르기 전엔 기록 안 함 → [배 차] 누르면 기록 */
    @Test fun idriveOfferThenDispatch() {
        val card = listOf("배차 하시겠습니까?", "출발", "SK)T)후불)탁)30일9시/용인.금어로276", "도착", "●[교통비포함]천안.3공단1로96☆",
            "요금", "55,000", "기타", "원천징수 3.3% 차감", "고객님과의 직선 거리는 15.2KM 입니다.", "제한시간", "2초", "배 차", "취 소")
        svc.handleScreen(IDRIVE, card)
        val cur = Store.current(ctx)!!
        assertEquals("용인 금어로 276", cur.originQueries.first())
        assertEquals("천안 3공단1로 96", cur.destQueries.first())
        assertTrue(cur.isTakson)
        assertTrue("[예약] 30일9시" in cur.notes)
        assertEquals(0, trips().size)
        svc.handleClick(IDRIVE, listOf("배 차"))
        val t = trips().single()
        assertEquals(55000, t.fare); assertEquals("탁송", t.kind)
    }

    @Test fun idriveOfferCancelled() {
        val card = listOf("배차 하시겠습니까?", "출발", "SK)T)후불)탁)30일9시/용인.금어로276", "도착", "●[교통비포함]천안.3공단1로96☆",
            "요금", "55,000", "기타", "원천징수 3.3% 차감", "제한시간", "2초", "배 차", "취 소")
        svc.handleScreen(IDRIVE, card)
        svc.handleClick(IDRIVE, listOf("취 소"))
        assertEquals(0, trips().size)
    }

    /** I-Driver '6초 자동배차 중' 탁송 콜 — 출발 칸에 거리 "(1,478M)" 가 섞여 있어도 주소 읽기 */
    @Test fun idriveAutoDispatchWithDistance() {
        svc.handleScreen(IDRIVE, listOf("6초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(1,478M)NC즉후)탁)1시30분/권선동897-10",
            "도착", "군포종합폐차장", "요금", "25,000", "기타", "-", "현재위치에서 출발지까지의 거리 : 1.5KM", "※ 거부해도 패널티가 발생하지 않음.",
            "즉시배차", "바로 배차됩니다", "거부"))
        val cur = Store.current(ctx)!!
        assertEquals("권선동 897-10", cur.originQueries.first())
        assertEquals("군포종합폐차장", cur.destQueries.first())
        assertTrue(cur.isTakson)
        assertTrue("현재위치" !in cur.notes)
        assertEquals(0, trips().size)                // 바로 기록하지 않음
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(9))
        assertEquals(0, trips().size)                // 숫자가 끝나도 배차된 게 아님 → 기록 안 함
    }

    /** 카카오 제휴 + 경유 콜카드 (기사님 화면 사진) → 제휴 표시, 경유 매산동 */
    @Test fun kakaoPartnerWithVia() {
        svc.handleScreen(KAKAO, listOf("콜 대기", "콜 수요 지도", "리스트 설정", "프로 단독배정 적용중...", "출발", "도보 9.5km(약190분 )", "도착", "약 43분 운행",
            "출발", "수원시권선구 평동 평동SDR골프아카데미", "경유", "매산동", "도착", "평택시 신장동 송탄소방서", "제휴 | 약 43분 운행",
            "실제 \n 수익", "현금 | 확정 | 28,000", "닫기", "수락"))
        val cur = Store.current(ctx)!!
        assertTrue(cur.partner)
        assertEquals("매산동", cur.via)
        assertEquals("평택시 신장동 송탄소방서", cur.destRaw)
        assertEquals(28000, CallParser.won(cur.fare))
    }

    /** 카카오 'T 전화' 콜카드 (기사님 화면 사진) → T전화 표시, 수락하면 운행기록에도 */
    @Test fun kakaoTcall() {
        svc.handleScreen(KAKAO, listOf("콜 대기", "콜 수요 지도", "리스트 설정", "프로 단독배정 적용중.", "출발", "도보 8.4km(약168분 )", "도착", "약 17분 운행",
            "출발", "수원시권선구 권선동 권선동 964", "도착", "화성시병점구 진안동 월드메르디앙1단지아파트", "T 전화 | 약 17분 운행",
            "실제 \n 수익", "카드 | 확정 | 16,000", "무료보험", "닫기", "수락"))
        val cur = Store.current(ctx)!!
        assertTrue(cur.tcall); assertTrue(cur.partner)   // T 전화 + 무료보험 = 제휴 (기사님 설명)
        assertEquals(16000, CallParser.won(cur.fare))
        svc.handleClick(KAKAO, listOf("수락"))
        assertEquals(0, trips().size)                 // 카카오는 버튼만으로는 기록하지 않음
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "카드 | 확정", "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "밀어서 고객에게 도착알림"))
        assertTrue(trips().single().tcall)
    }

    /** I-Driver 예약 탁송 "자배)(52M)[예약 30일 10:00]탁)완후)11시출/수원시 권선구 평동" (기사님 화면 사진) */
    @Test fun idriveReservationPrefix() {
        svc.handleScreen(IDRIVE, listOf("1초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(52M)[예약 30일 10:00]탁)완후)11시출/수원시 권선구 평동",
            "도착", "아산시 배방읍 동방1로11", "요금", "40,000", "기타", "원천징수 3.3% 차감", "현재위치에서 출발지까지의 거리 : 100.0M",
            "※ 거부해도 패널티가 발생하지 않음.", "즉시배차", "바로 배차됩니다", "거부"))
        val cur = Store.current(ctx)!!
        assertEquals("수원시 권선구 평동", cur.originQueries.first())
        assertEquals("아산시 배방읍 동방1로 11", cur.destQueries.first())
        assertTrue(cur.notes, "[예약] 30일 10:00 · 11시출" in cur.notes)
        assertTrue(cur.isTakson)
    }

    /** I-Driver 경유 콜: "자배)(1,693M)SS완후)경)탁)수원 탑동 858-3.>인천 송림동 297-29" — '경)' = 경유 (기사님 화면 사진) */
    @Test fun idriveViaMark() {
        svc.handleScreen(IDRIVE, listOf("2초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(1,693M)SS완후)경)탁)수원 탑동 858-3.>인천 송림동 297-29",
            "도착", "부천 삼정동 366-1/톨포", "요금", "45,000", "기타", "원천징수 3.3% 차감", "현재위치에서 출발지까지의 거리 : 1.7KM",
            "※ 거부해도 패널티가 발생하지 않음.", "즉시배차", "바로 배차됩니다", "거부"))
        val cur = Store.current(ctx)!!
        assertEquals("인천 송림동 297-29", cur.via)
        assertTrue(cur.originQueries.first(), cur.originQueries.first().contains("탑동 858-3"))
        assertTrue(cur.originQueries.none { "송림동" in it })
        assertEquals("부천 삼정동 366-1", cur.destQueries.first())
        assertTrue(cur.isTakson)
    }

    /** 자동배차 화면에서 [거부] → 시간이 끝나도 기록 안 함 (기사님: 즉시배차 안 눌렀는데 들어옴) */
    @Test fun idriveAutoDispatchRejected() {
        svc.handleScreen(IDRIVE, listOf("3초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(434M)탁)스)남)완후)수원.고색동1191",
            "도착", "인천.간석동235-12", "요금", "40,000", "기타", "원천징수 3.3% 차감", "즉시배차", "바로 배차됩니다", "거부"))
        svc.handleClick(IDRIVE, listOf("거부"))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(10))
        assertEquals(0, trips().size)
    }

    /** 기사님 화면: '1초 자동배차 중' 창이 떴다가 그냥 사라짐(안 잡힘) → 자동운행기록에 넣지 않는다 */
    @Test fun idriveAutoDispatchCountdownEndIsNotAssigned() {
        svc.handleScreen(IDRIVE, listOf("1초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(583M)Hw완후)탁)IM/낼10시/경기도 남양주시 다산중앙로82번안",
            "도착", "팩스/실내외체크/톨포/천안시 번영로533 오", "요금", "80,000", "기타", "원천징수 3.3% 차감", "현재위치에서 출발지까지의 거리 : 600.0M",
            "※ 거부해도 패널티가 발생하지 않음.", "즉시배차", "바로 배차됩니다", "거부"))
        val cur = Store.current(ctx)!!
        assertEquals(80000, CallParser.won(cur.fare))
        assertTrue(cur.notes, "[예약] 낼10시" in cur.notes)   // 낼10시 = 내일 10시 예약
        assertTrue(cur.originQueries.first(), "다산중앙로 82" in cur.originQueries.first())
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(30))
        assertEquals(0, trips().size)
        assertTrue(!Store.current(ctx)!!.accepted)
    }

    /** 자동배차 화면에서 [즉시배차] → 바로 기록 */
    @Test fun idriveAutoDispatchInstant() {
        svc.handleScreen(IDRIVE, listOf("13초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(434M)탁)스)남)완후)수원.고색동1191",
            "도착", "인천.간석동235-12", "요금", "40,000", "즉시배차", "바로 배차됩니다", "거부"))
        assertEquals(0, trips().size)
        svc.handleClick(IDRIVE, listOf("즉시배차", "바로 배차됩니다"))
        assertEquals(40000, trips().single().fare)
    }

    /** I-Driver 같은 콜이 다시 뜰 때 거리 숫자만 달라도 한 건으로 (기사님: 똑같은 게 여러 개 나옴) */
    @Test fun idriveSameCallDifferentDistanceIsOneEntry() {
        fun card(dist: String) = listOf("5초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)($dist)탁)14:30/양평양근로151",
            "도착", "분당경매장", "요금", "45,000", "즉시배차", "바로 배차됩니다", "거부")
        svc.handleScreen(IDRIVE, card("3,012M"))
        Store.setCurrent(ctx, null)
        svc.handleScreen(IDRIVE, card("2,950M"))
        Store.setCurrent(ctx, null)
        svc.handleScreen(IDRIVE, card("1.2KM"))
        assertEquals(1, Store.history(ctx).count { "양근로" in it.originRaw })
    }

    /** 카카오 대리 콜(말풍선 끔): 분당 1,000원 이상이면 꿀 표시 — 16,000원 / 12분 = 1,333원 */
    @Test fun daeriHoneyWithoutBubble() {
        svc.handleScreen(KAKAO, listOf("프로 단독배정", "출발", "진안동 태안119안전센터", "도착", "경기 오산시 수청동 563-11", "약 12분 운행",
            "실제 \n 수익", "카드 | 확정 | 16,000", "넘기기", "단독배정 수락"))
        fun runBg() {   // 뒤쪽 읽기 스레드에 쌓인 일을 끝까지 돌린다
            val th = svc.javaClass.getDeclaredField("scanThread").apply { isAccessible = true }.get(svc) as android.os.HandlerThread
            org.robolectric.Shadows.shadowOf(th.looper).idle()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        runBg()
        assertTrue(Store.history(ctx).first().honey)
        // 12,000원 / 22분 = 545원 → 꿀 아님
        svc.handleScreen(KAKAO, listOf("프로 단독배정", "출발", "봉담읍 수원대학교", "도착", "수원시장안구 영화동 445-8", "약 22분 운행",
            "실제 \n 수익", "카드 | 확정 | 12,000", "넘기기", "단독배정 수락"))
        runBg()
        assertTrue(!Store.history(ctx).first().honey)
    }

    /** 콜마너 수락 팝업의 초록 '탁' 표시 = 탁송 (기사님 화면 사진) */
    @Test fun callmanerTakMark() {
        val c = CallParser.parse(listOf("위치 : 평동 평동빌딩  잔액 : 6,600원", "거리", "5km", "일반 설정", "거리", "요금", "시간", "출발지", "도착지",
            "0.7", "16분", "복합20K", "탁", "\\.6/즉후)수원도이치오토월드", "(화성시병점구)톨포]병점반정로12", "닫기", "수락"), "콜마너", allowFreeText = false)
        assertTrue(c != null && c.isTakson)
        // '탁' 표시가 그림이라 글자로 안 읽혀도 (실제 휴대폰) 도착지의 '톨포'로 탁송
        val c2 = CallParser.parse(listOf("위치 : 평동 평동빌딩  잔액 : 6,600원", "거리", "5km", "일반 설정", "거리", "요금", "시간", "출발지", "도착지",
            "0.7", "16분", "복합20K", "\\.6/즉후)수원도이치오토월드", "(화성시병점구)톨포]병점반정로12", "닫기", "수락"), "콜마너", allowFreeText = false)
        assertTrue(c2 != null && c2.isTakson)
        // 톨비 얘기가 없는 대리 콜은 그대로 대리
        val c3 = CallParser.parse(listOf("거리", "요금", "시간", "출발지", "도착지", "0.7", "16분", "20K", "인계동 나혜석거리", "(화성시병점구)병점반정로12", "닫기", "수락"), "콜마너", allowFreeText = false)
        assertTrue(c3 != null && !c3.isTakson)
    }

    /** 로지 'N초 후 자동취소' 화면: 아무것도 안 누르면 취소되는 화면 → 시간이 지나도 '배정'으로 바뀌지 않는다 (기사님: 배정 아닌데 배정으로 나옴) */
    @Test fun logiAutoCancelIsNotAssigned() {
        svc.handleScreen(LOGI, listOf("9", "초 후 자동취소", "출발지", "탁송)11:30/수원서둔동323-51\n\n상세:경기 수원시 권선구 서둔동 323-51\n금액: 45000원",
            "도착지", "인천 제물포구 항동7가)항동7가 57-8", "추가 정보", "후불오더입니다.", "상세정보보기", "배차취소", "퀵서치 중지"))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(30))
        assertTrue(!Store.current(ctx)!!.accepted)
        assertEquals(0, trips().size)
        // 상세배차정보 화면이 뜨면(배정 확정) 그때 기록
        svc.handleScreen(LOGI, listOf("상세배차정보", "출발지", "탁송)11:30/수원서둔동323-51\n\n상세:경기 수원시 권선구 서둔동 323-51\n금액: 45000원",
            "도착지", "인천 제물포구 항동7가)항동7가 57-8", "요금", "45000원", "입금액", "9000원", "경로안내", "완료처리", "배차취소", "닫기"))
        assertTrue(Store.current(ctx)!!.accepted)
        assertEquals(45000, trips().single().fare)
    }

    /** 글자 없는 칸 이름으로 탁송 표시 알아보기 (콜마너 초록 '탁') */
    @Test fun takMarkNames() {
        listOf("ivTakIcon", "iv_tak", "tvTak#TextView", "imgTaksong", "order_consign_icon", "ivConsign").forEach { assertTrue(it, svc.isTakMark(it)) }
        listOf("ivCarIcon", "ivWalkIcon", "ivAppIcon", "mainmenu", "ivReserveGuide", "btnTake", "ivStake", "btnKeywordIncluding_img").forEach { assertTrue(it, !svc.isTakMark(it)) }
    }

    /** 카카오 프로 단독배정: [단독배정 확인]을 눌렀어도(또는 버튼 줄이 통째로 눌린 걸로 와도) 배정 완료 화면이 안 뜨면 기록하지 않는다 */
    @Test fun kakaoSoloNotRecordedWithoutAssignedScreen() {
        val card = listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 300m / 약 5분", "시흥시 대야동", "대야상업1공영주차장",
            "시흥시 은행동", "은계파크자이아파트", "약 9분 운행", "카드 | 확정", "실제수익", "12,000")
        svc.handleScreen(KAKAO, card)
        svc.handleClick(KAKAO, listOf("넘기기", "단독배정 확인"))
        svc.handleClick(KAKAO, listOf("단독배정 확인"))
        assertEquals(0, trips().size)
        svc.handleClick(KAKAO, listOf("넘기기"))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(30))
        assertEquals(0, trips().size)
    }

    /** 카카오 콜 대기 목록에서 콜을 눌러 연 카드 (기사님 화면) → 받은 콜 목록에 들어가야 한다 */
    @Test fun kakaoListPopupIsCollected() {
        svc.handleScreen(KAKAO, listOf("콜 대기", "콜 수요 지도", "리스트 설정", "출발지", "도착지", "실제수익",
            "출발", "도보 7.7km(약153분 )", "도착", "약 15분 운행",
            "출발", "권선동 별법동태탕왕해물찜 권선점", "도착", "♥", "경기 오산시 수청동 오산대역 1호선", "약 15분 운행",
            "실제 \n 수익", "카드 | 확정 | 24,800", "추천가", "콜받도착", "닫기", "수락"))
        val h = Store.history(ctx).firstOrNull { "별법동태탕" in it.originRaw }
        println("KLIST " + h?.originRaw + " -> " + h?.destRaw + " fare=" + h?.fare)
        assertTrue(h != null)
        assertEquals(24800, CallParser.won(h!!.fare))
    }

    /** 콜단지 목록에서 열어 본 콜(지금 콜로 잡혔지만 말풍선은 안 띄움)이 대리 앱에 다시 뜨면, 안전망 읽기여도 말풍선을 띄운다 */
    @Test fun bubbleShownForCallOpenedInAppThenSeenAgain() {
        val card = listOf("상세배차정보", "출발지", "탁송)수원오목천로121-3", "도착지", "분당현대글로비스/톨포", "요금", "25,000")
        val c = CallParser.parse(card, "로지")!!.copy(pkg = LOGI)
        Store.setCurrent(ctx, c)          // 콜단지 목록에서 열어 봄 (말풍선 없음)
        val f = svc.javaClass.getDeclaredField("polling").apply { isAccessible = true }
        f.set(svc, true)                  // 0.5초 안전망 읽기
        svc.handleScreen(LOGI, card)
        f.set(svc, false)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val shown = svc.javaClass.getDeclaredField("shownKey").apply { isAccessible = true }.get(svc)
        assertEquals(c.key, shown)
    }

    /** 카카오 12,000원 / 8분 = 분당 1,500원이지만 순익 12,000원 이하라 꿀 아님 */
    @Test fun smallFareIsNotHoney() {
        svc.handleScreen(KAKAO, listOf("프로 단독배정", "출발", "수원시 팔달구 지동 백리향", "도착", "수원시 영통구 매탄동 한국1차아파트", "약 8분 운행",
            "실제 \n 수익", "카드 | 확정 | 12,000", "넘기기", "단독배정 수락"))
        val th = svc.javaClass.getDeclaredField("scanThread").apply { isAccessible = true }.get(svc) as android.os.HandlerThread
        org.robolectric.Shadows.shadowOf(th.looper).idle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(Store.history(ctx).first { "백리향" in it.originRaw }.honey.not())
    }

    /** 기사님: 구의동(29,600)을 잡았는데 방금 본 다른 콜(이콘시스템)이 기록됨 — 배정 완료 화면 주소를 못 읽어도 금액으로 맞는 콜을 찾는다 */
    @Test fun kakaoAssignedPicksCallByFare() {
        svc.handleScreen(KAKAO, listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 300m / 약 5분", "화곡동", "구찌7090 라이브카페",
            "서울 광진구 구의동", "하늘애아파트", "약 40분 운행", "카드 | 확정", "실제수익", "29,600"))
        svc.handleScreen(KAKAO, listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 500m / 약 8분", "화곡동", "이콘시스템",
            "경기 김포시 고촌읍", "수기마을힐스테이트1단지", "약 25분 운행", "카드 | 확정", "실제수익", "21,600"))
        // 배정 완료 화면: 주소는 아직 안 그려지고 금액만 읽힘
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "카드 | 확정", "29,600", "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"))
        val t = trips().single()
        assertTrue(t.origin, "구찌7090" in t.origin)
        assertEquals(29600, t.fare)
    }

    /** 주소도 금액도 못 읽은 배정 완료 화면 + 오래된 '방금 콜' → 기록하지 않는다 */
    @Test fun kakaoAssignedUnreadableOldCallNotRecorded() {
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "화곡동 이콘시스템", "경기 김포시 고촌읍 수기마을힐스테이트1단지", listOf("화곡동 이콘시스템"),
            listOf("경기 김포시 고촌읍 수기마을힐스테이트1단지"), "21,600", pkg = KAKAO, capturedAt = System.currentTimeMillis() - 10 * 60_000L))
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"))
        assertEquals(0, trips().size)
    }

    /** 분할 화면: 위 창(로지)에 콜이 계속 떠 있어도 아래 창(I-Driver)의 새 콜카드를 읽고, 위 창의 예전 카드가 지금 콜을 다시 뺏지 않는다 */
    @Test fun splitScreenTwoCallApps() {
        val logi = listOf("상세배차정보", "출발지", "탁송)수원오목천로121-3", "도착지", "분당현대글로비스/톨포", "요금", "25,000")
        val idrive = listOf("5초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(434M)탁)스)남)완후)수원.고색동1191",
            "도착", "인천.간석동235-12", "요금", "40,000", "즉시배차", "바로 배차됩니다", "거부")
        svc.handleScreen(LOGI, logi)
        svc.handleScreen(IDRIVE, idrive)
        assertTrue(Store.current(ctx)!!.originRaw.contains("고색동"))
        // 다음 읽기: 로지 창이 먼저 읽혀도 지금 콜은 I-Driver 그대로
        svc.handleScreen(LOGI, logi)
        svc.handleScreen(IDRIVE, idrive)
        assertTrue(Store.current(ctx)!!.originRaw.contains("고색동"))
        assertEquals(1, Store.history(ctx).count { "고색동" in it.originRaw })
    }

    /** 기사님: 꿀인데 파란 말풍선 — 처음 읽을 때 요금이 아직 안 그려졌으면, 다시 읽어 요금이 채워질 때 꿀 계산을 다시 한다 */
    @Test fun honeyRecalculatedWhenFareArrivesLater() {
        val full = listOf("프로 단독배정", "출발", "도보 416m(약6분 )", "도착", "약 26분 운행",
            "출발", "화양동 서울스타본정형외과의원", "도착", "서울 도봉구 방학동 서울 도봉구 시루봉로22길 19", "약 26분 운행",
            "실제 \n 수익", "카드 | 확정 | 28,800", "추천가", "넘기기", "단독배정 수락")
        val noFare = full.filterNot { "28,800" in it }
        fun idleAll() {
            fun field(n: String) = svc.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(svc)
            org.robolectric.Shadows.shadowOf((field("scanThread") as android.os.HandlerThread).looper).idle()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val calc = field("calc") as java.util.concurrent.ThreadPoolExecutor   // 말풍선 계산이 끝날 때까지
            while (calc.activeCount > 0) Thread.sleep(5)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        svc.handleScreen(KAKAO, noFare); idleAll()
        assertTrue(!Store.history(ctx).first { "화양동" in it.originRaw }.honey)
        svc.handleScreen(KAKAO, full); idleAll()
        idleAll()
        assertTrue(Store.history(ctx).first { "화양동" in it.originRaw }.honey)
    }

    /** 같은 금액(20,000) 콜을 최근에 두 개 봤으면 배정 화면 금액만으로는 어느 건지 몰라 기록하지 않는다 */
    @Test fun kakaoAssignedAmbiguousFareNotRecorded() {
        svc.handleScreen(KAKAO, listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 300m / 약 5분", "인계동", "아우라더그릴 주차장",
            "경기 화성시 병점구", "수영로 61-7", "약 20분 운행", "카드 | 확정", "실제수익", "20,000"))
        svc.handleScreen(KAKAO, listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 500m / 약 8분", "수원시 영통구", "영통동 토야주차장",
            "화성시 병점구", "병점노을3로 8", "약 18분 운행", "카드 | 확정", "실제수익", "20,000"))
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "카드 | 확정", "20,000", "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"))
        assertEquals(0, trips().size)
    }

    /** 배정 버튼이 없는 화면의 '배정완료'·'운행중' 글자(내역·목록)로는 수락이 되지 않는다 */
    @Test fun kakaoHistoryWordIsNotAssigned() {
        svc.handleScreen(KAKAO, listOf("운행중", "수원시 팔달구 인계로166번길 47-17", "화성시 수영로 61-7", "카드 | 확정", "20,000"))
        assertEquals(0, trips().size)
    }

    /** 카카오: 콜 잡은 시각(배정 완료) ~ 운행 시작(운행 중 화면). 콜카드를 10분 전에 보고 나중에 잡았어도 잡은 때부터 센다 */
    @Test fun kakaoAcceptToDriveStart() {
        val now = System.currentTimeMillis()
        svc.handleScreen(KAKAO, soloCard)
        Store.setCurrent(ctx, Store.current(ctx)!!.copy(capturedAt = now - 10 * 60_000L))   // 카드는 10분 전에 처음 봄
        svc.handleScreen(KAKAO, assigned)
        val t = trips().single()
        assertTrue("${t.time - now}", t.time >= now)               // 카드 본 때가 아니라 배정된 때
        assertEquals(0, t.pickupMin)                                // 아직 출발 전이면 안 보임
        svc.handleScreen(KAKAO, assigned)                           // 배정 화면을 다시 읽어도 그대로
        assertEquals(t.time, trips().single().time)
        Store.upsertTrip(ctx, t.copy(time = now - 14 * 60_000L))    // 14분 전에 잡음
        svc.handleScreen(KAKAO, listOf("운행 중", "메뉴", "도착지", "경기 오산시 지곶길 33-12", "카드 | 확정", "27,200", "길안내", "밀어서 운행 종료"))
        val d = trips().single()
        assertTrue(d.startAt >= now); assertTrue("${d.pickupMin}", d.pickupMin in 14..15)
        assertEquals(27200, d.fare)
        // 껐다 켜도(저장 → 다시 읽기) 남는다
        assertEquals(d.pickupMin, Store.trips(ctx).single().pickupMin)
    }

    /** 다른 앱(로지·I-Driver·T맵·콜마너)도 카드를 처음 본 때가 아니라 잡은 때부터 센다 (기사님: "다른 어플들도 확인 해봐") */
    @Test fun otherAppsAcceptToDriveStart() {
        val from = System.currentTimeMillis()
        var ago = 10
        fun seenEarlier() = Store.setCurrent(ctx, Store.current(ctx)!!.copy(capturedAt = from - ago++ * 60_000L))
        // 로지: 자동취소 창 → 상세배차정보가 뜨면 잡은 것
        svc.handleScreen(LOGI, listOf("9", "초 후 자동취소", "출발지", "탁송)11:30/수원서둔동323-51\n\n상세:경기 수원시 권선구 서둔동 323-51\n금액: 45000원",
            "도착지", "인천 제물포구 항동7가)항동7가 57-8", "추가 정보", "상세정보보기", "배차취소", "퀵서치 중지"))
        seenEarlier()
        svc.handleScreen(LOGI, listOf("상세배차정보", "출발지", "탁송)11:30/수원서둔동323-51\n\n상세:경기 수원시 권선구 서둔동 323-51\n금액: 45000원",
            "도착지", "인천 제물포구 항동7가)항동7가 57-8", "요금", "45000원", "입금액", "9000원", "경로안내", "완료처리", "배차취소", "닫기"))
        // I-Driver: [즉시배차]
        svc.handleScreen(IDRIVE, listOf("13초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(434M)탁)스)남)완후)수원.고색동1191",
            "도착", "인천.간석동235-12", "요금", "40,000", "즉시배차", "바로 배차됩니다", "거부"))
        seenEarlier()
        svc.handleClick(IDRIVE, listOf("즉시배차", "바로 배차됩니다"))
        // T맵: [콜 수락하기]
        svc.handleScreen(TMAP, listOf("tmapcall", "카드", "실수익", "28,800", "point", "이동", "도보 0분", "약 8m", "출발", "평택동 서울e라인치과교정과치과의원",
            "약 30분 운행", "도착", "평택시 안중읍 이화마을건영캐스빌아파트", "거절", "콜 수락하기"))
        seenEarlier()
        svc.handleClick(TMAP, listOf("콜 수락하기"))
        // 콜마너: [수락]
        val cm = "com.callmaner.driver"
        svc.handleScreen(cm, listOf("잔액 : 16,200원", "위치", "0.6", "31분", "21km", "현금45K(+3K)", "&3/]불당동서울금방", "(아산시)선장면신성리아산신성리신성길32", "닫기", "수락"))
        seenEarlier()
        svc.handleClick(cm, listOf("수락"))
        for (pkg in listOf(LOGI, IDRIVE, TMAP, cm)) {
            val t = trips().single { it.pkg == pkg }
            assertTrue("$pkg ${t.time - from}", t.time >= from)
            // 잡은 지 14분 뒤 [운행 시작] 버튼
            Store.upsertTrip(ctx, t.copy(time = System.currentTimeMillis() - 14 * 60_000L))
            svc.handleClick(pkg, listOf("운행 시작"))
            val got = trips().single { it.pkg == pkg }.pickupMin
            assertTrue("$pkg $got", got in 14..15)   // 그 사이 시계가 다음 분으로 넘어가면 15
        }
    }

    /** 운행 시작·종료 버튼 → 잡은 기록에 실제 운행 시각 */
    @Test fun driveStartEndRecorded() {
        svc.handleScreen(IDRIVE, listOf("13초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", "자배)(434M)탁)스)남)완후)수원.고색동1191",
            "도착", "인천.간석동235-12", "요금", "40,000", "즉시배차", "바로 배차됩니다", "거부"))
        svc.handleClick(IDRIVE, listOf("즉시배차", "바로 배차됩니다"))
        svc.handleClick(IDRIVE, listOf("운행 시작"))
        val t0 = trips().single()
        assertTrue(t0.startAt > 0 && t0.endAt == 0L)
        // '완료' 탭(목록 이름)은 종료가 아님
        svc.handleClick(IDRIVE, listOf("완료"))
        assertEquals(0L, trips().single().endAt)
        svc.handleClick(IDRIVE, listOf("완료처리"))
        assertTrue(trips().single().endAt >= t0.startAt)
        // 이미 끝난 기록에 다시 시작은 안 들어감
        svc.handleClick(IDRIVE, listOf("운행 시작"))
        assertEquals(t0.startAt, trips().single().startAt)
    }

    /** 같은 앱의 두 창(뒤 창에 예전 콜, 앞 창에 새 카드): 매번 읽어도 지금 콜이 왔다 갔다 하지 않고 새 카드에 말풍선 */
    @Test fun twoWindowsSameAppDoNotPingPong() {
        val back = listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 500m / 약 8분", "수원시 영통구", "영통동 토야주차장",
            "화성시 병점구", "병점노을3로 8", "약 18분 운행", "카드 | 확정", "실제수익", "20,000")
        val front = listOf("콜 대기", "콜 수요 지도", "리스트 설정", "출발", "도보 7.6km(약151분 )", "도착", "약 11분 운행",
            "출발", "수원시권선구 권선동 수원권선종합시장 민영 주차장", "도착", "♥", "화성시병점구 진안동 정엄빌딩", "T 전화 | 약 11분 운행",
            "실제 \n 수익", "현금 | 확정 | 16,000", "콜받도착", "무료보험", "닫기", "수락")
        repeat(3) {
            svc.handleScreen(KAKAO, back, "$KAKAO#1")
            svc.handleScreen(KAKAO, front, "$KAKAO#2")
            assertTrue(Store.current(ctx)!!.originRaw.contains("권선종합시장"))
        }
        assertEquals(1, Store.history(ctx).count { "권선종합시장" in it.originRaw })
    }

    /** 'T 전화' + '무료보험' = 제휴콜 (기사님 화면) / 무료보험이 없는 T 전화는 제휴 아님 */
    @Test fun kakaoTcallWithFreeInsuranceIsPartner() {
        svc.handleScreen(KAKAO, listOf("콜 대기", "콜 수요 지도", "리스트 설정", "출발", "도보 646m(약11분 )", "도착", "약 25분 운행",
            "출발", "화성시병점구 진안동 진안동 431-13", "도착", "♥", "화성시동탄구 산척동 718", "T 전화 | 약 25분 운행",
            "실제 \n 수익", "복합 | 확정 | 19,200", "콜받도착", "무료보험", "넘기기", "수락"))
        val c = Store.current(ctx)!!
        assertTrue(c.tcall); assertTrue(c.partner)
    }

    /** 5분 전에 본 같은 금액 콜은 배정 화면(카드 없이 자동수락된 다른 콜)으로 기록하지 않는다 */
    @Test fun kakaoAssignedOldSameFareNotRecorded() {
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "인계동 헤이헤어살롱 인계점", "경기 수원 팔달구 매산로 3", listOf("인계동 헤이헤어살롱 인계점"),
            listOf("경기 수원 팔달구 매산로 3"), "20,800", pkg = KAKAO, capturedAt = System.currentTimeMillis() - 5 * 60_000L))
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "카드 | 확정", "20,800", "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"))
        assertEquals(0, trips().size)
    }

    /** 기사님 기록 23:44: 뒤에 남아 있던 예전 배정 화면(주소 먼저, '배정 완료'는 맨 끝)을 읽어도 같은 금액의 다른 콜(헤이헤어살롱)을 기록하지 않는다 */
    @Test fun kakaoStackedAssignedScreenWithTitleLast() {
        val old = CallInfo("카카오T 대리", "진안동 삼성우리요양병원", "경기 수원 영통구 매탄동 영통구청", listOf("진안동 삼성우리요양병원"),
            listOf("경기 수원 영통구 매탄동 영통구청"), "20,800", pkg = KAKAO, accepted = true, capturedAt = System.currentTimeMillis() - 30 * 60_000L)
        Store.setCurrent(ctx, old)
        val before = trips().size
        svc.handleScreen(KAKAO, listOf("프로 단독배정", "출발", "인계동 헤이헤어살롱 인계점", "도착", "♥", "경기 수원 팔달구 매산로 3", "약 10분 운행",
            "실제 \n 수익", "카드 | 확정 | 20,800", "콜밭도착", "넘기기", "단독배정 수락"))
        svc.handleScreen(KAKAO, listOf("진안동", "삼성우리요양병원", "경기 수원 영통구 매탄동", "영통구청", "카드 | 확정", "20,800",
            "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림", "배정 완료", "배정취소", "메뉴"), "$KAKAO#9")
        assertTrue(trips().none { "헤이헤어" in it.origin })
        assertEquals(before, trips().size)
    }

    /** '운행 완료' 화면이 여러 번 읽혀도 종료는 한 번, 화면 금액(20,800P)의 기록에 */
    @Test fun driveEndOnceAndByFare() {
        val now = System.currentTimeMillis()
        Store.upsertTrip(ctx, Store.Trip(id = 501, time = now - 40 * 60_000L, origin = "병점동 병점중학교 후문", dest = "능동", program = "카카오대리", fare = 19200, pkg = KAKAO, confirmed = false))
        Store.upsertTrip(ctx, Store.Trip(id = 502, time = now - 30 * 60_000L, origin = "진안동 삼성우리요양병원", dest = "영통구청", program = "카카오대리", fare = 20800, pkg = KAKAO, confirmed = false, startAt = now - 25 * 60_000L))
        Store.upsertTrip(ctx, Store.Trip(id = 503, time = now - 20 * 60_000L, origin = "인계동 블룸앤프룻", dest = "어딘가", program = "카카오대리", fare = 18000, pkg = KAKAO, confirmed = false))
        val done = listOf("20,800P", "카드 자동결제가 완료되었습니다.", "카드결제", "20,800 P", "고객에게 현금을 받지 마세요.", "완료", "운행 완료", "운영센터")
        repeat(3) { svc.handleScreen(KAKAO, done) }
        val ended = Store.trips(ctx).filter { it.id in 501L..503L && it.endAt > 0 }
        assertEquals(listOf(502L), ended.map { it.id })
    }

    /** 기사님 화면: 경유 있는 배정 완료 (인계동 하운드호텔 → 상현동 경유 → 용산푸르지오써밋 57,600) */
    @Test fun kakaoAssignedWithVia() {
        val before = trips().size
        // 창 읽는 순서에 따라 '배정 완료'가 맨 끝에 오는 경우 (1.26에서는 이때 주소를 못 읽었음)
        svc.handleScreen(KAKAO, listOf("인계동", "하운드호텔", "상현동 경유", "서울 용산구 한강로2가", "용산푸르지오써밋아파트",
            "카드 | 확정", "57,600", "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림", "배정 완료", "배정취소", "메뉴"))
        val t = trips().firstOrNull { it.fare == 57600 }
        assertTrue(t != null)
        assertTrue("하운드호텔" in t!!.origin)
        assertTrue("용산" in t.dest)
        assertTrue("상현동" in t.via)
        assertEquals(before + 1, trips().size)
    }

    /** 기사님 화면: 같은 카카오 콜이 두 번 기록됨 (한 번은 출발지에 고객 요청 문장) → 하나만, 출발지는 진짜 주소 */
    @Test fun kakaoAssignedNoticeLineNotOrigin() {
        val before = trips().size
        svc.handleScreen(KAKAO, listOf("5시리즈 또는 BMW 경험 기사님들만 운행 가능합니다", "인계동", "빛나는바다 인계점", "경기 수원 영통구 망포동", "영통푸르지오트레시엔",
            "카드 | 확정", "20,000", "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림", "배정 완료", "배정취소", "메뉴"), "$KAKAO#3")
        svc.handleScreen(KAKAO, listOf("배정 완료", "배정취소", "메뉴", "인계동", "빛나는바다 인계점", "경기 수원 영통구 망포동", "영통푸르지오트레시엔",
            "카드 | 확정", "20,000", "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"), "$KAKAO#3")
        val got = trips().filter { it.fare == 20000 }
        assertEquals(before + 1, trips().size)
        assertEquals(1, got.size)
        assertTrue(got[0].origin, got[0].origin.startsWith("인계동"))
    }

    /** 같은 앱·같은 도착지·같은 요금이 10분 안에 또 오면 출발지 글자가 달라도 하나로 */
    @Test fun sameDestFareWithinTenMinutesIsSameCall() {
        val now = System.currentTimeMillis()
        val before = trips().size
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "이상한 글자 안내문", "경기 수원 영통구 망포동 영통푸르지오트레시엔", listOf("이상한 글자 안내문"),
            listOf("경기 수원 영통구 망포동 영통푸르지오트레시엔"), "20,000", pkg = KAKAO, accepted = true, capturedAt = now - 6_000))
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "인계동 빛나는바다 인계점", "경기 수원 영통구 망포동 영통푸르지오트레시엔", listOf("인계동 빛나는바다 인계점"),
            listOf("경기 수원 영통구 망포동 영통푸르지오트레시엔"), "20,000", pkg = KAKAO, accepted = true, capturedAt = now))
        assertEquals(before + 1, trips().size)
        assertTrue(trips().any { it.fare == 20000 && it.origin.startsWith("인계동") })
    }

    /** 카카오T 대리 제휴콜은 꿀 표시 안 함 (다른 앱 제휴는 그대로) */
    @Test fun kakaoPartnerNeverHoney() {
        val k = CallInfo("카카오T 대리", "인계동 나혜석거리", "경기 수원 영통구 매탄동 영통구청", listOf("인계동 나혜석거리"), listOf("경기 수원 영통구 매탄동 영통구청"),
            "40,000", pkg = KAKAO, partner = true)
        assertTrue(k.noHoney)
        Store.setCurrent(ctx, k)
        Store.setHoney(ctx, k.key)
        assertTrue(Store.current(ctx)?.honey != true)
        assertTrue(Store.history(ctx).none { it.key == k.key && it.honey })
        assertTrue(!k.copy(pkg = "com.callmaner", source = "콜마너").noHoney)
        assertTrue(!k.copy(partner = false).noHoney)
        assertTrue(k.copy(partner = false, tcall = true).noHoney)   // T전화 콜도 카카오 제휴
    }

    /** 기사님 기록 22:11:07: 카카오 콜 리스트(예약콜 한 줄)는 콜이 아니다 → 말풍선·받은 콜 없음. 리스트 위에 뜬 콜카드는 그대로 읽는다 */
    @Test fun kakaoListWithOneReservationRowIsNotCall() {
        Store.clearHistory(ctx)
        val list = listOf("프로 단독배정 적용중", "...", "내위치 : 경기 화성시 만세구 향남읍 행정리 572 향남환승터미널 전기차충전소", "귀가지원콜 자동수락 중",
            "프로 단독배정 6분 14초", "출발지", "도착지", "실제수익", "대기중인 리스트콜이 없습니다.", "예약콜 리스트", "8시간 후", "74.0km", "남가좌동", "서울 중구 쌍림동",
            "추천가 | 12km", "19,200", "카드 | 확정", "정렬옵션", "새로고침", "콜 대기", "콜 수요 지도", "리스트 설정")
        assertTrue(!svc.handleScreen(KAKAO, list))
        assertTrue(Store.history(ctx).none { "남가좌동" in it.originRaw })
        // 21:20:03 목록 (여러 줄)
        val list2 = listOf("프로 단독배정 적용중", "...", "내위치 : 경기 수원시 영통구 망포동 542-2 바라봄안경원 망포점", "프로 단독배정 57분 18초", "출발지", "도착지", "실제수익",
            "3.3km", "영통3동", "오산시 내삼미동 883-3", "23분", "18,400", "카드 | 확정", "예약콜 리스트", "대기중인 예약콜이 없습니다.", "정렬옵션", "새로고침", "콜 대기", "콜 수요 지도", "리스트 설정")
        assertTrue(!svc.handleScreen(KAKAO, list2))
        // 21:20:06 리스트 위에 뜬 콜카드 → 읽음
        val card = listOf("프로 단독배정 적용중", "...", "출발", "화성시동탄구 반송동 골프존파크 동탄반송2점 ♥바차 ", "도착", "화성시만세구 남양읍신남리 화성시청역 (2024년10월예정)",
            "T 전화 | 약 24분 운행", "실제 \n 수익", "카드 | 확정 | 32,000", "무료보험", "닫기", "수락", "콜 대기", "콜 수요 지도", "리스트 설정")
        assertTrue(svc.handleScreen(KAKAO, card))
        assertTrue(Store.history(ctx).any { "골프존" in it.originRaw })
    }

    /** 기사님 화면: 귀가지원 콜카드 ("1 초 뒤 자동수락" 버튼이 있어도 귀가콜) */
    @Test fun kakaoHomeCallCardIsMarked() {
        val c = CallParser.parse(listOf("귀가지원 콜", "프로 단독배정", "출발", "삼성동 전주회관", "도착", "♥", "경기 수원 영통구 이의동", "써밋플레이스광교아파트",
            "약 31분 운행", "실제 \n 수익", "카드 | 확정 | 32,600", "추천가", "콜밭도착", "거절", "1 초 뒤 자동수락"), "카카오T 대리", allowFreeText = false)
        assertNotNull(c)
        assertTrue(c!!.homeCall)
        // 대기 화면 메뉴의 '귀가지원콜 … 자동수락 중'은 귀가콜 아님
        assertTrue(CallParser.parse(listOf("귀가지원콜", "수원시 권선구 외 4곳 자동수락 중", "단독배정권", "적용 중"), "카카오T 대리", allowFreeText = false)?.homeCall != true)
    }

    /** 출발·도착이 같아도 요금이 다르면 받은 콜 목록에 새로 들어간다 (요금이 같으면 하나) */
    @Test fun sameRouteDifferentFareIsNewCall() {
        Store.clearHistory(ctx)
        fun card(fare: String) = listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 600m / 약 9분 ", "망포동", "긴자 신영통점 주차장", "경기 안양 만안구 안양동", "에버덴",
            "약 59분 운행", "카드 | 확정", "실제수익", fare)
        svc.handleScreen(KAKAO, card("41,600"))
        svc.handleScreen(KAKAO, card("41,600"))
        assertEquals(1, Store.history(ctx).count { "에버덴" in it.destRaw })
        svc.handleScreen(KAKAO, card("45,600"))
        val got = Store.history(ctx).filter { "에버덴" in it.destRaw }.map { CallParser.won(it.fare) }.sorted()
        assertEquals(listOf(41600, 45600), got)
        assertEquals(45600, CallParser.won(Store.current(ctx)!!.fare))
        // 요금을 처음에 못 읽은 경우는 같은 콜 (요금만 채움)
        Store.clearHistory(ctx)
        svc.handleScreen(KAKAO, card("").dropLast(1))
        svc.handleScreen(KAKAO, card("41,600"))
        assertEquals(listOf(41600), Store.history(ctx).filter { "에버덴" in it.destRaw }.map { CallParser.won(it.fare) })
    }

    /** 같은 창에 같은 길 다른 금액 콜이 다시 떠도 (사이에 다른 창 콜을 봤어도) 새로 수집 */
    @Test fun sameRouteDifferentFareAfterOtherWindow() {
        Store.clearHistory(ctx)
        fun card(fare: String) = listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 600m / 약 9분 ", "망포동", "긴자 신영통점 주차장", "경기 안양 만안구 안양동", "에버덴",
            "약 59분 운행", "카드 | 확정", "실제수익", fare)
        val other = listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 500m / 약 8분", "수원시 영통구", "영통동 토야주차장",
            "화성시 병점구", "병점노을3로 8", "약 18분 운행", "카드 | 확정", "실제수익", "20,000")
        svc.handleScreen(KAKAO, card("41,600"), "$KAKAO#1")
        svc.handleScreen(KAKAO, other, "$KAKAO#2")
        svc.handleScreen(KAKAO, card("45,600"), "$KAKAO#1")
        val got = Store.history(ctx).filter { "에버덴" in it.destRaw }.map { CallParser.won(it.fare) }.sorted()
        assertEquals(listOf(41600, 45600), got)
        assertEquals(45600, CallParser.won(Store.current(ctx)!!.fare))
        // 금액까지 같은 예전 카드는 그대로 무시
        svc.handleScreen(KAKAO, other, "$KAKAO#2")
        svc.handleScreen(KAKAO, card("45,600"), "$KAKAO#1")
        assertEquals(2, Store.history(ctx).count { "에버덴" in it.destRaw })
    }

    /** 로지 퀵서치: 도착지에 '비흡연기사님'이 섞여 있어도 번지 주소가 있으면 콜로 읽는다 (기사님: 말풍선 안 뜸) */
    @Test fun logiQuickSearchWithDriverNote() {
        val t = listOf("퀵서치", "1", "초 후 자동취소", "출발지", "탁송)13시쯤)수원.평동 110-5\n상세:경기 수원시 권선구 평동 110-5 평동 110-5\n금액: 60000원",
            "도착지", "\n\n대전 유성구\n송강동)비흡연기사님)대전.송강동 176-9", "추가\n정보",
            "후불오더입니다. 완료후 10분내 입금\n출발:탁송)13시쯤)수원.평동 110-5\n상세:경기 수원시 권선구 평동 110-5 평동 110-5\n금액: 60000원\n도착:대전 유성구\n송강동)비흡연기사님)대전.송강동 176-9",
            "상세정보보기", "배차취소", "퀵서치\n중지")
        assertTrue(svc.handleScreen(LOGI, t))
        val c = Store.current(ctx)!!
        assertTrue(c.destRaw, "송강동 176-9" in c.destRaw)
        assertEquals(60000, CallParser.won(c.fare))
        assertTrue(c.isTakson)
        // 고객 요청 문장은 여전히 주소가 아님
        assertTrue(!CallParser.looksLikeAddress("5시리즈 또는 BMW 경험 기사님들만 운행 가능합니다"))
    }

    // 기사님 읽기 기록 (12/12 00:34) — 콜 리스트 위 단독배정 카드 / '향남읍 117m' 거리 줄 / 배정 완료의 '향남읍'
    private val kList = listOf("프로 단독배정 59분 50초", "출발지", "실제수익", "0.1km", "향남읍", "0.1km", "향남읍", "추천가 | 제휴 | 27분", "카드 | 확정",
        "0.1km", "향남읍", "평택시 죽백동 반도유보라아이비파크2단지아파트 203동", "추천가 | 제휴 | 33분", "40,000", "현금 | 확정",
        "0.1km", "향남읍", "경기 수원 장안구 정자동", "추천가 | 30분", "48,000", "카드 | 확정", "정렬옵션", "새로고침")

    /** 기사님(12/17): 콜 리스트 위 '프로 단독배정' 미리보기 창(버튼 없음)은 수집 안 함 */
    @Test fun kakaoListPreviewNotCollected() {
        Store.clearHistory(ctx)
        val t = kList + listOf("출발", "서현동 566m", "도착", "경기 광주시 초월읍", "약 24분 운행",
            "실제 \n 수익", "카드 | 확정 | 27,200", "프로 단독배정 17분 6초", "콜 대기", "콜 수요 지도", "리스트 설정")
        assertTrue(!svc.handleScreen(KAKAO, t))
        assertTrue(Store.history(ctx).none { "초월읍" in it.destRaw })
    }

    /** 버튼 없는 미리보기 창 ('향남읍 559m')도 수집 안 함 */
    @Test fun kakaoCardOverListNotCollected() {
        val t = kList + listOf("출발", "향남읍 559m", "도착", "오산시 궐동 궐동 826{죽담로 69 오산세교파라곤}", "제휴 | 약 25분 운행",
            "실제 \n 수익", "현금 | 확정 | 28,800�", "콜밭도착", "프로 단독배정", "콜 대기", "콜 수요 지도", "리스트 설정")
        assertTrue(!svc.handleScreen(KAKAO, t))
        assertTrue(trips().none { "궐동" in it.dest })
        // 리스트만 있으면 여전히 콜 아님
        assertNull(CallParser.parse(kList + listOf("콜 대기", "콜 수요 지도", "리스트 설정"), "카카오T 대리", allowFreeText = false))
    }

    /** 카드의 '향남읍 117m'(거리)는 출발지가 아니고, 배정 완료 화면과 같은 콜로 하나만 기록 */
    @Test fun kakaoCardDistanceLineThenAssigned() {
        val card = listOf("출발지", "실제수익", "출발", "향남읍 117m", "프로 단독배정", "출발", "향남읍 향남하길리공영주차장", "도착",
            "경기 수원 장안구 정자동 백설마을5단지동양성지아파트", "약 30분 운행", "실제 \n 수익", "카드 | 확정 | 48,000�", "추천가", "콜밭도착", "닫기", "단독배정 수락")
        val assigned = listOf("향남읍", "향남하길리공영주차장", "경기 수원 장안구 정자동", "백설마을5단지동양성지아파트", "카드 | 확정", "48,000",
            "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림", "배정 완료", "배정취소", "메뉴")
        svc.handleScreen(KAKAO, card)
        assertEquals("향남읍 향남하길리공영주차장", Store.current(ctx)!!.originRaw)
        svc.handleScreen(KAKAO, assigned)
        assertEquals(1, Store.history(ctx).count { "백설마을" in it.destRaw })
        assertTrue(Store.current(ctx)!!.accepted)
        assertEquals(1, trips().count { "백설마을" in it.dest })
    }

    /** 카카오 단독배정 카드가 덜 읽혀 [넘기기][단독배정 수락] 버튼 글자가 없어도 '잡은 콜'이 아니다 (기사님: 비전동 → 아산 28,000) */
    @Test fun kakaoCardWithoutButtonsNotRecorded() {
        val full = listOf("프로 단독배정", "출발", "비전동 자란공영주차장", "도착", "충남 아산시 음봉면 신휴리 215-49", "제휴 | 약 20분 운행",
            "실제 \n 수익", "카드 | 확정 | 28,000", "넘기기", "단독배정 수락")
        val partial = listOf("프로 단독배정", "출발", "비전동 자란공영주차장", "도착", "충남 아산시 음봉면 신휴리 215-49", "제휴 | 약 20분 운행",
            "실제 \n 수익", "카드 | 확정 | 28,000")
        val short = listOf("출발", "비전동", "도착", "충남 아산시 음봉면 신휴리 215-49", "실제수익", "28,000")
        assertFalse(CallParser.parse(partial, "카카오T 대리", allowFreeText = false)!!.accepted)
        assertFalse(CallParser.parse(short, "카카오T 대리", allowFreeText = false)!!.accepted)
        svc.handleScreen(KAKAO, full)
        svc.handleScreen(KAKAO, partial)
        svc.handleScreen(KAKAO, short)
        svc.handleScreen(KAKAO, partial)
        assertEquals(0, trips().count { "신휴리" in it.dest })
        assertFalse(Store.current(ctx)!!.accepted)
    }

    /** T맵 콜 카드: [콜 수락하기] 글자가 사라진 뒤 읽혀도 잡은 콜이 아니다 (기사님 기록 01:56 그대로) */
    @Test fun tmapCardWithoutAcceptNotRecorded() {
        val withBtn = listOf("tmapcall", "카드", "실수익", "28,800", "point", "이동", "도보 0분", "약 8m", "출발", "평택동 서울e라인치과교정과치과의원",
            "약 30분 운행", "도착", "평택시 안중읍 이화마을건영캐스빌아파트", "top glow", "거절", "9", "콜 수락하기")
        val noBtn = withBtn.dropLast(2)
        assertFalse(CallParser.parse(noBtn, "T맵대리", allowFreeText = false)!!.accepted)
        assertFalse(CallParser.parse(noBtn.dropLast(1), "T맵대리", allowFreeText = false)!!.accepted)
        svc.handleScreen(TMAP, withBtn)
        svc.handleScreen(TMAP, noBtn)
        assertEquals(0, trips().count { "안중읍" in it.dest })
        assertFalse(Store.current(ctx)!!.accepted)
    }

    // 기사님: 콜마너 콜 카드에 '픽' 표시가 있으면 수집하지 마
    /** 기사님(12/19): 콜마너 자동 콜카드 — 분할 화면(목록 + 카드), 다른 앱 위 팝업 — "현금45K(+3K)" 요금 */
    @Test fun callmanerAutoCardCollected() {
        val CM = "com.callmaner.driver"
        val list = listOf("정산", "메뉴", "환경설정", "오더잠금", "오더", "배차", "완료", "화면전환", "빠른설정", "거부", "지역", "불당초교:233m", "10.0 Km", "자동배차중",
            "거리", "출발지", "도착지", "2.0", "30ⓚ쌍용동족발야시장", "성환버스터미널", "2.2", "30ⓚ경)쌍용대로75>→두정동", "배방역")
        Store.clearHistory(ctx)
        assertTrue(svc.handleScreen(CM, list + listOf("잔액 : 16,200원", "위치", "0.6", "31분", "21km", "현금45K(+3K)", "&3/]불당동서울금방", "(아산시)선장면신성리아산신성리신성길32", "닫기", "수락")))
        Store.current(ctx)!!.let { c ->
            assertEquals(45000, CallParser.won(c.fare)); assertEquals("+3,000원", c.bonus); assertEquals("현금", c.pay)
            assertEquals("아산시 선장면 신성길 32", c.destQueries.first())
        }
        // 다른 앱 위에 뜬 팝업만
        assertTrue(svc.handleScreen(CM, listOf("0.3", "31분", "21km", "현금50K(+5K)", "&5/]불당동서울금방", "(아산시)선장면신성리 아산신성리신성길32", "닫기", "수락")))
        Store.current(ctx)!!.let { c -> assertEquals(50000, CallParser.won(c.fare)); assertEquals("+5,000원", c.bonus); assertTrue("불당동" in c.originRaw) }
    }

    @Test fun callmanerPickCardNotCollected() {
        val CM = "com.callmaner.driver"
        val head = listOf("위치 : 국민은행사거리  잔액 : 16,300원", "거리", "요금", "시간", "출발지", "도착지", "4.8", "16분", "25K")
        val tail = listOf("경기 평택시 용이동 470-5", "수원,강남", "닫기", "수락")
        svc.handleScreen(CM, head + "픽" + tail)
        assertEquals(null, Store.current(ctx))
        svc.handleScreen(CM, head + "픽 경기 평택시 용이동 470-5" + tail.drop(1))
        assertEquals(null, Store.current(ctx))
        assertTrue(svc.isPickMark("ivPickIcon#View")); assertTrue(svc.isPickMark("ic_pick")); assertFalse(svc.isPickMark("pickup_time"))
        // 픽이 없는 같은 카드는 그대로 수집 ('픽업' 글자는 픽 표시 아님)
        svc.handleScreen(CM, head + tail + "수원픽업요망")
        assertTrue(Store.current(ctx)?.originRaw.orEmpty().contains("용이동"))
    }

    /** 카카오 '운행 상세 정보'에 '법인' → 같은 운행 기록에 법인 표시 (새 기록은 안 생김) */
    @Test fun kakaoRideDetailMarksCorp() {
        val K = "com.kakao.driver"
        val now = System.currentTimeMillis()
        Store.upsertTrip(ctx, Store.Trip(id = 77L, time = now - 3600_000L, origin = "인계동 행화촌", dest = "경기 화성 동탄구 능동 숲속마을동탄자연앤데시앙아파트",
            program = "카카오대리", fare = 22400, callKey = "kc", pkg = K, confirmed = false))
        Store.upsertTrip(ctx, Store.Trip(id = 78L, time = now - 7200_000L, origin = "인계동 행화촌", dest = "수원역", program = "카카오대리", fare = 18000, pkg = K))
        val before = Store.trips(ctx).size
        svc.handleScreen(K, listOf("운행 상세 정보", "대리", "법인", "운행번호", "SZGIVJH", "출발지", "행화촌", "도착지", "숲속마을동탄자연앤데시앙아파트",
            "운행시간", "21:12 ~ 21:36", "운행수입", "자동결제 22,400원", "원천세", "-730원", "보험종류", "파트너사 대명서비스 보험", "보험사", "KB"))
        val ts = Store.trips(ctx)
        assertEquals(before, ts.size)
        assertTrue(ts.first { it.id == 77L }.corp)
        assertFalse(ts.first { it.id == 78L }.corp)
        assertEquals(0, ts.first { it.id == 77L }.tax)   // 표시만 — 원천징수는 안 건드림
    }

    // ---- 기사님(12/28): 제휴가 아닌 콜에 (제)가 붙음 — 뒤에 깔린 콜 리스트의 '경유 | 제휴 | 64분' 을 읽은 것 ----
    private val behind = listOf("프로 단독배정 적용중", "...", "출발지", "도착지", "실제수익",
        "0.9km", "범계동", "경기 화성시 병점동", "경유\u00a0|\u00a0제휴\u00a0|\u00a064분", "52,000", "현금\u00a0|\u00a0확정",
        "2.1km", "비산동", "안양시만안구 석수동", "법인 | 추천가 | 21분", "20,000 (+2,000P)", "복합 | 확정", "3.0km", "금정동", "경기 군포시 산본동", "18분", "17,600", "현금 | 확정")
    private val menu = listOf("콜 대기", "콜 수요 지도", "리스트 설정")
    private fun poil(vararg tag: String) = listOf("출발", "포일동 NH통합IT센터 후문", "도착", "♥", "경기 수원 영통구 망포동 영통아이파크캐슬1단지아파트 116동") + tag +
        listOf("실제 \n 수익", "카드 | 확정 | 37,600\uE001", "닫기", "수락")
    private fun kakao(t: List<String>) = CallParser.parse(t, "카카오T 대리", allowFreeText = false)!!

    @Test fun kakaoListBehindCardDoesNotMarkPartner() {
        for ((name, t) in listOf("뒤 리스트가 먼저" to behind + poil("약 30분 운행") + menu, "뒤 리스트가 나중" to poil("약 30분 운행") + behind + menu,
            "덜 지워진 리스트" to listOf("2.8km", "방배동", "경유 | 제휴 | 64분", "법인 | 45분", "39,200", "현금 | 확정") + poil("약 30분 운행") + menu, "카드만" to poil("약 30분 운행") + menu)) {
            val c = kakao(t)
            assertFalse("$name: 제휴", c.partner); assertFalse("$name: 법인", c.corp); assertFalse("$name: 추천가", c.recommended)
            assertEquals(name, "카드", c.pay); assertEquals(name, "", c.bonus); assertEquals(name, "", c.via)
            assertEquals(name, 37_600, CallParser.won(c.fare)); assertEquals(name, 30, c.driveMin)
            assertEquals(name, "포일동 NH통합IT센터 후문", c.originRaw); assertTrue("$name: ${c.destRaw}", "영통아이파크캐슬1단지" in c.destRaw)
        }
        // 말풍선·저장까지: 제휴로 남지 않고, 분당 1,253원이라 꿀콜 표시도 막히지 않는다
        svc.handleScreen(KAKAO, behind + poil("약 30분 운행") + menu); svc.handleScreen(KAKAO, poil("약 30분 운행", "추천가") + menu)
        val cur = Store.current(ctx)!!
        assertFalse(cur.partner); assertFalse(cur.noHoney); assertTrue(cur.recommended)
        assertEquals(1, Store.history(ctx).count { "포일동" in it.originRaw })
    }

    /** 이 콜 카드에 적힌 표시는 뒤 리스트가 같이 읽혀도 그대로 붙는다 */
    @Test fun kakaoMarksOnTheCardAreKept() {
        for (t in listOf(behind + poil("제휴 | 약 30분 운행") + menu, poil("제휴 | 약 30분 운행") + behind + menu, poil("제휴 | 약 30분 운행") + menu)) assertTrue(kakao(t).partner)
        assertTrue(kakao(behind + poil("법인 | 약 30분 운행") + menu).corp)
        assertTrue(kakao(behind + poil("약 30분 운행", "추천가") + menu).recommended)
        val tcall = kakao(behind + poil("T 전화 | 약 30분 운행", "무료보험") + menu); assertTrue(tcall.tcall); assertTrue(tcall.partner)
        // 단독배정 카드: 표시가 맨 위에 따로, 버튼도 위에
        val solo = kakao(behind + listOf("넘기기", "단독배정 확인", "프로 단독배정", "제휴", "도보 600m / 약 11분", "수원시영통구 신동 송원산업",
            "수원시팔달구 고등동", "수원역푸르지오자이아파트 북문", "카드 | 확정", "실제수익", "20,000"))
        assertTrue(solo.partner); assertEquals("프로 단독배정", solo.solo); assertEquals(11, solo.walkMin); assertEquals(20_000, CallParser.won(solo.fare)); assertEquals("카드", solo.pay)
        // 지도 위 도보 시간·예약 시각·경유지도 그대로
        val more = kakao(behind + listOf("날짜", "예약 43분 후", "12.20 (일) 20:00", "출발", "도보 1.1km(약18분 )", "도착", "약 43분 운행", "출발", "수원시권선구 평동 평동SDR골프아카데미",
            "경유", "매산동", "도착", "평택시 신장동 송탄소방서", "약 43분 운행", "실제 \n 수익", "카드 | 확정 | 28,000", "닫기", "수락") + menu)
        assertEquals(18, more.walkMin); assertEquals("매산동", more.via); assertTrue(more.notes, "12/20(일) 20:00" in more.notes); assertFalse(more.partner)
    }

    /**
     * I-Driver 자동배차 창이 끝나며 "배차 시간 초과" 안내가 도착지 바로 밑에 뜬 화면 (기사님 휴대폰 기록 12/29).
     * 안내 글자가 도착지에 붙어 새 콜로 바뀌면서 요금이 지워지고 도착 위치도 못 찾던 것
     */
    private val timeoutOrigin = "자배)(526M)KN)탁)경)13시/수원 팔달구 권선로 477>수원 벌터로29-1 성능장"
    private fun timeoutCard(sec: Int) = listOf("${sec}초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.", "출발", timeoutOrigin, "도착", "수원kcar [홍길동]",
        "요금", "25,000", "기타", "-", "현재위치에서 출발지까지의 거리 : 500.0M", "※ 거부해도 패널티가 발생하지 않음.", "즉시배차", "바로 배차됩니다", "거부")

    @Test fun idriveTimeoutNoticeIsNotDestination() {
        svc.handleScreen(IDRIVE, listOf("7초 자동배차 중....\n[즉시배차]시 배차 확정 됩니다.", "출발", timeoutOrigin, "도착", "수원kcar [홍길동]", "즉시배차\n바로 배차됩니다", "거부"))
        svc.handleScreen(IDRIVE, timeoutCard(8))
        svc.handleScreen(IDRIVE, listOf("0초 자동배차 중....\n[즉시배차]시 배차 확정 됩니다.\n즉시배차\n바로 배차됩니다\n거부", "출발", timeoutOrigin, "도착", "수원kcar [홍길동]", "배차 시간 초과"))
        svc.handleScreen(IDRIVE, listOf("배차 시간 초과"))
        val cur = Store.current(ctx)!!
        assertEquals("수원kcar", cur.destDisplay)
        assertEquals(25000, CallParser.won(cur.fare))
        assertEquals("수원 벌터로29-1 성능장", cur.via)
        assertEquals("수원 팔달구 권선로 477", cur.originDisplay)
        assertEquals(1, Store.history(ctx).size)
        assertEquals(0, trips().size)
    }

    /** 모르는 안내가 붙어도(요금이 사라진 자동배차 창) 콜은 그대로. 요금이 있는 진짜 다른 콜은 새 콜로 받는다 */
    @Test fun idriveUnknownNoticeKeepsCallButOtherCallIsNew() {
        svc.handleScreen(IDRIVE, timeoutCard(8))
        svc.handleScreen(IDRIVE, listOf("0초 자동배차 중....", "출발", timeoutOrigin, "도착", "수원kcar [홍길동]", "다른 분이 먼저 잡은 오더"))
        assertEquals("수원kcar", Store.current(ctx)!!.destDisplay); assertEquals(25000, CallParser.won(Store.current(ctx)!!.fare)); assertEquals(1, Store.history(ctx).size)
        svc.handleScreen(IDRIVE, timeoutCard(9).map { if ("kcar" in it) "수원kcar 2호점 앞" else if (it == "25,000") "30,000" else it })
        assertEquals(30000, CallParser.won(Store.current(ctx)!!.fare)); assertEquals(2, Store.history(ctx).size)
    }

    /** 안내 글자는 주소가 아니고, 비슷하게 생긴 진짜 도착지는 그대로 읽는다 */
    @Test fun noticeLinesAreNotAddresses() {
        fun dest(vararg after: String) = CallParser.parse(listOf("5초 자동배차 중....", "출발", "자배)(434M)탁)수원.고색동1191", "도착", "인천 간석동 235-12", *after, "요금", "40,000", "거부"), "I-Driver", allowFreeText = false)!!.destRaw
        for (n in listOf("배차 시간 초과", "[I-Driver] [패널티]오더거부 성공", "배차 실패", "자동배차 취소됨", "이미 배차 완료", "배차 요청 실패!")) assertEquals(n, "인천 간석동 235-12", dest(n))
        for (p in listOf("한빛오더시스템 2층", "초과대교 앞 상가", "성공회대학교 정문")) assertEquals("인천 간석동 235-12 $p", dest(p))
    }
}
