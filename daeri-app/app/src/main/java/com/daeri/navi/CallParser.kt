package com.daeri.navi

/**
 * 대리/탁송 콜 화면에서 읽은 글자들을 분석해 출발지·도착지를 뽑아낸다.
 * 안드로이드 의존성이 없는 순수 Kotlin 이라 JVM 단위테스트로 검증할 수 있다.
 */
data class CallInfo(
    val source: String,
    val originRaw: String,
    val destRaw: String,
    val originQueries: List<String>,
    val destQueries: List<String>,
    val fare: String = "",
    val phones: List<Pair<String, String>> = emptyList(),
    val notes: String = "",
    val capturedAt: Long = System.currentTimeMillis(),
    /** 수락(배정)된 콜 화면에서 읽었는지. 수락 전 팝업이면 false */
    val accepted: Boolean = false,
    /** 입금액(수수료) */
    val deposit: String = "",
    /** 읽어온 앱의 패키지 이름 (아이콘 표시용) */
    val pkg: String = "",
    /** "N초 후 자동취소"(로지), "N초 자동배차 중"(I-Driver) — 취소·거부하지 않으면 배차되는 화면 */
    val autoDispatch: Boolean = false,
    /** 카카오 '추천가' 콜 */
    val recommended: Boolean = false,
    /** 카카오 '제휴' 콜 */
    val partner: Boolean = false,
    /** 카카오 'T 전화' 콜 (카드에 "T 전화 | 약 17분 운행") */
    val tcall: Boolean = false,
    /** 경유지 ("서정동, 가수동 경유") */
    val via: String = "",
    /** 콜카드에 적힌 출발지까지 도보 시간(분)·거리(km) — 카카오 "도보 1.0km / 약 16분" */
    val walkMin: Int = 0, val walkKm: Double = 0.0,
    /** 콜카드에 적힌 출발→도착 차량 시간(분) — 카카오 "약 18분 운행" */
    val driveMin: Int = 0,
    /** 카카오 단독배정: "프로 단독배정" / "단독배정" / "" */
    val solo: String = "",
    /** 카카오 귀가지원콜 (집 방향으로 배정) */
    val homeCall: Boolean = false,
    /** 콜을 받았을 때 내 위치 (동네 이름 + 좌표, 모르면 빈칸/0) */
    val recvArea: String = "", val recvLat: Double = 0.0, val recvLng: Double = 0.0,
    /** 콜을 받았을 때 계산해 둔 시간: 대기위치 → 출발지, 출발지 → 도착지 (나중에 열어도 그때 시간 그대로) */
    val oInfoAtCall: String = "", val dInfoAtCall: String = "",
    /** 꿀콜: 탁송 시간당 수익이 설정한 기준 이상 (말풍선이 빨간색으로 뜬 콜) */
    val honey: Boolean = false,
    /** 결제 방식: 현금 / 카드 / 복합 / 후불 / 선불 (콜카드 글자에서, 모르면 빈칸) */
    val pay: String = "",
    /** 카카오 추가 포인트 "(+2,000P)" → "+2,000P" (없으면 빈칸) */
    val bonus: String = "",
    /** 카카오 '법인' 콜 (콜카드나 운행 상세 정보에 '법인' 표시) */
    val corp: Boolean = false,
) {
    /**
     * 같은 콜인지 알아보는 글자. I-Driver 는 출발 칸에 "(1,478M)" 처럼 나와의 거리를 적는데,
     * 내가 움직이면 숫자가 바뀌어 같은 콜이 다시 뜰 때마다 다른 콜로 쌓였다 → 거리 표시는 빼고 비교
     */
    val key: String get() = keyMemo ?: "$originRaw|$destRaw".let { if ('(' in it) it.replace(KEY_DIST, "") else it }.also { keyMemo = it }
    /** 한 번 셈한 이름표는 기억 (받은 콜 수천 개를 훑을 때마다 다시 셈하지 않게) */
    private var keyMemo: String? = null
    /** 출발·도착이 같아도 둘 다 읽은 요금이 다르면 다른 콜 (기사님: 같은 길이라도 금액이 다르면 새로 수집) */
    fun fareDiffers(o: CallInfo): Boolean = CallParser.won(fare).let { a -> CallParser.won(o.fare).let { b -> a > 0 && b > 0 && a != b } }
    /** 방금(2초 안) 읽은 [o] 가 이 콜의 덜 그려진 모습인지: 주소가 둘 다 그대로 이어지고 요금이 다르지 않다 */
    fun completes(o: CallInfo): Boolean = !accepted && !o.accepted && key != o.key && capturedAt - o.capturedAt in 0..2000L && !fareDiffers(o) &&
        CallParser.norm(originRaw).startsWith(CallParser.norm(o.originRaw)) && CallParser.norm(destRaw).startsWith(CallParser.norm(o.destRaw))
    /** 자동배차 창이 닫히며 요금이 사라지고 도착지 뒤에 글자가 더 붙은 [o] 인지: 출발지가 같고 도착지가 그대로 이어지는 1분 안의 같은 앱 콜 */
    fun fadedFrom(o: CallInfo): Boolean = autoDispatch && !accepted && pkg == o.pkg && key != o.key && CallParser.won(fare) == 0 && CallParser.won(o.fare) > 0 &&
        capturedAt - o.capturedAt in 0..60_000L && key.substringBefore('|') == o.key.substringBefore('|') &&
        o.destRaw.isNotBlank() && CallParser.norm(destRaw).startsWith(CallParser.norm(o.destRaw))
    /** 탁송 콜인지 (로지 "탁송)매송고색로…", 메모·적요의 "탁송", 탁송 앱) — 아니면 대리 */
    /**
     * 왕복 콜: 콜카드에 '왕복'이 적혀 있으면 그 금액에 도착지까지 갔다가 출발지로 돌아오는 것 (기사님 설명).
     * "왕복X", "왕복아님", "왕복불가" 는 왕복이 아님
     */
    val roundTrip: Boolean get() = CallParser.ROUND.containsMatchIn((originRaw + " " + destRaw + " " + notes).replace(Regex("""[\u200B\uFE0E\uFE0F]"""), ""))

    /** 카카오T 대리 제휴콜(T전화 콜 포함)은 꿀 표시를 하지 않는다 (기사님 요청) */
    val noHoney: Boolean get() = (partner || tcall) && ("kakao" in pkg.lowercase() || source.startsWith("카카오"))
    val isTakson: Boolean get() = listOf(originRaw, destRaw, notes, source).any { "탁송" in it } ||
        // 콜마너는 '탁' 표시가 그림이라 글자로 안 읽힌다 → 주소에 톨비 안내(톨포·톨별·톨비)가 있으면 탁송
        // (대리는 손님 차라 톨비 얘기가 없음)
        listOf(originRaw, destRaw).any { a -> a.replace(" ", "").let { n -> "톨포" in n || "톨별" in n || "톨비" in n } }
    /** 핀 두 개를 맞춰 볼 운행 시간(분). 경유·왕복 콜은 곧장 가는 시간이 아니라서 0 */
    val directMin: Int get() = if (roundTrip || via.isNotBlank()) 0 else driveMin
    val originDisplay: String get() = originQueries.firstOrNull() ?: originRaw
    val destDisplay: String get() = destQueries.firstOrNull() ?: destRaw

    /**
     * 같은 콜을 다시 읽었을 때: 이번에 비어 있는 칸(요금·입금액·도보시간 등)만 [o] 에서 채운다.
     * (T맵처럼 콜카드가 뜨는 순간엔 요금이 아직 안 그려져 있다가 조금 뒤에 나오는 경우)
     */
    fun filledFrom(o: CallInfo): CallInfo = if (o.key != key) this else copy(
        fare = fare.ifEmpty { o.fare }, deposit = deposit.ifEmpty { o.deposit },
        phones = phones.ifEmpty { o.phones }, notes = notes.ifBlank { o.notes }, pkg = pkg.ifEmpty { o.pkg },
        recommended = recommended || o.recommended, partner = partner || o.partner, tcall = tcall || o.tcall, via = via.ifEmpty { o.via },
        walkMin = if (walkMin > 0) walkMin else o.walkMin, walkKm = if (walkMin > 0) walkKm else o.walkKm,
        driveMin = if (driveMin > 0) driveMin else o.driveMin,
        solo = solo.ifEmpty { o.solo }, homeCall = homeCall || o.homeCall,
        recvArea = if (recvLat != 0.0) recvArea else o.recvArea,
        recvLat = if (recvLat != 0.0) recvLat else o.recvLat, recvLng = if (recvLat != 0.0) recvLng else o.recvLng,
        oInfoAtCall = oInfoAtCall.ifEmpty { o.oInfoAtCall }, dInfoAtCall = dInfoAtCall.ifEmpty { o.dInfoAtCall }, honey = honey || o.honey,
        pay = pay.ifEmpty { o.pay }, bonus = bonus.ifEmpty { o.bonus }, corp = corp || o.corp,
    )
}

private val KEY_DIST = Regex("""\(\s*[\d,.]+\s*(?:M|KM|m|km|Km)\s*\)""")

object CallParser {

    // 상세배차정보 화면(콜마너/로지 계열)의 항목 이름. 공백은 제거하고 비교한다.
    private val LABELS = mapOf(
        "출발지" to "origin", "도착지" to "dest", "요금" to "fare", "입금액" to "deposit",
        "고객" to "customer", "메모" to "memo", "적요" to "summary", "전화" to "phone",
        "전화2" to "phone2", "고객ID" to "cid", "오더번호" to "order", "차량번호" to "car",
        "발주사이용개시번호" to "x", "이용개시번호" to "x", "발주사" to "x",
        // I-Driver 콜 팝업: 출발 / 도착 / 요금 / 기타
        "출발" to "origin", "도착" to "dest", "기타" to "memo",
        // 카카오T 대리 콜카드: 출발 / 도착 / 실제 수익
        "실제수익" to "fare",
        // T맵 대리 콜카드: 실수익 / 이동(도보 N분) / 출발 / 도착
        "실수익" to "fare",
        // 카카오 콜카드 '경유 / 매산동'
        "경유" to "via", "경유지" to "via",
        // 로지 '추가 정보' 칸 (경유지 안내, 후불, 출발·도착 다시 적힘) — 주소에 이어 붙지 않게
        "추가정보" to "memo",
    )

    private val PROVINCES = setOf(
        "서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원",
        "충북", "충남", "전북", "전남", "경북", "경남", "제주",
    )

