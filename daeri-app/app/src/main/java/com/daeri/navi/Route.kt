package com.daeri.navi

import android.content.Context
import com.daeri.navi.Store.kakaoKey
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 두 지점 사이 운전 시간/거리/톨비. 카카오 키가 있으면 카카오모빌리티 길찾기(실시간 교통), 없으면 대략 계산. */
object Route {
    data class Info(val sec: Int, val meters: Int, val toll: Int, val estimated: Boolean)

    /** 네트워크를 쓰므로 백그라운드에서 호출 */
    /** at = 출발할 시각(예약 콜). 지금보다 10분 넘게 뒤면 그 시각의 예상 교통으로 계산 (카카오 '미래 운행 정보 길찾기') */
    fun drive(ctx: Context, from: Geo.Pt, to: Geo.Pt, at: Long? = null): Info {
        val key = ctx.kakaoKey.trim()
        val hp = with(Store) { ctx.hipass }
        if (key.isNotEmpty() && future(at)) kakao(key, from, to, at, hp)?.let { return it }
        if (key.isNotEmpty()) kakao(key, from, to, null, hp)?.let { return it }
        return estimate(straightKm(from, to))
    }

    /** 경유지를 거쳐서: 출발 → 경유1 → 경유2 … → 도착 (구간마다 길찾기해서 더함) */
    /** round = 왕복 콜: 도착지에서 다시 출발지로 돌아오는 길까지 더한다 (시간·거리·톨비 모두) */
    fun driveVia(ctx: Context, from: Geo.Pt, vias: List<Geo.Pt>, to: Geo.Pt, at: Long? = null, round: Boolean = false): Info {
        if (vias.isEmpty() && !round) return drive(ctx, from, to, at)
        val pts = listOf(from) + vias + to + if (round) listOf(from) else emptyList()
        // 예약 콜: 다음 구간은 앞 구간에 걸린 시간만큼 뒤에 출발
        var t = at
        val legs = pts.zipWithNext { a, b -> drive(ctx, a, b, t).also { r -> t = t?.plus(r.sec * 1000L) } }
        return Info(legs.sumOf { it.sec }, legs.sumOf { it.meters }, legs.sumOf { it.toll }, legs.any { it.estimated })
    }

    /** 경유지 글자 "인천 송림동 297-29, 서정동" → 위치들 (못 찾은 곳은 빼고). 백그라운드에서 */
    fun resolveVias(ctx: Context, via: String, near: Geo.Pt? = null): List<Geo.Pt> =
        via.split(Regex("""\s*[,→>]\s*""")).map { it.trim() }.filter { it.length >= 2 }.take(3).mapNotNull { v ->
            runCatching { Geo.resolve(ctx, CallParser.candidates(v).ifEmpty { listOf(v) }, allowArea = true, near = near) }.getOrNull()
        }

    /** 예약 시각이 앞으로 10분 넘게 남았는가 */
    fun future(at: Long?) = at != null && at > System.currentTimeMillis() + 10 * 60_000L

    /** 미래 길찾기 주소: 출발 시각은 한국 시각 "yyyyMMddHHmm" */
    fun futureUrl(from: Geo.Pt, to: Geo.Pt, at: Long): String {
        val f = java.text.SimpleDateFormat("yyyyMMddHHmm", java.util.Locale.KOREA).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Seoul") }
        return "https://apis-navi.kakaomobility.com/v1/future/directions?origin=${from.lng},${from.lat}" +
            "&destination=${to.lng},${to.lat}&departure_time=${f.format(java.util.Date(at))}&priority=RECOMMEND&summary=true"
    }

