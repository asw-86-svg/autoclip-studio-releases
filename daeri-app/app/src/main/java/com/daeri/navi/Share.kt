package com.daeri.navi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 콜 같이 보기: 초대 번호를 아는 기사끼리 콜을 모아 수요지도를 같이 본다.
 * 밖으로 나가는 것은 [wire] 하나뿐이다 — 동네 이름(1km 안팎으로 뭉갠 위치)·손님까지 거리·시각·요금·대리/탁송·겹친 콜을 거르는 암호 번호.
 * 손님 전화번호·상세 주소·도착지·운행일지·수입·기사 이름은 절대 넣지 않는다.
 */
object Share {
    /** 서버를 만들기 전에는 화면에 아무것도 안 보인다 (기사님: "서버 만드는건 나중으로 미루고"). 만들면 true */
    var ready = false

    /** 들어가 있는 모임. 없으면 null */
    data class Group(val code: String, val name: String, val members: Int, val calls: Int, val send: Boolean = true, val sentAt: Long = 0L) {
        /** 읽기 쉽게 "4827 1935" */
        val codeText get() = code.chunked(4).joinToString(" ")
    }

    private fun p(ctx: Context) = ctx.getSharedPreferences("share", Context.MODE_PRIVATE)

    fun group(ctx: Context): Group? = p(ctx).run {
        val c = getString("code", "").orEmpty()
        if (c.isEmpty()) null else Group(c, getString("name", "").orEmpty(), getInt("members", 1), getInt("calls", 0), getBoolean("send", true), getLong("sentAt", 0L))
    }

    fun save(ctx: Context, g: Group?) {
        if (g == null) { p(ctx).edit().clear().apply(); File(ctx.filesDir, FILE).delete(); return }
        p(ctx).edit().putString("code", g.code).putString("name", g.name).putInt("members", g.members).putInt("calls", g.calls).putBoolean("send", g.send).putLong("sentAt", g.sentAt).apply()
    }

    /** 숫자만 남긴 초대 번호. 8자리가 아니면 null */
    fun cleanCode(s: String): String? = s.filter { it.isDigit() }.takeIf { it.length == 8 }

    /**
     * 같은 콜이 여러 기사 폰에 떠도 1콜로 세려고 붙이는 암호 번호 (모임마다 다르다).
     * 주소를 그대로 보내지 않고, 이 번호만 봐서는 주소를 알 수 없다.
     */
    fun sig(code: String, key: String): String =
        MessageDigest.getInstance("SHA-256").digest("$code|${key.replace(Regex("\\s+"), "")}".toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private fun blur(v: Double) = Math.round(v * 100) / 100.0

    /** 서버로 보내는 한 콜 */
    fun wire(code: String, p: CallPoints.Point) = JSONObject().apply {
        put("s", sig(code, p.key)); put("t", p.at / 60_000 * 60_000)
        put("o", p.oArea); put("oy", blur(p.oLat)); put("ox", blur(p.oLng))
        put("r", p.recvArea); put("ry", blur(p.recvLat)); put("rx", blur(p.recvLng))
        put("f", p.fare); Demand.km(p)?.let { put("d", Math.round(it * 10) / 10.0) }; put("k", if (p.takson) 1 else 0)
    }

    private fun unwire(o: JSONObject) = CallPoints.Point(o.getString("s"), o.getLong("t"), o.optDouble("ry", 0.0), o.optDouble("rx", 0.0), o.optString("r"),
        o.optDouble("oy", 0.0), o.optDouble("ox", 0.0), o.optString("o"), o.optInt("f"), takson = o.optInt("k") == 1, checked = true, rough = true, near = o.optDouble("d", 0.0))

    private const val FILE = "callshare.json"
    /** 마지막으로 받아 둔 모임 콜 (인터넷이 안 돼도 보이게) */
    fun others(ctx: Context): List<CallPoints.Point> = runCatching {
        val a = JSONArray(File(ctx.filesDir, FILE).readText()); (0 until a.length()).mapNotNull { i -> runCatching { unwire(a.getJSONObject(i)) }.getOrNull() }
    }.getOrDefault(emptyList())

    fun saveOthers(ctx: Context, a: JSONArray) { File(ctx.filesDir, FILE).writeText(a.toString()) }

    /** 내 콜 + 모임 콜. 같은 콜(암호 번호가 같고 12시간 안)은 한 번만 세고, 내 폰에 있는 것을 쓴다 */
    fun merge(code: String, mine: List<CallPoints.Point>, others: List<CallPoints.Point>): List<CallPoints.Point> {
        val seen = HashMap<String, MutableList<Long>>()
        fun add(sig: String, at: Long): Boolean {
            val l = seen.getOrPut(sig) { ArrayList() }
            if (l.any { kotlin.math.abs(it - at) < 12 * 3600_000L }) return false
            l += at; return true
        }
        return mine.filter { add(sig(code, it.key), it.at) } + others.sortedBy { it.at }.filter { add(it.key, it.at) }
    }
}
