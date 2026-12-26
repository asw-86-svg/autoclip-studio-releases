package com.daeri.navi

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/**
 * 카카오에 묻는 한 곳 (주소 찾기·길찾기).
 * - 같은 것을 여러 곳에서 동시에 물으면 한 번만 묻고 그 답을 같이 쓴다 (말풍선과 '콜 받은 곳' 저장이 같은 주소를 따로 찾던 것)
 * - 방금 받은 답은 잠깐 기억한다. 오류는 기억하지 않는다
 */
internal object Http {
    class Res(val code: Int, val body: String)

    private const val MAX = 200
    private class Kept(val until: Long, val res: Res)
    private val kept = object : LinkedHashMap<String, Kept>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Kept>?) = size > MAX
    }
    private val going = ConcurrentHashMap<String, FutureTask<Res>>()

    /** 주소·가게 찾기 답은 30분, 길찾기(실시간 교통)는 3분 기억 */
    const val PLACE_MS = 30 * 60_000L
    const val ROUTE_MS = 3 * 60_000L

    /** 시험용: 실제 인터넷 대신 답하는 것 (실제 앱에선 늘 null) */
    @Volatile internal var fake: ((String) -> Res)? = null

    /** 연결이 안 되면 예외 (부르는 쪽에서 '인터넷 오류'로 처리) */
    fun get(url: String, key: String, keepMs: Long = PLACE_MS): Res {
        val k = "$key $url"
        synchronized(kept) { kept[k]?.let { if (System.currentTimeMillis() < it.until) return it.res else kept.remove(k) } }
        val mine = FutureTask { ask(url, key) }
        val f = going.putIfAbsent(k, mine) ?: mine
        if (f === mine) try { mine.run() } finally {
            runCatching { mine.get() }.getOrNull()?.takeIf { it.code == 200 }?.let { r -> synchronized(kept) { kept[k] = Kept(System.currentTimeMillis() + keepMs, r) } }
            going.remove(k, mine)
        }
        return try { f.get() } catch (e: ExecutionException) { throw e.cause ?: e }
    }

    /** 곧 쓸 답을 뒤에서 미리 받아 둔다. 이미 기억하고 있거나 묻는 중이면 아무것도 안 함 */
    fun ahead(url: String, key: String) {
        val k = "$key $url"
        if (going.containsKey(k) || synchronized(kept) { kept[k]?.let { System.currentTimeMillis() < it.until } == true }) return
        pool.execute { runCatching { get(url, key) } }
    }
    private val pool = java.util.concurrent.ThreadPoolExecutor(6, 6, 20L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue<Runnable>()) { r ->
        Thread(r, "daeri-ahead").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    fun forget() = synchronized(kept) { kept.clear() }

    private fun ask(url: String, key: String): Res {
        fake?.let { return it(url) }
        val con = URL(url).openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "KakaoAK $key")
        con.connectTimeout = 5000; con.readTimeout = 5000
        val code = con.responseCode
        if (code == 200) return Res(200, con.inputStream.bufferedReader().use { it.readText() })
        return Res(code, runCatching { con.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty())
    }
}
