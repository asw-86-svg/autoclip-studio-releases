package com.daeri.navi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 실제 배차 화면 형식을 본뜬 예시 (전화번호·동호수는 가짜로 바꿈). */
class CallParserTest {

    private fun screen(vararg s: String) = s.toList()

    @Test fun 상세배차정보_탁송_상세주소() {
        val c = CallParser.parse(screen(
            "상세배차정보", "요 금", "50000원", "서명", "입금액", "10000원", "고 객", "일반 테스트모터스",
            "메 모", "적 요", "[테스트탁송 1600-0000 12:03]\n고객과의 거리: 500미터",
            "전 화", "0508-0000-0001", "전화", "전화2", "전화",
            "출발지", "탁송)13시출)수원도이치오토월드\n상세:경기 수원시 권선구 고색동 수원도이치오토월드",
            "도착지", "충남 당진시 대덕동)당진시대덕1로 100-50 테스트아파트101동/톨포",
            "고객ID", "1234", "오더번호", "1111111111", "차량번호",
            "경로\n안내", "출발지\n지도",
        ))!!
        assertEquals("50000원", c.fare)
        assertEquals("경기 수원시 권선구 고색동 수원도이치오토월드", c.originQueries.first())
        assertEquals("충남 당진시 당진시대덕1로 100-50", c.destQueries[0])
        assertTrue(c.destQueries.contains("충남 당진시 대덕1로 100-50"))
    }

    @Test fun 적요에_출발주소_도착주소() {
        val c = CallParser.parse(screen(
            "요 금", "50000원", "서명", "고 객", "업소 일반", "메 모",
            "적 요", "[(B)테스트서비스 070-0000-0000\n13:36] {후불50,000/\n종료10분후자동충전}출발주소 : skv1 / B1층 A04기둥\n" +
                "출발번호 : 010-1111-2222\n\n도착주소 : 충남 예산군 응봉면 참샘2길 28-11\n도착번호 : 010-3333-4444\n차량번호 : 00가0000",
            "전 화", "0508-0000-0002", "전화",
        ))!!
        assertEquals("충남 예산군 응봉면 참샘2길 28-11", c.destQueries.first())
        assertTrue(c.phones.any { it.first == "출발번호" && it.second == "010-1111-2222" })
        assertTrue(c.phones.any { it.first == "도착번호" && it.second == "010-3333-4444" })
    }

    @Test fun 출발지_지번_중복제거() {
        val c = CallParser.parse(screen(
            "출발지", "탁송)고색동326-5>수원도이치오토>\n상세:경기 수원시 권선구 고색동 경기 수원시 권선구 고색동 326-5",
            "도착지", "충남 아산시 둔포면)아산시 둔포면",
        ))!!
        assertEquals("경기 수원시 권선구 고색동 326-5", c.originQueries.first())
        assertTrue(c.destQueries.first().contains("아산시 둔포면"))
    }

    @Test fun 도착지_도로명_붙어있음() {
        val c = CallParser.parse(screen(
            "출발지", "탁송)매송고색로843\n상세:경기 수원시 권선구 평동 권선구 평동 54-0(매송고색로 843)",
            "도착지", "대전 대덕구 신탄진동)대전 대덕구 대청로43 테스트스카이1단지",
        ))!!
        assertEquals("대전 대덕구 대청로 43", c.destQueries.first())
        assertEquals("경기 수원시 권선구 매송고색로 843", c.originQueries.first())
        assertTrue(c.originQueries.any { it.contains("평동 54") })
    }

    @Test fun 카카오T대리_배정완료() {
        val c = CallParser.parse(screen(
            "배정 완료", "배정취소", "메뉴", "화서동", "무지개맥주 수원화서역점",
            "경기 용인 기흥구 구갈동", "한성1차아파트 102동", "카드 | 확정", "23,200",
            "고객과 통화", "고객과 메시지",
        ))!!
        assertEquals("화서동 무지개맥주 수원화서역점", c.originRaw)
        assertEquals("경기 용인 기흥구 구갈동 한성1차아파트 102동", c.destRaw)
        assertEquals("경기 용인 기흥구 구갈동 한성1차아파트", c.destQueries.first())
    }

    @Test fun 붙여넣기_문자() {
        val c = CallParser.parse(listOf("출발: 서울 강남구 테헤란로 152\n도착: 경기 성남시 분당구 판교역로 166\n요금 30000"))
        assertNotNull(c)
        assertEquals("서울 강남구 테헤란로 152", c!!.originQueries.first())
        assertEquals("경기 성남시 분당구 판교역로 166", c.destQueries.first())
    }

    @Test fun 후보출력() {
        for (r in listOf(
            "탁송)13시출)수원도이치오토월드\n상세:경기 수원시 권선구 고색동 수원도이치오토월드",
            "충남 당진시 대덕동)당진시대덕1로 100-50 테스트아파트101동/톨포",
            "탁송)매송고색로843\n상세:경기 수원시 권선구 평동 권선구 평동 54-0(매송고색로 843)",
            "대전 대덕구 신탄진동)대전 대덕구 대청로43 테스트스카이1단지",
            "충남 아산시 둔포면)아산시 둔포면",
            "탁송)권선로 308-5\n상세:경기 수원시 권선구 고색동 1191-0",
            "수원 권선구 권선로 308-5 도이치 3층 3002 바닥8라인",
            "화서동 무지개맥주 수원화서역점",
        )) println("$r\n   => " + CallParser.candidates(r))
    }

    @Test fun 콜마너_수락팝업() {
        val c = CallParser.parse(screen(
            "위치 : 수청동 당진버스터미널  잔액 : 21,600원", "거리", "30km", "일반 설정",
            "거리", "요금", "시간", "출발지", "도착지",
            "17", "복합75K", "후불)5천후불/\$평택카길애그리퓨리나공장", "1:45", "(성동구)+옥수동한남하이츠@/톨포~~",
            "28", "후불25K", "1톤탑/화성장안면.수정로215-10", "25분", "(화성시만세구)현대자동차 팔탄서비스/톨포",
            "17", "1:45", "복합75K", "후불)5천후불/\$평택카길애그리퓨리나공장", "(성동구)+옥수동한남하이츠@/톨포~~",
            "닫기", "수락", "예약콜",
        ))!!
        assertEquals("후불)5천후불/\$평택카길애그리퓨리나공장", c.originRaw)
        assertEquals("평택카길애그리퓨리나공장", c.originQueries.first())
        assertEquals("성동구 옥수동 한남하이츠", c.destQueries.first())
        assertEquals("복합75K", c.fare)
    }

    @Test fun 콜목록만_있으면_무시() {
        val c = CallParser.parse(screen(
            "거리", "요금", "시간", "출발지", "도착지",
            "17", "복합75K", "후불)5천후불/평택공장", "1:45", "(성동구)+옥수동한남하이츠@/톨포~~",
        ))
        assertTrue(c == null || (c.originRaw.isBlank() && c.destRaw.isBlank()))
    }

    @Test fun 목록주소_정리() {
        assertEquals("화성 장안면 수정로 215-10", CallParser.candidates("1톤탑/화성장안면.수정로215-10").first())
        assertEquals("화성시 만세구 현대자동차 팔탄서비스", CallParser.candidates("(화성시만세구)현대자동차 팔탄서비스/톨포").first())
    }

    @Test fun 콜마너_자모분리_글자() {
        // 콜마너는 한글을 자모 분리형(NFD)으로 준다 → 화면엔 같아 보여도 다른 글자
        fun nfd(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD)
        val c = CallParser.parse(listOf(
            "17", "1:45", nfd("복합75K"), nfd("*후불)5천후불/\$평택카길애그리퓨리나공장"),
            nfd("(성동구)+옥수동한남하이츠@/톨포~~"), nfd("닫기"), nfd("수락"),
        ))!!
        assertEquals("평택카길애그리퓨리나공장", c.originQueries.first())
        assertEquals("성동구 옥수동 한남하이츠", c.destQueries.first())
        assertEquals("복합75K", c.fare)
        assertTrue(CallParser.looksLikeCall(nfd("출발지\n도착지")))
    }

