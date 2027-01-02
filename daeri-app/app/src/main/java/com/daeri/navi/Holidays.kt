package com.daeri.navi

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * 달력에서 빨갛게 보일 공휴일 (기사님: "날짜에 공휴일은 빨간표시 안하는거야?").
 * 설날·추석·부처님오신날은 음력이라 해마다 달라서 날짜표로 둔다 (한국천문연구원 음력 기준, 대체공휴일 포함).
 * 노동절(5/1)·제헌절(7/17)은 2026년부터 공휴일. 선거일은 2030년까지 들어 있다.
 * 나중에 정해지는 임시공휴일은 구글의 공개 "대한민국의 휴일" 달력에서 받아 와 더한다 (기사님: "자동으로 나오게 만들어줘").
 * 받아 오기만 하고 보내는 것은 없다. 인터넷이 안 되면 날짜표와 전에 받아 둔 것으로 보인다.
 */
internal object Holidays {
    /** 날짜표의 글자 → 이름. 뒤에 "연" = 연휴, "대" = 대체공휴일, 다른 글자 = 겹친 날 (예: "0505어부" 어린이날·부처님오신날) */
    private val NAMES = mapOf('신' to "신정", '설' to "설날", '삼' to "삼일절", '노' to "노동절", '어' to "어린이날", '부' to "부처님오신날", '현' to "현충일", '제' to "제헌절", '광' to "광복절",
        '추' to "추석", '개' to "개천절", '한' to "한글날", '성' to "성탄절", '총' to "총선", '통' to "대선", '지' to "지방선거", '임' to "임시공휴일")

    private val days: Map<String, String> by lazy {
        TABLE.trim().lines().flatMap { l -> l.trim().split(" ").let { p -> p.drop(1).map { "${p[0]}-${it.take(2)}-${it.substring(2, 4)}" to nameOf(it.drop(4)) } } }.toMap()
    }
    private fun nameOf(c: String) = NAMES.getValue(c[0]) + c.drop(1).map { when (it) { '연' -> " 연휴"; '대' -> " 대체공휴일"; else -> "·" + NAMES.getValue(it) } }.joinToString("")

    /** "yyyy-MM-dd" 가 무슨 공휴일인지 (기사님: "설날인지 추석인지 뭔지 모르잖아"). 공휴일이 아니면 null (일요일은 따로) */
    fun name(ctx: Context, key: String): String? = days[key] ?: more(ctx)[key]

    /** 달력 칸·목록처럼 좁은 곳에 넣을 짧은 이름 */
    fun short(ctx: Context, key: String): String? = name(ctx, key)?.let { n ->
        if (n.endsWith("대체공휴일")) "대체공휴일" else n.substringBefore('·').takeIf { it.length <= 7 } ?: "임시공휴일"
    }

    /** 날짜 옆 좁은 자리에 글씨를 줄이지 않고 들어가게 두 줄로: "대체/공휴일", "부처님/오신날", "설날/연휴", "어린이/날" */
    fun twoLines(n: String): String {
        if (' ' in n) return n.replaceFirst(' ', '\n')
        val at = listOf("공휴일", "오신날", "선거").map { n.lastIndexOf(it) }.firstOrNull { it > 0 } ?: if (n.length < 4) 0 else if (n.endsWith("날")) n.length - 1 else n.length / 2
        return if (at > 0) n.take(at) + "\n" + n.drop(at) else n
    }

    // ---------------- 임시공휴일 받아 오기 ----------------
    const val FEED = "https://calendar.google.com/calendar/ical/ko.south_korea%23holiday%40group.v.calendar.google.com/public/basic.ics"
    private const val EVERY_MS = 3 * 24 * 3600_000L   // 받았으면 사흘 뒤에 다시
    private const val RETRY_MS = 3600_000L            // 못 받았으면 1시간 뒤에 다시
    /** 날짜표와 한 해에 이보다 많이 다르면 목록 모양이 바뀐 것으로 보고 쓰지 않는다 */
    private const val MOST = 5

    private fun p(ctx: Context) = ctx.getSharedPreferences("holidays", Context.MODE_PRIVATE)
    /** 받아 둔 날 → 이름 ("2027-02-05 임시공휴일" 모양으로 저장) */
    private fun more(ctx: Context): Map<String, String> = p(ctx).getStringSet("more", null).orEmpty().associate { it.take(10) to it.drop(11).ifBlank { "임시공휴일" } }

    /** 시험용: 실제 인터넷 대신 답하는 것 (실제 앱에선 늘 null) */
    @Volatile internal var fake: ((String) -> String)? = null

    /** 때가 됐으면 뒤에서 새로 받아 온다. 공휴일이 달라졌을 때만 onNew (뒤 스레드에서 부름) */
    fun refresh(ctx: Context, onNew: () -> Unit) {
        val now = System.currentTimeMillis()
        if (p(ctx).getLong("next", 0L) - now in 1..EVERY_MS) return
        p(ctx).edit().putLong("next", now + RETRY_MS).apply()
        Thread {
            runCatching {
                val got = parse(fake?.invoke(FEED) ?: download())
                val old = more(ctx)
                val new = merge(old, got, LocalDate.now().year)
                if (got.isNotEmpty()) p(ctx).edit().putStringSet("more", new.map { "${it.key} ${it.value}" }.toSet()).putLong("next", now + EVERY_MS).apply()
                if (new != old) onNew()
            }
        }.start()
    }

