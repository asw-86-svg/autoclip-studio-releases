package com.daeri.navi

import android.content.Context
import android.location.Geocoder
import com.daeri.navi.Store.kakaoKey
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 주소 글자 → 좌표. 카카오 API 키가 있으면 카카오 검색, 없으면 휴대폰 내장 Geocoder. */
object Geo {
    data class Pt(val lat: Double, val lng: Double, val label: String, val query: String)

    private val cache = ConcurrentHashMap<String, Pt>()
    private val misses = ConcurrentHashMap.newKeySet<String>()
    /** 이번 찾기에서 인터넷·카카오 오류가 있었는지 (오류였으면 '없는 주소'로 기억하지 않고 다음에 다시 찾는다) */
    private val netErr = ThreadLocal<Boolean>()
    /** 카카오가 정상으로 답했는데 없던 검색어 — 휴대폰 기본 찾기 차례에서 카카오에 똑같은 걸 또 묻지 않게 */
    private val kakaoMisses = ConcurrentHashMap.newKeySet<String>()

    // ---- 휴대폰 기본 위치 찾기: 안드로이드가 답이 없으면 한 번에 60초씩 기다린다 (후보마다 두 번씩 = 몇 분) → 4초만 기다린다 ----
    private const val GEOCODER_WAIT_MS = 4_000L
    private const val GEOCODER_REST_MS = 60_000L
    private val geocoderPool = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r, "geocoder").apply { isDaemon = true } }
    /** 답이 없었으면 이때까지는 다시 묻지 않는다 */
    @Volatile private var geocoderRestUntil = 0L

    /** [ask] 를 4초까지만 기다린다. 답이 없으면 null + 인터넷 오류로 표시(나중에 다시 찾게)하고 1분 동안 쉰다 */
    private fun <T> askGeocoder(ask: () -> T?): T? {
        if (System.currentTimeMillis() < geocoderRestUntil) { netErr.set(true); return null }
        val f = geocoderPool.submit(java.util.concurrent.Callable { ask() })
        return try { f.get(GEOCODER_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS) }
        catch (e: java.util.concurrent.TimeoutException) {
            f.cancel(true); geocoderRestUntil = System.currentTimeMillis() + GEOCODER_REST_MS; netErr.set(true); null
        } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }
    }

    /** 후보들을 순서대로 시도해서 처음 찾은 좌표를 돌려준다. 네트워크를 쓰므로 백그라운드에서 호출. */
    /**
     * @param allowArea true 면 가게 이름을 못 찾을 때 동네(동·읍·면) 위치라도 돌려준다 — 시간 '대략' 계산용.
     *                  길안내에는 false (엉뚱한 동네 한가운데로 안내하지 않게)
     */
    /**
     * near: 같은 이름 동네가 여러 곳일 때 기준 위치. 콜을 받았던 곳(대기위치)을 주면 그 근처로 —
     * 없으면 지금 휴대폰 위치 (기사님: 대전 궁동에서 받은 '봉명동 판태네정육식당'을 홍성에서 열었더니 천안 봉명동)
     */
    fun resolve(ctx: Context, queries: List<String>, allowArea: Boolean = false, near: Pt? = null): Pt? {
        if (appCtx == null) appCtx = ctx.applicationContext
        // 전에 찾은 주소면 저장해 둔 위치를 바로 (인터넷 안 씀)
        // 시·군 없이 동 이름만 있는 주소("청계동 457")는 어느 도시인지가 내 위치에 따라 달라지므로 저장해 두지 않는다
        // (v2: 전에 다른 도시로 잘못 저장된 것도 안 쓰게 이름표를 바꿈)
        val pk = queries.take(3).joinToString("|").let { if (queries.any { q -> bareDong(q) } && it.isNotBlank()) "" else it }
        // 시·군이 안 적힌 이름("중앙동 스타벅스")은 도시마다 있다 → 저장된 곳이 콜 받은 곳에서 40km 넘게 떨어져 있으면 새로 찾는다
        if (pk.isNotBlank()) saved(ctx, pk)?.let { p -> if (near == null || queries.any { hasCity(it) } || kmBetween(p, near) <= 40.0) return p }
        val found = resolveNet(ctx, queries, allowArea, near)
        if (found != null && pk.isNotBlank() && !found.label.endsWith("(대략)")) save(ctx, pk, found)
        return found
    }

    /** "약 6분 운행"이면 두 곳은 직선으로 아무리 멀어도 이만큼(km) 안 (시속 100km + 여유 3km) */
    fun maxKm(driveMin: Int): Double = driveMin * 1.7 + 3.0

    /**
     * 출발지·도착지를 같이 찾고, 콜카드에 적힌 운행 시간과 맞춰 본다: "약 6분 운행"인데 핀이 55km 떨어져 있으면 한쪽이 틀린 것 →
     * 콜 받은 곳에서 더 먼 쪽을, 맞는 쪽 근처에서만 다시 찾는다. 찾으면 저장해 두고 다음부터 그 위치를 쓴다.
     */
    fun resolvePair(ctx: Context, originQ: List<String>, destQ: List<String>, near: Pt?, driveMin: Int, allowArea: Boolean = true): Pair<Pt?, Pt?> {
        fun one(q: List<String>) = runCatching { resolve(ctx, q, near = near) ?: if (allowArea) resolve(ctx, q, allowArea = true, near = near) else null }.getOrNull()
        var d: Pt? = null
        val t = Thread { d = one(destQ) }.apply { start() }
        val o = one(originQ); t.join()
        return checkPair(ctx, originQ, destQ, o, d, near, driveMin, allowArea)
    }

    internal fun checkPair(ctx: Context, originQ: List<String>, destQ: List<String>, o: Pt?, d: Pt?, near: Pt?, driveMin: Int, allowArea: Boolean = true): Pair<Pt?, Pt?> {
        if (o == null || d == null || driveMin <= 0 || kmBetween(o, d) <= maxKm(driveMin)) return o to d
        val km = maxKm(driveMin)
        fun again(q: List<String>, c: Pt) = runCatching { resolveNet(ctx, q, false, c, c to km) ?: if (allowArea) resolveNet(ctx, q, true, c, c to km)?.takeIf { kmBetween(it, c) <= km } else null }.getOrNull()
            ?.also { p -> if (!p.label.endsWith("(대략)")) save(ctx, q.take(3).joinToString("|"), p) }
        val originWrong = near == null || kmBetween(o, near) >= kmBetween(d, near)
        if (originWrong) { again(originQ, d)?.let { return it to d }; again(destQ, o)?.let { return o to it } }
        else { again(destQ, o)?.let { return o to it }; again(originQ, d)?.let { return it to d } }
        // 둘 다 다시 못 찾았다: 동네 이름도 없이 찾은 쪽이면 틀린 핀이니 찍지 않는다 (동네가 맞는 핀은 그대로)
        val key = ctx.kakaoKey.trim()
        return when {
            originWrong && regionOf(key, originQ) == null -> null to d
            !originWrong && regionOf(key, destQ) == null -> o to null
            else -> o to d
        }
    }

    /** 시험용: '지금 내 위치' 대신 쓸 곳 (실제 앱에선 늘 null) */
    @Volatile internal var testNear: Pt? = null

    /** 저장해 둔 위치만 (인터넷 안 씀, 화면 그릴 때 바로 쓰는 용) */
    fun cachedOnly(ctx: Context, queries: List<String>): Pt? {
        val pk = queries.take(3).joinToString("|")
        if (queries.any { bareDong(it) }) return queries.take(5).firstNotNullOfOrNull { q -> cache.entries.firstOrNull { it.key.contains("|$q|") }?.value }
        return if (pk.isBlank()) null else saved(ctx, pk)
    }

    // ---- 찾은 위치 저장 (휴대폰 안, 최근 800개) ----
    private val saveLock = Any()
    // geo3: 검색어의 동네(읍·면·구·동)와 다른 곳으로 잘못 저장된 위치(봉담읍 대박고기집 → 수원 화서동)를 버리려고 새 이름으로
    // geo4: '종로6가 JW메리어트…' 가 주소 찾기로 '종로 6'(엉뚱한 곳)에 저장된 것도 버린다
    // geo5: 동네 이름을 뺀 이름만으로 찾아 엉뚱한 도시로 저장된 것(영통동 호텔발리 2 → 양주 장흥숲길 2코스)도 버린다
    private fun gp(ctx: Context) = ctx.getSharedPreferences("geo5", Context.MODE_PRIVATE)
    private fun saved(ctx: Context, k: String): Pt? = runCatching {
        val o = JSONObject(gp(ctx).getString(k, null) ?: return null)
        Pt(o.getDouble("lat"), o.getDouble("lng"), o.optString("label"), o.optString("q"))
    }.getOrNull()
    private fun save(ctx: Context, k: String, p: Pt) = synchronized(saveLock) {
        val prefs = gp(ctx)
        val e = prefs.edit().putString(k, JSONObject().put("lat", p.lat).put("lng", p.lng).put("label", p.label).put("q", p.query).put("t", System.currentTimeMillis()).toString())
        if (prefs.all.size > 800) {
            prefs.all.entries.sortedBy { runCatching { JSONObject(it.value as String).optLong("t") }.getOrDefault(0L) }.take(200).forEach { e.remove(it.key) }
        }
        e.apply()
    }

    /** 시·군·구나 시·도가 적혀 있는지 */
    private fun hasCity(q: String) = q.trim().split(Regex("""\s+""")).any { Regex("""^[가-힣]{1,4}(시|군|구)$""").matches(it) || it in PROVINCE_SHORT }

    /**
     * 콜에 적힌 동네. 찾은 곳이 이 동네가 아니면 버린다
     * (기사님: "영통동 호텔발리 2"가 양주에 찍힘 — 동네를 뺀 "호텔발리 2"로 찾은 엉뚱한 곳을 그대로 썼음).
     * 결과 주소에 동네 이름이 있거나, 그 동네에서 [km] 안이면 맞는 것으로 본다 (행정동과 법정동은 이름이 다르다: 태장동 = 망포동·신동)
     */
    internal class Region(val name: String, val pts: List<Pt>, val km: Double) {
        // "인천시"·"세종시"는 주소에 "인천"·"세종특별자치시"로 나온다
        private val nameRe = Regex("""(^|\s)""" + (if (name.endsWith("시")) Regex.escape(name.dropLast(1)) + "(특별자치시|특별시|광역시|시)?" else Regex.escape(name)) + """(?![가-힣])""")
        /** 주소에 그 동네 이름이 그대로 있는지 */
        fun named(address: String): Boolean = nameRe.containsMatchIn(address)
        fun ok(address: String, lat: Double, lng: Double): Boolean = named(address) || pts.any { kmBetween(it, Pt(lat, lng, "", "")) <= km }
    }
    private val regionCache = ConcurrentHashMap<String, Region>()

    /** 후보들 앞쪽에 적힌 동네 가운데 가장 자세한 것 (동·리·읍·면 → 구·군 → 시). 없으면 null */
    internal fun regionOf(key: String, queries: List<String>): Region? {
        fun level(t: String) = when { Regex("""(동|리|가)$""").containsMatchIn(t) -> 4; Regex("""(읍|면)$""").containsMatchIn(t) -> 3; Regex("""(구|군)$""").containsMatchIn(t) -> 2; else -> 1 }
        val lead = queries.map { q ->
            val toks = q.trim().split(Regex("""\s+"""))
            val l = toks.withIndex().takeWhile { (i, t) -> t in PROVINCE_SHORT || Regex("""^[가-힣]{1,5}(시|군|구|읍|면|리)$""").matches(t) || Regex("""^[가-힣]{1,5}\d?(동|가)$""").matches(t) ||
                (i == 0 || toks[i - 1] in PROVINCE_SHORT) && toks.size > i + 1 && Regex("""^[가-힣]{2}$""").matches(t) }.map { it.value }
            // 동 다음에는 동·리가 또 오지 않는다 ("영통동 호텔발리", "율전동 국수파동" — 뒤엣것은 가게 이름). '…가'는 숫자가 있어야 동네 (종로6가)
            val i = l.indexOfFirst { it != "안동" && Regex("""(동|\d가)$""").containsMatchIn(it) }
            (if (i >= 0) l.take(i + 1) else l).filterNot { it.endsWith("가") && !Regex("""\d가$""").containsMatchIn(it) }
                .dropLastWhile { t -> Regex("""^[가-힣]{2}$""").matches(t) && !Regex("""(시|군|구|읍|면|동|리)$""").containsMatchIn(t) || t in PROVINCE_SHORT }
                // 가게 이름이 동네처럼 생긴 것은 뺀다 (카카오 주소 찾기로 확인)
                .let { x -> if (x.isNotEmpty() && level(x.last()) >= 3 && realDong(key, x.last()) == false) x.dropLast(1) else x }
        }.filter { it.isNotEmpty() && it.last() !in PROVINCE_SHORT && it.last().length >= 2 && Regex("""(시|군|구|읍|면|동|리|가)$""").containsMatchIn(it.last()) }
        for (best in lead.distinct().sortedByDescending { level(it.last()) * 10 + it.size.coerceAtMost(9) }) {
            val full = best.joinToString(" ")
            regionCache[full]?.let { r -> if (r.pts.isNotEmpty()) return r }
            if (regionCache.containsKey(full)) continue
            val name = best.last()
            // "수원시 권선구 평동"처럼 시·구까지 있으면 그 평동만, 동 이름뿐이면 같은 이름의 동네 전부
            val docs = addressDocs(key, full) ?: return Region(name, emptyList(), 0.0)
            val pts = docs.map { Pt(it.getString("y").toDouble(), it.getString("x").toDouble(), it.optString("address_name"), full) }
            val r = Region(name, pts, when (level(name)) { 4 -> 4.0; 3 -> 8.0; 2 -> 12.0; else -> 25.0 })
            regionCache[full] = r
            // 지도에 없는 이름("병점시" — 병점에 '시'를 붙여 본 후보)은 동네로 치지 않고 다음 것을 본다
            if (pts.isNotEmpty()) return r
        }
        return null
    }

    /** 카카오 주소 찾기 결과 전부 (최대 30개). 인터넷·카카오 오류면 null */
    private fun addressDocs(key: String, q: String): List<JSONObject>? = runCatching {
        if (key.isEmpty()) return null
        val con = URL("https://dapi.kakao.com/v2/local/search/address.json?size=30&query=" + URLEncoder.encode(q, "UTF-8")).openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "KakaoAK $key")
        con.connectTimeout = 5000; con.readTimeout = 5000
        if (con.responseCode != 200) return null
        val docs = JSONObject(con.inputStream.bufferedReader().use { it.readText() }).getJSONArray("documents")
        (0 until docs.length()).map { docs.getJSONObject(it) }
    }.getOrNull()

    /** [circle] = 이 원(가운데, km) 안에서만 찾기 — 콜카드의 운행 시간으로 봐서 핀이 말이 안 되게 멀 때 다시 찾는 용 */
    private fun resolveNet(ctx: Context, queries0: List<String>, allowArea: Boolean, near0: Pt? = null, circle: Pair<Pt, Double>? = null): Pt? {
        val key = ctx.kakaoKey.trim()
        val region = if (key.isNotEmpty()) regionOf(key, queries0) else null
        // 동네를 뺀 이름만 남은 후보("호텔발리 2")는 뒤로 — 동네가 붙은 후보를 다 해 본 다음에 (결과가 그 동네일 때만 씀)
        val queries = if (region == null) queries0 else queries0.sortedBy { if (regionOf(key, listOf(it)) == null && !hasAddrNumber(it)) 1 else 0 }
        // 같은 이름("중앙로 12")도 콜에 적힌 동네가 다르면 다른 곳이다 → 기억해 두는 이름표에 동네도 넣는다
        val tag = "|" + (region?.name ?: "") + if (circle == null) "" else "|c${(circle.first.lat * 100).toInt()},${(circle.first.lng * 100).toInt()},${circle.second.toInt()}"
        /**
         * 찾은 곳을 써도 되는지: 콜에 적힌 동네와 맞아야 한다. [strict] 면 주소에 그 동네 이름이 그대로 있어야 하고,
         * 아니면 그 동네 바로 옆까지 (행정동 이름이라 주소에는 다른 이름으로 나오는 곳)
         */
        fun rule(q: String, strict: Boolean): ((String, Double, Double) -> Boolean)? {
            val must = regionOf(key, listOf(q)) ?: region
            if (must == null && circle == null) return null
            return { a, la, ln -> (must == null || (if (strict) must.named(a) else must.ok(a, la, ln))) && (circle == null || kmBetween(circle.first, Pt(la, ln, "", "")) <= circle.second) }
        }
        val memo = HashMap<String, String>()   // 같은 검색을 두 번 묻지 않게
        val near = circle?.first ?: testNear ?: near0 ?: Loc.lastPt(ctx)
        // 업체/건물 이름이 있는 콜이면 "화성시 만세구" 같은 동네 이름 후보로 대충 찍지 않는다
        val specific = queries.firstOrNull()?.let { !isAreaOnly(it) } == true
        // 0) "청계동 457" 처럼 시·군 없이 동 이름만 있는 주소: 같은 이름의 동이 여러 도시에 있다 (의왕 청계동 / 화성 청계동).
        //    지금 내가 있는 도시에 그 동이 있으면 그쪽으로 — 번지를 찾으면 그 위치, 번지가 지도에 없으면 그 동 위치(대략)
        if (key.isNotEmpty() && near != null && circle == null) runCatching {
            val q = queries.firstOrNull { bareDong(it) }
            val city = if (q != null) myCity(ctx, near) else ""
            if (q != null && city.isNotEmpty()) {
                val ck0 = "$key|$q|" + "${(near.lat * 10).toInt()},${(near.lng * 10).toInt()}"
                cache[ck0]?.let { return it }
                kakao(key, "address", "$city $q")?.let { val r = it.copy(query = q); cache[ck0] = r; return r }
                val dong = q.trim().split(" ").first()
                kakao(key, "address", "$city $dong")?.let { val r = it.copy(label = "$city $dong (대략)", query = q); cache[ck0] = r; return r }
            }
        }
        // 1) 카카오로 후보를 차례로 (번지가 카카오에 없으면 가게 이름 후보로) — 2) 그래도 없으면 휴대폰 기본 위치 찾기
        //    (전에는 첫 후보를 카카오가 못 찾으면 바로 휴대폰 기본 찾기가 엉뚱한 곳을 잡았음)
        // 먼저 후보 전부를 '주소에 그 동네 이름이 있는 것'으로만 찾고, 하나도 없으면 바로 옆 동네까지
        // ("세류동 세류역 1번출구"가 옆 매교동 "…1번게이트"로 잡히지 않고 "세류동 세류역"으로)
        if (key.isNotEmpty()) for (strict in if (region != null) listOf(true, false) else listOf(false)) for (q in queries.take(6)) {
            if (specific && isAreaOnly(q)) continue
            val ck = "$key|$q|" + (near?.let { "${(it.lat * 10).toInt()},${(it.lng * 10).toInt()}" } ?: "") + tag
            cache[ck]?.let { return it }
            if (ck in misses) continue
            netErr.set(false)
            // 번지·도로명 주소는 그 자체로 정확하다 (경계에 있어 옆 동 이름으로 나와도 그곳)
            val rule = rule(q, strict && !hasAddrNumber(q))
            // 시·군이 안 적혔으면("중동 스타벅스") 첫 바퀴는 콜 받은 곳 근처만 — 전국에서 찾으면 부천 중동이 먼저 잡힌다
            val wide = !strict || near == null || queries.any { hasCity(it) }
            val pt = (if (hasAddrNumber(q)) kakao(key, "address", q, near, rule, region, memo) else null) ?: kakao(key, "keyword", q, near, rule, memo = memo) ?: (if (wide) kakao(key, "keyword", q, null, rule, memo = memo) else null)
                // 콜카드에서 이름 끝이 잘려 온 것 ("평택비전에듀포레푸르" ← …푸르지오): 끝 글자를 조금씩 빼고 다시 (동네가 맞는 결과만)
                ?: truncVariants(q).firstNotNullOfOrNull { v -> kakao(key, "keyword", v, near, rule, memo = memo) ?: if (wide) kakao(key, "keyword", v, null, rule, memo = memo) else null }?.copy(query = q)
            if (pt != null) { cache[ck] = pt; return pt }
            if (!strict && netErr.get() != true) kakaoMisses += ck
        }
        for (q in queries.take(6)) {
            if (specific && isAreaOnly(q)) continue
            val ck = "$key|$q|" + (near?.let { "${(it.lat * 10).toInt()},${(it.lng * 10).toInt()}" } ?: "") + tag
            cache[ck]?.let { return it }
            if (ck in misses) continue
            // 카카오 키가 있으면 카카오 먼저, 그래도 못 찾거나 키 오류면 휴대폰 기본 위치 찾기로
            netErr.set(false)
            val rule = rule(q, false)
            fun tryKakao() = if (key.isNotEmpty() && ck !in kakaoMisses) (if (hasAddrNumber(q)) kakao(key, "address", q, near, rule, region) else null) ?: kakao(key, "keyword", q, near, rule) ?: kakao(key, "keyword", q, null, rule) else null
            // 인터넷이 잠깐 끊겼으면 한 번 더
            val pt = (tryKakao() ?: if (netErr.get() == true) { netErr.set(false); Thread.sleep(400); tryKakao() } else null)
                // "중동 미향포차" 처럼 동 이름 + 카카오에 없는 가게: 같은 이름 동 중 내 위치에서 가장 가까운 곳 (대략)
                // (휴대폰 기본 찾기는 엉뚱한 도시의 중동을 잡았음 — 기사님: 용인 중동인데 위치 틀림)
                ?: (if (key.isNotEmpty() && near != null) leadingDong(q)?.takeIf { realDong(key, it) != false }?.let { nearestDong(key, it, near) }?.takeIf { circle == null || kmBetween(circle.first, it) <= circle.second } else null)
                // 휴대폰 기본 찾기도 콜에 적힌 동네가 맞을 때만
                ?: (near?.let { geocoder(ctx, q, it) } ?: geocoder(ctx, q))?.takeIf { p -> region?.ok(p.label, p.lat, p.lng) != false && (circle == null || kmBetween(circle.first, p) <= circle.second) }
            if (pt != null) { cache[ck] = pt; return pt }
            if (netErr.get() != true) misses += ck
        }
        if (!allowArea) return null
        // 가게 이름은 못 찾았지만 동네 이름은 있으면 그 동네 위치로 (대략)
        val ft = queries.firstOrNull()?.split(" ").orEmpty()
        // "충남 천안 서북구 쌍용동 …" 의 '천안'(시를 뺀 도시 이름)도 동네 이름 줄에 넣는다 (전에는 '충남'에서 멈춰 도 전체로 대략 찍음)
        val areaToks = ft.withIndex().takeWhile { (i, t) -> Regex("""(시|군|구|읍|면|동|리|가)$""").containsMatchIn(t) || t in PROVINCE_SHORT ||
            (i > 0 && ft[i - 1] in PROVINCE_SHORT && Regex("""^[가-힣]{2,3}$""").matches(t)) }.map { it.value }
        val area = areaToks.joinToString(" ").takeIf { it.isNotBlank() } ?: return null
        // 카카오 주소 찾기로 먼저 — 뒤에서부터 하나씩 줄여 가며 ("경기 수원시 평동 수원평동" → "경기 수원시 평동")
        if (key.isNotEmpty()) for (n in areaToks.size downTo 1) {
            val a = areaToks.take(n).joinToString(" ")
            // 한 단어만 남으면 "봉담읍"·"동탄구"처럼 읍·면·군·구일 때만 (동 이름 하나는 여러 도시에 있음)
            if (n == 1 && !Regex("""(읍|면|군|구)$""").containsMatchIn(a)) continue
            if (a.split(" ").last() !in PROVINCE_SHORT) kakao(key, "address", a)?.let { r ->
                // 동·읍·면까지 있으면 그 동 기준점 대신 장소가 몰린 가운데로 (인계동 청화대와 같은 방식)
                val b = if (Regex("""(동|읍|면|리|가)$""").containsMatchIn(a)) busyPoint(key, r.label) else null
                return (b?.let { r.copy(lat = it.lat, lng = it.lng) } ?: r).copy(label = "$a (대략)")
            }
        }
        return (near?.let { geocoder(ctx, area, it) } ?: geocoder(ctx, area))?.copy(label = "$area (대략)")
    }

    // ---- 실제 동네 이름인지 (법정동·행정동, 읍·면·리) — 카카오 주소 검색으로 확인하고 휴대폰에 저장 ----
    @Volatile private var appCtx: Context? = null
    private val realCache = ConcurrentHashMap<String, Boolean>()
    private fun dp(ctx: Context) = ctx.getSharedPreferences("realdong", Context.MODE_PRIVATE)

    /** true = 우리나라에 있는 동네, false = 없는 이름(가게 이름 등), null = 확인 못 함(인터넷 등) */
    fun realDong(key: String, name: String): Boolean? {
        realCache[name]?.let { return it }
        appCtx?.let { c -> if (dp(c).contains(name)) return dp(c).getBoolean(name, true).also { realCache[name] = it } }
        if (key.isEmpty()) return null
        val r = runCatching {
            val url = URL("https://dapi.kakao.com/v2/local/search/address.json?size=30&query=" + URLEncoder.encode(name, "UTF-8"))
            val con = url.openConnection() as HttpURLConnection
            con.setRequestProperty("Authorization", "KakaoAK $key")
            con.connectTimeout = 5000; con.readTimeout = 5000
            if (con.responseCode != 200) return null
            val docs = JSONObject(con.inputStream.bufferedReader().use { it.readText() }).getJSONArray("documents")
            (0 until docs.length()).map { docs.getJSONObject(it) }.any { d ->
                val a = d.optJSONObject("address")
                d.optString("address_name").split(" ").lastOrNull() == name ||
                    a?.optString("region_3depth_name") == name || a?.optString("region_3depth_h_name") == name ||
                    a?.optString("region_3depth_name")?.split(" ")?.contains(name) == true
            }
        }.getOrNull() ?: return null
        realCache[name] = r
        appCtx?.let { c -> dp(c).edit().putBoolean(name, r).apply() }
        return r
    }

    /** "중동 미향포차" → "중동": 시·군·구 없이 동·읍·면 이름으로 시작하고 뒤에 이름이 붙은 검색어의 그 동 이름 */
    fun leadingDong(q: String): String? {
        val t = q.trim().split(Regex("""\s+"""))
        if (t.size < 2 || !Regex("""^[가-힣]{1,5}\d?(동|읍|면|리)$""").matches(t[0])) return null
        if (t.drop(1).any { Regex("""[가-힣](시|군|구)$""").containsMatchIn(it) || it in PROVINCE_SHORT }) return null
        // "봉담읍 상리 45": 리까지 적혀 있으면 읍·면이 아니라 그 리로
        if (t.size > 2 && Regex("""(읍|면)$""").containsMatchIn(t[0]) && Regex("""^[가-힣]{1,5}\d?리$""").matches(t[1])) return "${t[0]} ${t[1]}"
        return t[0]
    }

    /** 같은 이름의 동이 여러 도시에 있을 때 내 위치에서 가장 가까운 곳 (라벨에 '(대략)') */
    fun nearestDong(key: String, dong: String, near: Pt): Pt? = runCatching {
        val url = URL("https://dapi.kakao.com/v2/local/search/address.json?size=30&query=" + URLEncoder.encode(dong, "UTF-8"))
        val con = url.openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "KakaoAK $key")
        con.connectTimeout = 5000; con.readTimeout = 5000
        if (con.responseCode != 200) return null
        val docs = JSONObject(con.inputStream.bufferedReader().use { it.readText() }).getJSONArray("documents")
        val pts = (0 until docs.length()).map { docs.getJSONObject(it) }
            .filter { d -> (" " + d.optString("address_name")).endsWith(" $dong") }
            .map { d -> Pt(d.getString("y").toDouble(), d.getString("x").toDouble(), d.optString("address_name") + " (대략)", dong) }
        // 너무 멀면(50km 넘게) 내 근처 동이 아니라서 쓰지 않는다
        val p = pts.minByOrNull { kmBetween(it, near) }?.takeIf { kmBetween(it, near) <= 50.0 } ?: return null
        // 카카오의 동 기준점은 동 경계 쪽으로 치우친 일이 있다 (인계동 기준점이 나혜석거리에서 1km 넘게 떨어짐 — 기사님: 위치 진짜 못 잡네)
        // → 지도에 없는 가게는 보통 번화가에 있으니, 그 동 안 장소들이 몰린 가운데로
        busyPoint(key, p.label.removeSuffix(" (대략)"))?.let { b -> p.copy(lat = b.lat, lng = b.lng) } ?: p
    }.getOrNull()

    /** "경기 수원시 팔달구 인계동" 안의 장소들(카카오 키워드 검색)이 몰린 가운데 (가운데 값). 장소가 3곳 안 되면 null */
    fun busyPoint(key: String, region: String): Pt? = runCatching {
        val toks = region.trim().split(" ")
        if (toks.size < 2) return null
        val con = URL("https://dapi.kakao.com/v2/local/search/keyword.json?size=15&query=" + URLEncoder.encode(region, "UTF-8")).openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "KakaoAK $key")
        con.connectTimeout = 5000; con.readTimeout = 5000
        if (con.responseCode != 200) return null
        val docs = JSONObject(con.inputStream.bufferedReader().use { it.readText() }).getJSONArray("documents")
        val head = toks.dropLast(1).joinToString(" ")
        val inDong = (0 until docs.length()).map { docs.getJSONObject(it) }.filter { d ->
            val a = d.optString("address_name"); a.startsWith(head) && a.removePrefix(head).trim().split(" ").firstOrNull() == toks.last()
        }
        if (inDong.size < 3) return null
        val la = inDong.map { it.getString("y").toDouble() }.sorted(); val lo = inDong.map { it.getString("x").toDouble() }.sorted()
        Pt(la[la.size / 2], lo[lo.size / 2], region, region)
    }.getOrNull()

    internal fun kmBetween(a: Pt, b: Pt): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat); val dLng = Math.toRadians(b.lng - a.lng)
        val h = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(a.lat)) * Math.cos(Math.toRadians(b.lat)) * Math.sin(dLng / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }

    /** 시·군·구 없이 "청계동 457", "보통리 76-1" 처럼 동·리 이름 + 번지로 된 주소인지 (가게 이름이 붙은 "가락동 다농마트"는 아님) */
    fun bareDong(q: String): Boolean {
        val t = q.trim().split(Regex("""\s+"""))
        if (t.size < 2 || !Regex("""^[가-힣]{2,5}\d?(동|리|가)$""").matches(t[0])) return false
        if (!Regex("""^산?\d""").containsMatchIn(t[1])) return false
        return t.none { Regex("""[가-힣](시|군|구)$""").containsMatchIn(it) || it in PROVINCE_SHORT }
    }

    private val cityCache = ConcurrentHashMap<String, String>()
    /** 내가 있는 시·군 이름 ("화성시") */
    private fun myCity(ctx: Context, near: Pt): String =
        cityCache.getOrPut("${(near.lat * 20).toInt()},${(near.lng * 20).toInt()}") {
            areaName(ctx, near.lat, near.lng).split(" ").firstOrNull { Regex("""[가-힣](시|군)$""").containsMatchIn(it) }.orEmpty()
        }

    /**
     * 좌표 → 동네 이름 ("수원시 영통구 영통동"). 카카오 먼저, 안 되면 휴대폰 기본. 백그라운드에서 호출.
     */
    @Suppress("DEPRECATION")
    fun areaName(ctx: Context, lat: Double, lng: Double): String {
        val key = ctx.kakaoKey.trim()
        if (key.isNotEmpty()) runCatching {
            val con = URL("https://dapi.kakao.com/v2/local/geo/coord2regioncode.json?x=$lng&y=$lat").openConnection() as HttpURLConnection
            con.setRequestProperty("Authorization", "KakaoAK $key")
            con.connectTimeout = 5000; con.readTimeout = 5000
            val docs = JSONObject(con.inputStream.bufferedReader().use { it.readText() }).getJSONArray("documents")
            // H = 행정동, B = 법정동 — 법정동(주소에 쓰는 이름) 우선
            val d = (0 until docs.length()).map { docs.getJSONObject(it) }.let { l -> l.firstOrNull { it.optString("region_type") == "B" } ?: l.firstOrNull() }
            if (d != null) return listOf("region_2depth_name", "region_3depth_name").map { d.optString(it) }.filter { it.isNotBlank() }.joinToString(" ")
        }
        return runCatching {
            val a = askGeocoder { Geocoder(ctx, Locale.KOREA).getFromLocation(lat, lng, 1) }?.firstOrNull() ?: return ""
            listOfNotNull(a.locality ?: a.subAdminArea, a.subLocality, a.thoroughfare).distinct().joinToString(" ")
        }.getOrDefault("")
    }

    /** 마지막 위치 찾기 실패 이유 (문제 해결용) */
    @Volatile var lastError: String = ""
        set(v) { field = v; lastErrorAt = System.currentTimeMillis() }
    @Volatile var lastErrorAt: Long = 0L
    /** 방금(since 이후) 생긴 실패 이유만. 예전 인터넷 오류가 남아서 엉뚱한 이유로 보이지 않게 (기사님: 주소를 잘못 읽은 건데 인터넷 오류로 보임) */
    fun errorSince(since: Long): String = if (lastErrorAt >= since) lastError else ""

    /** "경기 평택 용이동 평택비전에듀포레푸르" → 마지막 이름에서 끝 글자 1~3개를 뺀 것들 (이름이 6글자 이상, 앞에 동네가 있을 때만) */
    fun truncVariants(q: String): List<String> {
        val toks = q.trim().split(Regex("""\s+"""))
        if (toks.size < 2) return emptyList()
        val name = toks.last()
        if (name.length < 6 || name.count { it in '가'..'힣' } < 5 || hasAddrNumber(q)) return emptyList()
        if (toks.dropLast(1).none { Regex("""[가-힣](시|군|구|읍|면|동|리|가)$""").containsMatchIn(it) }) return emptyList()
        val head = toks.dropLast(1).joinToString(" ")
        return (1..3).map { name.dropLast(it) }.filter { it.length >= 5 }.map { "$head $it" }
    }

    /** 검색어에 적힌 시·군 이름 ("경기 평택 용이동 …" → 평택, "화성시 …" → 화성) */
    fun cityOf(q: String): String? {
        val toks = q.trim().split(Regex("""\s+"""))
        toks.firstOrNull { Regex("""^[가-힣]{2,4}(시|군)$""").matches(it) }?.let { return it.dropLast(1) }
        val i = toks.indexOfFirst { it in PROVINCE_SHORT }
        val t = toks.getOrNull(i + 1)?.takeIf { i >= 0 && Regex("""^[가-힣]{2,3}$""").matches(it) && !Regex("""(구|동|읍|면|리)$""").containsMatchIn(it) }
        return t
    }

    @Suppress("DEPRECATION")
    private fun geocoder(ctx: Context, q: String, near: Pt? = null): Pt? = runCatching {
        if (!Geocoder.isPresent()) { lastError = "휴대폰 기본 위치 찾기 없음"; return null }
        val g = Geocoder(ctx, Locale.KOREA)
        val a = askGeocoder {
            if (near != null) g.getFromLocationName(q, 1, near.lat - 0.32, near.lng - 0.4, near.lat + 0.32, near.lng + 0.4)
            else g.getFromLocationName(q, 1)
        }?.firstOrNull() ?: return null
        // 한국 범위를 벗어난 엉뚱한 결과는 버림
        if (a.latitude !in 33.0..39.0 || a.longitude !in 124.0..132.0) return null
        val line = a.getAddressLine(0) ?: q
        // "경기도 화성시 팔탄면" 처럼 번지 없이 동네 이름에서 끝나면 대략적인 위치일 뿐이다.
        // 검색어가 업체/건물 이름이었다면 이 결과는 버리고 지도앱 검색에 맡긴다.
        if (isAreaOnly(line) && !isAreaOnly(q)) return null
        // 검색어에 '평택'이 있는데 서울 노원구를 주는 일이 있다 (기사님: 평택 용이동 아파트가 서울에 찍힘) → 시·군이 다르면 버림
        cityOf(q)?.let { c -> if (c !in line) return null }
        Pt(a.latitude, a.longitude, line, q)
    }.onFailure { lastError = "기본 위치 찾기 오류: ${it.javaClass.simpleName} ${it.message.orEmpty().take(60)}" }.getOrNull()

    private val AREA_END = Regex("""(시|군|구|읍|면|동|리|가|도|대한민국)$""")

    /** 숫자(번지) 없이 행정구역 이름으로만 이루어졌는지 */
    fun isAreaOnly(text: String): Boolean {
        val toks = text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        // 동 다음에 오는 '…리·…가·…면·…도'는 동네가 아니라 가게 이름 ("영통동 호텔발리", "인계동 명가")
        if (toks.zipWithNext().any { (a, b) -> a != "안동" && a.endsWith("동") && Regex("""(리|가|면|읍|도)$""").containsMatchIn(b) }) return false
        return toks.isNotEmpty() && text.none { it.isDigit() } && toks.all { AREA_END.containsMatchIn(it) || it in PROVINCE_SHORT }
    }

    private val PROVINCE_SHORT = setOf("서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주")

    /**
     * 검색어 앞쪽의 동네 이름(읍·면·군·구·시·동·리)에서 이름 부분만: "봉담읍 대박고기집" → "봉담", "이태원제1동 …" → "이태원".
     * 카카오 가게 검색은 동네 이름을 무시하고 다른 도시의 같은 이름 가게를 먼저 줄 때가 있어서 (봉담읍 대박고기집 → 수원 화서동 본가대박고기집)
     * 결과 주소에 이 이름이 있는지 확인한다. 숫자 붙은 행정동(광교1동)은 법정동 주소와 이름이 달라 확인하지 않는다.
     */
    /**
     * 주소 찾기는 번지·건물번호가 따로 적힌 진짜 주소일 때만 ("망포동 382-3", "언주로 202").
     * "종로6가 JW메리어트동대문스퀘어서울" 을 주소로 찾으면 '종로 6'(광화문 쪽)이 나와 엉뚱한 곳에 찍혔음 (기사님)
     */
    internal fun hasAddrNumber(q: String): Boolean = q.trim().split(Regex("""\s+""")).drop(1).any { Regex("""^\d+(-\d+)?(번지)?$""").matches(it) } || isAreaOnly(q)

    /**
     * @param isReal "…동/읍/면/리"가 우리나라에 실제로 있는 동네 이름인지 (카카오 주소 검색으로 확인, 저장해 둠).
     *               null 이면(인터넷 없음) 글자 모양으로만 짐작
     */
    internal fun regionStem(q: String, isReal: ((String) -> Boolean?)? = null): String? {
        val toks = q.trim().split(Regex("""\s+"""))
        val lead0 = toks.takeWhile { t -> t in PROVINCE_SHORT || Regex("""^[가-힣0-9]{2,}(시|군|구|읍|면|동|리)$""").matches(t) || Regex("""^[가-힣]{2}$""").matches(t) }
            .filter { Regex("""^[가-힣0-9]{2,}(시|군|구|읍|면|동|리)$""").matches(it) }
            // 가게 이름이 '…동'으로 끝나는 경우 ("율전동 국수파동", "고잔동 미향동"): 실제 동네가 아니면 뺀다
            .filter { t -> !Regex("""(동|읍|면|리)$""").containsMatchIn(t) || isReal?.invoke(t) != false }
            // 확인을 못 했으면: 동 이름 다음의 '…동'은 가게 이름으로 짐작
            .let { l -> if (isReal == null && l.size >= 2 && Regex("""(동|읍|면|리)$""").containsMatchIn(l[l.size - 2]) && l.last().endsWith("동")) l.dropLast(1) else l }
        // "수원시 수원평동" 처럼 앞 도시 이름이 붙은 동은 떼어 본다 ("수원평동" → "평동")
        val lead = lead0.mapIndexed { i, t ->
            val prev = lead0.getOrNull(i - 1)?.dropLast(1)
            if (prev != null && prev.length >= 2 && t.startsWith(prev) && t.length > prev.length + 1) t.removePrefix(prev) else t
        }
        // 이름이 두 글자 이상인 것 중 가장 자세한 것 ("평동"처럼 한 글자면 그 앞의 "수원시")
        val t = lead.lastOrNull { it.length >= 3 } ?: return null
        if ((t.endsWith("동") || t.endsWith("리")) && t.any { it.isDigit() }) return null
        return t.dropLast(1).takeIf { it.length >= 2 && it.all { ch -> ch in '가'..'힣' } }
    }

    /** @param rule 이 조건(주소 글자, 위도, 경도)에 맞는 결과만. @param prefer 주소 찾기에서 여러 곳이면 이 동네를 먼저 */
    private fun kakao(key: String, kind: String, q: String, near: Pt? = null, rule: ((String, Double, Double) -> Boolean)? = null, prefer: Region? = null, memo: HashMap<String, String>? = null): Pt? = runCatching {
        val nearQ = if (near != null && kind == "keyword") "&x=${near.lng}&y=${near.lat}&radius=20000" else ""
        val stem = if (kind == "keyword") regionStem(q) { realDong(key, it) } else null
        val url = URL("https://dapi.kakao.com/v2/local/search/$kind.json?size=${if (kind == "address") 30 else if (rule != null) 15 else if (stem != null) 10 else if (near != null) 5 else 1}$nearQ&query=" + URLEncoder.encode(q, "UTF-8"))
        val body = memo?.get(url.toString()) ?: run {
            val con = url.openConnection() as HttpURLConnection
            con.setRequestProperty("Authorization", "KakaoAK $key")
            con.connectTimeout = 5000; con.readTimeout = 5000
            val code = con.responseCode
            if (code != 200) {
                val err = runCatching { con.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                lastError = kakaoError(code, err)
                netErr.set(true)
                return null
            }
            con.inputStream.bufferedReader().use { it.readText() }
        }.also { memo?.put(url.toString(), it) }
        val docs = JSONObject(body).getJSONArray("documents")
        // 검색어에 적힌 동네와 주소가 맞는 결과만 (없으면 못 찾음 — 엉뚱한 도시로 안내하지 않게)
        fun la(d: JSONObject) = d.getString("y").toDouble()
        fun lo(d: JSONObject) = d.getString("x").toDouble()
        // 주소 찾기 결과에는 지번·행정동 이름이 안쪽 칸에 따로 있다
        fun addr(d: JSONObject) = listOf(d.optString("address_name"), d.optString("road_address_name"), d.optJSONObject("address")?.optString("address_name").orEmpty(),
            d.optJSONObject("address")?.optString("region_3depth_h_name").orEmpty(), d.optJSONObject("road_address")?.optString("region_3depth_name").orEmpty()).joinToString(" ")
        val ok = (0 until docs.length()).map { docs.getJSONObject(it) }.filter { d ->
            (stem == null || (d.optString("address_name") + " " + d.optString("road_address_name")).contains(stem)) && (rule == null || rule(addr(d), la(d), lo(d)))
        }
        // "중앙로 12"처럼 여러 도시에 있는 주소: 콜에 적힌 동네 → 콜 받은 곳에서 가까운 곳 순서로
        val first = (if (kind == "address" && ok.size > 1) {
            val inRegion = prefer?.let { p -> ok.filter { p.ok(addr(it), la(it), lo(it)) } }.orEmpty().ifEmpty { ok }
            if (near != null && !hasCity(q)) inRegion.minByOrNull { kmBetween(Pt(la(it), lo(it), "", ""), near) } else inRegion.firstOrNull()
        } else ok.firstOrNull()) ?: return null
        // 같은 동네에 같은 이름이 여러 곳이면 (매탄동 성일아파트가 1199번지·810-4번지 두 곳) 내 위치에서 가까운 곳으로
        // (기사님: 매탄동 성일아파트가 여기가 아닌데 — 콜은 보통 내 근처에서 오니까)
        fun nm(d: JSONObject) = d.optString("place_name").replace(Regex("""\s+"""), "")
        val same = if (near != null && kind == "keyword") ok.filter { nm(it) == nm(first) && nm(it).isNotEmpty() } else emptyList()
        val doc = if (same.size > 1) same.minBy { kmBetween(Pt(it.getString("y").toDouble(), it.getString("x").toDouble(), "", ""), near!!) } else first
        val label = doc.optString("place_name").ifEmpty { doc.optString("address_name") }
        Pt(doc.getString("y").toDouble(), doc.getString("x").toDouble(), label, q)
    }.onFailure {
        netErr.set(true)
        lastError = "카카오 연결 오류(인터넷 확인): ${it.javaClass.simpleName} ${it.message.orEmpty().take(60)}"
    }.getOrNull()

    /** 카카오 오류 코드를 알아듣기 쉬운 말로 */
    fun kakaoError(code: Int, body: String): String {
        val msg = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
        return when {
            code == 401 -> "카카오 키가 틀렸어요 (401) — REST API 키를 다시 복사해 넣어주세요"
            code == 403 && ("OPEN_MAP_AND_LOCAL" in body || "disabled" in body) ->
                "카카오맵 사용 설정이 꺼져 있어요 (403) — 카카오 개발자 사이트 → 내 앱 → 카카오맵 → 사용 설정 ON"
            code == 403 -> "카카오 사용 권한 없음 (403) $msg"
            code == 429 -> "카카오 하루 사용량 초과 (429)"
            else -> "카카오 오류 ($code) $msg"
        }.trim()
    }

    /** 설정의 [카카오 키 시험] — 결과를 사람 말로 돌려준다 (백그라운드에서 호출) */
    fun testKey(key: String): String = runCatching {
        if (key.isBlank()) return "키 칸이 비어 있어요"
        val con = URL("https://dapi.kakao.com/v2/local/search/keyword.json?size=1&query=" + URLEncoder.encode("수원역", "UTF-8"))
            .openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "KakaoAK ${key.trim()}")
        con.connectTimeout = 7000; con.readTimeout = 7000
        val code = con.responseCode
        if (code != 200) return kakaoError(code, runCatching { con.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty())
        val doc = JSONObject(con.inputStream.bufferedReader().use { it.readText() }).getJSONArray("documents").optJSONObject(0)
        if (doc == null) "키는 맞는데 검색 결과가 없어요" else "✅ 카카오 키 정상!\n'수원역' 검색 → ${doc.optString("place_name")}\n(${doc.optString("address_name")})"
    }.getOrElse { "카카오에 연결 못 했어요 (인터넷 확인): ${it.javaClass.simpleName} ${it.message.orEmpty().take(60)}" }
}