    @Test fun 금액_변환() {
        assertEquals(50000, CallParser.won("50000원"))
        assertEquals(23200, CallParser.won("23,200"))
        assertEquals(75000, CallParser.won("복합75K"))
        assertEquals(25000, CallParser.won("후불25K"))
        assertEquals(0, CallParser.won(""))
    }

    @Test fun 상세배차정보는_수락된_콜() {
        val c = CallParser.parse(listOf("요 금", "50000원", "서명", "입금액", "10000원", "출발지", "탁송)경기 수원시 권선구 권선로 308-5", "도착지", "대전 유성구 용산1로 99"))!!
        assertTrue(c.accepted)
        assertEquals("10000원", c.deposit)
    }

    @Test fun 자동취소_확인화면() {
        val c = CallParser.parse(listOf(
            "9", "초 후 자동취소",
            "출발지", "탁송)평택카길애그리푸리나공장\n\n상세:경기 평택시 포승읍 신영리 954-0\n카길애그리퓨리나 평택공\n금액: 80000원",
            "도착지", "\n\n서울 성동구\n옥수동)옥수동한남하이츠아파트9동/톨포",
            "추가정보", "출발:탁송)평택카길애그리푸리나공장\n금액: 80000원\n도착:서울 성동구\n회사: <2>서울인천경기",
            "상세정보보기", "배차취소", "퀵서치\n중지",
        ))!!
        assertEquals("경기 평택시 포승읍 신영리 954", c.originQueries.first())
        assertTrue(c.originQueries.none { "금액" in it })
        assertTrue(c.destQueries.first(), c.destQueries.first().startsWith("서울 성동구 옥수동"))
        assertEquals("80000원", c.fare)
        assertTrue(!c.accepted)
        assertTrue("자동취소 화면은 자동배차", c.autoDispatch)
    }

    @Test fun 자동읽기는_자유글_형식_안씀() {
        // 채팅 화면 같은 일반 글은 자동 읽기에서 콜로 만들지 않는다
        val chat = listOf("카카오T 대리 출발·도착 읽기 → 운행일지 기록", "출발: 어쩌고", "도착: 저쩌고")
        assertTrue(CallParser.parse(chat, "x", allowFreeText = false) == null)
        assertNotNull(CallParser.parse(chat, "x", allowFreeText = true))
    }

    @Test fun 로지_자동취소_실제글자() {
        val c = CallParser.parse(listOf("9", "초 후 자동취소", "출발지",
            "탁송)ⓓ탁/18:30출/당진운곡로197-8.101동\n상세:충남 당진시 채운동 1125-0 운곡로 197-8\n금액: 60000원",
            "도착지", "인천 연수구 옥련동)톨포]인천송도유원지", "TextView", "TextView", "추가\n정보",
            "상세정보보기", "배차취소", "퀵서치\n중지"), "로지", allowFreeText = false)!!
        assertEquals("충남 당진시 운곡로 197-8", c.originQueries.first())
        assertTrue(c.destQueries.first(), c.destQueries.first().endsWith("인천송도유원지"))
        assertTrue(c.destQueries.none { "톨포" in it })
        assertEquals("60000원", c.fare)
    }

    @Test fun IDriver_자동배차_팝업() {
        val lines = listOf("5초 자동배차 중....", "[즉시배차]시 배차 확정 됩니다.",
            "출발", "자배)(801M)SK)후불)탁)30일/당진.밤절로 2-8",
            "도착", "평택.원원정길 15-17",
            "요금", "40,000", "기타", "원천징수 3.3% 차감",
            "현재위치에서 출발지까지의 거리 : 800.0M", "※ 거부해도 패널티가 발생하지 않음.",
            "즉시배차", "바로 배차됩니다", "거부")
        assertTrue(CallParser.looksLikeCall(lines.joinToString("\n")))
        val c = CallParser.parse(lines, "I-Driver", allowFreeText = false)!!
        assertEquals("당진 밤절로 2-8", c.originQueries.first()); assertTrue("당진시 밤절로 2-8" in c.originQueries)
        assertEquals("평택 원원정길 15-17", c.destQueries.first())
        assertEquals("40,000", c.fare)
        assertTrue("제안 화면은 운행 확정 아님", !c.accepted)
        assertTrue("자동배차 중 화면", c.autoDispatch)
    }

    @Test fun IDriver_목록화면은_콜아님() {
        val c = CallParser.parse(listOf("조회", "배차", "거리", "출발지", "도착지", "요금",
            "7.9\n당진푸르지오1차\$;;\n25", "태)완후)송산바른식탁", "1.4\n1)안성시새터1길63/톨포/\n65"), "I-Driver", allowFreeText = false)
        assertTrue(c == null)
    }

    @Test fun 결제정보는_주소가_아님() {
        val c = CallParser.parse(listOf("콜 수락", "카드 | 확정 | 20,000P", "콜받도착", "실제수익", "닫기", "수락"), "카카오T 대리", allowFreeText = false)
        assertTrue(c == null)
    }

    @Test fun 카카오_콜카드() {
        val lines = listOf("콜 대기", "콜 수요 지도", "리스트 설정",
            "도착", "약 40분 운행", "출발", "도보 10.2km(약203분 )",
            "출발", "지산동 클린히트복싱짐 지산점",
            "도착", "♥", "경기 화성시 동탄구\n동탄순환대로3길 27-22", "약 40분 운행",
            "실제\n수익", "카드 | 확정 | 22,400", "닫기", "수락")
        assertTrue(CallParser.looksLikeCall(lines.joinToString("\n")))
        val c = CallParser.parse(lines, "카카오T 대리", allowFreeText = false)!!
        assertEquals("지산동 클린히트복싱짐 지산점", c.originRaw)
        assertEquals("경기 화성시 동탄구 동탄순환대로3길 27-22", c.destQueries.first())
        assertEquals(22400, CallParser.won(c.fare))
        assertTrue(!c.accepted)
    }