    /** 받은 목록에서 날짜표에 없는 날만 더한다. 그 해가 온전히 들어 있는 해(1/1 과 12/25 가 있음)만 믿고, 나머지 해는 전에 받아 둔 것 그대로 */
    internal fun merge(old: Map<String, String>, got: Map<String, String>, thisYear: Int): Map<String, String> {
        val extra = got.filterKeys { it !in days }
        fun count(y: String) = extra.keys.count { it.startsWith(y) }
        val years = (thisYear - 1..thisYear + 2).map { "$it" }.filter { "$it-01-01" in got && "$it-12-25" in got && count(it) <= MOST }
        return old.filterKeys { it.take(4) !in years } + extra.filterKeys { it.take(4) in years }
    }

    /** 달력 파일(ics)에서 "공휴일" 인 날만 (기념일은 뺌) → "yyyy-MM-dd" 와 이름 */
    internal fun parse(ics: String): Map<String, String> {
        val out = HashMap<String, String>()
        fun day(v: String) = LocalDate.of(v.take(4).toInt(), v.substring(4, 6).toInt(), v.substring(6, 8).toInt())
        // 긴 줄은 다음 줄 첫 칸을 띄워 잇는다
        for (ev in ics.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split("BEGIN:VEVENT").drop(1)) runCatching {
            val f = ev.substringBefore("END:VEVENT").lines().filter { ':' in it }.associate { it.substringBefore(':').substringBefore(';') to it.substringAfter(':').trim() }
            if (!f["DESCRIPTION"].orEmpty().startsWith("공휴일")) return@runCatching
            val a = day(f.getValue("DTSTART")); val b = f["DTEND"]?.let { day(it) } ?: a.plusDays(1)   // 끝나는 날은 들어가지 않는다
            val n = f["SUMMARY"].orEmpty().replace("\\,", ",").trim().let { if ("쉬는 날" in it || "대체" in it) "대체공휴일" else it.ifBlank { "임시공휴일" } }
            generateSequence(a) { it.plusDays(1) }.take(10).takeWhile { it == a || it < b }.forEach { out.putIfAbsent(it.toString(), n) }
        }
        return out
    }

    internal fun download(): String {
        val con = URL(FEED).openConnection() as HttpURLConnection
        con.connectTimeout = 8000; con.readTimeout = 8000
        con.setRequestProperty("User-Agent", "DaeriNavi")
        return try { con.inputStream.bufferedReader().use { it.readText() } } finally { con.disconnect() }
    }

