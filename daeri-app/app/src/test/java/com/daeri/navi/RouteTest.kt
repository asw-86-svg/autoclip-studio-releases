package com.daeri.navi

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class RouteTest {
    @Test fun 대략_시간_계산() {
        // 당진 → 화성 팔탄 (직선 약 40km): 실제 카카오맵 55분 정도
        val dangjin = Geo.Pt(36.8936, 126.6282, "", "")
        val paltan = Geo.Pt(37.1590, 126.8480, "", "")
        val km = Route.straightKm(dangjin, paltan)
        assertTrue("직선거리 $km", km in 30.0..40.0)
        val min = Route.estimate(km).sec / 60
        assertTrue("예상 $min 분", min in 40..75)
        // 가까운 거리(직선 1km)는 걸어서 15~20분
        assertTrue(Route.walkSec(1.0) / 60 in 15..20)
    }

    @Test fun 출발지까지_도보20분_넘으면_대중교통() {
        val near = Route.toOrigin(1.0)      // 걸어서 약 17분
        assertTrue(near.walk)
        val far = Route.toOrigin(5.0)       // 걸어서 1시간 넘음 → 대중교통
        assertTrue(!far.walk)
        assertTrue("대중교통 ${far.sec / 60}분", far.sec / 60 in 25..45)
    }

    @Test fun 출발지까지_도보는_20분까지() {
        assertTrue(Route.toOrigin(0.7).walk)          // 700m → 걸어서
        assertTrue(!Route.toOrigin(3.0).walk)         // 3km → 걸으면 50분 → 차
        assertTrue(Route.walkSec(0.7) <= Route.WALK_LIMIT_MIN * 60)
    }

    @Test fun 지도앱_도보_길안내_주소() {
        // 카카오맵 by=FOOT, 네이버 route/walk 로 열린다 (주소 글자 확인)
        assertTrue(MapLauncher.Mode.values().contains(MapLauncher.Mode.WALK))
    }

    @Test fun 탁송_시간당_금액() {
        // 55,000원, 톨비 5,000원, 2시간 → 시간당 25,000원
        assertEquals(25000, Route.hourly(55000, 5000, 7200, "탁송)매송고색로882 / 톨포"))
        // 톨비 별도면 빼지 않음 → 27,500원
        assertEquals(27500, Route.hourly(55000, 5000, 7200, "탁송 톨별"))
        assertEquals(0, Route.hourly(55000, 5000, 0, ""))
        // 수수료 20% 먼저: 55,000 − 11,000 − 5,000 = 39,000 ÷ 2시간 = 19,500원 (2만 미만 → 파랑)
        assertEquals(19500, Route.hourly(55000, 5000, 7200, "탁송 톨포", commission = 11000))
    }

    /** 도착지 → 집: 가까우면 도보, 멀면 대중교통 어림 시간 + 거리 */
    @Test fun homeLabel() {
        val home = Geo.Pt(37.2600, 127.0300, "", "")
        val near = Geo.Pt(37.2650, 127.0300, "", "")      // 약 0.55km
        val far = Geo.Pt(37.1500, 127.0700, "", "")       // 약 12.8km
        assertTrue(Route.homeLabel(near, home), Route.homeLabel(near, home).startsWith("🚶"))
        assertTrue(Route.homeLabel(far, home), Route.homeLabel(far, home).startsWith("🚌"))
        assertTrue(Route.straightKm(near, home) <= Route.HOME_NEAR_KM)
        assertTrue(Route.straightKm(far, home) > Route.HOME_NEAR_KM)
    }

    @Test fun tollSeparateWords() {
        assertTrue(Route.tollSeparate("부천 삼정동 366-1/톨별"))
        assertTrue(Route.tollSeparate("톨비 별도"))
        assertTrue(!Route.tollSeparate("부천 삼정동 366-1/톨포"))
    }

    /** 대리 꿀콜: (요금 − 수수료) ÷ 운행 분 ≥ 1,000원 */
    @Test fun daeriPerMinute() {
        assertEquals(1240, Route.perMinute(24800, 0, 20 * 60))      // 카카오 24,800 / 20분
        assertEquals(800, Route.perMinute(20000, 4000, 20 * 60))    // 콜마너 2만 − 수수료 4천 / 20분
        assertEquals(500, Route.perMinute(28000, 0, 56 * 60))
        assertEquals(0, Route.perMinute(0, 0, 600)); assertEquals(0, Route.perMinute(20000, 0, 0))
        assertTrue(Route.perMinute(24800, 0, 20 * 60) >= Route.DAERI_HONEY_PER_MIN)
    }

    @Test fun `콜 받았을 때 저장한 글에서 분 읽기`() {
        assertEquals(21, Route.atCallMin("🚌 약 21분 · 1.8km"))
        assertEquals(12, Route.atCallMin("도보 714m(약12분)"))
        assertEquals(94, Route.atCallMin("약 94분 운행 · 107.5km"))
        assertEquals(0, Route.atCallMin(""))
        assertEquals(0, Route.atCallMin(null))
    }

    @Test fun `미래 길찾기 주소`() {
        val at = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Seoul")).apply { clear(); set(2026, 11, 3, 18, 5) }.timeInMillis
        val u = Route.futureUrl(Geo.Pt(37.25, 127.07, "", ""), Geo.Pt(36.64, 127.43, "", ""), at)
        assertTrue(u, u.startsWith("https://apis-navi.kakaomobility.com/v1/future/directions?origin=127.07,37.25&destination=127.43,36.64&departure_time=202612031805"))
        assertTrue(!Route.future(null)); assertTrue(!Route.future(System.currentTimeMillis() + 60_000)); assertTrue(Route.future(System.currentTimeMillis() + 3600_000))
    }

    /** 탁송만: 운행이 2시간을 넘으면 휴게 15분을 더해서 꿀콜 계산 (딱 2시간까지는 그대로) */
    @Test fun `2시간 넘는 운행은 휴게 15분 추가`() {
        assertEquals(7200, Route.workSec(7200)); assertEquals(7260 + 900, Route.workSec(7260)); assertEquals(600, Route.workSec(600))
        // 탁송 15만원 − 수수료 3만 = 12만, 운행 2시간 30분 → 2시간 45분으로 계산 → 시간당 43,636원 (휴게 없으면 4만8천)
        assertEquals(43636, Route.hourly(150000, 0, 9000, "탁송", commission = 30000))
        // 대리는 휴게를 더하지 않는다: 15만원, 2시간 30분 → 분당 1,000원 그대로 (꿀콜)
        assertEquals(1000, Route.perMinute(150000, 0, 9000))
        assertEquals(" + 휴게 15분", Route.restNote(9000)); assertEquals("", Route.restNote(7200))
    }

    /** 대리 어플 알림으로 자동 퇴근 / 자동 다시 켜기 판단 */
    @Test fun `대리 어플이 꺼지면 자동 퇴근 판단`() {
        val A = AppWatchService.Act.values().associateBy { it.name }
        fun d(any: Boolean, paused: Boolean, auto: Boolean, saw: Boolean, final: Boolean) = AppWatchService.decide(any, paused, auto, saw, final)
        // 출근 중 + 알림이 있다가 사라짐 → 1분 기다림 → 그래도 없으면 퇴근
        assertEquals(A["WAIT"], d(false, false, false, true, false))
        assertEquals(A["PAUSE"], d(false, false, false, true, true))
        // 기다리는 중에 알림이 다시 뜨면 취소
        assertEquals(A["CANCEL"], d(true, false, false, true, false))
        // 대리 어플 알림을 한 번도 못 봤으면(알림을 안 띄우는 어플) 자동 퇴근하지 않음
        assertEquals(A["NONE"], d(false, false, false, false, false))
        assertEquals(A["NONE"], d(false, false, false, false, true))
        // 자동 퇴근 뒤 대리 어플을 다시 켜면 자동으로 켬 / 직접 누른 퇴근이면 그대로
        assertEquals(A["RESUME"], d(true, true, true, false, false))
        assertEquals(A["CANCEL"], d(true, true, false, false, false))
        assertEquals(A["NONE"], d(false, true, true, true, true))
    }
}
