package com.daeri.navi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 콜 포인트 기록 — 나중에 "어디서·언제 콜이 많이 나오나" 등급을 매기려고 모으는 자료.
 * 받은 콜 목록과 따로 저장한다 → 목록삭제를 해도 지워지지 않는다. 바뀔 때마다 직전 파일을 _prev 로 남긴다.
 *
 * 한 건: 받은 시각, 콜 받은 곳(내 위치), 출발지(손님 위치), 요금, 프로그램, 대리/탁송, 수락 여부
 */
object CallPoints {
    data class Point(
        val key: String, val at: Long,
        val recvLat: Double = 0.0, val recvLng: Double = 0.0, val recvArea: String = "",
        val oLat: Double = 0.0, val oLng: Double = 0.0, val oArea: String = "",
        val fare: Int = 0, val program: String = "", val takson: Boolean = false, val accepted: Boolean = false,
        val solo: String = "", val homeCall: Boolean = false,
        /** 출발지 위치를 새 규칙으로 다시 확인했는지 (Demand.fixPlaces) */
        val checked: Boolean = false,
        /** 출발지를 동네까지만 안다 (oLat 은 동네 가운데라 짧은 거리를 재면 틀린다) */
        val rough: Boolean = false,
        /** 콜카드에 적힌 손님까지 거리로 셈한 직선 km. 안 적혀 있으면 0 */
        val near: Double = 0.0,
    )

    /** 걸어가는 길은 직선보다 보통 1.3배쯤 길다 */
    private fun straight(walkKm: Double) = if (walkKm <= 0) 0.0 else Math.round(walkKm / 1.3 * 100) / 100.0

    private const val FILE = "callpoints.json"
    private val lock = Any()
    private fun file(ctx: Context) = File(ctx.filesDir, FILE)
    private fun prev(ctx: Context) = File(ctx.filesDir, "$FILE.prev")

    fun all(ctx: Context): List<Point> = synchronized(lock) {
        fun read(f: File): List<Point>? = runCatching {
            if (!f.exists()) return@runCatching emptyList<Point>()
            val a = JSONArray(f.readText())
            (0 until a.length()).mapNotNull { i -> runCatching { from(a.getJSONObject(i)) }.getOrNull() }
        }.getOrNull()
        read(file(ctx)) ?: read(prev(ctx)) ?: emptyList()
    }

