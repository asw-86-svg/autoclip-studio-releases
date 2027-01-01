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
    private val days: Set<String> by lazy {
        TABLE.trim().lines().flatMap { l -> l.trim().split(" ").let { p -> p.drop(1).map { "${p[0]}-${it.take(2)}-${it.drop(2)}" } } }.toHashSet()
    }

    /** "yyyy-MM-dd" 가 공휴일인지 (일요일은 따로) */
    fun has(ctx: Context, key: String): Boolean = key in days || key in more(ctx)

    // ---------------- 임시공휴일 받아 오기 ----------------
    const val FEED = "https://calendar.google.com/calendar/ical/ko.south_korea%23holiday%40group.v.calendar.google.com/public/basic.ics"
    private const val EVERY_MS = 3 * 24 * 3600_000L   // 받았으면 사흘 뒤에 다시
    private const val RETRY_MS = 3600_000L            // 못 받았으면 1시간 뒤에 다시
    /** 날짜표와 한 해에 이보다 많이 다르면 목록 모양이 바뀐 것으로 보고 쓰지 않는다 */
    private const val MOST = 5

    private fun p(ctx: Context) = ctx.getSharedPreferences("holidays", Context.MODE_PRIVATE)
    private fun more(ctx: Context): Set<String> = p(ctx).getStringSet("more", null).orEmpty()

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
                if (got.isNotEmpty()) p(ctx).edit().putStringSet("more", new).putLong("next", now + EVERY_MS).apply()
                if (new != old) onNew()
            }
        }.start()
    }

    /** 받은 목록에서 날짜표에 없는 날만 더한다. 그 해가 온전히 들어 있는 해(1/1 과 12/25 가 있음)만 믿고, 나머지 해는 전에 받아 둔 것 그대로 */
    internal fun merge(old: Set<String>, got: Set<String>, thisYear: Int): Set<String> {
        val extra = got.filter { it !in days }.groupBy { it.take(4) }
        val years = (thisYear - 1..thisYear + 2).map { "$it" }.filter { "$it-01-01" in got && "$it-12-25" in got && extra[it].orEmpty().size <= MOST }
        return (old.filter { it.take(4) !in years } + years.flatMap { extra[it].orEmpty() }).toSet()
    }

    /** 달력 파일(ics)에서 "공휴일" 인 날만 (기념일은 뺌) → "yyyy-MM-dd" */
    internal fun parse(ics: String): Set<String> {
        val out = HashSet<String>()
        fun day(v: String) = LocalDate.of(v.take(4).toInt(), v.substring(4, 6).toInt(), v.substring(6, 8).toInt())
        // 긴 줄은 다음 줄 첫 칸을 띄워 잇는다
        for (ev in ics.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split("BEGIN:VEVENT").drop(1)) runCatching {
            val f = ev.substringBefore("END:VEVENT").lines().filter { ':' in it }.associate { it.substringBefore(':').substringBefore(';') to it.substringAfter(':').trim() }
            if (!f["DESCRIPTION"].orEmpty().startsWith("공휴일")) return@runCatching
            val a = day(f.getValue("DTSTART")); val b = f["DTEND"]?.let { day(it) } ?: a.plusDays(1)   // 끝나는 날은 들어가지 않는다
            generateSequence(a) { it.plusDays(1) }.take(10).takeWhile { it == a || it < b }.forEach { out += it.toString() }
        }
        return out
    }

    private fun download(): String {
        val con = URL(FEED).openConnection() as HttpURLConnection
        con.connectTimeout = 8000; con.readTimeout = 8000
        con.setRequestProperty("User-Agent", "DaeriNavi")
        return try { con.inputStream.bufferedReader().use { it.readText() } } finally { con.disconnect() }
    }

    private const val TABLE = """
        2020 0101 0124 0125 0126 0127 0301 0415 0430 0505 0606 0815 0817 0930 1001 1002 1003 1009 1225
        2021 0101 0211 0212 0213 0301 0505 0519 0606 0815 0816 0920 0921 0922 1003 1004 1009 1011 1225
        2022 0101 0131 0201 0202 0301 0309 0505 0508 0601 0606 0815 0909 0910 0911 0912 1003 1009 1010 1225
        2023 0101 0121 0122 0123 0124 0301 0505 0527 0529 0606 0815 0928 0929 0930 1002 1003 1009 1225
        2024 0101 0209 0210 0211 0212 0301 0410 0505 0506 0515 0606 0815 0916 0917 0918 1001 1003 1009 1225
        2025 0101 0127 0128 0129 0130 0301 0303 0505 0506 0603 0606 0815 1003 1005 1006 1007 1008 1009 1225
        2026 0101 0216 0217 0218 0301 0302 0501 0505 0524 0525 0603 0606 0717 0815 0817 0924 0925 0926 1003 1005 1009 1225
        2027 0101 0206 0207 0208 0209 0301 0501 0503 0505 0513 0606 0717 0719 0815 0816 0914 0915 0916 1003 1004 1009 1011 1225 1227
        2028 0101 0126 0127 0128 0301 0412 0501 0502 0505 0606 0717 0815 1002 1003 1004 1005 1009 1225
        2029 0101 0212 0213 0214 0301 0501 0505 0507 0520 0521 0606 0717 0815 0921 0922 0923 0924 1003 1009 1225
        2030 0101 0202 0203 0204 0205 0301 0327 0501 0505 0506 0509 0606 0612 0717 0815 0911 0912 0913 1003 1009 1225
        2031 0101 0122 0123 0124 0301 0303 0501 0505 0528 0606 0717 0815 0930 1001 1002 1003 1009 1225
        2032 0101 0210 0211 0212 0301 0501 0503 0505 0516 0517 0606 0717 0719 0815 0816 0918 0919 0920 0921 1003 1004 1009 1011 1225 1227
        2033 0101 0130 0131 0201 0202 0301 0501 0502 0505 0506 0606 0717 0718 0815 0907 0908 0909 1003 1009 1010 1225 1226
        2034 0101 0218 0219 0220 0221 0301 0501 0505 0525 0606 0717 0815 0926 0927 0928 1003 1009 1225
        2035 0101 0207 0208 0209 0301 0501 0505 0507 0515 0606 0717 0815 0915 0916 0917 0918 1003 1009 1225
        2036 0101 0127 0128 0129 0130 0301 0303 0501 0503 0505 0506 0606 0717 0815 1003 1004 1005 1006 1007 1009 1225
        2037 0101 0214 0215 0216 0217 0301 0302 0501 0505 0522 0606 0717 0815 0817 0923 0924 0925 1003 1005 1009 1225
        2038 0101 0203 0204 0205 0301 0501 0503 0505 0511 0606 0717 0719 0815 0816 0912 0913 0914 0915 1003 1004 1009 1011 1225 1227
        2039 0101 0123 0124 0125 0126 0301 0430 0501 0502 0503 0505 0606 0717 0718 0815 1001 1002 1003 1004 1005 1009 1010 1225 1226
        2040 0101 0211 0212 0213 0214 0301 0501 0505 0507 0518 0606 0717 0815 0920 0921 0922 1003 1009 1225
        2041 0101 0131 0201 0202 0301 0501 0505 0506 0507 0606 0717 0815 0909 0910 0911 1003 1009 1225
        2042 0101 0121 0122 0123 0301 0303 0501 0505 0526 0606 0717 0815 0927 0928 0929 0930 1003 1009 1225
        2043 0101 0209 0210 0211 0301 0302 0501 0505 0516 0518 0606 0717 0815 0817 0916 0917 0918 1003 1005 1009 1225
        2044 0101 0129 0130 0131 0201 0301 0501 0502 0505 0506 0606 0717 0718 0815 1003 1004 1005 1006 1009 1010 1225 1226
        2045 0101 0216 0217 0218 0301 0501 0505 0524 0606 0717 0815 0924 0925 0926 0927 1003 1009 1225
        2046 0101 0205 0206 0207 0301 0501 0505 0507 0513 0514 0606 0717 0815 0914 0915 0916 0917 1003 1009 1225
        2047 0101 0125 0126 0127 0128 0301 0501 0502 0505 0506 0606 0717 0815 1003 1004 1005 1007 1009 1225
        2048 0101 0213 0214 0215 0301 0302 0501 0505 0520 0606 0717 0815 0817 0921 0922 0923 1003 1005 1009 1225
        2049 0101 0201 0202 0203 0301 0501 0503 0505 0509 0510 0606 0717 0719 0815 0816 0910 0911 0912 0913 1003 1004 1009 1011 1225 1227
        2050 0101 0122 0123 0124 0125 0301 0501 0502 0505 0528 0530 0606 0717 0718 0815 0929 0930 1001 1003 1009 1010 1225 1226
    """
}
