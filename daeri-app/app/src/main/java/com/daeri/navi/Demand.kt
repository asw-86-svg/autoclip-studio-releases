package com.daeri.navi

import android.content.Context
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

/**
 * 콜 수요지도: 쌓아 둔 콜 포인트(CallPoints)를 동네별로 세어 S/A/B/C 등급을 매긴다.
 * (기사님: "쌓이면 어디에서 콜이 많이 나오는지 모이니까 등급 매겨서 콜 포인트 지정하려고", "탁송과 대리도 나눠야 돼" → 둘은 절대 섞지 않는다)
 */
object Demand {
    /** 시간대: 시작 시각(포함) ~ 끝 시각(미포함), 자정을 넘길 수 있음 */
    enum class Slot(val label: String, val from: Int, val to: Int) {
        ALL("하루 전체", 0, 24), DAY("낮 06~18시", 6, 18), EVE("저녁 18~22시", 18, 22), NIGHT("밤 22~02시", 22, 2), DAWN("새벽 02~06시", 2, 6);
        fun has(h: Int) = this == ALL || if (from < to) h in from until to else h >= from || h < to
    }
    /** 요일 (자정 넘긴 새벽은 전날로 — 하루가 바뀌는 시각 기준) */
    enum class Week(val label: String, val days: Set<Int>) {
        ALL("모든 요일", emptySet()), MON_THU("월~목", setOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY)),
        FRI("금요일", setOf(Calendar.FRIDAY)), SAT("토요일", setOf(Calendar.SATURDAY)), SUN("일요일", setOf(Calendar.SUNDAY));
    }

    /** @param grade 'S','A','B','C' 또는 자료가 모자라면 null  @param perHour 기다리기 좋은 자리: 콜이 뜬 시간 한 시간에 몇 콜 */
    data class Area(val name: String, val lat: Double, val lng: Double, val n: Int, val avg: Int, val perHour: Double, val peak: String, val grade: Char?, val fit: Boolean = false) {
        /** "수원시 영통구 영통동" → "영통동" */
        val short: String get() = name.trim().split(" ").last()
        /** 둘째 줄: "평균 2.4만원 · 주로 22~24시" */
        val sub: String get() = listOfNotNull(if (avg >= 10000) "평균 %.1f만원".format(avg / 10000.0) else if (avg > 0) "평균 %,d원".format(avg) else null, peak.takeIf { it.isNotEmpty() }?.let { "주로 $it" }).joinToString(" · ")
        val city: String get() = name.trim().split(" ").dropLast(1).joinToString(" ")
    }
    /** @param graded 등급 순서대로  @param few 콜이 모자라 등급을 안 매긴 동네  @param noPlace 동네를 몰라 뺀 콜 수 */
    data class Result(val graded: List<Area>, val few: List<Area>, val total: Int, val noPlace: Int, val from: Long, val to: Long)

    const val MIN_CALLS = 3          // 손님 부르는 동네: 이보다 적으면 등급 없음
    const val MIN_WAIT_CALLS = 5     // 기다리기 좋은 자리: 콜 수
    const val MIN_WAIT_HOURS = 3     //                     콜이 뜬 시간(서로 다른 시각) 수
    const val MIN_AREAS = 4          // 동네가 이보다 적으면 견줄 곳이 없어 등급을 안 매김

    /**
     * @param takson true = 탁송만, false = 대리만
     * @param wait true = 기다리기 좋은 자리(대기위치), false = 손님이 부르는 동네(출발지)
     */
    fun of(all: List<CallPoints.Point>, takson: Boolean, wait: Boolean, slot: Slot = Slot.ALL, week: Week = Week.ALL, dayStart: Int = 6): Result {
        val cal = Calendar.getInstance()
        fun hour(t: Long): Int { cal.timeInMillis = t; return cal.get(Calendar.HOUR_OF_DAY) }
        fun dow(t: Long): Int { cal.timeInMillis = t - dayStart * 3600_000L; return cal.get(Calendar.DAY_OF_WEEK) }
        val pts = all.filter { it.takson == takson && slot.has(hour(it.at)) && (week == Week.ALL || dow(it.at) in week.days) }
        fun area(p: CallPoints.Point) = (if (wait) p.recvArea else p.oArea).trim()
        fun lat(p: CallPoints.Point) = if (wait) p.recvLat else p.oLat
        fun lng(p: CallPoints.Point) = if (wait) p.recvLng else p.oLng
        val known = pts.filter { area(it).isNotEmpty() && lat(it) != 0.0 }
        val fares = known.filter { it.fare > 0 }.map { it.fare }
        val mean = if (fares.isEmpty()) 0 else fares.sum() / fares.size
        fun mid(l: List<Double>) = l.sorted().let { it[it.size / 2] }

        val areas = known.groupBy(::area).map { (name, l) ->
            val f = l.filter { it.fare > 0 }.map { it.fare }
            // 콜이 뜬 '시각'의 수 (날짜+시). 콜이 한 번도 안 뜬 시간은 기록에 없어서 셀 수 없다
            val hours = l.map { it.at / 3600_000L }.distinct().size
            Triple(Area(name, mid(l.map(::lat)), mid(l.map(::lng)), l.size, if (f.isEmpty()) 0 else f.sum() / f.size, l.size.toDouble() / hours, peak(l.map { hour(it.at) }), null), hours, l)
        }
        fun score(a: Area) = (if (wait) a.perHour else a.n.toDouble()) * (if (a.avg > 0) a.avg else mean).coerceAtLeast(1)
        val (enough, few) = areas.partition { (a, h, _) -> if (wait) a.n >= MIN_WAIT_CALLS && h >= MIN_WAIT_HOURS else a.n >= MIN_CALLS }
        val ranked = enough.map { it.first }.sortedWith(compareByDescending<Area> { score(it) }.thenByDescending { it.n })
        val k = ranked.size
        val graded = ranked.mapIndexed { i, a ->
            a.copy(grade = when { k < MIN_AREAS -> null; i < ceil(k * 0.1) -> 'S'; i < ceil(k * 0.3) -> 'A'; i < ceil(k * 0.6) -> 'B'; else -> 'C' })
        }
        // 지도에 처음 보일 범위: 콜이 몰린 곳에서 가까운 동네들 (멀리 한두 콜 나온 곳 때문에 지도가 너무 작아지지 않게)
        val every = graded + few.map { it.first }.sortedByDescending { it.n }
        val fit = HashSet<String>()
        if (every.isNotEmpty()) {
            val center = Geo.Pt(mid(known.map(::lat)), mid(known.map(::lng)), "", "")
            var sum = 0
            for (a in every.sortedBy { Geo.kmBetween(it.pt(), center) }) { if (sum >= known.size * 0.85) break; fit += a.name; sum += a.n }
        }
        fun mark(l: List<Area>) = l.map { it.copy(fit = it.name in fit) }
        return Result(mark(graded), mark(few.map { it.first }.sortedByDescending { it.n }), known.size, pts.size - known.size, pts.minOfOrNull { it.at } ?: 0L, pts.maxOfOrNull { it.at } ?: 0L)
    }
    /** demand.html 에 보낼 말: 동네 동그라미들 */
    fun js(r: Result, wait: Boolean, fit: Boolean): String = "setAreas([" + (r.graded + r.few).joinToString(",") { a ->
        val top = "${a.short} ${a.n}콜" + if (wait) " · 1시간에 %.1f콜".format(a.perHour) else ""
        "[${quote(a.name)},${a.lat},${a.lng},'${a.grade ?: ""}',${a.n},${quote(top)},${quote(a.sub.ifEmpty { "요금을 못 읽은 콜" })},${a.fit}]"
    } + "],$fit);"
    fun quote(t: String) = "'" + t.replace("\\", "").replace("'", "").replace("\n", " ") + "'"

    private fun Area.pt() = Geo.Pt(lat, lng, "", "")

    /** 콜이 몰린 두 시간 ("22~24시"). 5콜이 넘고 그 두 시간에 40% 이상 몰렸을 때만 */
    internal fun peak(hours: List<Int>): String {
        if (hours.size < 5) return ""
        val cnt = IntArray(24); hours.forEach { cnt[it]++ }
        val h = (0..23).maxBy { cnt[it] + cnt[(it + 1) % 24] }
        if ((cnt[h] + cnt[(h + 1) % 24]) < hours.size * 0.4) return ""
        val end = (h + 2) % 24
        return "%d~%d시".format(h, if (end == 0) 24 else end)
    }

    // ---------------- 전에 틀리게 저장된 출발지 바로잡기 ----------------
    private val DONG = Regex("""[가-힣]{1,5}\d?(?:동|읍|면)(?![가-힣])""")

    /** 콜에 적힌 동네와 저장된 동네가 다르거나(영통동 콜이 양주로 저장됨) 위치가 빠진 기록 */
    internal fun needsFix(p: CallPoints.Point): Boolean {
        if (p.checked) return false
        if (p.oLat == 0.0 || p.oArea.isBlank()) return true
        val names = DONG.findAll(p.key.substringBefore('|')).map { it.value.replace(Regex("""\d"""), "") }.toList()
        return names.isNotEmpty() && names.none { it in p.oArea }
    }

    private val fixing = AtomicBoolean(false)

    /** 틀린 기록만 새 규칙으로 다시 찾는다 (백그라운드). [progress] (한 것, 전체), [done] 고친 개수 */
    fun fixPlaces(ctx: Context, progress: (Int, Int) -> Unit, done: (Int) -> Unit) {
        val all = CallPoints.all(ctx)
        val bad = all.filter(::needsFix)
        if (bad.isEmpty() || !fixing.compareAndSet(false, true)) return
        Thread {
            val changed = AtomicInteger(0); val n = AtomicInteger(0)
            try {
                val pool = Executors.newFixedThreadPool(3)
                bad.sortedByDescending { it.at }.chunked(15).forEach { part ->
                    val fixed = java.util.concurrent.ConcurrentHashMap<Pair<String, Long>, CallPoints.Point>()
                    part.map { p -> pool.submit { runCatching { refind(ctx, p, all) }.getOrNull()?.let { fixed[p.key to p.at] = it; if (it.oArea != p.oArea) changed.incrementAndGet() }; progress(n.incrementAndGet(), bad.size) } }
                        .forEach { runCatching { it.get(90, TimeUnit.SECONDS) } }
                    CallPoints.replace(ctx, fixed)
                }
                pool.shutdown()
            } finally { fixing.set(false); done(changed.get()) }
        }.start()
    }

    /** 한 건 다시 찾기. 인터넷 문제면 null (다음에 다시) */
    private fun refind(ctx: Context, p: CallPoints.Point, all: List<CallPoints.Point>): CallPoints.Point? {
        val raw = p.key.substringBefore('|')
        val q = CallParser.candidates(raw).ifEmpty { listOf(raw).filter { it.isNotBlank() } }
        // 같은 이름의 동이 여러 도시에 있으니 콜 받은 곳 근처로. 그걸 모르면 앞뒤 3시간 안에 받은 다른 콜의 자리로
        val near = (if (p.recvLat != 0.0) p else all.filter { it.recvLat != 0.0 && kotlin.math.abs(it.at - p.at) < 3 * 3600_000L }.minByOrNull { kotlin.math.abs(it.at - p.at) })
            ?.let { Geo.Pt(it.recvLat, it.recvLng, "", "") }
        if (q.isEmpty() || (near == null && q.none { Regex("""[가-힣](시|군|구)(\s|$)""").containsMatchIn(it) })) return p.copy(checked = true)
        val t0 = System.currentTimeMillis()
        val pt = Geo.resolve(ctx, q, near = near) ?: Geo.resolve(ctx, q, allowArea = true, near = near)
        if (pt == null) return when {
            Geo.errorSince(t0).isNotEmpty() -> null
            // 다시 찾아도 없으면: 콜 받은 곳에서 40km 넘게 떨어진 것만 지우고, 가까운 것은 전에 저장한 대로 둔다
            p.oLat != 0.0 && near != null && Geo.kmBetween(Geo.Pt(p.oLat, p.oLng, "", ""), near) > 40.0 -> p.copy(oLat = 0.0, oLng = 0.0, oArea = "", checked = true)
            else -> p.copy(checked = true)
        }
        val name = Geo.areaName(ctx, pt.lat, pt.lng).ifBlank { return null }
        return p.copy(oLat = pt.lat, oLng = pt.lng, oArea = name, checked = true)
    }
}
