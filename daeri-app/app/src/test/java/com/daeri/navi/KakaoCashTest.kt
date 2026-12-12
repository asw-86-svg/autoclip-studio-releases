package com.daeri.navi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 카카오 현금콜: 요금 = 결제 금액, 수수료 = 결제 금액 − 수익 / 동 이름 + 카카오에 없는 가게 = 내 근처 같은 이름 동 */
@RunWith(RobolectricTestRunner::class)
class KakaoCashTest {
    @Test fun 배정완료_현금콜() {
        val c = CallParser.parse(listOf("배정 완료", "배정취소", "메뉴", "중동", "미향포차", "서울 도봉구 창동", "북한산아이파크아파트",
            "현금 | 확정", "65,000원", "수익 52,000", "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("65,000", c.fare)
        assertEquals("13,000", c.deposit)
    }

    @Test fun 단독배정카드_현금콜() {
        val c = CallParser.parse(listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 500m / 약 8분", "중동", "미향포차",
            "서울 도봉구 창동", "북한산아이파크아파트", "약 52분 운행", "현금 | 확정 | 65,000", "실제수익", "52,000"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("65,000", c.fare)
        assertEquals("13,000", c.deposit)
    }

    @Test fun 수익만있으면_그대로() {
        assertNull(CallParser.kakaoFareSplit(listOf("카드 | 확정", "실제수익", "27,200")))
        assertNull(CallParser.kakaoFareSplit(listOf("카드 | 확정 | 27,200", "실제 \\n 수익")))
    }

    @Test fun 동이름_앞머리() {
        assertEquals("중동", Geo.leadingDong("중동 미향포차"))
        assertNull(Geo.leadingDong("용인시 중동 미향포차"))
        assertNull(Geo.leadingDong("중동"))
    }

    /** 인터넷 확인 (NET=1): 용인 기흥 근처에서 '중동' → 용인 기흥구 중동 */
    @Test fun 내근처_중동() {
        org.junit.Assume.assumeTrue(System.getenv("NET") == "1")
        val near = Geo.Pt(37.2747, 127.1157, "", "")  // 용인 기흥구 신갈 부근
        val p = Geo.nearestDong(BuiltIn.rest, "중동", near)
        println("NETCHK 중동 → $p")
        assertNotNull(p)
        assertTrue(p!!.label, "용인" in p.label)
    }

    /** "인계동 / 코지" — 동 이름 다음 짧은 가게 이름도 출발지에 (기사님: 출발지가 '인계동'만 나옴) */
    @Test fun 동이름_다음_짧은가게() {
        val c = CallParser.parse(listOf("배정 완료", "배정취소", "메뉴", "인계동", "코지", "경기 오산시 내삼미로 142",
            "카드 | 확정", "23,200", "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("인계동 코지", c.originRaw)
        assertEquals("경기 오산시 내삼미로 142", c.destRaw)
        val card = CallParser.parse(listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 1.5km / 약 20분", "인계동", "코지",
            "경기 오산시 내삼미로 142", "약 22분 운행", "카드 | 확정 | 23,200", "실제수익", "23,200"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("인계동 코지", card.originRaw)
        assertEquals("경기 오산시 내삼미로 142", card.destRaw)
    }

    /** "율전동 국수파동" — 가게 이름이 '…동'으로 끝나도 동네는 율전동 (기사님: 출발지 위치 안 맞음) */
    @Test fun 동으로끝나는_가게이름() {
        assertEquals("율전", Geo.regionStem("율전동 국수파동"))
        assertEquals("수원", Geo.regionStem("경기 수원시 수원평동 맛집"))  // 예전과 같음
        assertEquals("봉담", Geo.regionStem("봉담읍 대박고기집"))
    }

    @Test fun 국수파동_실제() {
        org.junit.Assume.assumeTrue(System.getenv("NET") == "1")
        val p = Geo.resolve(org.robolectric.RuntimeEnvironment.getApplication(), listOf("율전동 국수파동"))
        println("NETCHK 국수파동 → $p")
        assertNotNull(p)
        assertTrue(p!!.lat > 37.29 && p.lat < 37.30 && p.lng > 126.96 && p.lng < 126.98)
    }

    /** 실제 동네 이름(법정동·행정동·읍·면·리)과 가게 이름 구분 — 카카오 주소 검색 */
    @Test fun realDongVsShopName() {
        org.junit.Assume.assumeTrue(System.getenv("NET") == "1")
        val k = BuiltIn.rest
        val real = listOf("율전동", "율천동", "고잔동", "중동", "인계동", "향남읍", "봉담읍", "상리", "한강로2가")
        val shop = listOf("국수파동", "미향동", "만두파동")
        val got = (real + shop).associateWith { Geo.realDong(k, it) }
        println("NETCHK realDong $got")
        real.forEach { assertEquals(it, true, got[it]) }
        shop.forEach { assertEquals(it, false, got[it]) }
        assertEquals("율전", Geo.regionStem("율전동 국수파동") { Geo.realDong(k, it) })
    }

    /** 카카오 "인계동 무더위쉼터 NH농협은행문화로지점" — 안내 낱말 빼고도 찾기 (전엔 팔달 쪽 엉뚱한 곳) */
    @Test fun shelterTagOrigin() {
        val q = CallParser.candidates("인계동 무더위쉼터 NH농협은행문화로지점")
        assertTrue(q.toString(), "인계동 NH농협은행문화로지점" in q)
        assertEquals("인계동 무더위쉼터 NH농협은행문화로지점", q.first())
        org.junit.Assume.assumeTrue(System.getenv("NET") == "1")
        val p = Geo.resolve(org.robolectric.RuntimeEnvironment.getApplication(), q)
        println("NETCHK 농협 → $p")
        assertNotNull(p)
        assertTrue(p.toString(), p!!.lat > 37.26 && p.lat < 37.272 && p.lng > 127.03 && p.lng < 127.042)
    }
}