    private fun save(ctx: Context, list: List<Point>) = synchronized(lock) {
        val f = file(ctx)
        if (f.exists()) runCatching { f.copyTo(prev(ctx), overwrite = true) }
        val a = JSONArray(); list.sortedBy { it.at }.forEach { a.put(to(it)) }
        val tmp = File(ctx.filesDir, "$FILE.tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(f)) { f.writeText(a.toString()); tmp.delete() }
    }

    /** 같은 콜(같은 출발·도착, 12시간 안)이면 빈 칸만 채우고, 아니면 새로 추가 */
    fun upsert(ctx: Context, c: CallInfo, change: (Point) -> Point = { it }) = synchronized(lock) {
        val list = all(ctx).toMutableList()
        val i = list.indexOfLast { it.key == c.key && kotlin.math.abs(it.at - c.capturedAt) < 12 * 3600_000L }
        val base = if (i >= 0) list[i] else Point(c.key, c.capturedAt)
        val merged = change(base.copy(
            recvLat = base.recvLat.takeIf { it != 0.0 } ?: c.recvLat,
            recvLng = base.recvLng.takeIf { it != 0.0 } ?: c.recvLng,
            recvArea = base.recvArea.ifEmpty { c.recvArea },
            fare = base.fare.takeIf { it > 0 } ?: CallParser.won(c.fare),
            program = base.program.ifEmpty { Store.programName(c.source) },
            takson = base.takson || c.isTakson,
            accepted = base.accepted || c.accepted,
            solo = base.solo.ifEmpty { c.solo },
            homeCall = base.homeCall || c.homeCall,
            near = base.near.takeIf { it > 0 } ?: straight(c.walkKm),
        ))
        if (i >= 0) list[i] = merged else list += merged
        save(ctx, list)
    }

    private fun fromCall(c: CallInfo) = Point(c.key, c.capturedAt, c.recvLat, c.recvLng, c.recvArea, fare = CallParser.won(c.fare), program = Store.programName(c.source),
        takson = c.isTakson, accepted = c.accepted, solo = c.solo, homeCall = c.homeCall, near = straight(c.walkKm))

    /**
     * 받은 콜 목록에는 있는데 여기 없는 콜(이 기록을 만들기 전에 받은 것)도 넣는다. 같은 콜은 한 번만. 넣은 개수
     * (기사님: "내 전화기에 저장되어 있는 건?" — 폰에 있는 콜은 모두 수요지도에 센다)
     */
    fun importCalls(ctx: Context, calls: List<CallInfo>): Int = synchronized(lock) {
        val list = all(ctx).toMutableList()
        val byKey = HashMap<String, MutableList<Long>>()
        list.forEach { byKey.getOrPut(it.key) { ArrayList() } += it.at }
        var n = 0
        for (c in calls.sortedBy { it.capturedAt }) {
            val ats = byKey.getOrPut(c.key) { ArrayList() }
            if (ats.any { kotlin.math.abs(it - c.capturedAt) < 12 * 3600_000L }) continue
            list += fromCall(c); ats += c.capturedAt; n++
        }
        if (n > 0) save(ctx, list)
        n
    }

    /** 몇 건만 바꾼다 (같은 콜 = 같은 key 와 시각). 그 사이 새로 들어온 콜은 그대로 */
    fun replace(ctx: Context, fixed: Map<Pair<String, Long>, Point>) = synchronized(lock) {
        if (fixed.isNotEmpty()) save(ctx, all(ctx).map { p ->
            fixed[p.key to p.at]?.let { f -> p.copy(oLat = f.oLat, oLng = f.oLng, oArea = f.oArea, checked = f.checked, rough = f.rough) } ?: p
        })
    }

    /** 잘못 잡힌 콜(메뉴·안내 글자) 지우기 */
    fun removeIf(ctx: Context, bad: (Point) -> Boolean) = synchronized(lock) {
        val list = all(ctx)
        val keep = list.filterNot(bad)
        if (keep.size != list.size) save(ctx, keep)
    }

    private fun to(p: Point) = JSONObject().apply {
        put("key", p.key); put("at", p.at)
        put("rLat", p.recvLat); put("rLng", p.recvLng); put("rArea", p.recvArea)
        put("oLat", p.oLat); put("oLng", p.oLng); put("oArea", p.oArea)
        put("fare", p.fare); put("prog", p.program); put("tak", p.takson); put("ok", p.accepted); put("solo", p.solo); put("home", p.homeCall); if (p.checked) put("chk", true); if (p.rough) put("rgh", true); if (p.near > 0) put("near", p.near)
    }

    private fun from(o: JSONObject) = Point(
        o.getString("key"), o.getLong("at"),
        o.optDouble("rLat", 0.0), o.optDouble("rLng", 0.0), o.optString("rArea"),
        o.optDouble("oLat", 0.0), o.optDouble("oLng", 0.0), o.optString("oArea"),
        o.optInt("fare"), o.optString("prog"), o.optBoolean("tak"), o.optBoolean("ok"), o.optString("solo"), o.optBoolean("home"), o.optBoolean("chk"), o.optBoolean("rgh"), o.optDouble("near", 0.0),
    )

    /** 나중에 엑셀 등으로 보려고: CSV 글자 */
    fun csv(ctx: Context): String {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd,HH:mm,E", java.util.Locale.KOREA)
        return buildString {
            append("날짜,시각,요일,대기위치,대기위치위도,대기위치경도,출발동네,출발위도,출발경도,요금,프로그램,종류,수락,단독배정,귀가지원\n")
            all(ctx).forEach { p ->
                append(f.format(java.util.Date(p.at))).append(',')
                append(p.recvArea).append(',').append(p.recvLat).append(',').append(p.recvLng).append(',')
                append(p.oArea).append(',').append(p.oLat).append(',').append(p.oLng).append(',')
                append(p.fare).append(',').append(p.program).append(',').append(if (p.takson) "탁송" else "대리").append(',')
                append(if (p.accepted) "수락" else "").append(',').append(p.solo).append(',').append(if (p.homeCall) "귀가지원" else "").append('\n')
            }
        }
    }
}