    private val PHONE = Regex("""0\d{1,3}[- ]?\d{3,4}[- ]?\d{4}""")
    // "한강로2가", "을지로3가", "종로5가" 는 도로명 주소가 아니라 동 이름 → 숫자 뒤에 '가'가 바로 붙으면 도로 번호로 보지 않는다
    private val ROAD = Regex("""((?<![0-9])[0-9]{0,2}[가-힣][가-힣A-Za-z0-9]*(?:로|길))\s?(\d+(?:-\d+)?)(?![0-9가])""")
    private val JIBUN = Regex("""([가-힣][가-힣0-9]*(?:동|리|가))\s?(\d+(?:-\d+)?)""")
    /**
     * 진짜 '동·리·가 + 번지'인지. "영통동 호텔발리 2"의 '호텔발리 2'는 번지가 아니라 가게 이름이다:
     * 동 다음에는 리가 오지 않고, '…가'는 숫자가 있어야(종로6가) 동네, 숫자 뒤에 호점·층이 붙으면 번지가 아니다
     */
    internal fun jibun(s: String): MatchResult? = JIBUN.findAll(s).firstOrNull { m ->
        val dong = m.groupValues[1]
        val prev = s.substring(0, m.range.first).trim().split(" ").lastOrNull().orEmpty()
        when {
            Regex("""^\s*(호점|층|번\s*출구|관(?![가-힣])|단지|차(?![가-힣]))""").containsMatchIn(s.substring(m.range.last + 1)) -> false
            dong.endsWith("리") && prev != "안동" && Regex("""[가-힣]\d?동$""").containsMatchIn(prev) -> false
            dong.endsWith("가") && !Regex("""\d가$""").containsMatchIn(dong) -> false
            else -> true
        }
    }
    private val PRICE = Regex("""^\d{1,3}(,\d{3})+\s*원?$""")

    internal fun norm(s: String) = s.replace(Regex("""\s+"""), "")

    /**
     * 앱마다 한글을 다르게 저장한다. 콜마너는 자모가 분리된 형태(NFD)라 화면엔 같아 보여도
     * 글자 비교가 안 된다 → 완성형으로 합치고(NFKC: 전각 기호도 일반 기호로),
     * 눈에 안 보이는 문자(폭 없는 공백 등)는 지우고, 특수 공백은 일반 공백으로.
     */
    fun clean(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)
            .replace(Regex("""\p{Cf}"""), "")
            // 아이콘 글꼴 문자(♥ 등 사용자 정의 영역), 깨진 글자, 그림 기호는 지운다
            .replace(Regex("""[\p{Co}\p{Cs}\uFFFD\p{So}]"""), "")
            .replace(Regex("""[\u00A0\u2000-\u200A\u202F\u3000]"""), " ")

    /** 콜 화면처럼 보이는지 빠르게 판단 (접근성 이벤트마다 호출됨). */
    /** "50000원" → 50000, "23,200" → 23200, "복합75K" → 75000 */
    /** 주소처럼 보이는지: 동·구·시·군·읍·면·리·로·길 으로 끝나는 낱말이나 번지(숫자-숫자)가 있음. '우선배차 소속회사그룹' 같은 메뉴 글자는 아님 */
    fun looksLikeAddress(s: String): Boolean {
        val t = clean(s)
        if (Regex("""\d+-\d+""").containsMatchIn(t)) return true
        return t.split(Regex("""[\s,()/]+""")).any { w -> w.length >= 2 && Regex("""[가-힣](동|구|시|군|읍|면|리|로|길|역|아파트|빌딩|타워|오피스텔|병원|마트|교회|학교|공원|센터|점)\d*$""").containsMatchIn(w) }
    }

    fun won(s: String): Int {
        val t = clean(s)
        Regex("""(\d+(?:\.\d+)?)\s*[Kk]""").find(t)?.let { return (it.groupValues[1].toDouble() * 1000).toInt() }
        val m = Regex("""\d[\d,]*""").find(t) ?: return 0
        return m.value.replace(",", "").toIntOrNull() ?: 0
    }

    fun looksLikeCall(joined: String): Boolean {
        val n = norm(clean(joined))
        return ("출발지" in n && "도착지" in n) || "배정완료" in n ||
            "출발주소" in n || "도착주소" in n || ("수락" in n && "닫기" in n) ||
            ("출발" in n && "도착" in n) || // 대리 앱만 읽으므로 넓게 잡아도 된다
            ("실제수익" in n && "분운행" in n)  // 카카오 단독배정 카드
    }

    /** allowFreeText=false: 자동 읽기에서는 '출발: / 도착:' 자유 글 형식은 쓰지 않는다 (채팅 등 오인 방지) */
    fun parse(texts: List<String>, source: String = "", allowFreeText: Boolean = true): CallInfo? =
        parseInner(texts, source, allowFreeText)?.let { c ->
            val own = cardOnly(texts)
            val p = if (c.pay.isNotEmpty()) c
            // 콜마너 "현금35K": 요금 칸에 결제 방식이 붙어 있으면 그것 (뒤에 깔린 목록의 '후불25K' 를 먼저 집지 않게)
            else c.copy(pay = PAY_WORD.find(norm(c.fare))?.value ?: payOf(own))
            if (p.bonus.isNotEmpty()) p else p.copy(bonus = bonusOf(own))
        }

    private val KAKAO_PAY = Regex("""^(카드|현금|복합)\|(미)?확정""")
    /** 카카오 콜 리스트 한 줄에만 있는 글자: "0.4km", "64분", "7시간후", "경유|제휴|64분", "추천가|29km" (콜카드는 "제휴|약25분운행") */
    private val LIST_ROW = Regex("""^\d+(\.\d+)?k?m$|^\d+(분|시간)후?$|\|\d+(\.\d+)?(분|k?m)$""")
    private val LIST_WORDS = setOf("도착지", "정렬옵션", "새로고침", "예약콜리스트")
    private val CARD_ACCEPT = setOf("수락", "단독배정수락", "단독배정확인")
    private val CARD_HEAD = setOf("출발", "날짜", "프로단독배정", "단독배정", "넘기기")

    /**
     * 카카오 콜 리스트 위에 콜카드가 뜰 때 뒤에 깔린 리스트 글자가 같이 읽히면 카드 글자만 남긴다.
     * (기사님: 제휴가 아닌 콜에 (제)가 붙음 — 뒤 리스트의 '경유 | 제휴 | 64분' 을 이 콜 표시로 읽었음)
     */
    fun cardOnly(lines: List<String>): List<String> {
        val n = lines.map { norm(clean(it)) }
        val acc = n.indexOfLast { it in CARD_ACCEPT }
        if (acc < 0 || n.none { KAKAO_PAY.containsMatchIn(it) }) return lines
        fun row(i: Int) = n[i] in LIST_WORDS || LIST_ROW.containsMatchIn(n[i])
        val before = (0 until acc).lastOrNull { row(it) }
        val from = if (before == null) 0 else (before + 1..acc).firstOrNull { n[it] in CARD_HEAD }
            // 카드 첫머리를 못 찾으면 리스트의 표시 줄만 뺀다
            ?: return lines.filterIndexed { i, _ -> !('|' in n[i] && row(i)) }
        return lines.subList(from, (acc + 1 until n.size).firstOrNull { row(it) } ?: n.size)
    }

    private val BONUS = Regex("""\+\s*(\d{1,3}(?:,\d{3})+|\d{3,6})\s*[Pp](?![가-힣A-Za-z])""")
    /** 카카오 요금 옆 추가 포인트 "36,800 (+2,000P)" → "+2,000P" */
    private val BONUS_K = Regex("""\d\s*K\s*\(\s*\+\s*(\d+(?:\.\d+)?)\s*K\s*\)""", RegexOption.IGNORE_CASE)
    fun bonusOf(texts: List<String>): String {
        for (t in texts) BONUS.find(clean(t))?.let { m -> won(m.groupValues[1]).takeIf { it > 0 }?.let { return "+%,dP".format(it) } }
        // 콜마너 "현금45K(+3K)" → "+3,000원"
        for (t in texts) BONUS_K.find(clean(t))?.let { m -> ((m.groupValues[1].toDoubleOrNull() ?: 0.0) * 1000).toInt().takeIf { it > 0 }?.let { return "+%,d원".format(it) } }
        return ""
    }

    private val PAY_WORD = Regex("""복합|후불|선불|현금|카드""")
    /** 결제 방식 (기사님 요청: 현금·카드·복합·후불): 콜카드 글자에서 처음 나오는 것. '현금영수증'·'카드등록' 같은 안내 말은 뺌 */
    fun payOf(texts: List<String>): String {
        for (t in texts) {
            val n = norm(clean(t)).replace(Regex("""현금영수증|카드등록|카드사|카드관리|카드변경"""), "")
            PAY_WORD.find(n)?.let { return it.value }
        }
        return ""
    }

