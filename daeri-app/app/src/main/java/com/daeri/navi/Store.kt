package com.daeri.navi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** 현재 콜, 받은 콜 목록, 운행일지, 설정값을 휴대폰 안에만 저장한다. */
object Store {
    private const val PREFS = "daeri"
    private const val CALLS_FILE = "calls.json"
    private const val MAX_DUMPS = 80

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- 현재 콜 / 받은 콜 목록 ----------------
    fun current(ctx: Context): CallInfo? =
        p(ctx).getString("current", null)?.let { runCatching { fromJson(JSONObject(it)) }.getOrNull() }

    /** 콜·기록이 바뀌면 불림 (화면을 보고 있는 동안 목록을 바로 새로 그리려고) */
    @Volatile var onChange: (() -> Unit)? = null

    // ---------------- 뒤에서 저장 ----------------
    /** 파일 쓰기만 하는 줄 — 콜이 많이 쌓여도 콜카드 읽기가 파일 저장을 기다리지 않게 (기사님: 콜 읽는 시간이 너무 느려) */
    private val saver = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "daeri-save").apply { isDaemon = true } }
    internal fun later(job: () -> Unit) { saver.execute { runCatching(job) } }
    /** 맡겨 둔 저장이 모두 끝날 때까지 기다린다 (시험용) */
    internal fun flush() { saver.submit {}.get() }

    /** takenAt = 콜을 실제로 잡은(배정된) 시각. 콜카드를 보고 한참 뒤에 잡기도 해서 카드를 처음 본 시각과 따로 받는다. 0 = 카드를 읽은 시각 그대로 */
    fun setCurrent(ctx: Context, c0: CallInfo?, takenAt: Long = 0L) {
        if (c0 == null) { synchronized(histLock) { p(ctx).edit().remove("current").apply() }; return }
        // 받은 콜 목록: 개수 제한 없음 (목록삭제 전까지 전부 보관).
        // 시간순 고정 — 이미 있는 콜(목록에서 다시 열었거나 같은 콜을 또 읽음)은 제자리에서 내용만 바꾸고 처음 받은 시각 유지
        // 다시 읽은 화면에 요금 등이 안 보였으면 먼저 읽어 둔 값을 지우지 않는다
        val c = synchronized(histLock) {
            val hist = history(ctx)
            val same = hist.indexOfFirst { it.key == c0.key && abs(it.capturedAt - c0.capturedAt) < 12 * 3600_000L && !it.fareDiffers(c0) }
            val c = if (same >= 0) c0.filledFrom(hist[same]) else c0
            p(ctx).edit().putString("current", toJson(c).toString()).apply()
            val newHist = if (same >= 0) hist.toMutableList().also { it[same] = c.copy(capturedAt = hist[same].capturedAt) }
                          else listOf(c) + hist
            writeHistory(ctx, newHist.sortedByDescending { it.capturedAt })
            // 새 콜이 들어올 때 오래된 콜 정리 (설정에서 켠 경우만)
            if (same < 0) runCatching { pruneOldCalls(ctx) }
            c
        }
        if (c.accepted) recordAccepted(ctx, c, takenAt)
        onChange?.invoke()
        // 콜 포인트 기록 (목록삭제와 상관없이 따로 쌓임)
        runCatching { CallPoints.upsert(ctx, c) }
    }

    /**
     * 요금을 못 읽은 콜: 저장해 둔 '읽은 글자'에서 같은 콜 화면을 다시 분석해 요금 등을 채운다.
     * 찾으면 채운 콜, 못 찾으면 그대로
     */
    fun fillFromDumps(ctx: Context, c: CallInfo): CallInfo {
        if (c.fare.isNotEmpty()) return c
        for ((app, _, body) in dumps(ctx)) {
            if (c.source.isNotEmpty() && !app.startsWith(c.source)) continue
            val lines = body.split("\n").map { it.removePrefix("• ").replace(" ⏎ ", "\n") }
            val got = CallParser.parse(lines, c.source, allowFreeText = false) ?: continue
            if (got.key == c.key && got.fare.isNotEmpty()) return c.filledFrom(got)
        }
        return c
    }

    // 받은 콜 목록은 콜이 많이 쌓여도 느려지지 않게 별도 파일 + 메모리 캐시
    /**
     * 지금 콜·받은 콜 목록을 읽고 고쳐 쓰는 동안 잡는다 (화면 읽기·주소 찾기·말풍선 계산이 동시에 고쳐도 새 콜이 빠지지 않게).
     * 잡는 순서는 늘 tripLock → histLock
     */
    private val histLock = Any()
    @Volatile private var histCache: List<CallInfo>? = null
    private fun callsFile(ctx: Context) = java.io.File(ctx.filesDir, CALLS_FILE)

    fun history(ctx: Context): List<CallInfo> = synchronized(histLock) {
        histCache?.let { return it }
        val f = callsFile(ctx)
        val legacy = !f.exists() && p(ctx).contains("history")   // 예전 버전 저장분 옮기기
        val text = when {
            f.exists() -> runCatching { f.readText() }.getOrDefault("[]")
            legacy -> p(ctx).getString("history", "[]").orEmpty()
            else -> "[]"
        }
        val list = runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        histCache = list
        if (legacy) { writeHistory(ctx, list); p(ctx).edit().remove("history").apply() }
        list
    }

    private fun writeHistory(ctx: Context, list: List<CallInfo>) = synchronized(histLock) {
        histCache = list
        // 파일에는 뒤에서 쓴다. 쓰기 전에 또 바뀌면 마지막 것만 한 번
        val first = histToSave == null
        histToSave = callsFile(ctx) to list
        if (first) later { saveHistory() }
    }
    private var histToSave: Pair<java.io.File, List<CallInfo>>? = null
    private fun saveHistory() {
        val (f, list) = synchronized(histLock) { histToSave.also { histToSave = null } } ?: return
        val text = JSONArray().apply { list.forEach { put(toJson(it, trimNotes = true)) } }.toString()
        val tmp = java.io.File(f.parentFile, "$CALLS_FILE.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) f.writeText(text)
    }

    /** 콜카드가 덜 그려졌을 때 읽어 둔 콜을 받은 콜 목록·콜 포인트에서 뺀다 (바로 뒤에 다 그려진 콜을 넣음). 잡은 콜은 안 뺀다 */
    fun dropHalf(ctx: Context, c: CallInfo) {
        synchronized(histLock) {
            val hist = history(ctx)
            val keep = hist.filterNot { it.key == c.key && it.capturedAt == c.capturedAt && !it.accepted }
            if (keep.size != hist.size) writeHistory(ctx, keep)
        }
        CallPoints.removeIf(ctx) { it.key == c.key && it.at == c.capturedAt && !it.accepted }
    }

    fun clearHistory(ctx: Context) = writeHistory(ctx, emptyList())

    // ---------------- 운행일지 ----------------
    /**
     * 운행일지 한 건. 수입 = 요금 + 경유비 + 팁, 지출 = 수수료 + 보험료 + 톨비(transport 칸) + 교통비(ride 칸) + 원천징수
     */
    data class Trip(
        val id: Long, val time: Long,
        val origin: String = "", val via: String = "", val dest: String = "",
        val program: String = "",
        val fare: Int = 0, val viaFee: Int = 0, val tip: Int = 0,
        val commission: Int = 0, val insurance: Int = 0, val transport: Int = 0, val transportMode: String = "",
        val memo: String = "", val callKey: String = "",
        /** false = 자동운행기록에만 있음(일지에 추가 전), true = 운행일지에 들어감 */
        val confirmed: Boolean = true,
        /** 콜을 읽은 대리 앱 패키지 (아이콘 표시용) */
        val pkg: String = "",
        /** "탁송" 또는 "대리" (예전 기록은 빈칸 = 대리) */
        val kind: String = "",
        /** 콜 받은 곳 (내 위치의 동네 이름 + 좌표) */
        val recvArea: String = "", val recvLat: Double = 0.0, val recvLng: Double = 0.0,
        /** 카카오 단독배정: "프로 단독배정" / "단독배정" / "" */
        val solo: String = "",
        /** 추천가 콜 / 제휴 콜 (카카오) */
        val rec: Boolean = false, val partner: Boolean = false,
        /** 카카오 귀가지원콜 */
        val homeCall: Boolean = false,
        /** 카카오 T 전화 콜 */
        val tcall: Boolean = false,
        /** 원천징수 (2026년까지 받은 돈 3.3%, 2027년부터 2.2%. 업체가 떼고 주는 세금) — 지출에 들어감 */
        val tax: Int = 0,
        /** 실제 운행 시작·종료 시각 (대리 앱의 운행 시작·종료 버튼/화면을 읽어 기록, 모르면 0) */
        val startAt: Long = 0L, val endAt: Long = 0L,
        /** 카카오 법인 콜 (표시만) */
        val corp: Boolean = false,
        /** 이 콜 때문에 쓴 교통비 (손님에게 가는 택시·킥보드 등). 홈의 '오늘 교통비'(하루 단위)와는 따로 */
        val ride: Int = 0,
    ) {
        /** 실제 운행 시간(분). 시작·종료를 둘 다 알 때만, 아니면 0 */
        val driveMin get() = if (startAt > 0 && endAt > startAt) ((endAt - startAt + 30_000) / 60_000).toInt() else 0
        /** 콜 잡고 운행 시작까지 (분) — 화면에 보이는 시:분끼리 뺀 값. 시작 시각을 모르면 0 */
        val pickupMin get() = if (startAt > time) (startAt / 60_000 - time / 60_000).toInt() else 0
        val isTakson get() = kind == "탁송"
        val income get() = fare + viaFee + tip
        val expense get() = commission + insurance + transport + ride + tax
        val net get() = income - expense
        val title get() = listOf(origin, dest).filter { it.isNotBlank() }.joinToString(" → ")
    }

    /** 운행일지 읽기/쓰기는 한 번에 하나씩 (콜 읽기와 화면이 동시에 고쳐서 기록이 빠지는 일 방지) */
    val tripLock = Any()

    /** 깨진 기록이 하나 있어도 나머지는 그대로 읽는다. 전체가 깨졌으면 직전 상태에서 읽는다 */
    fun trips(ctx: Context): List<Trip> = synchronized(tripLock) {
        fun parse(raw: String?): List<Trip>? = runCatching {
            val arr = JSONArray(raw ?: "[]")
            (0 until arr.length()).mapNotNull { i -> runCatching { tripFromJson(arr.getJSONObject(i)) }.getOrNull() }
        }.getOrNull()
        parse(p(ctx).getString("trips", "[]")) ?: parse(p(ctx).getString("trips_prev", "[]")) ?: emptyList()
    }

    private fun tripFromJson(o: JSONObject): Trip =
                if (o.has("fare")) Trip(
                    o.getLong("id"), o.getLong("time"),
                    o.optString("origin"), o.optString("via"), o.optString("dest"), o.optString("program"),
                    o.optInt("fare"), o.optInt("viaFee"), o.optInt("tip"),
                    o.optInt("commission"), o.optInt("insurance"), o.optInt("transport"), o.optString("transportMode"),
                    o.optString("memo"), o.optString("key"),
                    o.optBoolean("ok", true), o.optString("pkg"), o.optString("kind"),
                    o.optString("recvArea"), o.optDouble("recvLat", 0.0), o.optDouble("recvLng", 0.0),
                    o.optString("solo"), o.optBoolean("rec"), o.optBoolean("partner"), o.optBoolean("home"), o.optBoolean("tcall"), o.optInt("tax"),
                    o.optLong("startAt"), o.optLong("endAt"), o.optBoolean("corp"), o.optInt("ride"),
                ) else {
                    // 예전 형식(수입/지출/제목)에서 옮기기
                    val title = o.optString("title")
                    Trip(
                        o.getLong("id"), o.getLong("time"),
                        origin = title.substringBefore(" → ", title), dest = if (" → " in title) title.substringAfter(" → ") else "",
                        program = o.optString("memo"), fare = o.optInt("in"), commission = o.optInt("out"), callKey = o.optString("key"),
                    )
                }

    private fun tripToJson(t: Trip) = JSONObject().apply {
        put("id", t.id); put("time", t.time)
        put("origin", t.origin); put("via", t.via); put("dest", t.dest); put("program", t.program)
        put("fare", t.fare); put("viaFee", t.viaFee); put("tip", t.tip)
        put("commission", t.commission); put("insurance", t.insurance); put("transport", t.transport)
        put("transportMode", t.transportMode); put("memo", t.memo); put("key", t.callKey)
        put("ok", t.confirmed); put("pkg", t.pkg); put("kind", t.kind)
        if (t.solo.isNotEmpty()) put("solo", t.solo)
        if (t.rec) put("rec", true)
        if (t.partner) put("partner", true)
        if (t.tcall) put("tcall", true)
        if (t.corp) put("corp", true)
        if (t.homeCall) put("home", true)
        if (t.tax > 0) put("tax", t.tax)
        if (t.ride > 0) put("ride", t.ride)
        if (t.startAt > 0) put("startAt", t.startAt)
        if (t.endAt > 0) put("endAt", t.endAt)
        if (t.recvArea.isNotEmpty() || t.recvLat != 0.0) { put("recvArea", t.recvArea); put("recvLat", t.recvLat); put("recvLng", t.recvLng) }
    }

    private fun saveTrips(ctx: Context, list: List<Trip>) = synchronized(tripLock) {
        val arr = JSONArray()
        list.sortedBy { it.time }.forEach { arr.put(tripToJson(it)) }
        val old = p(ctx).getString("trips", "[]").orEmpty()
        backupSnapshot(ctx, old)
        // commit(): 바로 디스크에 써서 앱이 갑자기 꺼져도 안 날아가게
        p(ctx).edit().putString("trips_prev", old).putString("trips", arr.toString()).commit()
        Unit
    }

    // ---------------- 운행일지 자동 백업 (30일) ----------------
    private fun backupDir(ctx: Context) = java.io.File(ctx.filesDir, "backup").apply { mkdirs() }

    /** 바뀌기 전 상태를 시간 단위 파일로 남긴다 (그 시간 첫 변경 때 한 번) */
    private fun backupSnapshot(ctx: Context, oldJson: String) {
        runCatching {
            if (oldJson.length < 5) return  // 비어 있으면 남길 필요 없음
            val name = "trips-" + java.text.SimpleDateFormat("yyyyMMdd-HH", java.util.Locale.KOREA).format(java.util.Date()) + ".json"
            val f = java.io.File(backupDir(ctx), name)
            if (!f.exists()) f.writeText(oldJson)
            val monthAgo = System.currentTimeMillis() - 30L * 24 * 3600_000L
            backupDir(ctx).listFiles()?.filter { it.lastModified() < monthAgo }?.forEach { it.delete() }
        }
    }

    data class Backup(val file: java.io.File, val label: String, val confirmed: Int, val pending: Int)

    /** 되살릴 수 있는 백업 목록 (최신 먼저) */
    fun backups(ctx: Context): List<Backup> {
        val fmtIn = java.text.SimpleDateFormat("yyyyMMdd-HH", java.util.Locale.KOREA)
        val fmtOut = java.text.SimpleDateFormat("M월 d일 H시 무렵", java.util.Locale.KOREA)
        return (backupDir(ctx).listFiles()?.toList().orEmpty()).sortedByDescending { it.name }.mapNotNull { f ->
            val list = runCatching {
                val arr = JSONArray(f.readText())
                (0 until arr.length()).mapNotNull { i -> runCatching { tripFromJson(arr.getJSONObject(i)) }.getOrNull() }
            }.getOrNull() ?: return@mapNotNull null
            val label = runCatching { fmtOut.format(fmtIn.parse(f.name.removePrefix("trips-").removeSuffix(".json"))!!) }.getOrDefault(f.name)
            Backup(f, label, list.count { it.confirmed }, list.count { !it.confirmed })
        }
    }

    /** 백업에만 있는 기록을 지금 기록에 더한다 (지금 기록은 그대로) → 더한 건수 */
    fun mergeBackup(ctx: Context, b: Backup): Int = synchronized(tripLock) {
        val arr = runCatching { JSONArray(b.file.readText()) }.getOrNull() ?: return 0
        val fromBackup = (0 until arr.length()).mapNotNull { i -> runCatching { tripFromJson(arr.getJSONObject(i)) }.getOrNull() }
        val now = trips(ctx)
        val ids = now.map { it.id }.toSet()
        val add = fromBackup.filter { it.id !in ids }
        if (add.isNotEmpty()) saveTrips(ctx, now + add)
        add.size
    }

    // ---------------- 오늘 교통비 (퇴근·콜 사이 이동: 버스·택시·킥보드…) ----------------
    data class Transit(val amount: Int, val mode: String, val at: Long)

    /** kind = "transit"(교통비) 또는 "food"(식비) — 같은 모양으로 따로 저장 */
    private fun transitAll(ctx: Context, kind: String = "transit"): JSONObject = runCatching { JSONObject(p(ctx).getString(kind, "{}")) }.getOrDefault(JSONObject())

    // ---------- 내 지도 메모 (화장실·쪽문·기타 위치에 글) ----------
    data class Memo(val id: Long, val lat: Double, val lng: Double, val kind: String, val text: String, val at: Long)
    val MEMO_KINDS = listOf("화장실", "쪽문", "기타")
    private val memoLock = Any()

    fun memos(ctx: Context): List<Memo> = synchronized(memoLock) {
        runCatching {
            val a = JSONArray(ctx.getSharedPreferences("memos", Context.MODE_PRIVATE).getString("list", null)
                ?: runCatching { java.io.File(ctx.filesDir, "memos.json").readText() }.getOrDefault("[]"))
            (0 until a.length()).map { a.getJSONObject(it).let { o -> Memo(o.getLong("id"), o.getDouble("lat"), o.getDouble("lng"), o.optString("kind", "기타"), o.optString("text"), o.optLong("at")) } }
        }.getOrDefault(emptyList())
    }

    private fun writeMemos(ctx: Context, list: List<Memo>) {
        val json = JSONArray(list.map { m -> JSONObject().put("id", m.id).put("lat", m.lat).put("lng", m.lng).put("kind", m.kind).put("text", m.text).put("at", m.at) }).toString()
        ctx.getSharedPreferences("memos", Context.MODE_PRIVATE).edit().putString("list", json).apply()
        // 파일로도 한 벌 (저장값이 깨졌을 때 되살리기용)
        runCatching { java.io.File(ctx.filesDir, "memos.json").writeText(json) }
    }

    /** 새 글이면 추가, 같은 id 가 있으면 고침 */
    fun saveMemo(ctx: Context, m: Memo) = synchronized(memoLock) {
        val list = memos(ctx)
        writeMemos(ctx, if (list.any { it.id == m.id }) list.map { if (it.id == m.id) m else it } else list + m)
    }

    fun deleteMemo(ctx: Context, id: Long) = synchronized(memoLock) { writeMemos(ctx, memos(ctx).filter { it.id != id }) }

    /** 그날(영업일 "yyyy-MM-dd")에 쓴 교통비(kind="food"면 식비) 목록 */
    fun transit(ctx: Context, day: String, kind: String = "transit"): List<Transit> = runCatching {
        val a = transitAll(ctx, kind).optJSONArray(day) ?: return emptyList()
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Transit(o.optInt("a"), o.optString("m"), o.optLong("t")) } }
    }.getOrDefault(emptyList())

    fun transitSum(ctx: Context, day: String, kind: String = "transit"): Int = transit(ctx, day, kind).sumOf { it.amount }
    /** 그 달("yyyy-MM") 교통비(식비) 합계 */
    fun transitMonthSum(ctx: Context, ym: String, kind: String = "transit"): Int {
        val all = transitAll(ctx, kind)
        return all.keys().asSequence().filter { it.startsWith(ym) }.sumOf { transitSum(ctx, it, kind) }
    }

    private fun saveTransit(ctx: Context, day: String, list: List<Transit>, kind: String = "transit") {
        val all = transitAll(ctx, kind)
        if (list.isEmpty()) all.remove(day)
        else all.put(day, JSONArray().apply { list.forEach { put(JSONObject().put("a", it.amount).put("m", it.mode).put("t", it.at)) } })
        p(ctx).edit().putString(kind, all.toString()).apply()
    }

    fun addTransit(ctx: Context, day: String, amount: Int, mode: String, kind: String = "transit") {
        if (amount <= 0) return
        saveTransit(ctx, day, transit(ctx, day, kind) + Transit(amount, mode, System.currentTimeMillis()), kind)
    }

    fun removeTransit(ctx: Context, day: String, index: Int, kind: String = "transit") =
        saveTransit(ctx, day, transit(ctx, day, kind).filterIndexed { i, _ -> i != index }, kind)

    /** 식비 넣기 켜짐/꺼짐 (설정). 끄면 홈·날짜 화면에서 식비 칸이 숨고 순익에서도 안 뺀다 (넣어 둔 식비는 지우지 않고 남겨 둠 → 다시 켜면 그대로) */
    var Context.useFood: Boolean
        get() = p(this).getBoolean("useFood", true)
        set(v) = p(this).edit().putBoolean("useFood", v).apply()

    /** 식비 (그날 순익에서 뺌). 식비 넣기를 꺼 두면 0 */
    fun foodSum(ctx: Context, day: String) = if (ctx.useFood) transitSum(ctx, day, "food") else 0
    fun foodMonthSum(ctx: Context, ym: String) = if (ctx.useFood) transitMonthSum(ctx, ym, "food") else 0

    // ---------------- 삭제된 기록 (되살리기 가능) ----------------
    data class Trashed(val trip: Trip, val deletedAt: Long, val reason: String)

    /** 휴지통: 지운 날부터 30일 지나면 안 보이고, 다음에 휴지통이 바뀔 때 완전히 지워진다 */
    fun trash(ctx: Context): List<Trashed> = runCatching {
        val monthAgo = System.currentTimeMillis() - 30L * 24 * 3600_000L
        val arr = JSONArray(p(ctx).getString("tripTrash", "[]"))
        (0 until arr.length()).map { i ->
            arr.getJSONObject(i).let { o -> Trashed(tripFromJson(o.getJSONObject("trip")), o.optLong("at"), o.optString("why")) }
        }.filter { it.deletedAt > monthAgo }
    }.getOrDefault(emptyList())

    private fun saveTrash(ctx: Context, list: List<Trashed>) {
        val monthAgo = System.currentTimeMillis() - 30L * 24 * 3600_000L
        val arr = JSONArray()
        list.filter { it.deletedAt > monthAgo }.sortedByDescending { it.deletedAt }.take(300).forEach { x ->
            arr.put(JSONObject().put("trip", tripToJson(x.trip)).put("at", x.deletedAt).put("why", x.reason))
        }
        p(ctx).edit().putString("tripTrash", arr.toString()).apply()
    }

    /** 기록을 지우지 않고 '삭제된 기록'으로 옮긴다 (30일 보관) */
    private fun moveToTrash(ctx: Context, gone: List<Trip>, reason: String) {
        if (gone.isEmpty()) return
        val now = System.currentTimeMillis()
        saveTrash(ctx, gone.map { Trashed(it, now, reason) } + trash(ctx))
    }

    fun restoreTrip(ctx: Context, id: Long) {
        val all = trash(ctx)
        val x = all.firstOrNull { it.trip.id == id } ?: return
        saveTrips(ctx, trips(ctx).filter { it.id != id } + x.trip)
        saveTrash(ctx, all.filter { it.trip.id != id })
    }

    fun purgeTrash(ctx: Context, id: Long) = saveTrash(ctx, trash(ctx).filter { it.trip.id != id })
    /** 휴지통에서 고른 것만 완전히 지우기 */
    fun purgeTrash(ctx: Context, ids: Set<Long>) = saveTrash(ctx, trash(ctx).filter { it.trip.id !in ids })
    /** 휴지통 비우기 (전부 완전 삭제) */
    fun emptyTrash(ctx: Context) = saveTrash(ctx, emptyList())

    /** 배차취소·거부된 콜: 자동운행기록에서 빼고, 받은 콜 목록에선 '수락 전'으로 되돌린다 */
    private const val CANCEL_REASON = "배차취소·거부 감지"

    fun unrecordCall(ctx: Context, key: String) {
        synchronized(tripLock) {
            val (gone, keep) = trips(ctx).partition { it.callKey == key && System.currentTimeMillis() - it.time < 3600_000L }
            moveToTrash(ctx, gone, CANCEL_REASON)
            saveTrips(ctx, keep)
        }
        changeCall(ctx, key) { it.copy(accepted = false) }
    }

    /** 지금 콜과 받은 콜 목록에서 이 콜만 고친다. 받은 콜 목록이 바뀌었으면 true */
    private fun changeCall(ctx: Context, key: String, change: (CallInfo) -> CallInfo): Boolean = synchronized(histLock) {
        current(ctx)?.let { c -> if (c.key == key) { val n = change(c); if (n != c) p(ctx).edit().putString("current", toJson(n).toString()).apply() } }
        val hist = history(ctx)
        val next = hist.map { if (it.key == key) change(it) else it }
        if (next == hist) false else { writeHistory(ctx, next); true }
    }

    /** 지금 콜의 경유지를 더 자세한 주소로 바꾼다 (자동운행기록의 같은 콜도) */
    fun updateVia(ctx: Context, key: String, via: String) {
        changeCall(ctx, key) { it.copy(via = via) }
        synchronized(tripLock) {
            val tr = trips(ctx)
            if (tr.any { it.callKey == key && !it.confirmed }) saveTrips(ctx, tr.map { if (it.callKey == key && !it.confirmed) it.copy(via = via) else it })
        }
    }

    /** 꿀콜 표시 저장 (말풍선이 빨간색으로 뜬 탁송 콜) */
    fun setHoney(ctx: Context, key: String) {
        if (current(ctx)?.takeIf { it.key == key }?.noHoney == true || history(ctx).any { it.key == key && it.noHoney }) return
        if (changeCall(ctx, key) { it.copy(honey = true) }) onChange?.invoke()
    }

    /** 콜 받을 때 계산한 시간 글씨 저장 (지금 콜 + 받은 콜 목록). 이미 있으면 덮어쓰지 않음 */
    fun setTimesAtCall(ctx: Context, key: String, oInfo: String, dInfo: String) {
        changeCall(ctx, key) { it.copy(oInfoAtCall = it.oInfoAtCall.ifEmpty { oInfo }, dInfoAtCall = it.dInfoAtCall.ifEmpty { dInfo }) }
    }

    /** 콜 받은 곳 저장: 지금 콜·받은 콜 목록·(이미 기록됐으면) 운행일지까지. 이미 있으면 덮어쓰지 않음 */
    fun setRecvLoc(ctx: Context, key: String, area: String, lat: Double, lng: Double) {
        changeCall(ctx, key) { if (it.recvLat == 0.0) it.copy(recvArea = area, recvLat = lat, recvLng = lng) else it }
        synchronized(tripLock) {
            val tr = trips(ctx)
            if (tr.any { it.callKey == key && it.recvLat == 0.0 })
                saveTrips(ctx, tr.map { if (it.callKey == key && it.recvLat == 0.0) it.copy(recvArea = area, recvLat = lat, recvLng = lng) else it })
        }
    }

    /**
     * 운행 시작·종료 기록: 그 앱으로 최근 8시간 안에 잡은 기록 중 아직 끝나지 않은 가장 최근 것에 시각을 넣는다.
     * start = true 면 시작(이미 있으면 그대로), false 면 종료(시작이 없으면 종료만). 넣었으면 그 기록
     */
    fun markDrive(ctx: Context, pkg: String, program: String, start: Boolean, at: Long = System.currentTimeMillis(), fare: Int = 0): Trip? = synchronized(tripLock) {
        val all = trips(ctx)
        // 종료는 한 번 화면이 뜰 때 여러 번 읽히므로, 같은 앱에서 3분 안에 이미 종료를 넣었으면 다시 넣지 않는다
        // (기사님 기록: '운행 완료' 화면 한 번에 끝나지 않은 기록 세 개가 한꺼번에 종료됨)
        if (!start && all.any { (it.pkg == pkg || it.program == program) && it.endAt > 0 && at - it.endAt in 0..3 * 60_000L }) return null
        val open = all.filter { (it.pkg == pkg || (it.pkg.isEmpty() && it.program == program)) && at - it.time in 0..8 * 3600_000L && it.endAt == 0L }
        // 종료 화면에 금액이 보이면 그 금액의 기록에
        val t = (if (!start && fare > 0) open.filter { it.fare == fare }.maxByOrNull { it.time } else null) ?: open.maxByOrNull { it.time } ?: return null
        val n = if (start) { if (t.startAt > 0) return null; t.copy(startAt = at) } else t.copy(endAt = at, startAt = t.startAt)
        upsertTrip(ctx, n)
        n
    }

    /**
     * 카카오 '운행 상세 정보'에 '법인'이 있으면 같은 운행 기록(3일 안, 같은 요금, 출발지나 도착지 글자가 같음)에 법인 표시.
     * 바꾼 기록이 있으면 true
     */
    fun markCorp(ctx: Context, d: CallParser.RideDetail, now: Long = System.currentTimeMillis()): Boolean = synchronized(tripLock) {
        if (!d.corp || d.fare <= 0) return false
        fun sq(s: String) = s.replace(Regex("""\s+"""), "")
        val o = sq(d.origin); val de = sq(d.dest)
        val hit = trips(ctx).filter { t ->
            !t.corp && t.fare == d.fare && abs(now - t.time) < 3 * 24 * 3600_000L && t.program.startsWith("카카오") &&
                ((o.length >= 2 && o in sq(t.origin)) || (de.length >= 2 && de in sq(t.dest)))
        }.maxByOrNull { it.time } ?: return false
        upsertTrip(ctx, hit.copy(corp = true))
        val key = hit.callKey
        if (key.isNotEmpty()) synchronized(histLock) {
            val h = history(ctx)
            if (h.any { it.key == key && !it.corp }) writeHistory(ctx, h.map { if (it.key == key) it.copy(corp = true) else it })
        }
        return true
    }

    fun upsertTrip(ctx: Context, t: Trip) = synchronized(tripLock) { saveTrips(ctx, trips(ctx).filter { it.id != t.id } + t) }
    fun deleteTrip(ctx: Context, id: Long) = synchronized(tripLock) {
        val (gone, keep) = trips(ctx).partition { it.id == id }
        moveToTrash(ctx, gone, "직접 삭제")
        saveTrips(ctx, keep)
    }

    /** 수락된 콜(상세배차정보·배정완료)을 읽으면 운행일지에 자동 기록. 같은 콜은 12시간 안에 한 번만. */
    /** 대리 요금이 이보다 낮으면 콜이 아닌 화면을 잘못 읽은 것으로 보고 자동으로 넣지 않는다 */
    const val MIN_FARE = 5000

    /** 같은 주소·요금의 기록이 이 시간 안에 있으면 같은 콜로 본다 (장거리 탁송은 운행만 3~4시간 → 8시간) */
    private const val SAME_CALL_MS = 8 * 3600_000L

    private fun recordAccepted(ctx: Context, c0: CallInfo, takenAt: Long) = synchronized(tripLock) {
        // 콜 받은 곳은 뒤에서 찾아 채운다 — 그 사이 받은 콜 목록에 먼저 들어왔으면 그걸로
        val c = if (c0.recvLat != 0.0) c0 else history(ctx).firstOrNull { it.key == c0.key && abs(it.capturedAt - c0.capturedAt) < 12 * 3600_000L }
            ?.let { c0.copy(recvArea = it.recvArea, recvLat = it.recvLat, recvLng = it.recvLng) } ?: c0
        if (CallParser.won(c.fare) in 1 until MIN_FARE) { setStatus(ctx, "⛔ 기록 안 함 (요금 ${c.fare} 너무 낮음): ${c.originDisplay}"); return }
        // 요금도 없고 출발·도착이 주소 같지도 않으면 콜이 아닌 화면(메뉴·안내 글자)을 잘못 읽은 것 → 기록 안 함
        if (CallParser.won(c.fare) == 0 && !(CallParser.looksLikeAddress(c.originRaw) && CallParser.looksLikeAddress(c.destRaw))) {
            setStatus(ctx, "⛔ 기록 안 함 (요금 없고 주소가 아님): ${c.originRaw.take(20)} → ${c.destRaw.take(20)}"); return
        }
        val list = trips(ctx)
        val fare = CallParser.won(c.fare)
        val deposit = CallParser.won(c.deposit)
        // 같은 출발·도착이라도 요금이 다르고 10분 넘게 지났으면 다른 운행 (같은 손님이 다시 부른 콜 등)
        list.firstOrNull { it.callKey == c.key && abs(it.time - c.capturedAt) < 12 * 3600_000L &&
            !(fare > 0 && it.fare > 0 && it.fare != fare && abs(it.time - c.capturedAt) > 10 * 60_000L) }?.let { old ->
            // 수락할 때 요금을 못 읽어 0원으로 들어갔다가 나중에 요금을 읽었으면 자동운행기록의 0원만 채운다 (일지에 넣은 건 안 건드림)
            if (old.fare == 0 && fare > 0 && !old.confirmed) {
                upsertTrip(ctx, old.copy(fare = fare, commission = if (deposit > 0) deposit else autoCommission(ctx, programName(c.source), fare)))
                setStatus(ctx, "💰 요금 채움 ${fare}원: ${c.originDisplay} → ${c.destDisplay}")
            } else setStatus(ctx, "ℹ️ 이미 기록된 콜: ${c.originDisplay} → ${c.destDisplay}")
            return
        }
        // 기사님이 직접 지운 기록이면 다시 넣지 않는다 (운행 중 상세배차정보 화면을 볼 때마다 되살아나던 것).
        // 배차취소·거부로 앱이 뺀 기록은 다시 잡으면 들어와야 하므로 여기서 막지 않는다
        trash(ctx).firstOrNull { tr ->
            tr.reason != CANCEL_REASON && abs(tr.trip.time - c.capturedAt) < 12 * 3600_000L &&
                (tr.trip.callKey == c.key || (tr.trip.program == programName(c.source) && tr.trip.origin == c.originDisplay && tr.trip.dest == c.destDisplay && (fare == 0 || tr.trip.fare == fare)))
        }?.let { setStatus(ctx, "ℹ️ 지운 기록이라 다시 넣지 않음: ${c.originDisplay} → ${c.destDisplay}"); return }
        // 같은 콜을 다른 화면(배차 창 → 운행 중 상세배차정보)에서 다시 읽으면 적힌 글자가 조금 달라 위에서 못 걸러진다.
        // 같은 프로그램·같은 출발/도착 주소·같은 요금이 4시간 안에 이미 있으면 같은 콜로 본다
        if (fare > 0 && c.originDisplay.isNotBlank() && c.destDisplay.isNotBlank()) list.firstOrNull {
            abs(it.time - c.capturedAt) < SAME_CALL_MS && it.program == programName(c.source) && it.fare == fare &&
                it.origin == c.originDisplay && it.dest == c.destDisplay
        }?.let { setStatus(ctx, "ℹ️ 이미 기록된 콜(같은 주소·요금): ${c.originDisplay} → ${c.destDisplay}"); return }
        // 같은 앱·같은 도착지·같은 요금이 10분 안에 또 들어오면 같은 콜을 다시 읽은 것 (화면을 읽는 순서에 따라 출발지 글자가 달라짐)
        // → 새로 넣지 않고 출발지만 고친다 (기사님: 출발지에 '5시리즈 또는 BMW 경험 기사님들만…'이 들어간 기록이 하나 더 생김)
        if (fare > 0 && c.pkg.isNotEmpty() && c.destDisplay.isNotBlank()) list.firstOrNull {
            !it.confirmed && it.pkg == c.pkg && it.fare == fare && it.dest == c.destDisplay && abs(it.time - c.capturedAt) < 10 * 60_000L
        }?.let { old ->
            if (old.origin != c.originDisplay && CallParser.looksLikeAddress(c.originRaw))
                upsertTrip(ctx, old.copy(origin = c.originDisplay, via = c.via.ifEmpty { old.via }, callKey = c.key))
            setStatus(ctx, "ℹ️ 이미 기록된 콜(같은 도착지·요금): ${c.originDisplay} → ${c.destDisplay}"); return
        }
        upsertTrip(ctx, Trip(
            id = c.capturedAt, time = takenAt.takeIf { it > c.capturedAt } ?: c.capturedAt,
            origin = c.originDisplay, via = c.via, dest = c.destDisplay, program = programName(c.source),
            fare = fare,
            // 입금액(로지)이 있으면 그게 수수료, 카카오·T맵은 이미 수수료 빠진 금액이라 0원, 나머지는 수수료율
            commission = if (deposit > 0) deposit else autoCommission(ctx, programName(c.source), fare),
            callKey = c.key, confirmed = ctx.autoToLog, pkg = c.pkg, kind = if (c.isTakson) "탁송" else "대리",
            recvArea = c.recvArea, recvLat = c.recvLat, recvLng = c.recvLng, solo = c.solo, rec = c.recommended, partner = c.partner, homeCall = c.homeCall, tcall = c.tcall, corp = c.corp,
        ))
        // 탁송: 톨비 자동 (기사가 내는 돈). '톨별·톨비별도'면 고객이 내므로 0. 대리는 손님 차라 넣지 않음
        if (c.isTakson && !Route.tollSeparate(c.originRaw + c.destRaw + c.notes)) {
            val id = c.capturedAt
            Thread {
                val toll = runCatching { Route.tollFor(ctx, c.originDisplay, c.via, c.destDisplay, c.roundTrip) }.getOrNull() ?: return@Thread
                if (toll <= 0) return@Thread
                synchronized(tripLock) {
                    val t = trips(ctx).firstOrNull { it.id == id } ?: return@Thread
                    if (t.transport == 0) { upsertTrip(ctx, t.copy(transport = toll)); setStatus(ctx, "🛣 톨비 ${toll}원 자동 입력: ${c.originDisplay} → ${c.destDisplay}"); onChange?.invoke() }
                }
            }.start()
        }
    }

    /**
     * 예전 버전이 대리 앱이 아닌 화면(채팅 등)을 콜로 잘못 읽어 남긴 기록을 지운다.
     * 앱 이름을 못 찾아 'com.xxx.yyy' 같은 패키지 이름이 출처로 남은 것들.
     */
    fun cleanupJunk(ctx: Context) {
        // 대리 앱 이름이나 직접 입력한 것만 진짜 콜로 인정하고, 나머지(채팅앱 등에서 잘못 읽은 것)는 지운다
        val okNames = listOf("로지", "콜마너", "카카오", "대리", "탁송", "기사", "직접 입력", "공유", "붙여넣기", "배차정보", "콜 수락 화면", "드라이버", "드라이브", "커넥트", "Driver", "driver", "T맵", "TMAP", "tmap", "티맵")
        fun bad(src: String) = src.isBlank() || okNames.none { it in src } ||
            "anthropic" in src.lowercase() || "claude" in src.lowercase()
        synchronized(histLock) {
        val hist = history(ctx)
        val keepHist = hist.filterNot { bad(it.source) || CallParser.isMenuText(it.originRaw) || CallParser.isMenuText(it.destRaw) }
        // 같은 콜이 여러 번 쌓인 것 합치기 (12시간 안, 같은 출발·도착): 처음 받은 것 하나만 남기고 빈 칸은 채움
        val merged = ArrayList<CallInfo>()
        for (c in keepHist.sortedBy { it.capturedAt }) {
            val i = merged.indexOfLast { it.key == c.key && abs(it.capturedAt - c.capturedAt) < 12 * 3600_000L }
            if (i >= 0) merged[i] = merged[i].filledFrom(c).copy(accepted = merged[i].accepted || c.accepted) else merged += c
        }
        if (merged.size != hist.size) writeHistory(ctx, merged.sortedByDescending { it.capturedAt })
        }
        // 콜 포인트(오래 모으는 자료)는 좁게: 출발·도착 둘 다 주소가 아니고 안내 글자가 섞인 것만
        runCatching { CallPoints.removeIf(ctx) { pt -> pt.key.split("|").let { k -> k.none { CallParser.looksLikeAddress(it) } && k.any { CallParser.isMenuText(it) } } } }
        // 운행일지는 자동 청소에서 지우지 않는다. 단, 일지에 안 넣은 자동 카드 중 요금이 5,000원 미만인
        // 잘못 잡힌 것만 휴지통으로 옮긴다 (되살릴 수 있음)
        synchronized(tripLock) {
            val tr = trips(ctx)
            val (bogus, keep) = tr.partition { !it.confirmed && it.callKey.isNotEmpty() && it.fare in 1 until MIN_FARE }
            if (bogus.isNotEmpty()) { moveToTrash(ctx, bogus, "요금이 너무 낮아 잘못 잡힌 것으로 보임"); saveTrips(ctx, keep) }
        }
        current(ctx)?.let { if (bad(it.source)) p(ctx).edit().remove("current").apply() }
        synchronized(dumpLock) {
            val dumps = runCatching { JSONArray(p(ctx).getString("dumps", "[]")) }.getOrDefault(JSONArray())
            val keepDumps = JSONArray()
            for (i in 0 until dumps.length()) dumps.getJSONObject(i).let { if (!bad(it.optString("app"))) keepDumps.put(it) }
            p(ctx).edit().putString("dumps", keepDumps.toString()).apply()
        }
    }

    /** 대리 앱 이름을 일지용 짧은 이름으로 */
    fun programName(source: String) = when {
        "카카오" in source -> "카카오대리"
        "t맵" in source.lowercase() || "tmap" in source.lowercase() || "티맵" in source -> "T맵대리"
        "로지" in source -> "로지"
        "콜마너" in source -> "콜마너"
        "driver" in source.lowercase() -> "I-Driver"
        // 아이드라이브 = I-Driver (같은 앱)
        "드라이브" in source || "idrive" in source.lowercase().replace("-", "").replace(" ", "") -> "I-Driver"
        else -> source
    }

    /** 요금이 수수료를 뺀 금액(실제수익)으로 나오는 앱 — 수수료 0원. 기본: 카카오대리, T맵대리 */
    var Context.netApps: Set<String>
        get() = p(this).getStringSet("netApps", null) ?: setOf("카카오대리", "T맵대리")
        set(v) = p(this).edit().putStringSet("netApps", v).apply()

    /** 이 프로그램 콜의 자동 수수료 (수수료 빠진 앱이면 0) */
    fun autoCommission(ctx: Context, program: String, fare: Int): Int =
        if (program in ctx.netApps) 0 else fare * ctx.commissionRate / 100

    /** 탁송 콜 말풍선을 빨간색으로 하는 기준: (요금−수수료−톨비) 시간당 이 금액 이상. 0 = 끔. 기본 20,000원 */
    var Context.taksonRedHourly: Int
        get() = p(this).getInt("taksonRedHourly", 20000)
        set(v) = p(this).edit().putInt("taksonRedHourly", v.coerceAtLeast(0)).apply()

    /** 콜 수요지도(대리): 손님까지 직선거리가 이보다 멀면 못 가는 콜로 보고 뺀다 (km). 0 = 제한 없음. 기본 0.7km */
    var Context.reachKm: Double
        get() = p(this).getFloat("reachKm", 0.7f).toString().toDouble()
        set(v) = p(this).edit().putFloat("reachKm", v.coerceAtLeast(0.0).toFloat()).apply()

    /** 콜 수요지도: 내 위치에서 반경 몇 km 만 볼지. 0 = 전체. 기본 3km (기사님: "너무 넓게 표시됨 반경 3km로 해줘") */
    var Context.demandKm: Double
        get() = p(this).getFloat("demandKm", 3f).toDouble()
        set(v) = p(this).edit().putFloat("demandKm", v.coerceAtLeast(0.0).toFloat()).apply()

    /** 수수료율(%) — 입금액이 없는 콜의 수수료 자동 계산에 사용. 기본 20% */
    var Context.commissionRate: Int
        get() = p(this).getInt("commissionRate", 20)
        set(v) = p(this).edit().putInt("commissionRate", v.coerceIn(0, 100)).apply()

    // ---------------- 설정 ----------------
    var Context.homeAddress: String
        get() = p(this).getString("home", "").orEmpty()
        set(v) = p(this).edit().putString("home", v).apply()

    /** 집방향 표시: 0 끔 / 1 항상 / 2 시간 지정 (homeDirFrom 시 ~ homeDirTo 시 전까지) */
    private fun apps(ctx: Context, key: String, def: String, mapOnly: Boolean) = (p(ctx).getString(key, null) ?: def).split(",")
        .mapNotNull { n -> MapLauncher.App.values().firstOrNull { it.name == n && !(mapOnly && it.nav) } }.distinct().take(2).ifEmpty { listOf(MapLauncher.App.KAKAO) }

    /** 콜 상세 도착지(운행 🚗) 버튼에 쓸 앱 (2개까지) */
    var Context.navApps: List<MapLauncher.App>
        get() = apps(this, "navApps", "KAKAO,NAVER", false)
        set(v) { p(this).edit().putString("navApps", v.joinToString(",") { it.name }).apply() }

    /** 콜 상세 출발지(가는 길 🚶🚌) 버튼에 쓸 앱 — 도보·대중교통이라 지도 앱만 */
    var Context.originApps: List<MapLauncher.App>
        get() = apps(this, "originApps", "KAKAO,NAVER", true)
        set(v) { p(this).edit().putString("originApps", v.joinToString(",") { it.name }).apply() }

    var Context.homeDirMode: Int
        get() = p(this).getInt("homeDirMode", 1)
        set(v) { p(this).edit().putInt("homeDirMode", v).apply(); if (v != 0) p(this).edit().putInt("homeDirLastOn", v).apply() }
    /** 홈 화면에서 켤 때 돌아갈 방식 (항상 / 시간 지정) */
    val Context.homeDirLastOn: Int get() = p(this).getInt("homeDirLastOn", 1)
    var Context.homeDirFrom: Int
        get() = p(this).getInt("homeDirFrom", 0)
        set(v) = p(this).edit().putInt("homeDirFrom", v.coerceIn(0, 23)).apply()
    var Context.homeDirTo: Int
        get() = p(this).getInt("homeDirTo", 6)
        set(v) = p(this).edit().putInt("homeDirTo", v.coerceIn(0, 23)).apply()

    /** 이 시각(콜 받은 시각 등)에 집방향 표시를 보여줄지 */
    fun homeDirActive(ctx: Context, at: Long = System.currentTimeMillis()): Boolean = when (ctx.homeDirMode) {
        1 -> true
        2 -> {
            val h = java.util.Calendar.getInstance().apply { timeInMillis = at }.get(java.util.Calendar.HOUR_OF_DAY)
            val f = ctx.homeDirFrom; val t = ctx.homeDirTo
            when { f == t -> true; f < t -> h in f until t; else -> h >= f || h < t }   // 22시~04시 처럼 자정을 넘겨도
        }
        else -> false
    }

    private fun homeQueries(ctx: Context) = ctx.homeAddress.trim().let { h -> if (h.isEmpty()) emptyList() else CallParser.candidates(h).ifEmpty { listOf(h) } }
    /** 설정한 집 위치 (한 번 찾으면 저장됨, 인터넷 사용 — 백그라운드에서) */
    fun homePt(ctx: Context): Geo.Pt? = homeQueries(ctx).takeIf { it.isNotEmpty() }?.let { runCatching { Geo.resolve(ctx, it, allowArea = true) }.getOrNull() }
    /** 저장된 집 위치만 (화면 그릴 때) */
    fun homePtCached(ctx: Context): Geo.Pt? = homeQueries(ctx).takeIf { it.isNotEmpty() }?.let { Geo.cachedOnly(ctx, it) }

    var Context.kakaoKey: String
        get() = p(this).getString("kakaoKey", "").orEmpty().ifBlank { BuiltIn.rest }
        set(v) = p(this).edit().putString("kakaoKey", v).apply()

    /** 카카오 JavaScript 키 — 콜 상세 지도를 카카오 지도로 (없으면 OpenStreetMap) */
    var Context.kakaoJsKey: String
        get() = p(this).getString("kakaoJsKey", "").orEmpty().ifBlank { BuiltIn.js }
        set(v) = p(this).edit().putString("kakaoJsKey", v.trim()).apply()

    /** 말풍선 표시: 0 = 항상, 1 = 대리 앱 볼 때만, 2 = 안 띄움 */
    var Context.bubbleMode: Int
        get() = p(this).getInt("bubbleMode", 0)
        set(v) = p(this).edit().putInt("bubbleMode", v).apply()

    /** 출근한 날 (영업일 "yyyy-MM-dd"). 출근만 해도 그날 일고정비가 나간다 */
    fun workDays(ctx: Context): Set<String> = p(ctx).getStringSet("workDays", emptySet()).orEmpty()
    fun addWorkDay(ctx: Context, day: String) {
        val cur = workDays(ctx)
        if (day !in cur) p(ctx).edit().putStringSet("workDays", cur + day).apply()
    }

    /** 오늘의 목표 금액 (출근할 때 입력). 날짜가 바뀌면 다시 입력 */
    fun goal(ctx: Context, day: String): Int? =
        if (p(ctx).getString("goalDay", "") == day) p(ctx).getInt("goal", 0) else null
    fun setGoal(ctx: Context, day: String, won: Int) = p(ctx).edit().putString("goalDay", day).putInt("goal", won).apply()

    /** 카카오T 대리 콜에도 말풍선을 띄울지 (기본: 안 띄움 — 카카오 콜카드에 지도·시간이 이미 나옴) */
    var Context.kakaoBubble: Boolean
        get() = p(this).getBoolean("kakaoBubble", false)
        set(v) = p(this).edit().putBoolean("kakaoBubble", v).apply()

    /** 콜이 들어온 뒤 말풍선을 보여주는 시간(초). 지나면 숨기고 다음 콜에 다시 띄움. 기본 5분 */
    var Context.bubbleKeepSec: Int
        get() = p(this).getInt("bubbleKeepSec", 300)
        set(v) = p(this).edit().putInt("bubbleKeepSec", v).apply()

    /** 새 콜로 말풍선이 바뀔 때 진동 (기본 켜짐) */
    var Context.bubbleVibrate: Boolean
        get() = p(this).getBoolean("bubbleVibrate", true)
        set(v) = p(this).edit().putBoolean("bubbleVibrate", v).apply()

    /** 하루가 바뀌는 시각(시). 대리운전은 밤을 넘기므로 기본 새벽 6시 — 그 전까지는 전날 운행으로 계산 */
    var Context.dayStartHour: Int
        get() = p(this).getInt("dayStartHour", 6)
        set(v) = p(this).edit().putInt("dayStartHour", v).apply()

    /** 월고정비: 보험료·통신비처럼 한 달에 한 번 나가는 돈 (월 합계 지출에 더함) */
    var Context.monthFixed: Int
        get() = p(this).getInt("monthFixed", 0)
        set(v) = p(this).edit().putInt("monthFixed", v.coerceAtLeast(0)).apply()

    /** 자전거·킥보드 앱별 월 구독료 (카카오T·일레클·지쿠·스윙) — 월고정비처럼 하루 몫으로 나눠 뺌 */
    fun bikeFee(ctx: Context, name: String): Int = p(ctx).getInt("bikeFee_$name", 0)
    fun setBikeFee(ctx: Context, name: String, v: Int) = p(ctx).edit().putInt("bikeFee_$name", v.coerceAtLeast(0)).apply()

    /** 자전거 구독료 합계 */
    val Context.bikeMonthly: Int
        get() = BikeApps.all.sumOf { bikeFee(this, it.name) }

    /** 일고정비: 프로그램 일비처럼 운행한 날마다 나가는 돈 (그날 합계 지출에 더함) */
    var Context.dayFixed: Int
        get() = p(this).getInt("dayFixed", 0)
        set(v) = p(this).edit().putInt("dayFixed", v.coerceAtLeast(0)).apply()

    /** 수락한 콜을 바로 운행일지에 넣을지 (기본 꺼짐 = 자동운행기록에 먼저, [일지에 추가]로 운행일지에) */
    /**
     * 톨비를 카카오 길찾기의 '하이패스 요금'으로 받을지. 기본 꺼짐 = 일반 요금 (전부터 쓰던 방식, 기사님이 일반 요금으로 하라고 함).
     * 수원 평동 → 남양주 오남: 일반 3,800원 / 하이패스 3,700원. 실제로 낸 금액이 어느 쪽인지는 아직 확인 안 됨
     */
    var Context.hipass: Boolean
        get() = p(this).getBoolean("hipass", false)
        set(v) = p(this).edit().putBoolean("hipass", v).apply()

    var Context.autoToLog: Boolean
        // 기본 꺼짐: 수락한 콜은 자동운행기록에 먼저 넣고, [일지에 추가]를 눌러야 운행일지로 (기사님 요청).
        // 예전 버전(0.45~0.65)이 기본 켜짐이었으므로 한 번만 꺼짐으로 되돌린다
        get() {
            val pr = p(this)
            if (!pr.getBoolean("autoToLogV2", false)) pr.edit().putBoolean("autoToLog", false).putBoolean("autoToLogV2", true).apply()
            return pr.getBoolean("autoToLog", false)
        }
        set(v) = p(this).edit().putBoolean("autoToLog", v).putBoolean("autoToLogV2", true).apply()

    /** 받은 콜 목록 자동 정리: 이 날수가 지난 콜은 지운다 (0 = 끔). 운행일지·자동운행기록은 건드리지 않음 */
    var Context.callKeepDays: Int
        get() = p(this).getInt("callKeepDays", 0)
        set(v) = p(this).edit().putInt("callKeepDays", v.coerceAtLeast(0)).apply()

    /** 받은 콜 목록에서 정한 날수가 지난 콜을 지운다. 지운 개수 */
    fun pruneOldCalls(ctx: Context, now: Long = System.currentTimeMillis()): Int = synchronized(histLock) {
        val days = ctx.callKeepDays
        if (days <= 0) return 0
        val cut = now - days * 24 * 3600_000L
        val hist = history(ctx)
        val keep = hist.filter { it.capturedAt >= cut }
        if (keep.size != hist.size) writeHistory(ctx, keep)
        hist.size - keep.size
    }

    var Context.detectPaused: Boolean
        // 퇴근 상태인지 (기본 = 퇴근). 콜은 퇴근 중에도 늘 모으고(기사님: "출근을 누르던 말던 콜 울리면 수집"), 말풍선·진동·근무 시간만 출근 중에
        get() = p(this).getBoolean("paused", true)
        set(v) = p(this).edit().putBoolean("paused", v).apply()

    /** 출근 누른 시각 (퇴근 리포트·시급 계산용) */
    /** 휴식 중이면 휴식 시작 시각, 아니면 0 (기사님: 출근 중간에 휴식 버튼) */
    var Context.breakStart: Long
        get() = p(this).getLong("breakStart", 0L)
        set(v) = p(this).edit().putLong("breakStart", v).apply()

    /** 끝난 휴식 시간 합계 (밀리초). key = "s<출근 시각>" (출근 한 번 단위) */
    fun breakMs(ctx: Context, day: String): Long = p(ctx).getLong("breakMs_$day", 0L)
    fun addBreakMs(ctx: Context, day: String, ms: Long) {
        if (ms > 0) p(ctx).edit().putLong("breakMs_$day", breakMs(ctx, day) + ms).apply()
    }

    var Context.workStart: Long
        get() = p(this).getLong("workStart", 0L)
        set(v) = p(this).edit().putLong("workStart", v).apply()

    // ---------------- 읽은 화면 기록 (문제 해결용) ----------------
    private val dumpLock = Any()
    fun addDump(ctx: Context, app: String, texts: List<String>, at: Long = System.currentTimeMillis()): Unit = synchronized(dumpLock) {
        val body = texts.joinToString("\n") { "• " + it.replace("\n", " ⏎ ") }.take(3000)
        val arr = runCatching { JSONArray(p(ctx).getString("dumps", "[]")) }.getOrDefault(JSONArray())
        // 숫자만 바뀐 같은 화면(카카오 '남은시간 30분 35초' 대기 화면 등)은 한 번만 — 중요한 화면이 밀려나지 않게
        fun shape(b: String) = b.replace(Regex("""\d+"""), "#")
        for (i in 0 until minOf(arr.length(), 5)) {
            val o = arr.getJSONObject(i)
            if (o.optString("app") == app && shape(o.optString("body")) == shape(body)) return
        }
        val out = JSONArray().put(JSONObject().put("app", app).put("at", at).put("body", body))
        for (i in 0 until minOf(arr.length(), MAX_DUMPS - 1)) out.put(arr.getJSONObject(i))
        p(ctx).edit().putString("dumps", out.toString()).apply()
    }

    fun dumps(ctx: Context): List<Triple<String, Long, String>> = runCatching {
        val arr = JSONArray(p(ctx).getString("dumps", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Triple(o.optString("app"), o.optLong("at"), o.optString("body")) } }
    }.getOrDefault(emptyList())

    /** 마지막 읽기 결과 (문제 해결용) */
    private val statusLock = Any()
    fun setStatus(ctx: Context, msg0: String): Unit = synchronized(statusLock) {
        val msg = if (msg0.firstOrNull()?.isDigit() == true) msg0 else java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA).format(java.util.Date()) + " " + msg0
        // 지난 기록도 남긴다 (최근 50줄) — 콜이 왜 기록 안 됐는지 찾을 때 씀
        val old = p(ctx).getString("statusLog", "").orEmpty()
        // 같은 글이 바로 앞에 또 오면 한 번만 (기록이 한 줄로 도배되지 않게)
        if (old.lineSequence().firstOrNull()?.substringAfter(' ') == msg.substringAfter(' ')) { p(ctx).edit().putString("status", msg).apply(); return }
        val log = (msg + "\n" + old).lineSequence().take(150).joinToString("\n")
        p(ctx).edit().putString("status", msg).putString("statusLog", log).apply()
    }
    fun statusLog(ctx: Context): String = p(ctx).getString("statusLog", "").orEmpty()
    fun status(ctx: Context): String = p(ctx).getString("status", "").orEmpty()

    /** 말풍선 위치를 화면 비율(0~1)로 저장 → 폴드 외부/내부 화면 어디서든 같은 자리 */
    fun bubbleFrac(ctx: Context): Pair<Float, Float> = p(ctx).getFloat("bfx", 1f) to p(ctx).getFloat("bfy", 0.25f)
    fun setBubbleFrac(ctx: Context, fx: Float, fy: Float) =
        p(ctx).edit().putFloat("bfx", fx.coerceIn(0f, 1f)).putFloat("bfy", fy.coerceIn(0f, 1f)).apply()

    // ---------------- JSON ----------------
    private fun toJson(c: CallInfo, trimNotes: Boolean = false) = JSONObject().apply {
        put("source", c.source); put("originRaw", c.originRaw); put("destRaw", c.destRaw)
        put("oq", JSONArray(c.originQueries)); put("dq", JSONArray(c.destQueries))
        put("fare", c.fare); put("notes", if (trimNotes) c.notes.take(300) else c.notes); put("at", c.capturedAt)
        put("accepted", c.accepted); put("deposit", c.deposit); put("pkg", c.pkg); put("auto", c.autoDispatch); put("rec", c.recommended); put("partner", c.partner); put("tcall", c.tcall); put("via", c.via)
        put("walkMin", c.walkMin); put("walkKm", c.walkKm); put("driveMin", c.driveMin)
        put("recvArea", c.recvArea); put("recvLat", c.recvLat); put("recvLng", c.recvLng); put("solo", c.solo); put("home", c.homeCall)
        put("oAt", c.oInfoAtCall); put("dAt", c.dInfoAtCall); put("honey", c.honey); put("pay", c.pay); put("bonus", c.bonus); if (c.corp) put("corp", true)
        put("phones", JSONArray().apply { c.phones.forEach { put(JSONArray(listOf(it.first, it.second))) } })
    }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    private fun fromJson(o: JSONObject) = CallInfo(
        source = o.optString("source"), originRaw = o.optString("originRaw"), destRaw = o.optString("destRaw"),
        originQueries = o.optJSONArray("oq")?.strings().orEmpty(),
        destQueries = o.optJSONArray("dq")?.strings().orEmpty(),
        fare = o.optString("fare"), notes = o.optString("notes"), capturedAt = o.optLong("at"),
        accepted = o.optBoolean("accepted"), deposit = o.optString("deposit"), pkg = o.optString("pkg"),
        autoDispatch = o.optBoolean("auto"), recommended = o.optBoolean("rec"), partner = o.optBoolean("partner"), tcall = o.optBoolean("tcall"), via = o.optString("via"),
        walkMin = o.optInt("walkMin"), walkKm = o.optDouble("walkKm", 0.0), driveMin = o.optInt("driveMin"),
        recvArea = o.optString("recvArea"), recvLat = o.optDouble("recvLat", 0.0), recvLng = o.optDouble("recvLng", 0.0),
        solo = o.optString("solo"), homeCall = o.optBoolean("home"),
        oInfoAtCall = o.optString("oAt"), dInfoAtCall = o.optString("dAt"), honey = o.optBoolean("honey"), pay = o.optString("pay"), bonus = o.optString("bonus"), corp = o.optBoolean("corp"),
        phones = o.optJSONArray("phones")?.let { a ->
            (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
        }.orEmpty(),
    )
}
