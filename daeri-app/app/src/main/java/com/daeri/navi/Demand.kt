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
 *
 * 기준도 다르다 (기사님: "대리는 손님은 기다려 주지 않으니까, 탁송은 기다려 줄 수는 있어도"):
 *  - 대리: 내가 어디서 기다릴 때 '갈 만한' 콜이 한 시간에 몇 번 떴나 (대기위치). 먼 손님 콜은 어차피 못 잡으니 뺀다
 *  - 탁송: 어느 동네에서 탁송이 많이 나오나 (출발지)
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

    /** 지금 시각 (시험에서 바꿔 끼움) */
    internal var clock: () -> Long = { System.currentTimeMillis() }
    /** 지금 시간대 / 지금 요일 (새벽은 전날로) */
    fun nowSlot(): Slot { val h = Calendar.getInstance().apply { timeInMillis = clock() }.get(Calendar.HOUR_OF_DAY); return Slot.values().first { it != Slot.ALL && it.has(h) } }
    fun nowWeek(dayStart: Int): Week { val d = Calendar.getInstance().apply { timeInMillis = clock() - dayStart * 3600_000L }.get(Calendar.DAY_OF_WEEK); return Week.values().first { d in it.days } }

    /** @param slot @param week 등급을 매기는 데 쓴 콜의 시간·요일  @param own 고른 요일·시간 그대로 센 결과 */
    data class Best(val slot: Slot, val week: Week, val r: Result, val own: Result)

    /**
     * 고른 요일·시간의 등급. 쌓인 콜이 적어 등급이 안 나오면 모든 요일의 그 시간 → 그 요일 하루 전체 → 모두로 넓혀서 매긴다.
     * 고른 버튼은 그대로 두고 무엇으로 매겼는지만 알려준다 (기사님: "이건 왜 안바껴?" — 버튼까지 바꿨더니 지금 요일·시간이 아니게 보임)
     * @param inside 보려는 범위(반경) 안의 동네인지
     */
    fun best(all: List<CallPoints.Point>, takson: Boolean, slot: Slot, week: Week, dayStart: Int, reach: Double, inside: (Area) -> Boolean): Best {
        val l = listOf(slot to week, slot to Week.ALL, Slot.ALL to week, Slot.ALL to Week.ALL).distinct().map { (s, w) -> Triple(s, w, of(all, takson, s, w, dayStart, reach)) }
        val ok = l.filter { it.third.graded.size >= MIN_AREAS }
        val b = ok.firstOrNull { it.third.graded.any(inside) } ?: ok.firstOrNull() ?: l.last()
        return Best(b.first, b.second, if (b === l[0]) b.third else mix(b.third, l[0].third, takson), l[0].third)
    }

    private fun gradeAt(i: Int, k: Int): Char? = when { k < MIN_AREAS -> null; i < ceil(k * 0.1) -> 'S'; i < ceil(k * 0.3) -> 'A'; i < ceil(k * 0.6) -> 'B'; else -> 'C' }

    /**
     * 넓은 기록([wide])으로 매긴 등급에서, 고른 요일·시간([own])의 콜만으로도 충분한 동네는 그 콜로 다시 매긴다.
     * 견줄 자는 넓은 기록의 동네들. 대리는 '시간당' 이라 기간이 달라도 견줄 수 있지만, 탁송은 콜 수라 섞을 수 없어 그대로 둔다
     */
    private fun mix(wide: Result, own: Result, takson: Boolean): Result {
        val k = wide.graded.size
        val mine = if (takson || k < MIN_AREAS) emptyMap() else own.graded.associateBy { it.name }
        val mean = wide.graded.filter { it.avg > 0 }.map { it.avg }.let { if (it.isEmpty()) 1 else it.sum() / it.size }
        fun score(a: Area) = a.perHour * (if (a.avg > 0) a.avg else mean)
        val l = wide.graded.map { a -> mine[a.name]?.let { m -> m.copy(grade = gradeAt(wide.graded.count { it.name != a.name && score(it) > score(m) }, k), fit = a.fit) } ?: a.copy(own = false) }
        return wide.copy(graded = if (mine.isEmpty()) l else l.sortedWith(compareBy<Area> { "SABC".indexOf(it.grade ?: 'C') }.thenByDescending { score(it) }), few = wide.few.map { it.copy(own = false) })
    }

    /** "토요일 낮", "낮", "토요일", "모든 요일·시간" */
    fun whenText(slot: Slot, week: Week): String = listOfNotNull(week.takeIf { it != Week.ALL }?.label, slot.takeIf { it != Slot.ALL }?.label?.substringBefore(" ")).joinToString(" ").ifEmpty { "모든 요일·시간" }

    /** @param grade 'S','A','B','C' 또는 자료가 모자라면 null  @param perHour 대리: 그 동네에 있던 한 시간에 갈 만한 콜 몇 번  @param km 대리: 손님까지 보통 몇 km (모르면 0)  @param own 고른 요일·시간의 콜로 매긴 등급인지 (false = 더 넓은 기록으로) */
    data class Area(val name: String, val lat: Double, val lng: Double, val n: Int, val avg: Int, val perHour: Double, val peak: String, val grade: Char?, val fit: Boolean = false, val km: Double = 0.0, val own: Boolean = true) {
        /** "수원시 영통구 영통동" → "영통동" */
        val short: String get() = name.trim().split(" ").last()
        private val fareText get() = if (avg >= 10000) "평균 %.1f만원".format(avg / 10000.0) else if (avg > 0) "평균 %,d원".format(avg) else null
        private val peakText get() = peak.takeIf { it.isNotEmpty() }?.let { "주로 $it" }
        /** 목록 둘째 줄: "평균 2.4만원 · 주로 22~24시" */
        val sub: String get() = listOfNotNull(fareText, peakText).joinToString(" · ")
        /** 지도 말풍선: 손님까지 거리도 */
        val more: String get() = listOfNotNull(fareText, if (km > 0) "손님까지 %.1fkm".format(km.coerceAtLeast(0.1)) else null, peakText).joinToString(" · ")
        /** "수원시 영통구". 세종은 구·군이 없어 동 이름만 저장되므로 자리로 알아본다 */
        val city: String get() = name.trim().split(" ").dropLast(1).joinToString(" ").ifEmpty { if (lat in 36.40..36.75 && lng in 127.12..127.42) "세종시" else "" }
    }
    /** @param graded 등급 순서대로  @param few 콜이 모자라 등급을 안 매긴 동네  @param noPlace 동네를 몰라 뺀 콜 수  @param far 대리: 손님이 멀어서 뺀 콜 수 */
    data class Result(val graded: List<Area>, val few: List<Area>, val total: Int, val noPlace: Int, val from: Long, val to: Long, val far: Int = 0)

    const val MIN_CALLS = 3          // 탁송: 출발 콜이 이보다 적으면 등급 없음
    const val MIN_WAIT_CALLS = 5     // 대리: 그 동네에서 받은 갈 만한 콜 수
    const val MIN_WAIT_HOURS = 3     //       그 동네에 있던 시간(서로 다른 시각) 수
    const val MIN_AREAS = 4          // 동네가 이보다 적으면 견줄 곳이 없어 등급을 안 매김

    /** 콜 받은 곳에서 손님까지 직선 km. 모르면 null (모르는 콜은 버리지 않는다) */
    internal fun km(p: CallPoints.Point): Double? {
        val card = p.near.takeIf { it > 0 }
        if (p.recvLat == 0.0 || p.oLat == 0.0) return card
        // 손님 자리를 동네까지만 알면 콜카드에 적힌 거리로. 그것도 없으면 같은 동네인지만 본다
        if (p.rough) { if (card != null) return card; if (p.oArea.trim() == p.recvArea.trim()) return null }
        return Geo.kmBetween(Geo.Pt(p.recvLat, p.recvLng, "", ""), Geo.Pt(p.oLat, p.oLng, "", ""))
    }

    /** 0.7 → "0.7km", 2.0 → "2km" */
    fun kmText(v: Double) = (if (v % 1.0 == 0.0) "%.0f" else "%.1f").format(v) + "km"

    /**
     * @param takson true = 탁송만(출발 동네), false = 대리만(기다린 동네)
     * @param reach 대리: 손님이 이보다 멀면(직선 km) 못 가는 콜로 보고 뺀다. 0 = 제한 없음
     */
    fun of(all: List<CallPoints.Point>, takson: Boolean, slot: Slot = Slot.ALL, week: Week = Week.ALL, dayStart: Int = 6, reach: Double = 0.7): Result {
        val cal = Calendar.getInstance()
        fun hour(t: Long): Int { cal.timeInMillis = t; return cal.get(Calendar.HOUR_OF_DAY) }
        fun dow(t: Long): Int { cal.timeInMillis = t - dayStart * 3600_000L; return cal.get(Calendar.DAY_OF_WEEK) }
        val wait = !takson
        val inTime = all.filter { slot.has(hour(it.at)) && (week == Week.ALL || dow(it.at) in week.days) }
        val kind = inTime.filter { it.takson == takson }
        val pts = if (wait && reach > 0) kind.filter { (km(it) ?: 0.0) <= reach } else kind
        // 그 동네에 있던 시간: 어떤 콜이든(탁송·먼 콜도) 거기서 받은 시각의 수. 콜이 한 번도 안 뜬 시간은 기록에 없어서 셀 수 없다
        val stay = if (wait) inTime.groupBy { it.recvArea.trim() }.mapValues { (_, l) -> l.map { it.at / 3600_000L }.distinct().size } else emptyMap()
        fun area(p: CallPoints.Point) = (if (wait) p.recvArea else p.oArea).trim()
        fun lat(p: CallPoints.Point) = if (wait) p.recvLat else p.oLat
        fun lng(p: CallPoints.Point) = if (wait) p.recvLng else p.oLng
        val known = pts.filter { area(it).isNotEmpty() && lat(it) != 0.0 }
        val fares = known.filter { it.fare > 0 }.map { it.fare }
        val mean = if (fares.isEmpty()) 0 else fares.sum() / fares.size
        fun mid(l: List<Double>) = l.sorted().let { it[it.size / 2] }

        val areas = known.groupBy(::area).map { (name, l) ->
            // 길찾기로 갈 자리이기도 하니 동네 가운데가 아니라 콜이 가장 몰린 자리. 탁송은 동네까지만 아는 콜을 빼고 본다
            val at = spot((if (wait) l else l.filter { !it.rough }.ifEmpty { l }).map { lat(it) to lng(it) })
            val f = l.filter { it.fare > 0 }.map { it.fare }
            val hours = stay[name] ?: 1
            val far = if (wait) l.mapNotNull(::km) else emptyList()
            Triple(Area(name, at.first, at.second, l.size, if (f.isEmpty()) 0 else f.sum() / f.size, l.size.toDouble() / hours, peak(l.map { hour(it.at) }), null, km = if (far.isEmpty()) 0.0 else mid(far)), hours, l)
        }
        fun score(a: Area) = (if (wait) a.perHour else a.n.toDouble()) * (if (a.avg > 0) a.avg else mean).coerceAtLeast(1)
        val (enough, few) = areas.partition { (a, h, _) -> if (wait) a.n >= MIN_WAIT_CALLS && h >= MIN_WAIT_HOURS else a.n >= MIN_CALLS }
        val ranked = enough.map { it.first }.sortedWith(compareByDescending<Area> { score(it) }.thenByDescending { it.n })
        val k = ranked.size
        val graded = ranked.mapIndexed { i, a ->
            a.copy(grade = gradeAt(i, k))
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
        return Result(mark(graded), mark(few.map { it.first }.sortedByDescending { it.n }), known.size, pts.size - known.size, pts.minOfOrNull { it.at } ?: 0L, pts.maxOfOrNull { it.at } ?: 0L, kind.size - pts.size)
    }
    /** 콜이 가장 몰린 자리: 약 170m 칸으로 나눠 둘레까지 합쳐 가장 많은 칸을 찾고, 그 둘레 콜들의 가운데 */
    internal fun spot(l: List<Pair<Double, Double>>): Pair<Double, Double> {
        fun cell(p: Pair<Double, Double>) = Math.floor(p.first / 0.0015).toInt() to Math.floor(p.second / 0.0019).toInt()
        val cells = l.groupBy(::cell)
        fun around(c: Pair<Int, Int>) = (-1..1).flatMap { y -> (-1..1).flatMap { x -> cells[c.first + y to c.second + x].orEmpty() } }
        val best = around(cells.keys.maxWith(compareBy({ around(it).size }, { cells[it]!!.size }, { it.first }, { it.second })))
        return best.sumOf { it.first } / best.size to best.sumOf { it.second } / best.size
    }

    /** demand.html 에 보낼 말: 동네 동그라미들 */
    fun js(r: Result, takson: Boolean, fit: Boolean): String = "setAreas([" + (r.graded + r.few).joinToString(",") { a ->
        val top = "${a.short} ${a.n}콜" + if (!takson) " · 시간당 %.1f콜".format(a.perHour) else ""
        "[${quote(a.name)},${a.lat},${a.lng},'${a.grade ?: ""}',${a.n},${quote(top)},${quote(a.more.ifEmpty { "요금을 못 읽은 콜" })},${a.fit}]"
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
        return p.copy(oLat = pt.lat, oLng = pt.lng, oArea = name, checked = true, rough = pt.label.endsWith("(대략)"))
    }
}