    private fun parseInner(texts: List<String>, source: String = "", allowFreeText: Boolean = true): CallInfo? {
        val whole = texts.map { clean(it).trim() }.filter { it.isNotEmpty() }
        if (whole.isEmpty()) return null
        // 콜 리스트 화면은 콜이 아님. 리스트 위 '프로 단독배정' 미리보기 창(출발 '서현동 566m', 버튼 없음)도 수집 안 함 (기사님 12/17).
        // [수락]·[넘기기] 버튼이 읽힌 진짜 콜카드는 isListScreen 이 false 라 아래에서 읽힌다
        if (isListScreen(whole)) return null
        val lines = cardOnly(whole)
        val rec = lines.any { "추천가" in norm(it) }
        // 'T 전화 | 약 17분 운행' 줄 (제휴 자리와 같음)
        val tcall = lines.any { norm(it).let { n -> n == "T전화" || (n.startsWith("T전화") && ("운행" in n || '|' in n)) } }
        // 'T 전화' + '무료보험' 이 같이 있으면 제휴콜 (기사님 설명)
        // 카카오 "제휴 | 약 25분 운행" / "추천가 | 제휴 | 27분" 처럼 칸으로 적힌 것만 (콜마너 목록의 "(제휴)철쿡" 은 다른 콜 줄)
        val partner = lines.any { Regex("""(^|\|)제휴(\||$)""").containsMatchIn(norm(it)) } || (tcall && lines.any { "무료보험" in norm(it) })
        // 카카오 '법인' 표시: "법인" 한 칸 또는 "법인 | 약 25분 운행" (콜마너 "/법인(주소확인필요)" 같은 주소 속 글자는 아님)
        val corp = lines.any { Regex("""(^|\|)법인(\||$)""").containsMatchIn(norm(it)) }
        // 콜카드에 시간이 적혀 있으면 그대로 쓴다
        val walk = lines.firstNotNullOfOrNull { Regex("""도보\s*([\d.]+)\s*(km|m)\s*[/(]?\s*약?\s*(\d+)\s*분""", RegexOption.IGNORE_CASE).find(it) }
        var walkMin = walk?.groupValues?.get(3)?.toIntOrNull() ?: 0
        var walkKm = walk?.let { m -> (m.groupValues[1].toDoubleOrNull() ?: 0.0) * if (m.groupValues[2].lowercase() == "m") 0.001 else 1.0 } ?: 0.0
        // T맵: "도보 20분" 다음 줄(또는 같은 줄)에 "약 1.6km" / "약 835m"
        if (walk == null) {
            val DIST = Regex("""^약?\s*([\d.]+)\s*(km|m)$""", RegexOption.IGNORE_CASE)
            val ws = lines.indices.filter { Regex("""^도보\s*\d+\s*분""").containsMatchIn(lines[it].trim()) }
            // 지도 위 '도보 10분' 표시보다 '이동 도보 10분 / 약 835m' 줄을 우선
            val wi = ws.firstOrNull { i -> lines.getOrNull(i + 1)?.trim()?.let { DIST.matches(it) } == true } ?: ws.firstOrNull()
            if (wi != null) {
                walkMin = Regex("""도보\s*(\d+)\s*분""").find(lines[wi])?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val dist = lines.getOrNull(wi + 1)?.trim()?.let { DIST.find(it) }
                walkKm = dist?.let { m -> (m.groupValues[1].toDoubleOrNull() ?: 0.0) * if (m.groupValues[2].lowercase() == "m") 0.001 else 1.0 } ?: 0.0
            }
        }
        val driveMin = lines.firstNotNullOfOrNull { Regex("""약\s*(\d+)\s*분\s*운행""").find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: 0
        // 로지 등 목록·팝업의 초록 '탁' 표시 = 탁송 콜
        val takMark = lines.any { norm(it) == "탁" || norm(it) == "(탁)" || norm(it) == "탁송" || Regex("""(^|[)\]/])탁\)""").containsMatchIn(norm(it)) ||
            // 앞뒤가 한글·영문이 아닌 '탁' 한 글자: "탁/", "[탁]", "탁.", "ⓓ탁/" 처럼 기호로 구분된 탁송 표시 ("식탁", "탁구장"은 아님)
            Regex("""(^|[^가-힣A-Za-z])탁($|[^가-힣A-Za-z0-9])""").containsMatchIn(it) }
        // 카카오 단독배정 카드: "프로 단독배정" 줄 / "단독배정 확인·수락" 버튼 (대기 화면의 '적용중'·남은시간 줄은 아님)
        val solo = when {
            whole.any { norm(it) == "프로단독배정" } -> "프로 단독배정"
            whole.any { norm(it).let { n -> n == "단독배정확인" || n == "단독배정수락" || n == "단독배정" } } -> "단독배정"
            else -> ""
        }
        // 카카오 귀가지원콜: 콜카드에 '귀가지원' 글자 (대기 화면 메뉴의 '귀가지원콜'은 아님 — 메뉴 글자가 같이 있으면 무시)
        // 콜카드의 "1 초 뒤 자동수락" 버튼은 메뉴가 아니다 (기사님: 귀가콜인데 표시가 안 됨)
        val menuScreen = whole.any { norm(it).let { n -> "오늘운행마치고" in n || listOf("자동수락중", "자동수락꺼짐", "자동수락켜기", "자동수락멈추기").any { w -> w in n } || n == "단독배정권" || n == "선호도착지" || n == "콜수요지도" } }
        val homeCall = !menuScreen && whole.any { "귀가지원" in norm(it) }
        return parseAll(lines, source, allowFreeText)?.let {
            // 예약 탁송 "11/30(월)18:00)30일18시-19시출발/1톤스틱)부안군번영로57-1" → 앞의 예약 내용은 메모로
            val resv = listOf(it.originRaw, it.destRaw).mapNotNull { a -> reservation(a)?.second }.firstOrNull()
            // 주소 앞에 적힌 출발 시각: I-Driver "SK)T)후불)탁)30일9시/…", 로지 "탁송)13시출)…", "1시30분/…"
            val when2 = timeNote(it.originRaw) ?: timeNote(it.destRaw)
            // 카카오 예약콜: "날짜 / 예약 43분 후 / 12.20 (일) 20:00" → "[예약] 12/20(일) 20:00"
            val kakaoResv = lines.firstNotNullOfOrNull { l -> KAKAO_RESV.find(l.trim())?.let { m -> "${m.groupValues[1].toInt()}/${m.groupValues[2].toInt()}(${m.groupValues[3]}) ${m.groupValues[4]}" } }
            val extra = listOfNotNull(if (takMark) "[탁송]" else null, resv?.let { r -> "[예약] $r" } ?: kakaoResv?.let { k -> "[예약] $k" } ?: when2?.let { w -> "[예약] $w" })
            // 로지 "탁송)수원 탑동 858-3.>인천 송림동 297-29>" + '경유지가 있는 오더입니다' → '>' 뒤가 경유지
            // ('경유지' 안내가 없으면 "고색동326-5>수원도이치오토>" 처럼 같은 곳의 다른 이름이라 경유가 아님)
            // I-Driver 는 출발지 앞에 "경)" 표시 (탁) = 탁송 처럼)
            val viaNotice = lines.any { l -> norm(l).let { n -> "경유지가있는" in n || "경유지있음" in n } } ||
                Regex("""(^|[)\]/])경\)""").containsMatchIn(norm(it.originRaw))
            val arrowVias = if (viaNotice && it.via.isEmpty())
                // '상세:' 앞까지가 카드 첫머리 (줄이 바뀌어 있어도: "건당X/왕복/⏎수원SKV1>창원외동반림로54번길3-23>")
                // '경)' 표시나 경유지 안내가 있으면 '>' 뒤는 경유지가 확실 → "도이치오토월드"처럼 번지 없는 이름도 받는다
                arrowSegments(it.originRaw)
            else emptyList()
            // 콜마너 "(KD)카/경유)수지죽전노브랜드앞/모현읍풍산햇빛마을" — '경유)' 뒤를 '/' 로 나눠 첫 조각이 출발지, 나머지가 경유지
            val slashVias = if (it.via.isEmpty() && arrowVias.isEmpty()) {
                Regex("""(?:^|[)\]/])경유\)(.+)""").find(it.originRaw.substringBefore("상세").replace('\n', ' '))?.groupValues?.get(1)
                    ?.split('/')?.map { v -> v.trim() }?.drop(1)
                    // "스틱)구리시체육관" 처럼 앞에 붙은 표시는 떼고 본다
                    ?.map { v -> v.replace(Regex("""^(?:[^)/\s]{1,4}\))+"""), "").trim() }
                    ?.filter { v -> v.count { ch -> ch in '가'..'힣' } >= 2 && timeNote(v) == null && !JUNK_SEG.containsMatchIn(v) }
                    // 출발지와 같은 곳은 경유지가 아님 — 콜마너 "경유)타스만/스틱)구리시체육관/미사17단지" 의 '경유'는 연료(디젤)라
                    // 타스만·스틱 뒤의 구리시체육관이 출발지인데 경유로도 찍혔음 (기사님: 왜 경유가 두 개 찍혀?)
                    ?.filterNot { v -> it.originQueries.firstOrNull()?.let { o -> norm(o).isNotEmpty() && (norm(v) == norm(o) || norm(o) in norm(v) || norm(v) in norm(o)) } == true }
                    ?.take(2).orEmpty()
            } else emptyList()
            val viaQs = (arrowVias + slashVias).flatMap { v -> candidates(v) + v }.map { q -> norm(q) }.toSet()
            val oq = it.originQueries.filterNot { q -> norm(q) in viaQs || (arrowVias + slashVias).any { v -> norm(v) in norm(q) } }.ifEmpty { it.originQueries }
            // 카카오: 결제 금액(현금|확정 65,000)과 수익(52,000)이 둘 다 보이면 요금 = 결제 금액, 수수료(입금액) = 차액 (기사님 요청)
            val split = kakaoFareSplit(lines)
            it.copy(originQueries = oq, via = it.via.ifEmpty { (arrowVias + slashVias).joinToString(", ") }, recommended = it.recommended || rec, partner = it.partner || partner, tcall = it.tcall || tcall, corp = it.corp || corp,
                fare = split?.let { (t, _) -> "%,d".format(t) } ?: it.fare.ifEmpty { fareNear(lines) },
                deposit = split?.let { (t, n) -> "%,d".format(t - n) } ?: it.deposit,
                walkMin = walkMin, walkKm = walkKm, driveMin = driveMin, solo = solo, homeCall = homeCall,
                notes = (listOf(it.notes) + extra).filter { n -> n.isNotBlank() }.joinToString("\n"))
        }
    }

    /**
     * 카카오 결제 금액과 수익: ("현금 | 확정 | 65,000" 또는 "현금 | 확정" 다음 줄 "65,000원") + ("실제수익" 다음 줄 "52,000" 또는 "수익 52,000").
     * 둘 다 있고 결제 금액이 더 크면 (결제 금액, 수익), 아니면 null
     */
    fun kakaoFareSplit(lines: List<String>): Pair<Int, Int>? {
        val money = Regex("""^\s*(\d{1,3}(?:,\d{3})+)\s*원?\s*P?\s*$""")
        var total = 0; var net = 0
        for ((i, l) in lines.withIndex()) {
            val n = norm(l)
            if (total == 0 && Regex("""^(현금|카드)\|(미)?확정""").containsMatchIn(n)) {
                total = Regex("""(\d{1,3}(?:,\d{3})+)""").find(l)?.groupValues?.get(1)?.let { won(it) }
                    ?: lines.getOrNull(i + 1)?.let { nx -> money.find(nx)?.groupValues?.get(1)?.let { won(it) } } ?: 0
            }
            if (net == 0 && (n.startsWith("실제수익") || n.startsWith("수익"))) {
                net = Regex("""(\d{1,3}(?:,\d{3})+)""").find(l)?.groupValues?.get(1)?.let { won(it) }
                    ?: lines.getOrNull(i + 1)?.let { nx -> money.find(nx)?.groupValues?.get(1)?.let { won(it) } } ?: 0
            }
        }
        return if (total > 0 && net > 0 && total > net) total to net else null
    }

    /**
     * 요금 칸을 못 찾았을 때: "실수익 32,800원" / "요금:32800" 처럼 이름과 금액이 한 줄에 붙어 있거나,
     * 금액이 이름 바로 아래·위 줄에 있으면 그 금액
     */
    private val FARE_INLINE = Regex("""(?:실제?\s*수익|요금)\s*[:：]?\s*(\d{1,3}(?:,\d{3})+|\d{4,6})(?![\d-])\s*원?""")
    private fun fareNear(lines: List<String>): String {
        lines.firstNotNullOfOrNull { FARE_INLINE.find(it)?.groupValues?.get(1) }?.let { return it }
        for (i in lines.indices) {
            val n = norm(lines[i])
            if (n != "실수익" && n != "실제수익" && n != "요금") continue
            for (j in listOf(i + 1, i - 1, i + 2, i - 2)) {
                val l = lines.getOrNull(j)?.trim() ?: continue
                if (PRICE.matches(l)) return l
            }
        }
        return ""
    }

    val ROUND = Regex("""왕복(?!\s*(?:[xX]|아님|불가|안됨|없음))""")

    /**
     * 로지 출발지 칸의 '>' 뒤 조각들: "탁송)탑동434-1/톨포>도이치오토월드>  상세:…" → ["도이치오토월드"].
     * 경유지일 수도 있고, 같은 곳의 다른 이름일 수도 있다("고색동326-5>수원도이치오토>") → 위치를 찾아 출발지에서 떨어져 있을 때만 경유지로 본다 (콜 읽기 쪽에서 확인)
     */
    fun arrowSegments(originRaw: String): List<String> =
        originRaw.substringBefore("상세").replace('\n', ' ').split('>').map { it.trim().trimEnd('.', ' ') }.drop(1)
            .filter { v -> v.count { it in '가'..'힣' } >= 2 && !v.startsWith("→") && timeNote(v) == null && !Regex("""^\d+시|이후착|까지""").containsMatchIn(v) }
            .take(2)

    /** "30일9시", "13시출", "1시30분", "18:00", "30일18시-19시출발", "낼10시"(내일 10시) 처럼 시각만 적힌 조각 */
    private val TIME_SEG = Regex("""^(?:예약\s*)?(?:(?:낼|내일|익일|모레|오늘)\s*)?(?:\d{1,2}일\s*)?\d{1,2}(?:시(?:\s*\d{1,2}분)?|:\d{2})(?:\s*[-~]\s*\d{1,2}(?:시|:\d{2}))?\s*(?:출발|출|까지)?$""")
    fun timeNote(raw: String): String? =
        clean(raw).split(')', '/', ']', '[').map { it.trim() }.filter { TIME_SEG.matches(it) }
            .map { it.removePrefix("예약").trim() }.distinct().joinToString(" · ").ifEmpty { null }

    private val GLUED_REGION = Regex("""([가-힣]{1,4}(?:시|군|구|읍|면))(?=[가-힣]{2,}(?:로|길)\s*\d)""")

    // ---------- 예약 콜: "11/30(월)18:00)메모/메모)주소" ----------
    private val KAKAO_RESV = Regex("""^(\d{1,2})\.(\d{1,2})\s*\(([월화수목금토일])\)\s*(\d{1,2}:\d{2})$""")
    private val RESV = Regex("""^\s*(\d{1,2}/\d{1,2})\s*\(([월화수목금토일])\)\s*(\d{1,2}:\d{2})\s*\)""")

    /**
     * 예약 콜의 출발 시각. notes 의 "[예약] 11/30(월) 18:00 · 30일18시-19시출발", "[예약] 30일 10:00 · 11시출", "[예약] 13시출" 에서 읽는다.
     * 날짜: "11/30" 또는 "30일" (없으면 오늘, 이미 지난 시각이면 내일). 시각: '출'·'출발'이 붙은 조각이 있으면 그 시각, 없으면 처음 나온 시각.
     * 못 읽거나 예약 콜이 아니면 null. now = 콜을 받은 때
     */
    fun reservedAt(notes: String, now: Long): Long? {
        val line = notes.lines().firstOrNull { it.startsWith("[예약]") }?.removePrefix("[예약]") ?: return null
        val segs = line.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        val timeRe = Regex("""(\d{1,2})(?::(\d{2})|시(?:\s*(\d{1,2})분)?)""")
        fun time(s: String) = timeRe.find(s.replace(Regex("""\d{1,2}/\d{1,2}|\d{1,2}일"""), " "))?.let { m ->
            m.groupValues[1].toInt() to (m.groupValues[2].ifEmpty { m.groupValues[3] }.toIntOrNull() ?: 0)
        }
        val (h, min) = (segs.firstOrNull { Regex("""출발?\s*$""").containsMatchIn(it) && time(it) != null } ?: segs.firstOrNull { time(it) != null })?.let { time(it) } ?: return null
        if (h > 24 || min > 59) return null
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val md = Regex("""(\d{1,2})/(\d{1,2})""").find(line)
        val dayOnly = Regex("""(\d{1,2})일""").find(line)?.groupValues?.get(1)?.toIntOrNull()
        cal.set(java.util.Calendar.HOUR_OF_DAY, h % 24); cal.set(java.util.Calendar.MINUTE, min)
        // "낼10시"·"내일 10시"·"익일" = 내일, "모레" = 이틀 뒤, "오늘" = 오늘 (지난 시각이어도 넘기지 않음)
        val rel = Regex("""낼|내일|익일|모레|오늘""").find(line)?.value
        when {
            rel != null -> cal.add(java.util.Calendar.DAY_OF_MONTH, when (rel) { "모레" -> 2; "오늘" -> 0; else -> 1 })
            md != null -> {
                cal.set(java.util.Calendar.MONTH, md.groupValues[1].toInt() - 1); cal.set(java.util.Calendar.DAY_OF_MONTH, md.groupValues[2].toInt())
                if (cal.timeInMillis < now - 30L * 24 * 3600_000) cal.add(java.util.Calendar.YEAR, 1)   // 12월에 받은 1월 예약
            }
            dayOnly != null && dayOnly in 1..31 -> {
                if (dayOnly < cal.get(java.util.Calendar.DAY_OF_MONTH)) cal.add(java.util.Calendar.MONTH, 1)   // 30일에 받은 '2일' 예약
                cal.set(java.util.Calendar.DAY_OF_MONTH, dayOnly.coerceAtMost(cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)))
            }
            // 날짜가 없으면 오늘. 이미 지났으면: "1시30분"(오후일 수 있음) → 12시간 뒤가 앞으로면 그 시각, 아니면 내일
            cal.timeInMillis < now -> if (h < 12 && cal.timeInMillis + 12 * 3600_000L > now) cal.add(java.util.Calendar.HOUR_OF_DAY, 12) else cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        return cal.timeInMillis
    }

    /** 예약 콜이면 (주소 부분, "11/30(월) 18:00 · 메모") — 아니면 null */
    fun reservation(raw: String): Pair<String, String>? {
        val m = RESV.find(raw) ?: return null
        val rest = raw.substring(m.range.last + 1)
        // "30일18시-19시출발/1톤스틱)부안군번영로57-1" → '/' 와 ')' 로 나눠서, 번지가 있는 마지막 조각이 주소
        val segs = rest.split('/', ')').map { it.trim() }.filter { it.isNotEmpty() }
        val idx = segs.indexOfLast { g -> g.any { it in '가'..'힣' } && Regex("""\d+(-\d+)?\s*$""").containsMatchIn(g) && !Regex("""^\d+일|출발$|\d+시""").containsMatchIn(g) }
            .takeIf { it >= 0 } ?: (segs.size - 1)
        if (idx < 0) return null
        val note = (listOf("${m.groupValues[1]}(${m.groupValues[2]}) ${m.groupValues[3]}") + segs.subList(0, idx)).joinToString(" · ")
        return segs.subList(idx, segs.size).joinToString(" ") to note
    }

    private fun parseAll(lines: List<String>, source: String, allowFreeText: Boolean): CallInfo? {
        return parseLabeled(lines, source)
            ?: parseKakao(lines, source)
            ?: parseKakaoCard(lines, source)
            ?: parseOffer(lines, source)
            ?: if (allowFreeText) parseFreeText(lines.joinToString("\n"), source) else null
    }

    // ---------- 1. 상세배차정보 형식 (항목이름 → 다음 칸이 값) ----------
    // "출발 권선동 …", "출발, 권선동 …", "도착: …" 처럼 칸 이름과 값이 한 덩어리로 온 줄
    private val INLINE = Regex("""^\s*(출발지?|도착지?|실제?\s*수익|요금)\s*[,:：]?\s+(.+)$""")

    /** 주소가 여러 줄(칸)로 나뉘어 오면 이어 붙인다: "경기 화성 효행구 봉담읍" + "화성봉담2그랑드비체아파트" */
    private fun continueAddr(lines: List<String>, from: Int, first: String): String {
        var v = first
        var j = from
        while (j < lines.size && j <= from + 2) {
            val l = lines[j]
            if (LABELS.containsKey(norm(l)) || INLINE.matches(l) || !isAddrLike(l) || norm(l) in UI_WORDS) break
            v += " " + l
            j++
        }
        return v
    }

    private fun parseLabeled(lines0: List<String>, source: String): CallInfo? {
        // 한 덩어리로 온 "출발, 권선동…" 은 이름/값 두 줄로 나눠서 같은 방식으로 읽는다
        val lines = lines0.flatMap { l ->
            INLINE.find(l)?.let { m ->
                val name = m.groupValues[1]
                // 주소의 ", " 는 띄어쓰기로 (금액 23,200 의 쉼표는 그대로)
                val value = if (name.startsWith("출발") || name.startsWith("도착")) m.groupValues[2].replace(Regex(""",\s+"""), " ") else m.groupValues[2]
                listOf(name, value)
            } ?: listOf(l)
        }
        val fields = HashMap<String, String>()
        for (i in lines.indices) {
            val f = LABELS[norm(lines[i])] ?: continue
            var nextIdx = i + 1
            var next = lines.getOrNull(nextIdx) ?: continue
            // "♥" 같은 아이콘이 따로 한 칸이면 그 다음 줄을 값으로
            if (norm(next) == "-") continue   // I-Driver 기타 "-" = 빈 칸
            if (next.none { it in '가'..'힣' || it.isDigit() }) { nextIdx = i + 2; next = lines.getOrNull(nextIdx) ?: continue }
            if ((f == "origin" || f == "dest") && isAddrLike(next)) next = continueAddr(lines, nextIdx + 1, next)
            // "♥" 같은 아이콘이 따로 한 칸이면 그 다음 줄을 값으로
            if (next.none { it in '가'..'힣' || it.isDigit() }) next = lines.getOrNull(i + 2) ?: continue
            if (LABELS.containsKey(norm(next))) continue // 값이 비어 있는 칸
            // 콜 목록 제목줄("거리 요금 시간 출발지 도착지")을 콜로 착각하지 않도록 값 검사
            if ((f == "origin" || f == "dest") && !isAddrLike(next)) continue
            if (f == "fare" && next.none { it.isDigit() }) continue
            fields.putIfAbsent(f, next)
        }
        val summary = listOfNotNull(fields["summary"], fields["memo"]).joinToString("\n")
        val sumOrigin = Regex("""출발주소\s*[:：]\s*([^\n]+)""").find(summary)?.groupValues?.get(1)
        val sumDest = Regex("""도착주소\s*[:：]\s*([^\n]+)""").find(summary)?.groupValues?.get(1)

        val originRaw = fields["origin"] ?: sumOrigin
        val destRaw = fields["dest"] ?: sumDest
        if (originRaw == null && destRaw == null) return null

        val oq = (listOfNotNull(fields["origin"]) + listOfNotNull(sumOrigin))
            .flatMap { candidates(it) }.distinct()
        val dq = (listOfNotNull(fields["dest"]) + listOfNotNull(sumDest))
            .flatMap { candidates(it) }.distinct()

        val notes = buildString {
            fields["memo"]?.let { append("[메모] ").append(it).append("\n") }
            fields["summary"]?.let { append("[적요] ").append(it) }
        }.trim()
        // 요금 칸이 없으면 "금액: 80000원" 같은 줄에서
        val fare = fields["fare"] ?: listOfNotNull(fields["origin"], fields["dest"], summary).firstNotNullOfOrNull {
            Regex("""금액\s*[:：]\s*([\d,]+\s*원?)""").find(it)?.groupValues?.get(1)
        } ?: originRaw?.let { o ->
            // 콜마너 팝업 "42ⓚ용인 처인 김량장동 …" — 출발지 앞 '42ⓚ'(=42K)가 요금
            Regex("""^\s*(\d{1,3}(?:\.\d)?)\s*[kKⓚⓀ]""").find(o)?.let { "%,d".format((it.groupValues[1].toDouble() * 1000).toInt()) }
        }.orEmpty()
        // 상세배차정보(요금 칸이 있는 화면)만 '배정된 콜'로 본다. "N초 후 자동취소" 같은 확인 화면은 제외
        // 단, "N초 자동배차 중", "자동취소", [거부]/[즉시배차]/[수락] 버튼이 있는 제안·확인 화면은 아직 확정이 아님
        // '거절': T맵 콜 카드 [거절][콜 수락하기] — 수락 버튼 글자가 사라진 순간에도 제안 화면 (기사님: 안 잡은 T맵 평택동 → 안중읍 28,800 이 기록됨)
        val offerWords = listOf("자동배차", "자동취소", "즉시배차", "거부", "거절", "수락", "하시겠습니까", "제한시간", "배차요청", "배차신청")
        val isOffer = lines.any { l -> offerWords.any { it in norm(l) } }
        // 카카오·T맵 콜 카드(실제 수익·실수익·단독배정·'약 N분 운행')는 버튼 글자가 늦게 읽혀도 '배정'이 아니다.
        // (기사님: 잡지 않은 카카오 비전동 → 아산 28,000, T맵 평택동 → 안중읍 28,800 이 자동운행기록에 들어옴)
        val offerCard = lines.any { l -> norm(l).let { n -> "실제수익" in n || n == "실수익" || n == "tmapcall" || "단독배정" in n || n.startsWith("T전화") || n.startsWith("제휴|") } || DRIVE_MIN_ANY.containsMatchIn(l) }
        val accepted = !isOffer && !offerCard && (fields.containsKey("fare") || lines.any { norm(it) == "상세배차정보" })
        val phones = extractPhones(summary) +
            listOfNotNull(fields["phone"]?.let { "전화" to it }, fields["phone2"]?.let { "전화2" to it })
        return CallInfo(
            source.ifEmpty { "배차정보" }, originRaw.orEmpty(), destRaw.orEmpty(),
            oq, dq, fare, phones.distinctBy { it.second }, notes,
            accepted = accepted, deposit = fields["deposit"].orEmpty(), via = fields["via"].orEmpty(),
            autoDispatch = lines.any { l -> norm(l).let { "자동취소" in it || "자동배차중" in it } },
        )
    }

    // ---------- 2. 카카오T 대리 "배정 완료" 화면 ----------
    private val KAKAO_SKIP = setOf("배정취소", "메뉴", "배정완료", "운행중", "운행 중")

    private fun parseKakao(lines: List<String>, source: String): CallInfo? {
        val start = lines.indexOfFirst { norm(it).startsWith("배정완료") || norm(it) == "운행중" }
        if (start < 0) return null
        // 진짜 배정 화면일 때만 (고객과 통화·메시지·도착알림·배정취소 버튼이 있어야) — 목록·내역 화면의 '배정완료' 글자로 '수락'이 되지 않게
        val all = lines.joinToString("") { norm(it) }
        if (listOf("고객과통화", "고객과메시지", "도착알림", "배정취소", "운행종료", "운행완료").none { it in all }) return null
        val body = ArrayList<String>()
        var fare = ""
        var bodyDone = false
        // 창을 읽는 순서에 따라 '배정 완료' 글자가 맨 끝에 올 때도 있다 (기사님 기록: 주소·금액·버튼 다음에 '배정 완료·배정취소·메뉴')
        // → '배정 완료' 앞에 주소가 있으면 처음부터 읽는다 (안 그러면 주소를 못 읽어 금액으로 엉뚱한 콜을 찾았음)
        val from0 = if (lines.take(start).any { isAddrLike(it) }) 0 else start + 1
        // 배정 화면 위에 뜬 안내 창("차종 안내 … [닫기]")의 글자는 주소가 아니다 (기사님: 출발지가 '차종 안내 닫기 궐동 …')
        // → 결제 줄 앞에 [닫기]가 있으면 그 다음부터 읽는다
        val payAt = lines.indexOfFirst { norm(it).let { n -> ("카드" in n || "현금" in n) && '|' in n } }.let { if (it < 0) lines.size else it }
        val closeAt = (from0 until payAt).lastOrNull { norm(lines[it]).endsWith("닫기") }
            // 안내 창이 주소 뒤에 읽혔으면(그 다음에 주소가 없으면) 건너뛰지 않는다
            ?.takeIf { c -> (c + 1 until payAt).count { isAddrLike(lines[it]) || isDongName(lines[it]) } >= 2 }
        val from = if (closeAt != null) closeAt + 1 else from0
        for (l in lines.drop(from)) {
            val n = norm(l)
            if (n.endsWith("안내") || n.endsWith("닫기")) continue
            if (PRICE.matches(l.trim()) || (bodyDone && MONEY.containsMatchIn(l))) { fare = MONEY.find(l)?.value ?: l.trim(); break }
            // '카드 | 확정' 다음 줄에 요금이 오므로 주소 읽기만 멈추고 요금은 계속 찾는다
            if ("카드" in n || "현금" in n) { bodyDone = true; continue }
            if (n.startsWith("고객과")) break
            if (bodyDone) continue
            if (n in KAKAO_SKIP.map(::norm)) continue
            body += l.split("\n").map { it.trim() }.filter { it.isNotEmpty() && isAddrLike(it) || isDongName(it) ||
                (body.isNotEmpty() && (isAddrLike(body.last()) || isDongName(body.last())) && isShortPlace(it)) ||
                // 동 이름 바로 다음 줄은 장소 이름: '정산빌딩'·'충전소'처럼 메뉴 글자가 섞여 있어도 주소 (배정 완료 화면은 '동 / 장소 / 시·도 동 / 장소' 순서)
                (body.isNotEmpty() && isDongName(body.last()) && it.count { ch -> ch in '가'..'힣' } >= 2 && '|' !in it && !MONEY.containsMatchIn(it) &&
                    norm(it) !in UI_WORDS && norm(it) !in KAKAO_SKIP.map(::norm) && !norm(it).startsWith("고객")) }
        }
        val via = body.filter { "경유" in it }.joinToString(" ") { it.replace(Regex("""\s*경유\s*$"""), "").trim() }
        body.removeAll { "경유" in it }
        if (body.size < 2) return null
        // 도착지는 보통 '경기 …', '서울 …' 처럼 시·도로 시작한다
        var split = (1 until body.size).firstOrNull { body[it].split(" ").first() in PROVINCES }
            ?: ((body.size + 1) / 2)
        if (split <= 0 || split >= body.size) split = body.size / 2
        val origin = body.subList(0, split).joinToString(" ")
        val dest = body.subList(split, body.size).joinToString(" ")
        return CallInfo(
            source.ifEmpty { "카카오T 대리" }, origin, dest,
            candidates(origin), candidates(dest), fare, accepted = true, via = via,
        )
    }

    // ---------- 3. 콜 목록에서 콜을 눌렀을 때 뜨는 수락 팝업 (콜마너 등) ----------
    private val UI_WORDS = setOf("닫기", "수락", "거절", "취소", "확인", "예약콜", "일반설정", "거리", "요금", "시간", "출발지", "도착지", "넘기기", "실제", "수익")
    private val FARE_PAY = Regex("""^(?:현금|카드|후불|선불|복합)(\d{1,3}(?:\.\d)?)$""")
    // 콜마너 "현금45K(+3K)": 뒤의 (+3K)는 추가금 (금액 밑에 따로 표시)
    private val FARE_K = Regex("""^(?:[가-힣]{0,3})\d+(?:\.\d+)?K(?:\(\+\d+(?:\.\d+)?K\))?$""", RegexOption.IGNORE_CASE)

    /**
     * 카드 위에 잠깐 뜨는 안내 한 줄: "배차 시간 초과", "배차 실패", "[I-Driver] [패널티]오더거부 성공", "배차 취소됨".
     * 도착지 바로 밑에 뜨면 주소에 이어 붙던 것 (기사님: "수원kcar 배차 시간 초과"). 줄 전체가 안내일 때만 — 주소에 섞인 글자는 건드리지 않는다
     */
    private val NOTICE = Regex("""^(?:\[[^\]]{1,12}\])*[가-힣]{0,8}(?:시간초과|(?:배차|오더|수락|거부|거절|취소|요청)(?:에|이|가|을|를)?(?:성공|실패|완료|취소|마감|종료|불가|만료|거부|초과))(?:됨|하였음|했음|되었음)?[.!~]*$""")

    // 주소가 아닌 줄(결제·정산·메뉴 글자)에 자주 나오는 말
    private val NOT_ADDR = listOf("수익", "확정", "포인트", "정산", "잔액", "충전", "수수료", "콜받", "카드|", "현금|", "결제", "고객과",
        // 카카오T 대리 화면 메뉴 글자
        "콜대기", "콜수요", "리스트설정", "추천가", "제휴", "콜리스트", "정렬옵션", "새로고침", "콜찾기", "귀가지원", "단독배정", "선호도착", "나의예약", "이벤트", "메뉴",
        // 로지 밤 12시 넘어 뜨는 안내 ("우선배차 소속회사그룹 상생얼라이언스 / 자배 도착지 상태 프로필사진 촬영완료")
        "우선배차", "소속회사", "얼라이언스", "프로필사진", "촬영완료")
    /**
     * 카카오 '경유지 상세주소' 창: "경유지 상세주소 / 중앙동 / (서정동) 서정리역 / 초평동 / 오산시 가수행복로 19 / 닫기"
     * → "중앙동 (서정동) 서정리역 → 초평동 오산시 가수행복로 19". 해당 창이 아니면 null
     */
    fun parseViaDetail(texts: List<String>): String? {
        val lines = texts.map { clean(it).trim() }.filter { it.isNotEmpty() }
        val start = lines.indexOfFirst { "경유지상세주소" in norm(it) }
        if (start < 0) return null
        val body = lines.drop(start + 1).takeWhile { norm(it) != "닫기" && norm(it) != "확인" }
            .filter { it.any { ch -> ch in '가'..'힣' || ch.isDigit() } }
        if (body.isEmpty()) return null
        // '동' 이름 줄 + 자세한 주소 줄을 한 묶음으로
        val stops = ArrayList<String>()
        var i = 0
        while (i < body.size) {
            val area = body[i]
            val next = body.getOrNull(i + 1)
            if (next != null && Regex("""^[가-힣0-9]+(동|읍|면|리|가)$""").matches(area.replace(" ", "")) &&
                !Regex("""^[가-힣0-9]+(동|읍|면|리|가)$""").matches(next.replace(" ", ""))) {
                stops += "$area $next"; i += 2
            } else { stops += area; i++ }
        }
        return stops.joinToString(" → ")
    }

    /**
     * 콜 '목록' 화면인지: 결제줄('현금 | 확정')이나 거리줄('0.4km')이 여러 개면 목록.
     * 단 [넘기기] 버튼이 있으면 목록 위에 뜬 콜카드이므로 목록으로 보지 않는다.
     */
    private val HISTORY_WORDS = setOf("수입및운행내역", "운행상세정보", "운행내역", "운행기록", "수익내역", "정산내역")

    fun isListScreen(lines: List<String>): Boolean {
        if (lines.any { norm(it) == "넘기기" }) return false
        // 분할 화면: 콜마너 목록 아래에 자동으로 뜬 콜카드([닫기][수락])가 같이 읽히면 목록이 아니라 콜 (기사님: 자동으로 들어오는데 수집 안 됨)
        val acc = lines.indexOfLast { norm(it) == "수락" }
        if (acc > 0 && (maxOf(0, acc - 3) until acc).any { norm(lines[it]) == "닫기" } && lines.none { norm(it) == "정렬옵션" || norm(it) == "새로고침" }) return false
        // 카카오 '수입 및 운행내역' 같은 지난 운행 기록 화면: 콜이 아님
        if (lines.any { norm(it).let { n -> n in HISTORY_WORDS || n.startsWith("수입및운행내역") } }) return true
        if (lines.count { norm(it) == "출발지" } >= 2) return true
        // 카카오 '콜 리스트' 화면 (정렬옵션·예약콜 리스트): 콜이 한 줄뿐이어도 목록이다 — 위에 콜카드([수락])가 떠 있을 때만 콜
        // (기사님: 예약콜 리스트의 '8시간 후 / 남가좌동 / 서울 중구 쌍림동' 한 줄을 새 콜로 읽어 말풍선이 뜸)
        if (lines.any { norm(it) == "정렬옵션" || norm(it) == "예약콜리스트" } &&
            lines.none { norm(it) in setOf("수락", "단독배정수락", "단독배정확인", "콜수락", "콜수락하기") }) return true
        if (lines.any { Regex("""^\d{1,2}:\d{2}\s*~\s*\d{1,2}:\d{2}$""").matches(it.trim()) } && lines.any { norm(it) == "총수입" }) return true
        val payLines = lines.count { l -> norm(l).let { "|확정" in it || "|미확정" in it } }
        val distLines = lines.count { Regex("""^\d+(\.\d+)?\s*k?m\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.trim()) }
        return payLines >= 2 || distLines >= 2
    }

    /** 대리 앱 메뉴·결제 글자인지 (주소가 아님) */
    fun isMenuText(t: String): Boolean = notAddr(norm(t))
    /** 메뉴·결제 글자가 들었는지. '전기차충전소'·'수소충전소' 같은 장소 이름의 '충전소'는 주소 (기사님: 출발지가 '영통동'만 찍힘) */
    private fun notAddr(n: String): Boolean = n.replace("충전소", "").let { m -> NOT_ADDR.any { it in m } }

    private val MONEY = Regex("""\d{1,3}(,\d{3})+""")

    /** I-Driver "(1,478M)" 처럼 주소 안에 적힌 거리 */
    private val DIST_TAG = Regex("""\(\s*[\d,.]+\s*(?:M|KM|m|km|Km)\s*\)""")

    /**
     * 주소 바로 다음 줄의 짧은 가게·건물 이름 ("경기 안양 만안구 안양동" 다음 "에버덴").
     * 세 글자뿐이라 주소처럼 안 보여 빠지던 것 (기사님: 도착지 안 나옴)
     */
    /** "인계동", "봉담읍" 같은 동네 이름 한 줄 */
    private fun isDongName(l: String): Boolean = Regex("""^[가-힣]{1,5}\d?(동|읍|면|리|가)$""").matches(l.trim())

    private fun isShortPlace(l: String): Boolean {
        val t = l.trim()
        if (!Regex("""^[가-힣A-Za-z0-9&·]{2,8}$""").matches(t) || t.count { it in '가'..'힣' } < 2) return false
        val n = norm(t)
        if (n in UI_WORDS || notAddr(n) || n in KAKAO_SKIP.map(::norm)) return false
        if (Regex("""(분|초|운행|운행중|완료|취소|확인|수락|거절|대기|시간)$""").containsMatchIn(t)) return false
        return true
    }

    private fun isAddrLike(l: String): Boolean {
        val t = l.replace(DIST_TAG, "").trim()
        // 카카오 카드의 '향남읍 117m', '향남읍 559m' (내 위치에서 거리) — 주소가 아님
        if (Regex("""^[가-힣]{1,8}\s*\d+(\.\d+)?\s*(m|km)$""", RegexOption.IGNORE_CASE).matches(t)) return false
        if (norm(t) in UI_WORDS || NOTICE.matches(norm(t))) return false
        if (FARE_K.matches(norm(t))) return false
        if ('|' in t || MONEY.containsMatchIn(t)) return false
        // 지도 위 표지판: "약 40분 운행", "도보 10.2km(약203분)"
        if (Regex("""^(약\s*)?\d+(\.\d+)?\s*(분|km|m|시간)(\s*운행)?\s*$""").matches(t) || t.startsWith("도보")) return false
        if (notAddr(norm(t))) return false
        // 고객 요청 문장 ("5시리즈 또는 BMW 경험 기사님들만 운행 가능합니다") — 주소가 아님
        // 단, "송강동)비흡연기사님)대전.송강동 176-9" 처럼 번지 주소가 같이 있으면 주소 (기사님: 로지 퀵서치 말풍선 안 뜸)
        val hasNumAddr = Regex("""[가-힣](동|리|가|로|길|읍|면)\s*\d""").containsMatchIn(t)
        if (("기사님" in t && !hasNumAddr) || Regex("""(니다|세요|해요|주요|바람)[.!~\s]*$""").containsMatchIn(t)) return false
        return t.count { it in '가'..'힣' } >= 3 && t.length >= 4
    }

    /** 카카오 '운행 상세 정보' 화면 (운행이 끝난 뒤 보는 화면): 출발지·도착지·운행수입·법인 여부 */
    data class RideDetail(val origin: String, val dest: String, val fare: Int, val corp: Boolean)

    fun parseRideDetail(texts: List<String>): RideDetail? {
        val ls = texts.map { it.trim() }.filter { it.isNotEmpty() }
        val n = ls.map(::norm)
        if (n.none { it == "운행상세정보" } || n.none { it == "운행번호" }) return null
        fun after(label: String) = n.indexOf(label).takeIf { it >= 0 }?.let { ls.getOrNull(it + 1) }.orEmpty()
        val fare = after("운행수입").let { a -> MONEY.find(a)?.value?.let(::won) ?: 0 }
        return RideDetail(after("출발지"), after("도착지"), fare, n.any { it == "법인" })
    }

    /** "★24시대리", "☆행복대리운전" 같은 배차 회사 표시 */
    fun isCompanyTag(l: String): Boolean {
        val t = l.trim()
        return t.startsWith("★") || t.startsWith("☆") || Regex("""^[가-힣A-Za-z0-9]{1,8}대리(운전)?$""").matches(t)
    }

    private fun parseOffer(lines: List<String>, source: String): CallInfo? {
        val accept = lines.indexOfLast { norm(it) == "수락" }
        if (accept < 0) return null
        val close = lines.subList(0, accept).indexOfLast { norm(it) == "닫기" }
        val end = if (close >= 0 && accept - close <= 3) close else accept
        val addr = ArrayList<String>()
        var fare = ""
        var i = end - 1
        while (i >= 0 && i >= end - 8) {
            val l = lines[i].trim()
            // 콜마너 카드 아래 "★24시대리" 는 배차한 회사 이름 — 주소가 아님 (기사님: 도착지가 '24시대리'로 잡혀 위치가 속초)
            if (isCompanyTag(l)) { i--; continue }
            if (addr.size < 2 && isAddrLike(l)) addr.add(0, l)
            else if (addr.size == 2 && fare.isEmpty() && FARE_K.matches(norm(l))) { fare = l; break }
            // 콜마너 팝업 "현금130" — K 없이 천 원 단위 (130 = 130,000원)
            else if (addr.size == 2 && fare.isEmpty() && FARE_PAY.matches(norm(l))) {
                fare = "%,d".format((FARE_PAY.find(norm(l))!!.groupValues[1].toDouble() * 1000).toInt()); break
            }
            i--
        }
        if (addr.size < 2) return null
        return CallInfo(
            source.ifEmpty { "콜 수락 화면" }, addr[0], addr[1],
            candidates(addr[0]), candidates(addr[1]), fare,
        )
    }

    // ---------- 카카오T 대리 단독배정 카드 ----------
    // "…신동 / 아이오라여성의원 / ⌄ / ♥ 경기 용인시 기흥구 서천동로91번길 8-11 / 약 11분 운행 / 카드|확정 / 실제수익 16,800"
    private val DRIVE_MIN_ANY = Regex("""약\s*\d+\s*분\s*운행""")
    private val DRIVE_MIN = Regex("""^약\s*\d+\s*분\s*운행$""")

    private fun parseKakaoCard(lines: List<String>, source: String): CallInfo? {
        if (lines.none { "실제수익" in norm(it) }) return null
        val endWords = listOf("추천가", "콜받도착", "제휴", "카드|", "현금|", "실제수익")
        // 주소가 처음 나온 뒤에 오는 '약 N분 운행'·태그·결제 줄을 카드 주소의 끝으로 본다 (맨 위 '제휴' 표시는 무시)
        val a0 = lines.indexOfFirst { isAddrLike(it) }
        if (a0 < 0) return null
        // 카드에만 있는 '약 N분 운행'이 있으면 그 줄이 기준 (뒤에 깔린 목록 글자와 섞이지 않게)
        val driveIdx = (a0 until lines.size).firstOrNull { DRIVE_MIN.matches(lines[it].trim()) }
        val k = driveIdx ?: (a0 until lines.size).firstOrNull { i -> lines[i].let { l -> endWords.any { it in norm(l) } } } ?: return null
        if (k < 1) return null
        val body = ArrayList<String>()
        var i = k - 1
        while (i >= 0 && body.size < 5) {
            val l = lines[i].trim()
            val shortArea = l.length in 2..8 && Regex("""[가-힣]+(동|읍|면|리|구)$""").matches(l.replace(" ", ""))
            if (isAddrLike(l) || shortArea) body.add(0, l)
            // 맨 끝의 짧은 가게 이름("에버덴")은 바로 위 줄이 주소면 넣는다
            // "인계동 / 코지" 처럼 동 이름 바로 다음의 짧은 가게 이름도 (기사님: 출발지가 '인계동'만 나옴)
            else if (isShortPlace(l) && i > 0 && lines[i - 1].trim().let { p -> isAddrLike(p) || isDongName(p) }) body.add(0, l)
            else if (l.any { it in '가'..'힣' }) break   // 주소 아닌 글자(버튼 등)를 만나면 멈춤
            i--
        }
        val via = body.filter { "경유" in it }.joinToString(" ") { it.replace(Regex("""\s*경유\s*$"""), "").trim() }
        body.removeAll { "경유" in it }
        if (body.size < 2) return null
        // 도착지는 '경기 …', '서울 …' 처럼 시·도로 시작
        var split = (1 until body.size).firstOrNull { body[it].split(" ").first() in PROVINCES } ?: (body.size / 2)
        if (split <= 0 || split >= body.size) split = body.size / 2
        val origin = body.subList(0, split).joinToString(" ")
        val dest = body.subList(split, body.size).joinToString(" ")
        val fareLine = lines.drop(k).firstOrNull { "실제수익" in norm(it) && MONEY.containsMatchIn(it) }
            ?: lines.drop(k).firstOrNull { MONEY.containsMatchIn(it) && !it.contains('|') }
            ?: lines.drop(k).firstOrNull { MONEY.containsMatchIn(it) }
        val fare = fareLine?.let { MONEY.find(it)?.value }.orEmpty()
        return CallInfo(source.ifEmpty { "카카오T 대리" }, origin, dest, candidates(origin), candidates(dest), fare, via = via)
    }

    // ---------- 4. 문자/카톡에서 붙여넣은 글 ----------
    private fun parseFreeText(text: String, source: String): CallInfo? {
        fun grab(vararg keys: String): String? {
            for (k in keys) {
                val m = Regex("""$k\s*[:：)\]]\s*([^\n]+)""").find(text) ?: continue
                val v = m.groupValues[1].trim()
                if (v.isNotEmpty() && !PHONE.matchesAt(v, 0)) return v
            }
            return null
        }
        var origin = grab("출발주소", "출발지", "출발")
        var dest = grab("도착주소", "도착지", "도착")
        if (origin == null && dest == null) {
            // "A → B" 또는 "A > B" 한 줄 형식
            val arrow = Regex("""(.+?)\s*(?:→|->|=>|▶)\s*(.+)""").find(text) ?: return null
            origin = arrow.groupValues[1]; dest = arrow.groupValues[2]
        }
        return CallInfo(
            source.ifEmpty { "붙여넣기" }, origin.orEmpty(), dest.orEmpty(),
            origin?.let(::candidates).orEmpty(), dest?.let(::candidates).orEmpty(),
            phones = extractPhones(text), notes = text.take(500),
        )
    }

    /** 콜 상세에 보여줄 메모·적요 원문: notes 의 "[메모] …", "[적요] …" 부분만 (다음 [탁송]·[예약] 표시 전까지) */
    fun memoText(notes: String): String {
        val out = ArrayList<String>()
        var on = false
        for (l in notes.lines()) {
            val t = l.trim()
            when {
                t.startsWith("[메모]") || t.startsWith("[적요]") -> { on = true; out += t }
                t.startsWith("[탁송]") || t.startsWith("[예약]") -> on = false
                on && t.isNotEmpty() -> out += t
            }
        }
        return out.joinToString("\n").trim()
    }

    private fun extractPhones(text: String): List<Pair<String, String>> =
        PHONE.findAll(text).map { m ->
            val before = text.substring(0, m.range.first).takeLast(8)
            val label = Regex("""([가-힣]+)\s*[:：]?\s*$""").find(before)?.groupValues?.get(1) ?: "전화"
            label to m.value
        }.toList()

    // ---------- 주소 정리: 지도 검색에 쓸 후보를 좋은 순서대로 ----------
    fun candidates(raw0: String): List<String> {
        // "부안군번영로57-1", "안성시죽산면칠장로37" 처럼 붙어 있는 시·군·구·읍·면을 띄운다
        // "[예약 30일 10:00]", "[교통비포함]" 처럼 괄호로 닫힌 안내는 주소가 아니므로 통째로 뺀다
        // 콜마너 "(평택시)지산동(1135{송탄공원로(146(아주아파트})": 동·로 이름 바로 뒤 '(' + 번지는 괄호가 아니라 띄어쓰기
        val raw = (reservation(raw0)?.first ?: raw0).replace(Regex("""(?<=[가-힣])\s*\((?=\d)"""), " ").replace(DIST_TAG, "").replace(Regex("""\[[^\[\]]*]"""), " ").replace(GLUED_REGION) { m ->
            val t = m.groupValues[1]
            // "충북 청주시 성화동)청주구룡산로24" — '청주구'가 아니라 '청주' + '구룡산로' ('시'를 뺀 도시 이름이 도로명 앞에 붙음)
            if (t.endsWith("구") && t.length >= 3 && (t.dropLast(1) + "시") in raw0) t.dropLast(1) + "시 구" else "$t "
        }
        val s = preclean(raw)
        if (s.isEmpty()) return emptyList()
        // "경기 수원 영통구 영통동 경기 수원시 영통구 매영로 366" 처럼 시·도가 두 번 나오면 뒤쪽(더 자세한) 주소를 먼저
        run {
            val toks = s.split(" ")
            val last = toks.indices.lastOrNull { it > 0 && toks[it] in PROVINCES }
            if (last != null && toks.subList(0, last).any { it in PROVINCES }) {
                val tail = toks.subList(last, toks.size).joinToString(" ")
                return (candidates(tail) + candidatesOne(s)).distinct()
            }
        }
        return candidatesOne(s)
    }

    private fun candidatesOne(s: String): List<String> {
        val out = LinkedHashSet<String>()
        val detailIdx = s.indexOf("상세")
        val parts = if (detailIdx >= 0) {
            listOf(s.substring(detailIdx).replace(Regex("""^상세\s*[:：]?\s*"""), ""), s.substring(0, detailIdx))
        } else listOf(s)

        val loose = ArrayList<String>()
        for (part0 in parts) {
            for (part in stripPrefixes(part0).split('>').map { it.trim() }.filter { it.isNotEmpty() }) {
                var region = ""
                var body = part
                // "충남 당진시 대덕동)당진시대덕1로 102-57 …" 형식
                val paren = part.indexOf(')')
                if (paren in 1 until part.length - 1 && '(' !in part.substring(0, paren)) {
                    region = part.substring(0, paren).trim()
                    body = part.substring(paren + 1).trim()
                }
                val clean = dedupeRepeat(cutJunk(body))
                val regionTokens = (region.split(" ") + clean.split(" ")).filter(::isRegionToken).distinct()

                ROAD.find(clean)?.let { m ->
                    val road = m.groupValues[1]; val num = trimZero(m.groupValues[2])
                    // "신성리아산신성리신성길32" 처럼 동네·건물 이름이 도로명 앞에 붙어 있으면 맨 끝 도로명 "신성길"만으로도
                    Regex("""(?:리|동|면|읍)([가-힣]{2,5}(?:로|길))$""").find(road)?.let { sm ->
                        out += "${regionTokens.filter { t -> !road.startsWith(t) }.joinToString(" ")} ${sm.groupValues[1]} $num".trim()
                    }
                    val pre = regionBefore(clean, m.range.first).ifEmpty { regionTokens.joinToString(" ") }
                    // "당진 밤절로 2-8" 처럼 '시'를 뺀 도시 이름이 바로 앞에 있으면 "당진시 …" 로도
                    val shortCity = clean.substring(0, m.range.first).trim().split(" ").lastOrNull()
                        ?.takeIf { pre.isEmpty() && it.length in 2..3 && it.all { ch -> ch in '가'..'힣' } && !isRegionToken(it) && !it.endsWith("동") }
                    if (shortCity != null) {
                        // "병점 기산로"(병점은 시가 아님)처럼 카드에 적힌 그대로를 먼저 — 주소 칸에도 이게 보임
                        out += "$shortCity $road $num"
                        out += "${shortCity}시 $road $num"
                    }
                    out += "$pre $road $num".trim()
                    // '당진시대덕1로' → '대덕1로' 처럼 도로명 앞에 붙은 시·군 이름 제거
                    regionTokens.firstOrNull { road.startsWith(it) && road.length > it.length + 1 }?.let {
                        out += "$pre ${road.removePrefix(it)} $num".trim()
                    }
                }
                Regex("""\(([^)]*)""").find(part)?.let { p ->
                    ROAD.find(p.groupValues[1])?.let { m ->
                        out += "${regionTokens.joinToString(" ")} ${m.groupValues[1]} ${trimZero(m.groupValues[2])}".trim()
                    }
                }
                jibun(clean)?.let { m ->
                    val pre = regionBefore(clean, m.range.first)
                    val dong = m.groupValues[1]; val num = trimZero(m.groupValues[2])
                    // "부천 삼정동 366-1" 처럼 동 이름 앞에 '시'를 뺀 도시 이름이 있으면 그걸 붙여서 먼저 (삼정동은 여러 도시에 있음)
                    val shortCity = clean.substring(0, m.range.first).trim().split(" ").lastOrNull()
                        ?.takeIf { pre.isEmpty() && it.length in 2..3 && it.all { ch -> ch in '가'..'힣' } && !isRegionToken(it) && (it == "안동" || !it.endsWith("동")) }
                    // 없으면 앞 칸 "경기 부천시 삼정동)" 의 시·군·구
                    val cityTok = regionTokens.filter { t -> Regex("""(시|군|구)$""").containsMatchIn(t) }.joinToString(" ")
                    when {
                        shortCity != null -> { out += "$shortCity $dong $num"; out += "${shortCity}시 $dong $num" }
                        pre.isEmpty() && cityTok.isNotEmpty() -> out += "$cityTok $dong $num"
                    }
                    out += "$pre $dong $num".trim()
                }
                if (clean.isNotEmpty()) {
                    val province = region.split(" ").first().takeIf { it in PROVINCES }
                    loose += when {
                        region.isNotEmpty() && clean.split(" ").none(::isRegionToken) -> "$region $clean"
                        province != null && clean.split(" ").first() !in PROVINCES -> "$province $clean"
                        else -> clean
                    }
                    // "인천 영종구 중산동)영종도하늘도시KCC": 건물 이름은 동 이름까지 붙이면 카카오가 못 찾는 일이 있다 → 동을 뺀 "인천 영종구 영종도하늘도시KCC" 도
                    if (region.isNotEmpty() && clean.split(" ").none(::isRegionToken) && ROAD.find(clean) == null && jibun(clean) == null) {
                        val noDong = region.split(" ").filterNot { Regex("""[가-힣0-9](동|읍|면|리|가)$""").containsMatchIn(it) }.joinToString(" ")
                        if (noDong.isNotEmpty() && noDong != region) loose += "$noDong $clean"
                    }
                }
                if (region.isNotEmpty()) loose += region
            }
        }
        for (l in loose) {
            out += l
            // "영통동 호텔발리 2", "…호텔발리 2층", "권선동 투다리 3호점 2": 이름 뒤 숫자가 붙으면 카카오가 못 찾는다 → 숫자를 뺀 이름도 바로 다음 후보로
            if (ROAD.find(l) == null && jibun(l) == null) generateSequence(l) { NAME_NUM.replace(it, "").takeIf { x -> x != it && x.contains(' ') } }.drop(1).take(2).forEach { out += it }
        }
        // "인계동 무더위쉼터 NH농협은행문화로지점": 카카오가 붙인 안내(무더위쉼터 등) 때문에 통째로는 못 찾는다
        // → 동네 이름 + 앞 낱말을 뺀 이름, 동네 이름 + 마지막 이름도 후보로 (뒤쪽에, 앞 후보를 못 찾았을 때만 쓰임)
        for (l in loose.toList()) {
            if (ROAD.find(l) != null || jibun(l) != null) continue
            // 끝 낱말이 숫자뿐이면("2", "2층", "1번출구") 그것만으로는 장소가 아니다 ("망포동 2"가 되면 동네 한가운데로 찍힘) → 빼고 앞 이름으로
            val toks = l.split(" ").filter { it.isNotBlank() }.let { t -> t.dropLastWhile { NUM_TAIL.matches(it) }.also { x -> if (x.size < t.size && x.size >= 2 && !isDongName(x.last()) && !isRegionToken(x.last())) out += x.joinToString(" ") } }
            // "충남 천안 서북구 쌍용동 …": 시·도 바로 뒤 '천안'(시를 뺀 도시 이름)도 동네 이름으로 본다
            val pre = toks.withIndex().takeWhile { (i, t) -> isRegionToken(t) || t in PROVINCES || isDongName(t) ||
                (i > 0 && toks[i - 1] in PROVINCES && Regex("""^[가-힣]{2,3}$""").matches(t)) }.map { it.value }
            val rest = toks.drop(pre.size)
            // 시·도만 남는 "충남 간식박스" 같은 후보는 너무 넓어 엉뚱한 도시의 비슷한 가게를 잡는다 (기사님: 천안 쌍용동 → 아산 디저트박스)
            if (pre.none { it !in PROVINCES } || rest.size < 2) continue
            // "세종시 금남면신촌리 명품한우타운 천사": 끝의 짧은 낱말은 대리 업체 이름(천사) — 빼고 가게 이름으로 먼저 (기사님: 천사는 업체 이름)
            if (Regex("""^[가-힣]{2,3}$""").matches(rest.last()) && rest[rest.size - 2].length >= 3) out += (pre + rest.dropLast(1)).joinToString(" ")
            out += (pre + rest.drop(1)).joinToString(" ")
            out += (pre + rest.last()).joinToString(" ")
        }
        return out.map { it.replace(Regex("""\s+"""), " ").trim() }.filter { it.length >= 2 }.distinct()
    }

    private val NUM_TAIL = Regex("""^\d{1,4}(?:-\d+)?(?:층|호|호실|호점|관|번|동|차|번?출구|번?게이트|주차장)?$""")
    /** 가게 이름 끝에 붙은 숫자: " 2", " 2층", " 3호점", "발리2" ("GS25"처럼 영문 뒤 숫자는 이름) */
    private val NAME_NUM = Regex("""(?:\s+|(?<=[가-힣]))\d{1,4}\s*(?:층|호|호실|호점|관|번)?$""")

    private fun preclean(raw: String): String {
        // 카카오 "…오목천동 주소확인필요 제휴 | 약 24분 운행" → "주소확인필요" 앞까지만 주소로
        val raw = Regex("""\s*주소\s*확인\s*필요[\s\S]*$""").replace(raw, "")
                // "금액: 80000원", "회사: …" 같은 줄은 주소가 아니므로 뺀다
        var s = clean(raw).lines()
            .filterNot { Regex("""^\s*(금액|요금|회사|전화|연락처)\s*[:：]""").containsMatchIn(it) }
            .joinToString(" ")
        // "(성동구)+옥수동…" → "성동구)옥수동…"  (뒤에서 '지역)본문' 형식으로 처리됨)
        s = s.replace(Regex("""^\s*\(([^)]+)\)\s*\+?\s*"""), "$1)")
        s = s.replace(Regex("""[\uFE0E\uFE0F]"""), "")   // 이모지 꾸밈 문자
        s = s.replace(Regex("""[\[\]]"""), "/")           // "톨포]인천송도유원지" → 조각으로 나눠 '톨포' 제거
        s = s.replace(Regex("""[@~$+*●★☆◎♨▶◀♥♡❤]"""), " ")
        s = s.replace(Regex("""\s*약\s*\d+\s*분\s*운행.*$"""), "")   // 카카오 "약 40분 운행"
        // "화성장안면.수정로" 처럼 점으로 이어진 부분
        s = s.replace(Regex("""(?<=[가-힣0-9])\.(?=[가-힣])"""), " ")
        s = s.replace(Regex("""(?<=[가-힣])\.(?=[0-9])"""), " ")   // "천안.3공단1로96"
        s = s.replace(Regex("""\s+"""), " ").trim()
        return Regex("""[가-힣]+""").replace(s) { m ->
            // 앞에 동네 이름이 이미 있으면 이 '동'은 아파트 이름의 일부 ("중동 신동백서해그랑블", "평촌동 꿈마을동아아파트")
            val dong = DONG_WORD.findAll(s.substring(0, m.range.first)).lastOrNull()?.value
            splitGlued(m.value, dong)
        }
    }
    private val DONG_WORD = Regex("""(?<![가-힣0-9])[가-힣]{1,4}\d?동(?![가-힣0-9])""")

    /** "화성시만세구" → "화성시 만세구", "화성장안면" → "화성 장안면", "옥수동한남하이츠" → "옥수동 한남하이츠" */
    private fun splitGlued(t: String, dong: String? = null): String {
        Regex("""^([가-힣]{1,4}[시군])([가-힣]{1,4}[구읍면])$""").find(t)?.let { return "${it.groupValues[1]} ${it.groupValues[2]}" }
        Regex("""^([가-힣]{2})([가-힣]{1,2}[읍면])$""").find(t)?.let { return "${it.groupValues[1]} ${it.groupValues[2]}" }
        // "장군면봉안리토바우안심한우마을" → "장군면 봉안리 토바우안심한우마을" (면·읍 + 리 + 가게 이름이 붙어 있음)
        Regex("""^([가-힣]{1,3}[읍면])([가-힣]{1,3}리)([가-힣A-Za-z0-9]{2,})?$""").find(t)?.let {
            return listOf(it.groupValues[1], it.groupValues[2], it.groupValues[3]).filter { g -> g.isNotEmpty() }.joinToString(" ")
        }
        Regex("""^([가-힣]{1,3}동)([가-힣A-Za-z][가-힣A-Za-z0-9]+)$""").find(t)?.let {
            if (!it.groupValues[1].endsWith("자동") && (dong == null || dong == it.groupValues[1])) return "${it.groupValues[1]} ${it.groupValues[2]}"
        }
        return t
    }

    private val JUNK_SEG = Regex("""후불|선불|톨포|톨비|현금|카드|\d+톤|^급|요금|\d+천|\d+원|기사부담|교통비|^\d+일\s*\d+시|^\d+시|^(?:낼|내일|익일|모레|오늘)\s*\d""")

    private fun stripPrefixes(s: String): String {
        // "탁송)13시출)수원도이치오토월드" → "수원도이치오토월드"
        var r = s.trim()
        while (true) {
            // "자배)(726M))완후)탁)…" 에서 거리 표시를 빼고 남은 빈 괄호 ")" 도 건너뛴다
            r = r.trimStart(')', ' ', '#')
            // "(H)#탁)수원시…" 처럼 괄호로 싼 짧은 표시도 건너뛴다 ("(강서구)화곡동" 같은 지역 이름은 남김)
            Regex("""^\(([^()]{1,6})\)""").find(r)?.takeIf { !isRegionToken(it.groupValues[1]) && !it.groupValues[1].any { ch -> ch in '가'..'힣' } }?.let { r = r.substring(it.range.last + 1); }
            r = r.trimStart(')', ' ', '#')
            val m = Regex("""^[^)\s(]{1,8}\)""").find(r) ?: break
            if (isRegionToken(m.value.dropLast(1))) break // "성동구)…" 의 지역명은 남김
            r = r.substring(m.range.last + 1).trim()
        }
        return r
    }

    private fun cutJunk(s: String): String =
        s.split('/').map { it.trim() }.let { segs ->
            // "30일9시/용인 금어로276" → 도로명·번지가 있는 조각을 먼저
            segs.firstOrNull { seg -> seg.isNotEmpty() && !JUNK_SEG.containsMatchIn(seg) && (ROAD.containsMatchIn(seg) || JIBUN.containsMatchIn(seg)) } ?:
            // 그다음엔 한글이 가장 많은 조각 ("ⓓ탁/m원주태평양매매단지 =2" → 뒤 조각; 같으면 앞 조각)
            segs.filter { seg -> seg.isNotEmpty() && seg.any { it in '가'..'힣' } && !JUNK_SEG.containsMatchIn(seg) }
                .let { ok -> ok.firstOrNull { it.count { ch -> ch in '가'..'힣' } >= 4 } ?: ok.maxByOrNull { it.count { ch -> ch in '가'..'힣' } } }
                // 앞뒤에 붙은 영문 한 글자·"=2" 같은 표시는 뗀다
                // "42ⓚ용인 처인 …"(콜마너 거리·표시 '42ⓚ' → 42k) 처럼 숫자+영문이 붙은 것도
                ?.replace(Regex("""^\d{0,4}[A-Za-z]{1,2}(?=[가-힣])"""), "")?.replace(Regex("""\s*=\s*\d+\s*$"""), "")
                ?: segs.first()
        }.split('(').first()
            .replace(Regex("""\s*\d+\s*동\s*$"""), "") // 아파트 동 번호
            .trim()

    private fun dedupeRepeat(s: String): String {
        // "경기 수원시 권선구 고색동 경기 수원시 권선구 고색동 326-5" → 뒤쪽만 남김
        val t = s.split(" ").filter { it.isNotEmpty() }
        for (i in t.indices) for (j in i + 1 until t.size) {
            if (t[i] != t[j]) continue
            val len = j - i
            if (j + len <= t.size && t.subList(i, j) == t.subList(j, j + len)) {
                return (t.subList(0, i) + t.subList(j, t.size)).joinToString(" ")
            }
        }
        return t.joinToString(" ")
    }

    private fun regionBefore(s: String, idx: Int): String {
        val toks = s.substring(0, idx).trim().split(" ").filter { it.isNotEmpty() }
        val kept = ArrayList<String>()
        for (t in toks.asReversed()) {
            val ok = isRegionToken(t) || t.endsWith("동") || t.endsWith("읍") || t.endsWith("면") ||
                // "수원 권선구", "화성 장안면" 처럼 '시'를 뺀 도시 이름
                (t.length in 2..3 && t.all { it in '가'..'힣' } &&
                    kept.firstOrNull()?.let { it.endsWith("구") || it.endsWith("군") || it.endsWith("읍") || it.endsWith("면") } == true)
            if (!ok) break
            kept.add(0, t)
        }
        // "경기 수원 영통구 영통동 경기 수원시 영통구" 처럼 시·도가 두 번 나오면 뒤쪽(정식 이름)만 쓴다
        val lastProv = kept.indexOfLast { it in PROVINCES }
        val kept2 = if (lastProv > 0) kept.subList(lastProv, kept.size) else kept
        // "경기 오산시 누읍동 경기 오산시" 처럼 겹친 지역명은 한 번만
        return kept2.filterNot { it.endsWith("동") || it.endsWith("가") || it.endsWith("리") }.distinct().joinToString(" ")
    }

    private fun isRegionToken(t: String): Boolean =
        t in PROVINCES || t.endsWith("특별시") || t.endsWith("광역시") ||
            (t.length in 2..5 && (t.endsWith("시") || t.endsWith("군") || t.endsWith("구") ||
                t.endsWith("읍") || t.endsWith("면")) && t.none { it.isDigit() })

    private fun trimZero(n: String) = n.removeSuffix("-0")
}