    @Test fun 카카오_콜카드_하트가_한칸() {
        val c = CallParser.parse(listOf("출발", "지산동 클린히트복싱짐 지산점", "도착", "♥ 경기 화성시 동탄구 동탄순환대로3길 27-22\n약 40분 운행",
            "실제수익", "카드 | 확정 | 22,400", "닫기", "수락"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("경기 화성시 동탄구 동탄순환대로3길 27-22", c.destQueries.first())
    }

    @Test fun 아이콘_글꼴문자_제거() {
        val c = CallParser.parse(listOf("출발", "화성시 효행구 정남면보통리 수원과학대학교", "도착", "\uE001 화성시 동탄구 산척동 중흥에스클래스에듀하이아파트",
            "실제수익", "카드 | 확정 | 22,400", "닫기", "수락"), "카카오T 대리", allowFreeText = false)!!
        assertTrue(c.destQueries.first(), c.destQueries.first().startsWith("화성시 동탄구 산척동"))
        assertTrue(c.destRaw.none { it == '\uE001' })
    }

    @Test fun 카카오_콜카드_넘기기_여러줄() {
        val c = CallParser.parse(listOf("출발", "도보 714m(약12분", "도착", "약 23분 운행",
            "출발", "권선동 한라비발디파크오피스텔",
            "도착", "경기 화성 효행구 봉담읍", "화성봉담2그랑드비체아파트", "약 23분 운행",
            "실제\n수익", "카드 | 확정 | 23,200", "넘기기", "수락"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("권선동 한라비발디파크오피스텔", c.originRaw)
        assertTrue(c.destRaw, c.destRaw.contains("화성봉담2그랑드비체아파트"))
        assertEquals(23200, CallParser.won(c.fare))
    }

    @Test fun 카카오_콜카드_이름값_한덩어리() {
        val c = CallParser.parse(listOf("출발, 권선동 한라비발디파크오피스텔",
            "도착, 경기 화성 효행구 봉담읍, 화성봉담2그랑드비체아파트, 약 23분 운행",
            "실제 수익, 카드 | 확정 | 23,200", "넘기기", "수락"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("권선동 한라비발디파크오피스텔", c.originRaw)
        assertTrue(c.destQueries.first(), c.destQueries.first().contains("봉담"))
        assertEquals(23200, CallParser.won(c.fare))
    }

    @Test fun 카카오_메뉴글자는_콜아님() {
        val c = CallParser.parse(listOf("콜 대기", "콜 수요 지도", "리스트 설정", "운행중", "콜 대기", "콜 수요 지도", "리스트 설정"), "카카오T 대리", allowFreeText = false)
        assertTrue(c == null)
    }

    @Test fun 카카오_주소확인필요() {
        val c = CallParser.parse(listOf("출발", "수원시영통구 영통동 영통동 975-7",
            "도착", "수원시권선구 오목천동 주소확인필요", "제휴 | 약 24분 운행",
            "실제\n수익", "카드 | 확정 | 20,000", "콜받도착", "넘기기", "수락"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("수원시 권선구 오목천동", c.destQueries.first())
        assertTrue(c.destQueries.none { "주소확인" in it || "제휴" in it })
        assertEquals("수원시 영통구 영통동 975-7", c.originQueries.first())
    }

    @Test fun 카카오_단독배정_카드() {
        val lines = listOf("넘기기", "단독배정 확인", "프로 단독배정", "영통구 신동", "아이오라여성의원",
            "♥", "경기 용인시 기흥구 서천동로91번길 8-11", "약 11분 운행", "콜받도착", "카드 | 확정", "실제수익", "16,800")
        assertTrue(CallParser.looksLikeCall(lines.joinToString("\n")))
        val c = CallParser.parse(lines, "카카오T 대리", allowFreeText = false)!!
        assertEquals("영통구 신동 아이오라여성의원", c.originRaw)
        assertEquals("경기 용인시 기흥구 서천동로91번길 8-11", c.destQueries.first())
        assertEquals(16800, CallParser.won(c.fare))
        assertTrue(!c.accepted)
        assertEquals("프로 단독배정", c.solo)
    }

    @Test fun 카카오_단독배정_추천가() {
        val c = CallParser.parse(listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 1.9km / 약 31분", "서천동", "남촌홍어",
            "♥", "경기 수원 팔달구 인계동", "수원센트럴아이파크자이아파트 GATE1", "추천가", "콜받도착", "카드 | 확정", "실제수익", "22,400"),
            "카카오T 대리", allowFreeText = false)!!
        assertEquals("서천동 남촌홍어", c.originRaw)
        assertTrue(c.destRaw, c.destRaw.startsWith("경기 수원 팔달구 인계동"))
        assertEquals(22400, CallParser.won(c.fare))
        assertTrue(c.recommended)
    }

    @Test fun 카카오_제휴() {
        val c = CallParser.parse(listOf("도착", "약 42분 운행", "출발", "수원시영통구 신동 신동 338",
            "도착", "용인시처인구 원삼면사암리 SK아카데미", "제휴 | 약 42분 운행", "실제\n수익", "현금 | 확정 | 36,000", "넘기기", "단독배정 수락"),
            "카카오T 대리", allowFreeText = false)!!
        assertTrue(c.partner)
        assertTrue(!c.recommended)
        assertEquals("단독배정", c.solo)
        assertEquals(36000, CallParser.won(c.fare))
        assertTrue(c.destQueries.first(), c.destQueries.first().contains("원삼면"))
    }

    @Test fun 카카오_배정완료_경유() {
        val c = CallParser.parse(listOf("배정 완료", "배정취소", "메뉴", "고덕동", "에이스퍼스트고덕", "서정동, 가수동 경유",
            "경기 오산시 누읍동", "경기 오산시 누읍로 20", "카드 | 확정", "36,800", "고객과 통화"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("고덕동 에이스퍼스트고덕", c.originRaw)
        assertEquals("서정동, 가수동", c.via)
        assertEquals("경기 오산시 누읍로 20", c.destQueries.first())
    }

    @Test fun 카카오_경유지_상세주소() {
        val v = CallParser.parseViaDetail(listOf("운행 시작 전", "경유지 상세주소", "중앙동", "(서정동) 서정리역", "초평동", "오산시 가수행복로 19", "닫기"))
        assertEquals("중앙동 (서정동) 서정리역 → 초평동 오산시 가수행복로 19", v)
        assertTrue(CallParser.parseViaDetail(listOf("배정 완료", "고덕동")) == null)
    }

    @Test fun 카카오_카드_시간_읽기() {
        val c = CallParser.parse(listOf("넘기기", "확인", "제휴", "도보 1.0km / 약 16분", "수원시권선구 권선동 찬스돔나이트",
            "♥", "용인시기흥구 마북동", "e편한세상구성역플랫폼시티아파트", "약 18분 운행", "현금 | 확정", "실제수익", "20,000"),
            "카카오T 대리", allowFreeText = false)!!
        assertEquals(16, c.walkMin)
        assertEquals(1.0, c.walkKm, 0.01)
        assertEquals(18, c.driveMin)
        assertTrue(c.partner)
        assertEquals("수원시 권선구 권선동 찬스돔나이트", c.originQueries.first())
    }

    @Test fun 카카오_카드_광주_능평동() {
        val c = CallParser.parse(listOf("도착", "약 32분 운행", "출발", "도보 1.1km(약18분 )",
            "출발", "매탄동 매탄위브하늘채아파트 102동", "도착", "경기 광주시 능평동", "광주오포금강KCC아파트", "약 32분 운행",
            "실제\n수익", "카드 | 확정 | 28,000", "넘기기", "수락"), "카카오T 대리", allowFreeText = false)!!
        assertEquals(18, c.walkMin)
        assertEquals(32, c.driveMin)
        assertEquals(28000, CallParser.won(c.fare))
        assertTrue(c.destRaw, c.destRaw.contains("광주오포금강KCC아파트"))
    }

    @Test fun 카카오_콜목록은_수집안함() {
        val c = CallParser.parse(listOf("콜 대기", "콜 수요 지도", "리스트 설정", "프로 단독배정 적용중", "내위치 : 경기 수원시 팔달구 인계동 1122-14",
            "프로 단독배정 35분 29초", "출발지", "도착지", "실제수익",
            "0.4km", "인계동", "화성시동탄구 장지동 동…", "콜받도착 | 29분", "24,000", "현금 | 확정",
            "0.7km", "인계동", "경기 화성 동탄구 산척동", "콜받도착 | 29분", "25,600", "카드 | 확정",
            "정렬옵션", "새로고침"), "카카오T 대리", allowFreeText = false)
        assertTrue(c == null)
    }

    @Test fun 카카오_배정완료_요금() {
        val c = CallParser.parse(listOf("배정 완료", "배정취소", "메뉴", "가락동", "다농마트", "경기 수원 영통구 영통동",
            "경기 수원시 영통구 매영로 366", "카드 | 확정", "32,000", "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기"),
            "카카오T 대리", allowFreeText = false)!!
        assertTrue(c.accepted)
        assertEquals(32000, CallParser.won(c.fare))
        assertEquals("", c.solo)
        assertEquals("가락동 다농마트", c.originRaw)
        assertEquals("경기 수원시 영통구 매영로 366", c.destQueries.first())
    }

    @Test fun 카카오_운행내역_화면은_콜아님() {
        assertNull(CallParser.parse(listOf("수입 및 운행내역", "일별", "월별", "11월 27일 (금)", "운행 건수", "6건", "총 수입", "176,000원",
            "상세히 보기", "운행 상세 정보", "대리", "출발지", "다농마트", "도착지", "경기 수원시 영통구 매영로 366", "운행시간", "01:23 ~ 01:59",
            "총 수입", "32,000원", "대리"), "카카오T 대리", allowFreeText = false))
        // 화면 일부만 읽혀도
        assertNull(CallParser.parse(listOf("운행 상세 정보", "대리", "출발지", "다농마트", "도착지", "경기 수원시 영통구 매영로 366",
            "운행시간", "01:23 ~ 01:59", "총 수입", "32,000원"), "카카오T 대리", allowFreeText = false))
    }

    @Test fun 콜마너_장거리탁송_팝업() {
        val c = CallParser.parse(listOf("16,300원", "위치 : 평동", "자동", "0.5", "4시간23분", "375km", "현금130", "탁", "수원도이치오토월드",
            "(진도군)지산면길은리·톨포]진도군길은길50-2", "닫기", "수락"), "콜마너", allowFreeText = false)
        assertNotNull("팝업을 콜로 못 읽음", c)
        assertTrue(c!!.isTakson)
        assertEquals("130,000", c.fare)
        assertTrue(c.originQueries.first(), "도이치오토월드" in c.originQueries.first())
        assertTrue(c.destQueries.first(), "진도군" in c.destQueries.first() && "길은길" in c.destQueries.first())
    }

    @Test fun 로지_예약탁송_팝업() {
        val c = CallParser.parse(listOf("171", "2:19", "현금100K", "탁", "11/30(월)18:00)30일18시-19시출발/1톤스틱)부안군번영로57-1",
            "(진주시)톨포]진주향양로75번길14", "닫기", "수락"), "로지", allowFreeText = false)!!
        assertTrue(c.isTakson)
        assertEquals("부안군 번영로 57-1", c.originQueries.first())
        assertEquals("진주시 진주향양로75번길 14", c.destQueries.first())
        assertTrue("[예약] 11/30(월) 18:00 · 30일18시-19시출발 · 1톤스틱" in c.notes)
    }

    @Test fun 예약콜_주소만() {
        assertEquals("기흥구 기곡로 27", CallParser.candidates("12/02(수)09:00)법후)2일09시출/신차/기흥구기곡로27").first())
        assertEquals("안성시 죽산면 칠장로 37", CallParser.candidates("12/02(수)10:00)2일오전중출/안성시죽산면칠장로37").first())
    }

    @Test fun 주소같은지() {
        assertTrue(CallParser.looksLikeAddress("가락동 다농마트"))
        assertTrue(CallParser.looksLikeAddress("경기 수원시 영통구 매영로 366"))
        assertTrue(CallParser.looksLikeAddress("탁송)매송고색로882"))
        assertTrue(CallParser.looksLikeAddress("십정동 417"))
        assertTrue(!CallParser.looksLikeAddress("우선배차 소속회사그룹 상생얼라이언스"))
        assertTrue(!CallParser.looksLikeAddress("자배 도착지 상태 프로필사진 촬영완료"))
    }

    @Test fun 콜화면_판별() {
        assertTrue(CallParser.looksLikeCall("출발지\n...\n도착지"))
        assertTrue(CallParser.looksLikeCall("배정 완료"))
        assertTrue(!CallParser.looksLikeCall("카카오톡 채팅방"))
    }

    /** 병점은 '시'가 아님 — 카드에 적힌 그대로 "병점 기산로 31-6" 을 먼저 (주소 칸에 '병점시'로 안 보이게) */
    @Test fun shortAreaNameKeptAsWritten() {
        val q = CallParser.candidates("SK)탁)30일13시/병점.기산로31-6")
        assertEquals("병점 기산로 31-6", q.first())
    }

    /** 주소 앞 출발 시각 → 예약 표시 (로지 "13시출", I-Driver "30일9시", "1시30분") */
    @Test fun timeNoteFromPrefix() {
        assertEquals("13시출", CallParser.timeNote("탁송)13시출)수원도이치오토월드"))
        assertEquals("30일9시", CallParser.timeNote("SK)T)후불)탁)30일9시/용인.금어로276"))
        assertEquals("1시30분", CallParser.timeNote("자배)(1,478M)NC즉후)탁)1시30분/권선동897-10"))
        assertEquals(null, CallParser.timeNote("권선동897-10"))
        assertEquals(null, CallParser.timeNote("수원시 권선구 매송고색로 882"))
        val c = CallParser.parse(listOf("출발지", "탁송)13시출)수원도이치오토월드", "도착지", "경기 오산시 지곶길 33-12", "요금", "30,000"), "로지")!!
        assertTrue(c.notes, "[예약] 13시출" in c.notes)
    }

    /** 로지 경유 콜: "탁송)수원 탑동 858-3.>인천 송림동 297-29>" + '경유지가 있는 오더입니다' (기사님 화면 사진) */
    @Test fun logiArrowVia() {
        val c = CallParser.parse(listOf("9", "초 후 자동취소", "출발지", "탁송)수원 탑동 858-3.>인천 송림동 297-29>\n\n상세:경기 수원시 권선구 탑동  858-3\n금액: 45000원",
            "도착지", "경기 부천시 삼정동)부천 삼정동 366-1/톨포", "추가 정보",
            "경유지가 있는 오더입니다.\n후불오더입니다. 완료후 10분내 입금\n출발:탁송)수원 탑동 858-3.>인천 송림동 297-29>\n\n상세:경기 수원시 권선구 탑동  858-3\n금액: 45000원\n도착:경기 부천시 삼정동)부천 삼정동 366-1/",
            "상세정보보기", "배차취소", "퀵서치 중지"), "로지", allowFreeText = false)!!
        assertEquals("인천 송림동 297-29", c.via)
        assertEquals("경기 수원시 권선구 탑동 858-3", c.originQueries.first())
        assertTrue(c.originQueries.none { "송림동" in it })
        assertEquals("부천 삼정동 366-1", c.destQueries.first())
        assertTrue(c.destQueries.none { "송림동" in it || "탑동" in it })
        assertEquals(45000, CallParser.won(c.fare))
        assertTrue(c.isTakson)
    }

    /** '경유지' 안내가 없으면 '>' 는 같은 곳의 다른 이름 (경유 아님) */
    @Test fun arrowWithoutViaNoticeIsNotVia() {
        val c = CallParser.parse(listOf("출발지", "탁송)고색동326-5>수원도이치오토>\n상세:경기 수원시 권선구 고색동 326-5", "도착지", "충남 아산시 둔포면)아산시 둔포면"), "로지")!!
        assertEquals("", c.via)
    }

    /** 번지가 지도에 없을 때를 대비해 가게 이름 후보도 (로지 "탁송)ⓓ탁/m원주태평양매매단지 =2", 기사님 화면 사진) */
    @Test fun placeNameCandidateAfterJunk() {
        val q = CallParser.candidates("탁송)ⓓ탁/m원주태평양매매단지  =2\n상세:강원 원주시 지정면 보통리 76-1 태평양중고자동차매매단지")
        assertEquals("강원 원주시 지정면 보통리 76-1", q.first())
        assertTrue(q.toString(), "원주태평양매매단지" in q)
    }

    /** 기호로 구분된 '탁' 한 글자도 탁송 ("탁/", "[탁]") — "식탁", "탁구장"은 아님 */
    @Test fun takMarkVariants() {
        fun tak(o: String) = CallParser.parse(listOf("출발", o, "도착", "송도동96", "요금", "45,000"), "I-Driver")!!.isTakson
        assertTrue(tak("자배)탁/고색동888-8"))
        assertTrue(tak("[탁]고색동888-8"))
        assertTrue(tak("SS완후)탁)고색동888-8"))
        assertTrue(!tak("고색동888-8"))
        assertTrue(!tak("고색동 식탁나라"))
        assertTrue(!tak("고색동 탁구장"))
    }

    /** 로지 경유 탁송: 머리글이 두 줄 + '톨포' (기사님 화면 사진) — 탁송, 경유지 창원 */
    @Test fun logiTwoLineViaAndTollMeansTakson() {
        val c = CallParser.parse(listOf("퀵서치", "10", "초 후 자동취소", "출발지",
            "건당X/왕복/\n수원SKV1>창원외동반림로54번길3-23>\n상세:경기 수원시 권선구 평동 4-11\n수원SKV1모터스\n금액: 200000원",
            "도착지", "경기 안산시 원곡동)안산오토돔/톨포", "추가 정보", "경유지가 있는 오더입니다.", "상세정보보기", "배차취소", "퀵서치 중지"), "로지", allowFreeText = false)!!
        assertTrue(c.isTakson)
        assertTrue(c.via, "반림로54번길" in c.via)
        assertEquals("경기 수원시 권선구 평동 4-11", c.originQueries.first())
        assertTrue(c.originQueries.none { "반림로" in it })
        assertEquals(200000, CallParser.won(c.fare))
    }

    @Test fun `시 이름이 도로명 앞에 붙은 주소`() {
        val q = CallParser.candidates("충북 청주시 성화동)톨포/\n청주구룡산로24.호반베르디움")
        assertEquals("청주시 구룡산로 24", q.first())
    }

    @Test fun `건물 이름은 동을 뺀 후보도 만든다`() {
        val q = CallParser.candidates("인천 영종구 중산동)영종도하늘도시KCC")
        assertEquals(listOf("인천 영종구 중산동 영종도하늘도시KCC", "인천 영종구 영종도하늘도시KCC", "인천 영종구 중산동"), q)
    }

    @Test fun `예약 콜 출발 시각 읽기`() {
        fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = java.util.Calendar.getInstance().apply { clear(); set(y, mo - 1, d, h, mi) }.timeInMillis
        val now = at(2026, 11, 29, 14, 0)
        assertEquals(at(2026, 11, 30, 18, 0), CallParser.reservedAt("[예약] 11/30(월) 18:00 · 30일18시-19시출발 · 1톤스틱", now))
        assertEquals(at(2026, 11, 30, 11, 0), CallParser.reservedAt("[탁송]\n[예약] 30일 10:00 · 11시출", now))
        assertEquals(at(2026, 11, 30, 9, 0), CallParser.reservedAt("[예약] 30일9시", now))
        assertEquals(at(2026, 11, 29, 15, 30), CallParser.reservedAt("[예약] 15시30분", now))
        // 날짜 없이 이미 지난 시각: 13시출 → 내일 / 1시30분 → 오후는 지났으니 내일 새벽… 대신 12시간 뒤가 앞으로면 그 시각
        assertEquals(at(2026, 11, 30, 13, 0), CallParser.reservedAt("[예약] 13시출", now))
        assertEquals(at(2026, 11, 29, 15, 0), CallParser.reservedAt("[예약] 3시", now))
        // 30일에 받은 '2일' 예약 → 다음 달
        assertEquals(at(2026, 12, 2, 9, 0), CallParser.reservedAt("[예약] 2일9시", at(2026, 11, 30, 20, 0)))
        // "낼10시" = 내일 10시 (기사님 화면)
        assertEquals(at(2026, 11, 30, 10, 0), CallParser.reservedAt("[탁송]\n[예약] 낼10시", now))
        assertEquals(at(2026, 12, 1, 9, 30), CallParser.reservedAt("[예약] 모레 9시30분", now))
        assertEquals(at(2026, 11, 29, 9, 0), CallParser.reservedAt("[예약] 오늘 9시", now))
        assertNull(CallParser.reservedAt("[탁송]", now))
        assertNull(CallParser.reservedAt("[예약] 1톤스틱", now))
    }

    @Test fun `거리 표시 뒤에 남은 빈 괄호를 건너뛴다`() {
        assertEquals("내차를부탁해남양주점", CallParser.candidates("자배)(726M))완후)탁)내차를부탁해남양주점").first())
    }

    /** 카카오 단독배정 창 맨 위에 '제휴' 표시가 따로 있는 카드 (기사님 화면) */
    @Test fun `카카오 단독배정 제휴 표시`() {
        val c = CallParser.parse(listOf("넘기기", "단독배정 확인", "프로 단독배정", "제휴", "도보 600m / 약 11분", "수원시영통구 신동 송원산업",
            "수원시팔달구 고등동", "수원역푸르지오자이아파트 북문", "카드 | 확정", "실제수익", "20,000"), "카카오T 대리")!!
        println("P=" + c.partner + " o=" + c.originRaw + " d=" + c.destRaw + " fare=" + c.fare + " solo=" + c.solo)
        assertTrue(c.partner)
        assertEquals(20000, CallParser.won(c.fare))
    }

    @Test fun `괄호로 싼 짧은 표시와 샵 기호 건너뛰기`() {
        assertEquals("수원시 권선구 고색동 1191", CallParser.candidates("자배)(744M)(H)#탁)수원시 권선구 고색동 1191").first())
        // 괄호 안이 지역 이름이면 남긴다
        assertTrue(CallParser.candidates("(강서구)화곡동 938-2").first().contains("화곡동 938-2"))
    }

    @Test fun `출발지 칸의 화살표 뒤 조각`() {
        assertEquals(listOf("도이치오토월드"), CallParser.arrowSegments("탁송)탑동434-1/톨포>도이치오토월드>  상세:경기 수원시 권선구 탑동  434-1 금액: 50000원"))
        assertEquals(listOf("수원도이치오토"), CallParser.arrowSegments("탁송)고색동326-5>수원도이치오토>\n상세:경기 수원시 권선구 고색동 326-5"))
        // 시각·도착 조건 글은 경유지가 아님
        assertEquals(emptyList<String>(), CallParser.arrowSegments("탁송)경)건당xⓓ탁/*카드/경유/수원권선>→16시이후착/인천아암대로"))
        assertEquals(emptyList<String>(), CallParser.arrowSegments("탁송)매송고색로882"))
    }

    /** '경)' 표시가 있으면 '>' 뒤가 번지 없는 이름이어도 경유지 (기사님: 경) 있었음) */
    @Test fun `경 표시가 있으면 이름만 적힌 경유지도 받는다`() {
        val c = CallParser.parse(listOf("상세배차정보", "출발지", "탁송)경)탑동434-1/톨포>도이치오토월드>\n상세:경기 수원시 권선구 탑동 434-1", "도착지", "인천 서해구 원창동)원창동 391-41", "요금", "50,000"), "로지")!!
        assertEquals("도이치오토월드", c.via)
        assertTrue(c.originQueries.first(), "탑동 434-1" in c.originQueries.first())
    }

    /** 왕복 콜 (기사님 화면: "탁송)건당Xd탁/왕복/수원SKV1" → 노원로330): 그 금액에 갔다 오는 콜 */
    @Test fun `왕복 콜 알아보기`() {
        fun c(o: String, d: String = "서울 노원구 중계동)톨포]노원로330") = CallInfo("로지", o, d, listOf(o), listOf(d), "50,000")
        assertTrue(c("탁송)건당Xd탁/왕복/수원SKV1 상세:경기 수원시 권선구 평동 4-11 수원SKV1모터스").roundTrip)
        assertTrue(c("탁송)수원SKV1", "서울)왕복/노원로330").roundTrip)
        assertTrue(!c("탁송)수원SKV1").roundTrip)
        assertTrue(!c("탁송)왕복X/수원SKV1").roundTrip)
        assertTrue(!c("탁송)왕복아님/수원SKV1").roundTrip)
        // 주소는 그대로 읽힌다
        val p = CallParser.parse(listOf("상세배차정보", "출발지", "탁송)건당Xd탁/왕복/수원SKV1\n상세:경기 수원시 권선구 평동 4-11 수원SKV1모터스", "도착지", "서울 노원구 중계동)톨포]노원로330", "요금", "50,000"), "로지")!!
        assertTrue(p.roundTrip)
        assertEquals("경기 수원시 권선구 평동 4-11", p.originQueries.first())
    }

    /** 콜마너 경유 콜 (기사님 화면): "(KD)카/경유)수지죽전노브랜드앞/모현읍풍산햇빛마을" → 출발 수지죽전노브랜드앞, 경유 모현읍풍산햇빛마을 */
    @Test fun `콜마너 경유 표시`() {
        val lines = listOf("위치 : 보정동 또봉이통닭용인본점2호  잔액 : 16,200원", "거리", "5km", "일반 설정", "거리", "요금", "시간", "출발지", "도착지",
            "1.5", "후불35K", "(KD)카/경유)수지죽전노브랜드앞/모현읍풍산햇빛마을", "25분", "(용인시처인구)용인왕산리힐스테이트몬테로이2단지", "예약콜", "닫기", "수락")
        val c = CallParser.parse(lines, "콜마너")!!
        assertEquals("모현읍풍산햇빛마을", c.via)
        assertEquals("수지죽전노브랜드앞", c.originQueries.first())
        assertTrue(c.originQueries.none { "풍산" in it })
    }

    /** "한강로2가"는 동 이름 — "한강로 2"(도로 번호)로 찾으면 안 된다 */
    @Test fun roadNumberGaIsDong() {
        val c = CallParser.candidates("서울 용산구 한강로2가 용산푸르지오써밋아파트")
        assertTrue(c.toString(), c.none { it.endsWith("한강로 2") })
        assertTrue(c.toString(), c.any { "한강로2가" in it && "용산푸르지오써밋" in it })
        assertTrue(CallParser.candidates("서울 중구 을지로 100").any { it.endsWith("을지로 100") })
    }

    /** 콜마너 "42ⓚ용인 처인 김량장동 우림다방" — 앞의 '42ⓚ' 표시는 주소가 아니다 */
    @Test fun numberLetterMarkBeforeAddress() {
        val c = CallParser.candidates("42ⓚ용인 처인 김량장동 우림다방")
        assertEquals("용인 처인 김량장동 우림다방", c.first())
        // 팝업 전체: 앞의 42ⓚ 는 요금 42,000원
        val call = CallParser.parse(listOf("일반배차", "출발지", "42ⓚ용인 처인 김량장동 우림다방", "도착지", "평택 이충동 반지마을주공1단지아파트", "추가", "정보", "배차받기", "닫기"), "콜마너")
        assertNotNull(call)
        assertEquals(42000, CallParser.won(call!!.fare))
        assertEquals("용인 처인 김량장동 우림다방", call.originQueries.first())
        // 로지 팝업 (같은 모양, 47k)
        val logi = CallParser.parse(listOf("일반배차", "출발지", "47ⓚ용인 처인 김량장동 우림다방", "도착지", "평택 이충동 반지마을주공1단지아파트", "추가", "정보", "배차받기", "닫기"), "로지")
        assertEquals(47000, CallParser.won(logi!!.fare))
        assertEquals("용인 처인 김량장동 우림다방", logi.originDisplay)
    }

    /** 가게 검색 결과가 검색어의 동네 안인지 확인할 이름 (봉담읍 대박고기집 → 수원 화서동으로 찍히던 것) */
    @Test fun regionStemForPlaceSearch() {
        assertEquals("봉담", Geo.regionStem("봉담읍 대박고기집"))
        assertEquals("반송", Geo.regionStem("화성시 동탄구 반송동 골프존파크 동탄반송2점"))
        assertEquals("망포", Geo.regionStem("경기 수원 영통구 망포동 영통푸르지오트레센츠아파트"))
        assertEquals("한강로3가".let { null }, Geo.regionStem("한강로3가 국방전우신문"))
        assertNull(Geo.regionStem("영통3동 어딘가"))       // 숫자 붙은 행정동은 확인 안 함
        assertNull(Geo.regionStem("빛나는바다 인계점"))
        // "수원평동" = 수원 + 평동 ('평'은 한 글자라 그 앞의 수원시로 확인)
        assertEquals("수원", Geo.regionStem("경기 수원시 수원평동 스마트진단"))
        assertEquals("수원", Geo.regionStem("경기 수원시 평동 수원평동 스마트진단"))
    }

    /** 주소 찾기는 번지가 따로 있을 때만 — "종로6가 JW메리어트…" 가 '종로 6'으로 찍히던 것 */
    @Test fun addressSearchOnlyWithNumber() {
        assertTrue(!Geo.hasAddrNumber("종로6가 JW메리어트동대문스퀘어서울"))
        assertTrue(Geo.hasAddrNumber("수원시 영통구 망포동 382-3"))
        assertTrue(Geo.hasAddrNumber("서울 강남구 언주로 202"))
        assertTrue(Geo.hasAddrNumber("경기 수원시 평동"))   // 동네 이름만 → 주소 찾기
    }

    /** 기사님 화면: 도착지 둘째 줄이 세 글자 가게 이름("에버덴")이어도 빠지지 않는다 */
    @Test fun shortPlaceNameAfterAddress() {
        val assigned = listOf("망포동", "긴자 신영통점 주차장", "경기 안양 만안구 안양동", "에버덴", "카드 | 확정", "41,600", "고객과 통화", "고객과 메시지",
            "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림", "배정 완료", "배정취소", "메뉴")
        val card = listOf("넘기기", "단독배정 확인", "프로 단독배정", "도보 600m / 약 9분 ", "망포동", "긴자 신영통점 주차장", "경기 안양 만안구 안양동", "에버덴", "약 59분 운행", "카드 | 확정", "실제수익", "41,600")
        for (x in listOf(assigned, card)) {
            val c = CallParser.parse(x, "카카오T 대리", allowFreeText = false)
            assertNotNull(c)
            assertEquals("경기 안양 만안구 안양동 에버덴", c!!.destRaw)
            assertEquals("망포동 긴자 신영통점 주차장", c.originRaw)
        }
    }

    // 기사님: 콜카드의 결제 방식(현금·카드·복합·후불)을 콜 상세·받은 콜 목록에 표시
    @Test fun payType() {
        fun pay(l: List<String>, src: String) = CallParser.parse(l, src, allowFreeText = false)?.pay
        assertEquals("복합", pay(listOf("거리", "요금", "시간", "출발지", "도착지", "0.7", "16분", "복합20K", "인계동 나혜석거리", "(화성시병점구)병점반정로12", "닫기", "수락"), "콜마너"))
        assertEquals("현금", pay(listOf("거리", "요금", "시간", "출발지", "도착지", "0.7", "16분", "현금130", "인계동 나혜석거리", "(화성시병점구)병점반정로12", "닫기", "수락"), "콜마너"))
        assertEquals("카드", pay(listOf("프로 단독배정", "출발", "구갈동 구갈풍림아파트", "도착", "경기 오산시 지곶길 33-12", "약 26분 운행", "실제 \n 수익", "카드 | 확정 | 27,200", "넘기기", "단독배정 수락"), "카카오T 대리"))
        assertEquals("후불", pay(listOf("9", "초 후 자동취소", "출발지", "탁송)11:30/수원서둔동323-51", "도착지", "인천 제물포구 항동7가)항동7가 57-8", "추가 정보", "후불오더입니다.", "상세정보보기", "배차취소"), "로지"))
        assertEquals("", CallParser.payOf(listOf("인계동 나혜석거리", "현금영수증 발행")))
    }

    // 기사님(12/18): 카카오 배정 완료 "영통동 / 수원영통동 노상주차장 - 가로등형 전기차충전소" — '충전' 글자 때문에 출발지가 '영통동'만
    @Test fun kakaoAssignedChargerOrigin() {
        val t = listOf("영통동", "수원영통동 노상주차장 - 가로등형 전기차충전소", "서울 마포구 상암동", "상암월드컵파크4단지 주차장", "카드 | 확정", "53,600",
            "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림", "배정 완료", "배정취소", "메뉴")
        val c = CallParser.parse(t, "카카오T 대리", allowFreeText = false)!!
        assertEquals("영통동 수원영통동 노상주차장 - 가로등형 전기차충전소", c.originRaw)
        assertEquals("서울 마포구 상암동 상암월드컵파크4단지 주차장", c.destRaw)
        assertTrue(CallParser.isMenuText("잔액 충전"))
        // 다른 메뉴 글자가 든 장소 이름도
        for ((a, b) in listOf("광교동" to "광교 수소충전소", "인계동" to "SK LPG충전소 인계점", "매탄동" to "매탄 정산빌딩")) {
            val c2 = CallParser.parse(listOf(a, b) + t.drop(2), "카카오T 대리", allowFreeText = false)!!
            assertEquals("$a $b", c2.originRaw)
        }
    }

    /** 콜마너 괄호 번지 여러 모양 */
    @Test fun callmanerParenVariants() {
        assertEquals("수원시 매탄로 25", CallParser.candidates("(수원시)매탄동(810-4{매탄로(25(성일아파트})").first())
        assertTrue("오산시 죽담로 69" in CallParser.candidates("(오산시)궐동 (826{죽담로 (69}"))
        assertTrue("오산시 궐동 826" in CallParser.candidates("(오산시)궐동 (826{죽담로 (69}"))
        assertEquals("평택시 지산동 1135", CallParser.candidates("(평택시)지산동(1135)").first())
    }

    // 기사님(12/20): 카카오 예약콜 "날짜 / 예약 43분 후 / 12.20 (일) 20:00"
    @Test fun kakaoReservation() {
        val t = listOf("콜 대기", "콜 수요 지도", "리스트 설정", "콜 대기중", "날짜", "예약 43분 후", "12.20 (일) 20:00", "출발", "공도읍 주은풍림아파트 103동", "도착", "충북 진천군 광혜원면 인경원룸",
            "약 40분 운행", "실제 \n 수익", "카드 | 확정 | 40,800", "추천가", "닫기", "예약 수락")
        val c = CallParser.parse(t, "카카오T 대리", allowFreeText = false)!!
        assertEquals("공도읍 주은풍림아파트 103동", c.originRaw)
        assertTrue("[예약] 12/20(일) 20:00" in c.notes)
        val now = java.util.Calendar.getInstance().apply { set(2026, 11, 20, 19, 17, 0) }.timeInMillis
        val at = java.util.Calendar.getInstance().apply { timeInMillis = CallParser.reservedAt(c.notes, now)!! }
        assertEquals(20, at.get(java.util.Calendar.DAY_OF_MONTH)); assertEquals(20, at.get(java.util.Calendar.HOUR_OF_DAY)); assertEquals(0, at.get(java.util.Calendar.MINUTE))
    }

    /** 잘린 이름 다시 찾기 후보 / 검색어의 시·군 (휴대폰 기본 찾기가 다른 도시를 주면 버리는 데 씀) */
    @Test fun truncAndCity() {
        assertEquals(listOf("경기 평택 용이동 평택비전에듀포레푸", "경기 평택 용이동 평택비전에듀포레", "경기 평택 용이동 평택비전에듀포"),
            Geo.truncVariants("경기 평택 용이동 평택비전에듀포레푸르"))
        assertTrue(Geo.truncVariants("인계동 청화대").isEmpty())
        assertTrue(Geo.truncVariants("평택비전에듀포레푸르").isEmpty())
        assertEquals("평택", Geo.cityOf("경기 평택 용이동 평택비전에듀포레푸르"))
        assertEquals("화성", Geo.cityOf("화성시 병점동 123"))
        assertEquals(null, Geo.cityOf("서울 마포구 상암동 상암월드컵파크4단지 주차장"))
        assertEquals(null, Geo.cityOf("인계동 청화대"))
    }

    // 기사님(12/18): 카카오 배정 완료 위에 '차종 안내' 창 — 출발지가 "차종 안내 닫기 궐동 궐동제3공영주차장"
    @Test fun kakaoAssignedPopupNotOrigin() {
        val tail = listOf("궐동", "궐동제3공영주차장", "경기 화성 동탄구 영천동", "동탄파크한양수자인아파트", "카드 | 확정", "23,200",
            "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "밀어서 고객에게 도착알림", "배정 완료", "배정취소", "메뉴")
        for (pre in listOf(listOf("차종 안내", "닫기"), listOf("차종 안내", "고객님의 차량은 수동 차량입니다", "닫기"), listOf("차종 안내 닫기"))) {
            val c = CallParser.parse(pre + tail, "카카오T 대리", allowFreeText = false)!!
            assertEquals("궐동 궐동제3공영주차장", c.originRaw)
            assertEquals("경기 화성 동탄구 영천동 동탄파크한양수자인아파트", c.destRaw)
        }
        // 안내 창이 주소 뒤에 읽혀도
        val c2 = CallParser.parse(tail.take(4) + listOf("차종 안내", "닫기") + tail.drop(4), "카카오T 대리", allowFreeText = false)!!
        assertEquals("궐동 궐동제3공영주차장", c2.originRaw)
    }

    // 기사님(12/17): 콜마너 목록 위 콜카드 "현금35K 영통동하누담 → (평택시)지산동(1135{송탄공원로(146(아주아파트})" — 도착지 번지·도로명이 빠지고 결제는 목록의 '후불'
    @Test fun callmanerParenNumberDest() {
        val d = "(평택시)지산동(1135{송탄공원로(146(아주아파트})"
        val c = CallParser.parse(listOf("거리", "요금", "시간", "출발지", "도착지", "0.2", "후불25K", "뻥영통동칭따오양꼬치", "11분", "(용인시기흥구)공세동호수타운",
            "0.4", "33분", "현금35K", "영통동하누담", d, "닫기", "수락", "4.3", "후불31K", "(제휴)철쿡"), "콜마너", allowFreeText = false)!!
        assertEquals("평택시 송탄공원로 146", c.destQueries.first())
        assertTrue("평택시 지산동 1135" in c.destQueries)
        assertEquals("현금", c.pay)
        assertTrue(!c.partner)
    }

    // 기사님: 콜마너 카드 밑 "★24시대리"(배차 회사)가 도착지로 잡혀 출발·도착이 밀림 + 붙어 쓴 "장군면봉안리토바우안심한우마을"
    @Test fun callmanerCompanyTagNotDest() {
        val list = listOf("위치 : 나성동 세종조이타워(세종교회)  잔액 : 25,530원", "거리", "5km", "일반 설정", "거리", "요금", "시간", "출발지", "도착지",
            "2.8", "후불25K", "장군면봉안리토바우안심한우마을", "25분", "(세종시)조치원남리/법인(주소확인필요)",
            "3.4", "후불55K", "A●퀵보드x)세종금남.명품한우타운", "50분", "(아산시)아산배방.미소지움더플레이스1717오피스텔")
        val card = listOf("2.8", "25분", "후불25K", "장군면봉안리토바우안심한우마을", "(세종시)조치원남리/법인(주소확인필요)", "★24시대리", "닫기", "수락", "예약콜")
        for (t in listOf(list + card, card)) {
            val c = CallParser.parse(t, "콜마너", allowFreeText = false)!!
            assertTrue(c.originRaw, "장군면" in c.originRaw)
            assertTrue(c.destRaw, "조치원" in c.destRaw)
            assertEquals("장군면 봉안리 토바우안심한우마을", c.originQueries.first())
            assertEquals(25000, CallParser.won(c.fare))
        }
        assertTrue(CallParser.candidates("장군면봉안리").contains("장군면 봉안리"))
        // 카카오 제휴 출발지 끝에 붙은 업체 이름 '천사'를 뺀 후보가 '신촌리 천사'보다 먼저
        CallParser.candidates("세종시 금남면신촌리 명품한우타운 천사").let { q ->
            assertTrue(q.toString(), q.indexOf("세종시 금남면 신촌리 명품한우타운") in 0 until q.indexOf("세종시 금남면 신촌리 천사"))
        }
        assertTrue(CallParser.isCompanyTag("★24시대리") && CallParser.isCompanyTag("행복대리운전") && !CallParser.isCompanyTag("인계동 대리운전 사무실 앞"))
    }

    // 기사님: 카카오 법인콜 표시 — 운행 상세 정보 화면 / 콜카드의 '법인' 칸 (콜마너 주소 속 "/법인(주소확인필요)"은 아님)
    @Test fun kakaoCorp() {
        val d = CallParser.parseRideDetail(listOf("운행 상세 정보", "대리", "법인", "운행번호", "SZGIVJH", "출발지", "행화촌", "도착지", "숲속마을동탄자연앤데시앙아파트",
            "운행시간", "21:12 ~ 21:36", "운행수입", "자동결제 22,400원", "원천세", "-730원", "보험종류", "파트너사 대명서비스 보험", "보험사", "KB", "카카오 T 대리 운영센터", "사고접수"))!!
        assertEquals(CallParser.RideDetail("행화촌", "숲속마을동탄자연앤데시앙아파트", 22400, true), d)
        assertEquals(null, CallParser.parseRideDetail(listOf("출발지", "행화촌", "도착지", "능동")))
        val c = CallParser.parse(listOf("출발", "인계동 행화촌", "도착", "경기 화성 동탄구 능동 숲속마을동탄자연앤데시앙아파트", "법인 | 약 24분 운행",
            "실제\n수익", "카드 | 확정 | 22,400", "넘기기", "단독배정 수락"), "카카오T 대리", allowFreeText = false)!!
        assertTrue(c.corp)
        val cm = CallParser.parse(listOf("2.8", "25분", "후불25K", "장군면봉안리토바우안심한우마을", "(세종시)조치원남리/법인(주소확인필요)", "닫기", "수락"), "콜마너", allowFreeText = false)!!
        assertTrue(!cm.corp)
    }

    // 기사님: 카카오 "카드 | 확정 | 36,800 (+2,000P)" 의 추가 포인트를 금액 밑에 작게
    @Test fun kakaoBonusPoint() {
        val c = CallParser.parse(listOf("출발", "서현동 LG에클라트2차 주차장", "도착", "경기 수원 장안구 이목동 수원장안힐스테이트아파트", "약 24분 운행",
            "실제 \n 수익", "카드 | 확정 | 36,800", "(+2,000P)", "추천가", "닫기", "수락"), "카카오T 대리", allowFreeText = false)!!
        assertEquals("+2,000P", c.bonus)
        assertEquals("+2,000P", CallParser.bonusOf(listOf("카드 | 확정 | 36,800 (+2,000P)")))
        assertEquals("", CallParser.bonusOf(listOf("카드 | 확정 | 36,800", "+82 10")))
    }

    // 기사님: 콜마너 "경유)타스만/스틱)구리시체육관/미사17단지" — 출발지 구리시체육관이 경유로도 찍혀 경유가 두 개
    @Test fun callmanerFuelNotVia() {
        val c = CallParser.parse(listOf("거리", "요금", "시간", "출발지", "도착지", "0.8", "16분", "55K", "경유)타스만/스틱)구리시체육관/미사17단지", "(시흥시)대야동시흥대야역*0", "닫기", "수락"), "콜마너", allowFreeText = false)!!
        assertEquals("구리시체육관", c.originQueries.first())
        assertEquals("미사17단지", c.via)
        // 예전 모양은 그대로: 첫 조각이 출발지, 나머지가 경유지
        val d = CallParser.parse(listOf("거리", "요금", "시간", "출발지", "도착지", "0.8", "16분", "30K", "(KD)카/경유)수지죽전노브랜드앞/모현읍풍산햇빛마을", "인계동 나혜석거리", "닫기", "수락"), "콜마너", allowFreeText = false)!!
        assertEquals("모현읍풍산햇빛마을", d.via)
    }

    // 기사님: 메모·적요에 적힌 전화번호·내용을 콜 상세에 (📞 버튼 + 📝 메모 칸)
    @Test fun memoAndPhones() {
        val c = CallParser.parse(listOf("상세배차정보", "요금", "45000원", "메모", "고객 010-1234-5678 도착하면 전화", "적요", "[테스트탁송 1600-0000 12:03]\n고객과의 거리: 500미터",
            "전화", "0508-0000-0001", "출발지", "인계동 나혜석거리", "도착지", "경기 오산시 내삼미로 142"), "로지")!!
        val nums = c.phones.map { it.second }
        assertTrue(nums.toString(), "010-1234-5678" in nums && "0508-0000-0001" in nums)
        val m = CallParser.memoText(c.notes)
        assertTrue(m, m.startsWith("[메모] 고객 010-1234-5678") && "[적요] [테스트탁송" in m && "고객과의 거리" in m)
        assertEquals("", CallParser.memoText("[탁송]\n[예약] 30일 9시"))
    }

    // 기사님: 운행일지에 "다음 콜까지 1시간 24분"
    @Test fun nextCallGap() {
        val m = 60_000L
        assertEquals("다음 콜까지 1시간 24분", gapText(0, 84 * m))
        assertEquals("다음 콜까지 2시간", gapText(0, 120 * m))
        assertEquals("다음 콜까지 7분", gapText(59_000, 7 * m + 1000))
        assertEquals(null, gapText(0, 30_000))
        // 받은 시각이 아니라 '앞 콜 운행 끝 → 다음 콜 잡은 시각' (기사님 화면: 01:05 받아 02:09 끝, 02:18 다음 콜 = 9분)
        fun t(h: Int, mi: Int, end: Int = 0) = Store.Trip(id = 1, time = (h * 60 + mi) * m, endAt = end * m)
        assertEquals("다음 콜까지 9분", nextGap(t(25, 5, 26 * 60 + 9), t(26, 18)))
        assertEquals("다음 콜까지 1시간 27분", nextGap(t(22, 31, 23 * 60 + 38), t(25, 5)))
        assertEquals(null, nextGap(t(22, 31), t(25, 5)))                    // 끝난 시각을 모름
        assertEquals(null, nextGap(t(22, 31, 23 * 60 + 38), t(23, 30)))     // 운행 중에 다음 콜을 잡음
    }

    /** 가게 이름 뒤 숫자는 번지가 아니다 ("영통동 호텔발리 2" → '호텔발리' 리 2번지로 읽어 양주로 갔음). 진짜 번지는 그대로 */
    @Test fun trailingNumberIsNotLot() {
        val q = CallParser.candidates("영통동 호텔발리 2")
        assertEquals(listOf("영통동 호텔발리 2", "영통동 호텔발리"), q)
        assertTrue(CallParser.candidates("망포동 스타벅스 2").toString(), CallParser.candidates("망포동 스타벅스 2").none { it == "망포동 2" })
        assertTrue("권선동 투다리" in CallParser.candidates("권선동 투다리 3호점 2"))
        assertEquals("수원시 영통구 망포동 382-3", CallParser.candidates("수원시 영통구 망포동 382-3").first())
        assertEquals("금남면 신촌리 123", CallParser.candidates("금남면 신촌리 123").first())
        assertTrue(CallParser.candidates("안동 옥동 123").toString(), "안동 옥동 123" in CallParser.candidates("안동 옥동 123"))
        assertNull(CallParser.jibun("영통동 호텔발리 2")); assertNull(CallParser.jibun("인계동 명가 2"))
        assertNotNull(CallParser.jibun("종로6가 12")); assertNotNull(CallParser.jibun("고색동1191"))
    }

    /** 틀린 핀으로 저장된 "🚌 약 235분 · 73.1km"는 핀을 바로잡으면 다시 계산 */
    @Test fun staleOriginInfo() {
        assertFalse(Route.sameDistance("🚌 약 235분 · 73.1km", 0.4))
        assertTrue(Route.sameDistance("🚌 약 25분 · 5.2km", 4.0))
        assertTrue(Route.sameDistance("도보 400m(약6분)", 0.3))
        assertTrue(Route.sameDistance("🚌 약 235분 · 73.1km", null))
    }

    /** 동네 이름 뒤 아파트 이름 속 '동'에서 띄우지 않는다. 동네 이름과 가게가 붙어 온 것은 예전처럼 띄운다 */
    @Test fun dongInsideApartmentName() {
        fun dest(d: String) = CallParser.parse(listOf("출발", "매탄동 가나식당", "도착", d, "약 20분 운행", "카드 | 확정 | 20,000", "넘기기", "수락"), "카카오T 대리", allowFreeText = false)!!.destDisplay
        assertEquals("용인시 기흥구 중동 신동백서해그랑블2차아파트", dest("용인시 기흥구 중동 신동백서해그랑블2차아파트"))
        assertEquals("경기 안양 동안구 평촌동 꿈마을동아아파트", dest("경기 안양 동안구 평촌동 꿈마을동아아파트"))
        assertEquals("반포동 반포 현대동궁아파트 전기차충전소", dest("반포동 반포 현대동궁아파트 전기차충전소"))
        assertEquals("옥수동 한남하이츠아파트", dest("옥수동한남하이츠아파트"))
        assertEquals("화성시 봉담읍 신동 가나식당", dest("화성시봉담읍 신동가나식당"))
    }
}