    private const val TABLE = """
        2020 0101신 0124설연 0125설 0126설연 0127설대 0301삼 0415총 0430부 0505어 0606현 0815광 0817임 0930추연 1001추 1002추연 1003개 1009한 1225성
        2021 0101신 0211설연 0212설 0213설연 0301삼 0505어 0519부 0606현 0815광 0816광대 0920추연 0921추 0922추연 1003개 1004개대 1009한 1011한대 1225성
        2022 0101신 0131설연 0201설 0202설연 0301삼 0309통 0505어 0508부 0601지 0606현 0815광 0909추연 0910추 0911추연 0912추대 1003개 1009한 1010한대 1225성
        2023 0101신 0121설연 0122설 0123설연 0124설대 0301삼 0505어 0527부 0529부대 0606현 0815광 0928추연 0929추 0930추연 1002임 1003개 1009한 1225성
        2024 0101신 0209설연 0210설 0211설연 0212설대 0301삼 0410총 0505어 0506어대 0515부 0606현 0815광 0916추연 0917추 0918추연 1001임 1003개 1009한 1225성
        2025 0101신 0127임 0128설연 0129설 0130설연 0301삼 0303삼대 0505어부 0506어대 0603통 0606현 0815광 1003개 1005추연 1006추 1007추연 1008추대 1009한 1225성
        2026 0101신 0216설연 0217설 0218설연 0301삼 0302삼대 0501노 0505어 0524부 0525부대 0603지 0606현 0717제 0815광 0817광대 0924추연 0925추 0926추연 1003개 1005개대 1009한 1225성
        2027 0101신 0206설연 0207설 0208설연 0209설대 0301삼 0501노 0503노대 0505어 0513부 0606현 0717제 0719제대 0815광 0816광대 0914추연 0915추 0916추연 1003개 1004개대 1009한 1011한대 1225성 1227성대
        2028 0101신 0126설연 0127설 0128설연 0301삼 0412총 0501노 0502부 0505어 0606현 0717제 0815광 1002추연 1003추개 1004추연 1005추대 1009한 1225성
        2029 0101신 0212설연 0213설 0214설연 0301삼 0501노 0505어 0507어대 0520부 0521부대 0606현 0717제 0815광 0921추연 0922추 0923추연 0924추대 1003개 1009한 1225성
        2030 0101신 0202설연 0203설 0204설연 0205설대 0301삼 0327통 0501노 0505어 0506어대 0509부 0606현 0612지 0717제 0815광 0911추연 0912추 0913추연 1003개 1009한 1225성
        2031 0101신 0122설연 0123설 0124설연 0301삼 0303삼대 0501노 0505어 0528부 0606현 0717제 0815광 0930추연 1001추 1002추연 1003개 1009한 1225성
        2032 0101신 0210설연 0211설 0212설연 0301삼 0501노 0503노대 0505어 0516부 0517부대 0606현 0717제 0719제대 0815광 0816광대 0918추연 0919추 0920추연 0921추대 1003개 1004개대 1009한 1011한대 1225성 1227성대
        2033 0101신 0130설연 0131설 0201설연 0202설대 0301삼 0501노 0502노대 0505어 0506부 0606현 0717제 0718제대 0815광 0907추연 0908추 0909추연 1003개 1009한 1010한대 1225성 1226성대
        2034 0101신 0218설연 0219설 0220설연 0221설대 0301삼 0501노 0505어 0525부 0606현 0717제 0815광 0926추연 0927추 0928추연 1003개 1009한 1225성
        2035 0101신 0207설연 0208설 0209설연 0301삼 0501노 0505어 0507어대 0515부 0606현 0717제 0815광 0915추연 0916추 0917추연 0918추대 1003개 1009한 1225성
        2036 0101신 0127설연 0128설 0129설연 0130설대 0301삼 0303삼대 0501노 0503부 0505어 0506부대 0606현 0717제 0815광 1003추연개 1004추 1005추연 1006추대 1007추대 1009한 1225성
        2037 0101신 0214설연 0215설 0216설연 0217설대 0301삼 0302삼대 0501노 0505어 0522부 0606현 0717제 0815광 0817광대 0923추연 0924추 0925추연 1003개 1005개대 1009한 1225성
        2038 0101신 0203설연 0204설 0205설연 0301삼 0501노 0503노대 0505어 0511부 0606현 0717제 0719제대 0815광 0816광대 0912추연 0913추 0914추연 0915추대 1003개 1004개대 1009한 1011한대 1225성 1227성대
        2039 0101신 0123설연 0124설 0125설연 0126설대 0301삼 0430부 0501노 0502부대 0503노대 0505어 0606현 0717제 0718제대 0815광 1001추연 1002추 1003추연개 1004추대 1005추대 1009한 1010한대 1225성 1226성대
        2040 0101신 0211설연 0212설 0213설연 0214설대 0301삼 0501노 0505어 0507어대 0518부 0606현 0717제 0815광 0920추연 0921추 0922추연 1003개 1009한 1225성
        2041 0101신 0131설연 0201설 0202설연 0301삼 0501노 0505어 0506어대 0507부 0606현 0717제 0815광 0909추연 0910추 0911추연 1003개 1009한 1225성
        2042 0101신 0121설연 0122설 0123설연 0301삼 0303삼대 0501노 0505어 0526부 0606현 0717제 0815광 0927추연 0928추 0929추연 0930추대 1003개 1009한 1225성
        2043 0101신 0209설연 0210설 0211설연 0301삼 0302삼대 0501노 0505어 0516부 0518부대 0606현 0717제 0815광 0817광대 0916추연 0917추 0918추연 1003개 1005개대 1009한 1225성
        2044 0101신 0129설연 0130설 0131설연 0201설대 0301삼 0501노 0502노대 0505어부 0506어대 0606현 0717제 0718제대 0815광 1003개 1004추연 1005추 1006추연 1009한 1010한대 1225성 1226성대
        2045 0101신 0216설연 0217설 0218설연 0301삼 0501노 0505어 0524부 0606현 0717제 0815광 0924추연 0925추 0926추연 0927추대 1003개 1009한 1225성
        2046 0101신 0205설연 0206설 0207설연 0301삼 0501노 0505어 0507어대 0513부 0514부대 0606현 0717제 0815광 0914추연 0915추 0916추연 0917추대 1003개 1009한 1225성
        2047 0101신 0125설연 0126설 0127설연 0128설대 0301삼 0501노 0502부 0505어 0506어대 0606현 0717제 0815광 1003추연개 1004추 1005추연 1007추대 1009한 1225성
        2048 0101신 0213설연 0214설 0215설연 0301삼 0302삼대 0501노 0505어 0520부 0606현 0717제 0815광 0817광대 0921추연 0922추 0923추연 1003개 1005개대 1009한 1225성
        2049 0101신 0201설연 0202설 0203설연 0301삼 0501노 0503노대 0505어 0509부 0510부대 0606현 0717제 0719제대 0815광 0816광대 0910추연 0911추 0912추연 0913추대 1003개 1004개대 1009한 1011한대 1225성 1227성대
        2050 0101신 0122설연 0123설 0124설연 0125설대 0301삼 0501노 0502노대 0505어 0528부 0530부대 0606현 0717제 0718제대 0815광 0929추연 0930추 1001추연 1003개 1009한 1010한대 1225성 1226성대
    """
}