    private fun kakao(key: String, from: Geo.Pt, to: Geo.Pt, at: Long? = null, hipass: Boolean = false): Info? = runCatching {
        val url = URL(
            (if (at != null) futureUrl(from, to, at) else
            "https://apis-navi.kakaomobility.com/v1/directions?origin=${from.lng},${from.lat}" +
                "&destination=${to.lng},${to.lat}&priority=RECOMMEND&summary=true") +
                // 하이패스 요금 (수원→남양주: 일반 3,800원 / 하이패스 3,700원 — 카카오내비 화면과 같은 값)
                if (hipass) "&car_hipass=true" else "",
        )
        val con = url.openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "KakaoAK $key")
        con.connectTimeout = 5000; con.readTimeout = 5000
        val body = con.inputStream.bufferedReader().use { it.readText() }
        val r = JSONObject(body).getJSONArray("routes").getJSONObject(0)
        if (r.optInt("result_code", -1) != 0) return null
        val sm = r.getJSONObject("summary")
        Info(sm.getInt("duration"), sm.getInt("distance"), sm.optJSONObject("fare")?.optInt("toll") ?: 0, false)
    }.getOrNull()

    fun straightKm(a: Geo.Pt, b: Geo.Pt): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }

    /** 직선거리 → 도로거리(×1.3), 시내 25km/h · 근교 40km/h · 고속 75km/h 로 대략 계산 */
    fun estimate(straightKm: Double): Info {
        val km = straightKm * 1.3
        val hours = min(km, 5.0) / 25 + min((km - 5).coerceAtLeast(0.0), 15.0) / 40 + (km - 20).coerceAtLeast(0.0) / 75
        return Info((hours * 3600).toInt(), (km * 1000).toInt(), 0, true)
    }

    /**
     * 탁송 콜 시간당 금액 = (요금 − 수수료 − 톨비) ÷ 운행시간.
     * 콜 글자에 '톨별'·'톨비별도'가 있으면 톨비를 고객이 따로 내므로 빼지 않는다 (그 외엔 '톨포' 등으로 보고 뺀다).
     */
    /** 수수료(탁송은 톨비까지) 다 빼고 남는 돈이 이 금액 이하면 꿀콜로 보지 않는다 (기사님: 12,000원 이하는 꿀 아님) */
    const val HONEY_MIN_NET = 12000
    fun honeyNetOk(net: Int) = net > HONEY_MIN_NET
    /** 탁송 순익: 요금 − 수수료 − 톨비(톨별이면 안 뺌) */
    fun taksonNet(fare: Int, toll: Int, text: String, commission: Int) = fare - commission - if (tollSeparate(text)) 0 else toll

    fun hourly(fare: Int, toll: Int, driveSec: Int, text: String, commission: Int = 0): Int {
        if (fare <= 0 || driveSec <= 0) return 0
        val n = text.replace(" ", "")
        val tollSeparate = listOf("톨별", "톨비별도", "톨비고객", "톨고객").any { it in n }
        val net = fare - commission - if (tollSeparate) 0 else toll
        return (net * 3600L / workSec(driveSec)).toInt()
    }

    /**
     * 탁송 꿀콜 계산에 쓰는 시간 (대리는 해당 없음): 운행이 2시간을 넘으면 중간에 쉬어야 하므로 15분을 더한다 (기사님 요청).
     * 화면에 보여 주는 운행 시간은 그대로 두고, 시간당·분당 금액을 계산할 때만 쓴다
     */
    const val REST_AFTER_SEC = 2 * 3600
    const val REST_SEC = 15 * 60
    fun workSec(driveSec: Int) = if (driveSec > REST_AFTER_SEC) driveSec + REST_SEC else driveSec
    fun restNote(driveSec: Int) = if (driveSec > REST_AFTER_SEC) " + 휴게 15분" else ""

    fun distText(m: Int) = if (m < 1000) "${(m + 5) / 10 * 10}m" else String.format(java.util.Locale.KOREA, "%.1fkm", m / 1000.0)

    /** 출발지까지: 걸어서 20분 이하면 "도보 714m(약12분)", 넘으면 차로 "🚗 약 N분 · 5.2km" (길찾기 인터넷 사용) */
    fun originLabel(ctx: Context, here: Geo.Pt, o: Geo.Pt): String {
        val km = straightKm(here, o)
        val walk = walkSec(km)
        return if (walk <= WALK_LIMIT_MIN * 60) "도보 ${distText((km * 1250).toInt())}(약${(walk + 59) / 60}분)"
        else transitLabel(km)
    }

    /** "🚌 약 21분 · 1.8km" / "도보 714m(약12분)" / "약 94분 운행 · 107.5km" 에서 분만 */
    fun atCallMin(label: String?): Int =
        label?.let { Regex("""약\s?(\d+)분""").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0

    /** 콜 받을 때 저장해 둔 "🚌 약 235분 · 73.1km" 의 거리가 지금 핀까지의 직선거리 [straightKm]와 맞는지 (3km 넘게, 그리고 두 배 넘게 차이 나면 틀린 핀으로 계산한 것) */
    fun sameDistance(label: String, straightKm: Double?): Boolean {
        val km = Regex("""([\d.]+)\s*km""").find(label)?.groupValues?.get(1)?.toDoubleOrNull() ?: Regex("""(\d+)\s*m(?![a-z])""").find(label)?.groupValues?.get(1)?.toDoubleOrNull()?.div(1000)
        if (km == null || straightKm == null) return true
        val a = km / 1.3
        return kotlin.math.abs(a - straightKm) <= 3.0 || maxOf(a, straightKm) <= 2 * minOf(a, straightKm)
    }

    /** 걸어가기 먼 출발지: 대중교통 어림 시간 "🚌 약 N분 · 3.0km" (실제 시간표 아님) */
    fun transitLabel(straightKm: Double): String =
        "🚌 약 ${(transitSec(straightKm) + 59) / 60}분 · ${distText((straightKm * 1300).toInt())}"

    /** 출발 → 도착: "약 23분 운행 · 18.2km" (길찾기 인터넷 사용) */
    fun destLabel(ctx: Context, o: Geo.Pt, d: Geo.Pt, vias: List<Geo.Pt> = emptyList(), at: Long? = null, round: Boolean = false): String =
        driveVia(ctx, o, vias, d, at, round).let { r ->
            "약 ${(r.sec + 59) / 60}분 운행 · ${distText(r.meters)}" + (if (vias.isNotEmpty()) " (경유)" else "") + if (round) " (왕복)" else ""
        }

    /** 도착지가 집에서 이 거리(직선 km) 안이면 '집방향' 콜 */
    const val HOME_NEAR_KM = 5.0

    /** 도착지 → 집: 걸어서 20분 이하면 "🚶약N분", 넘으면 "🚌약N분" + 거리 (대중교통은 어림값) */
    fun homeLabel(d: Geo.Pt, home: Geo.Pt): String {
        val km = straightKm(d, home)
        val t = toOrigin(km)
        val min = (t.sec + 59) / 60
        return (if (t.walk) "🚶약${min}분" else "🚌약${min}분") + " · " + distText((km * 1250).toInt())
    }

    /** 대리 꿀콜 기준: (요금 − 수수료) ÷ 출발→도착 운행 시간(분) 이 이 금액 이상 */
    const val DAERI_HONEY_PER_MIN = 1000

    /** 대리 콜의 분당 순익(원). 요금·시간을 모르면 0 */
    fun perMinute(fare: Int, commission: Int, driveSec: Int): Int {
        // 대리는 휴게 시간을 더하지 않는다 (탁송만)
        val min = (driveSec + 59) / 60
        return if (fare <= 0 || min <= 0) 0 else (fare - commission) / min
    }

    /** 콜 글자에 '톨별'·'톨비별도' 등이 있으면 톨비는 고객이 따로 냄 (기사 지출 아님) */
    fun tollSeparate(text: String): Boolean = text.replace(" ", "").let { n -> listOf("톨별", "톨비별도", "톨비고객", "톨고객").any { it in n } }

    /** 출발(→경유)→도착 길의 톨비(원). 주소 글자로 위치를 찾아 계산 — 못 찾으면 null. 백그라운드에서 */
    fun tollFor(ctx: Context, origin: String, via: String, dest: String, round: Boolean = false): Int? {
        fun pt(a: String) = runCatching { Geo.resolve(ctx, CallParser.candidates(a).ifEmpty { listOf(a) }) }.getOrNull()
        val o = pt(origin) ?: return null
        val d = pt(dest) ?: return null
        val r = driveVia(ctx, o, resolveVias(ctx, via), d, null, round)
        return if (r.estimated) null else r.toll
    }

    /** 걸어서 이만큼(분) 이하면 도보, 넘으면 대중교통으로 안내 */
    const val WALK_LIMIT_MIN = 20

    /**
     * 대중교통 대략 시간(초): 도로거리 ×1.3 을 평균 시속 20km 로 + 기다림 10분 + 정류장까지 걷기 5분.
     * (실제 버스 시간표 아님. 정확한 시간은 지도앱 대중교통 길찾기로)
     */
    fun transitSec(straightKm: Double): Int = (straightKm * 1.3 / 20.0 * 3600).toInt() + 15 * 60

    /** 출발지까지 어떻게 가는 게 좋은지: 걸어서 20분 이하면 도보, 아니면 대중교통 */
    data class ToOrigin(val walk: Boolean, val sec: Int)

    fun toOrigin(straightKm: Double): ToOrigin {
        val w = walkSec(straightKm)
        return if (w <= WALK_LIMIT_MIN * 60) ToOrigin(true, w) else ToOrigin(false, transitSec(straightKm))
    }

    /** 걸어서 걸리는 시간(초): 도로거리 ×1.25, 시속 4.5km */
    fun walkSec(straightKm: Double): Int = (straightKm * 1.25 / 4.5 * 3600).toInt()
}
