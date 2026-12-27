package com.daeri.navi

import com.daeri.navi.Store.detectPaused
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 기사님: "콜 읽는 시간이 너무 느려" — 앞 콜 주소를 인터넷으로 찾는 몇 초 동안 다음 콜카드를 못 읽던 것.
 * 인터넷이 느리거나 멈춰도 콜카드 읽기·저장·말풍선이 기다리지 않는지 확인한다 (가짜 카카오로)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [SpeedTest.SameRoot::class])
class SpeedTest {
    /** 가짜 창이 내용을 복사하지 않고 그대로 넘기게 (복사하면 아래 Node 의 글자가 사라짐) */
    @org.robolectric.annotation.Implements(android.view.accessibility.AccessibilityWindowInfo::class)
    class SameRoot : org.robolectric.shadows.ShadowAccessibilityWindowInfo() {
        private var root: android.view.accessibility.AccessibilityNodeInfo? = null
        /** 이 창의 앱이 대답을 늦게 할 때 (안드로이드는 5초까지 기다린다) */
        var onRoot: () -> Unit = {}
        override fun setRoot(r: android.view.accessibility.AccessibilityNodeInfo?) { root = r }
        @org.robolectric.annotation.Implementation override fun getRoot(): android.view.accessibility.AccessibilityNodeInfo? { onRoot(); return root }
    }
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val LOGI = "com.logi.daeri"
    private lateinit var svc: CallReaderService
    private val lm get() = shadowOf(ctx.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager)

    @Before fun setUp() {
        shadowOf(ctx.packageManager).installPackage(android.content.pm.PackageInfo().apply {
            packageName = LOGI; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = LOGI; nonLocalizedLabel = "로지" }
        })
        shadowOf(ctx).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
        lm.setProviderEnabled("gps", true)
        // 말풍선 반짝임을 끈다: 반짝이는 동안 시험 시계가 혼자 몇 초씩 앞서 가 '위치 잡기 8초'가 1초도 안 돼 끝나던 것 (폰은 실제 시계라 상관없음)
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.java).invoke(null, 0f)
        ctx.detectPaused = false
        Store.clearHistory(ctx); Http.forget()
        CallReaderService.patienceMs = 3_000   // 순서를 보는 시험이 느린 컴퓨터에서 흔들리지 않게. 멈춘 앱 시험만 실제 값(80)으로
        made = Robolectric.buildService(CallReaderService::class.java).create(); svc = made.get()
    }
    private lateinit var made: org.robolectric.android.controller.ServiceController<CallReaderService>

    @After fun tearDown() {   // 이 시험의 뒤쪽 일이 다음 시험에 섞이지 않게 다 끝내고 닫는다
        Http.fake = { kakao(it) }
        until { field<java.util.concurrent.ThreadPoolExecutor>("calc").activeCount == 0 }
        val find = field<android.os.HandlerThread>("findThread")
        made.destroy(); find.join(5_000)
        settle(); Http.fake = null; Http.forget(); CallReaderService.patienceMs = 80
    }

    private fun here(ageMin: Long = 0) = lm.setLastKnownLocation("gps", android.location.Location("gps").apply {
        latitude = 37.2636; longitude = 127.0286; time = System.currentTimeMillis() - ageMin * 60_000
    })
    private fun card(o: String, d: String, fare: String) = listOf("출발지", o, "도착지", d, "요금", fare)
    private fun <T> field(n: String): T = @Suppress("UNCHECKED_CAST") (svc.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(svc) as T)
    private fun main() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun lines() = field<List<String>>("timeLines")
    private fun until(sec: Int = 10, ok: () -> Boolean): Boolean {
        val end = System.nanoTime() + sec * 1_000_000_000L
        while (System.nanoTime() < end) { main(); if (ok()) return true; Thread.sleep(5) }
        return false
    }

    /** 가짜 카카오: 물어본 이름의 "수원시 영통구 (동)" 한 곳을 준다 */
    private fun kakao(url: String): Http.Res {
        val q = URLDecoder.decode(url.substringAfter("query=", ""), "UTF-8")
        val dong = q.split(" ").firstOrNull { it.endsWith("동") } ?: "매탄동"
        val at = "\"x\":\"127.0${40 + dong.hashCode().mod(9)}\",\"y\":\"37.26\""
        return Http.Res(200, when {
            "directions" in url -> """{"routes":[{"result_code":0,"summary":{"duration":1200,"distance":9000,"fare":{"toll":0}}}]}"""
            "coord2" in url -> """{"documents":[{"region_type":"B","region_2depth_name":"수원시 영통구","region_3depth_name":"매탄동"}]}"""
            else -> """{"documents":[{"address_name":"경기 수원시 영통구 $dong","place_name":"$q",$at,"address":{"address_name":"경기 수원시 영통구 $dong","region_3depth_name":"$dong"}}]}"""
        })
    }

    /** 앞 콜 주소 찾기가 멈춰 있어도 다음 콜카드는 바로 읽는다 */
    @Test fun nextCardIsReadWhileLookupHangs() {
        here()
        val hang = CountDownLatch(1); val asked = AtomicInteger()
        Http.fake = { u -> asked.incrementAndGet(); hang.await(20, TimeUnit.SECONDS); kakao(u) }
        val bg = field<android.os.Handler>("bg")
        try {
            bg.post { svc.handleScreen(LOGI, card("매탄동 가나식당", "영통동 다라빌딩", "20,000"), "w") }
            assertTrue(until { asked.get() > 0 })          // 앞 콜 주소를 묻는 중 (답이 안 옴)
            val read = CountDownLatch(1)
            bg.post { svc.handleScreen(LOGI, card("망포동 마바노래방", "신동 사아아파트", "30,000"), "w"); read.countDown() }
            assertTrue("다음 콜카드가 앞 콜 주소 찾기를 기다림", read.await(3, TimeUnit.SECONDS))
            assertTrue(Store.current(ctx)!!.originRaw.contains("마바노래방"))
            assertEquals(2, Store.history(ctx).size)
            // 말풍선도 새 콜로 떠 있다
            assertTrue(until(3) { field<CallInfo?>("bubbleCall")?.originRaw?.contains("마바노래방") == true })
        } finally { hang.countDown() }
        assertTrue(until { lines().any { "출 → 도 🚗20분" in it } })
        assertTrue(until { Store.history(ctx).all { it.recvArea.isNotEmpty() } })   // 콜 받은 곳은 뒤에서 채워진다
    }

    /** 출발지까지 시간은 길찾기를 기다리지 않고 먼저 보여 준다. 길찾기 답이 오면 채운다 */
    @Test fun firstLineShownBeforeRoute() {
        here()
        val route = CountDownLatch(1)
        Http.fake = { u -> if ("directions" in u) route.await(20, TimeUnit.SECONDS); kakao(u) }
        field<android.os.Handler>("bg").post { svc.handleScreen(LOGI, card("원천동 가나식당", "이의동 다라빌딩", "20,000"), "w") }
        try {
            assertTrue(lines().toString(), until { lines().size == 2 && "분" in lines()[0] && lines()[1] == "출 → 도 …" })
        } finally { route.countDown() }
        assertTrue(until { lines().getOrNull(1) == "출 → 도 🚗20분" })
    }

    /** 내 위치를 새로 잡는 동안(최대 8초) 기다리지 않는다: 도착지까지 시간은 나오고 출발지 줄만 '잡는 중' → 잡히면 채운다 */
    @Test fun routeShownWhileLocating() {
        Http.fake = { kakao(it) }
        field<android.os.Handler>("bg").post { svc.handleScreen(LOGI, card("하동 가나식당", "인계동 다라빌딩", "20,000"), "w") }
        assertTrue(lines().toString(), until { lines() == listOf("출 - 위치 잡는 중…", "출 → 도 🚗20분") })
        // 끝내 못 잡으면 '모름'
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(9))
        assertTrue(lines().toString(), until { lines().firstOrNull() == "출 - 내 위치 모름" })
    }

    /** 조금 전(5분) 위치가 있으면 그걸로 먼저 보여 준다 */
    @Test fun oldLocationUsedWhileLocating() {
        here(5)
        Http.fake = { kakao(it) }
        field<android.os.Handler>("bg").post { svc.handleScreen(LOGI, card("우만동 가나식당", "지동 다라빌딩", "20,000"), "w") }
        assertTrue(lines().toString(), until { lines().size == 2 && lines()[0].startsWith("출 - ") && "분" in lines()[0] && "🚗20분" in lines()[1] })
    }

    /** 파일 저장이 밀려 있어도 콜 저장은 바로 끝나고, 나중에 파일에도 모두 들어간다 */
    @Test fun savingDoesNotWaitForFile() {
        Http.fake = { kakao(it) }
        val hold = CountDownLatch(1)
        Store.later { hold.await(20, TimeUnit.SECONDS) }
        val done = CountDownLatch(1)
        Thread {
            repeat(30) { i -> Store.setCurrent(ctx, CallInfo("로지", "매탄동 가게$i", "영통동 집$i", listOf("매탄동 가게$i"), listOf("영통동 집$i"), "2$i,000", pkg = LOGI)) }
            done.countDown()
        }.start()
        try { assertTrue(done.await(5, TimeUnit.SECONDS)) } finally { hold.countDown() }
        assertEquals(30, Store.history(ctx).size); assertEquals(30, CallPoints.all(ctx).size)
        reopen()
        assertEquals(30, Store.history(ctx).size)
        assertEquals((0 until 30).map { "매탄동 가게$it|영통동 집$it" }.toSet(), CallPoints.all(ctx).map { it.key }.toSet())
    }

    /** 앱을 껐다 켠 것처럼: 기억한 것을 버리고 파일에서 다시 읽게 */
    private fun reopen() {
        Store.flush()
        Store.javaClass.getDeclaredField("histCache").apply { isAccessible = true }.set(Store, null)
        CallPoints.javaClass.getDeclaredField("mem").apply { isAccessible = true }.set(CallPoints, null)
    }

    /** 콜 포인트 파일이 깨져 있으면(들어 있는데 하나도 못 읽음) 직전 파일에서 읽는다 */
    @Test fun brokenPointsFileFallsBack() {
        fun add(i: Int) { CallPoints.upsert(ctx, CallInfo("로지", "매탄동 가게$i", "영통동 집$i", listOf("매탄동 가게$i"), listOf("영통동 집$i"), "20,000", pkg = LOGI)); Store.flush() }
        add(1); add(2); add(3)
        val f = java.io.File(ctx.filesDir, "callpoints.json")
        assertEquals(3, org.json.JSONArray(f.readText()).length())
        reopen(); assertEquals(3, CallPoints.all(ctx).size)
        f.writeText("[\"(깨짐, Point(…))\"]")
        reopen(); assertEquals(2, CallPoints.all(ctx).size)
    }

    /** 새 콜이 들어오는 동안 주소 찾기·꿀콜 표시가 앞 콜을 고쳐도 콜이 빠지지 않는다 */
    @Test fun nothingLostWhenSavedTogether() {
        Http.fake = { kakao(it) }
        val n = 150
        val calls = (0 until n).map { i -> CallInfo("로지", "매탄동 가게$i", "영통동 집$i", listOf("매탄동 가게$i"), listOf("영통동 집$i"), "20,000", pkg = LOGI, accepted = i % 10 == 0, capturedAt = System.currentTimeMillis() - i * 1000L) }
        val added = java.util.concurrent.LinkedBlockingQueue<CallInfo>(); val added2 = java.util.concurrent.LinkedBlockingQueue<CallInfo>()
        val ts = listOf(
            Thread { calls.forEach { Store.setCurrent(ctx, it); added += it; added2 += it } },
            Thread { repeat(n) { val c = added.take(); Store.setRecvLoc(ctx, c.key, "매탄동", 37.26, 127.04); Store.setTimesAtCall(ctx, c.key, "도보 1km(약5분)", "약 9분 운행 · 3km") } },
            Thread { repeat(n) { val c = added2.take(); Store.setHoney(ctx, c.key); Store.updateVia(ctx, c.key, "인계동") } },
        )
        ts.forEach { it.start() }; ts.forEach { it.join(60_000) }
        assertFalse(ts.any { it.isAlive })
        reopen()
        val h = Store.history(ctx)
        assertEquals(n, h.size)
        assertTrue(h.all { it.recvArea == "매탄동" && it.honey && it.via == "인계동" && it.dInfoAtCall.isNotEmpty() })
        assertEquals(calls.last().key, Store.current(ctx)!!.key)
        val t = Store.trips(ctx)
        assertEquals(n / 10, t.size)
        assertTrue(t.toString(), t.all { it.recvLat == 37.26 })   // 자동운행기록에도 콜 받은 곳
    }

    /** 같은 것을 동시에 물으면 한 번만 묻는다. 오류는 기억하지 않는다 */
    @Test fun sameQuestionAskedOnce() {
        val n = AtomicInteger()
        Http.fake = { n.incrementAndGet(); Thread.sleep(150); Http.Res(200, "답") }
        val got = java.util.Collections.synchronizedList(ArrayList<String>())
        val ts = (1..6).map { Thread { got += Http.get("http://x/a", "k").body } }
        ts.forEach { it.start() }; ts.forEach { it.join(5000) }
        assertEquals(List(6) { "답" }, got.toList()); assertEquals(1, n.get())
        Http.get("http://x/a", "k"); assertEquals(1, n.get())
        Http.get("http://x/a", "다른 키"); assertEquals(2, n.get())
        n.set(0); Http.fake = { if (n.incrementAndGet() == 1) Http.Res(500, "") else Http.Res(200, "됨") }
        assertEquals(500, Http.get("http://x/b", "k").code); assertEquals("됨", Http.get("http://x/b", "k").body)
        n.set(0); Http.fake = { if (n.incrementAndGet() == 1) throw java.io.IOException("끊김") else Http.Res(200, "됨") }
        assertTrue(runCatching { Http.get("http://x/c", "k") }.exceptionOrNull() is java.io.IOException)
        assertEquals("됨", Http.get("http://x/c", "k").body)
    }

    // ---- 콜카드가 뜨고 읽을 때까지 기다림 없애기 (기사님: "콜 읽는 속도를 최대한 빠르게 읽어야 되는거야") ----

    /** 가짜 화면 칸. onRead = 이 칸의 글자를 가져갈 때 */
    private class Node(private val win: Int, private val t: String?, private val kids: List<Node> = emptyList(), private val pkg: String = "com.logi.daeri", private val onRead: () -> Unit = {}) : android.view.accessibility.AccessibilityNodeInfo() {
        override fun getText(): CharSequence? { onRead(); return t }
        override fun getContentDescription(): CharSequence? = null
        override fun getChildCount() = kids.size
        override fun getChild(i: Int) = kids[i]
        override fun getPackageName(): CharSequence = pkg
        override fun getWindowId() = win
        override fun isVisibleToUser() = true
    }
    private val shown = java.util.concurrent.CopyOnWriteArrayList<android.view.accessibility.AccessibilityWindowInfo>()
    private fun open(id: Int, texts: List<String>, onRoot: () -> Unit = {}, onRead: (Int) -> Unit = {}) {
        val w = android.view.accessibility.AccessibilityWindowInfo.obtain()
        org.robolectric.shadow.api.Shadow.extract<SameRoot>(w).onRoot = onRoot
        shadowOf(w).apply { setId(id); setType(android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION); setRoot(Node(id, null, texts.mapIndexed { i, t -> Node(id, t) { onRead(i) } })) }
        shown.add(0, w); shadowOf(svc).setWindows(shown.toList())
    }
    private fun event(type: Int, win: Int) {
        val e = android.view.accessibility.AccessibilityEvent.obtain(type).apply { packageName = LOGI; eventTime = android.os.SystemClock.uptimeMillis() }
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(android.view.accessibility.AccessibilityRecord::class.java, e, "setWindowId", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Int::class.java, win))
        svc.onAccessibilityEvent(e)
    }
    private val CONTENT = android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
    private val OPENED = android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
    private fun calls() = Store.history(ctx).map { it.originRaw }

    /** 안드로이드가 화면 변화를 늦춰 알리지 않게 (100이면 모든 알림이 0.1초 늦게 옴) */
    @Test fun systemDoesNotHoldEvents() {
        val x = java.io.File("src/main/res/xml").listFiles()!!.map { it.readText() }.single { "<accessibility-service" in it }
        assertTrue("android:notificationTimeout=\"0\"" in x)
    }

    /** 화면 안 내용만 바뀌어도 바로 읽는다 (시험 시계를 1도 움직이지 않는다 — 예전에는 0.15초 뒤) */
    @Test fun contentChangeIsReadAtOnce() {
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000"))
        val t = android.os.SystemClock.uptimeMillis()
        event(CONTENT, 1)
        repeat(1000) { if (calls().isEmpty()) Thread.sleep(5) }   // 화면 일(말풍선)은 돌리지 않는다: 시험 시계가 움직여서
        assertEquals(1, calls().size)
        assertEquals("기다렸다 읽음", t, android.os.SystemClock.uptimeMillis())
    }

    /** 변화가 쏟아져도 쉬지 않고 읽지는 않는다 (대리 앱이 버벅이지 않게): 잠깐 쉬었다가 마지막 모습을 꼭 읽는다 */
    @Test fun burstIsPacedButLastOneIsRead() {
        val reads = AtomicInteger()
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000")) { if (it == 0) reads.incrementAndGet() }
        event(CONTENT, 1); assertTrue(until(5) { reads.get() == 1 && calls().size == 1 })
        shown.clear(); open(1, card("원천동 마바노래방", "우만동 사아빌라", "30,000")) { if (it == 0) reads.incrementAndGet() }
        repeat(20) { event(CONTENT, 1) }; Thread.sleep(150)
        assertEquals("쉬지 않고 또 읽음", 1, reads.get())
        shadowOf(android.os.Looper.getMainLooper()).idleFor(160, TimeUnit.MILLISECONDS)
        assertTrue(until(5) { calls().size == 2 })
        Thread.sleep(100); assertEquals("한 번이면 되는데 여러 번 읽음", 2, reads.get())
    }

    /** 새로 뜬 콜 창을 뒤에 깔린 다른 창보다 먼저 읽는다 */
    @Test fun newWindowIsReadFirst() {
        open(2, card("원천동 마바노래방", "우만동 사아빌라", "30,000"))
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000"))   // 맨 위에 있는 다른 창
        event(OPENED, 2)
        assertTrue(until(5) { calls().size == 2 })
        assertTrue(calls().toString(), calls().last().contains("마바노래방"))   // 목록은 나중에 읽은 것이 위
    }

    /** 긴 목록을 읽는 중에 콜 창이 뜨면 목록은 그만두고 콜 창부터 읽는다. 그만둔 목록도 바로 이어서 다시 읽는다 */
    @Test fun popupCutsInWhileReadingLongList() {
        val order = java.util.Collections.synchronizedList(ArrayList<String>())
        var popped = false
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000") + (1..300).map { "안내 $it" }) { i ->
            order += "목록$i"
            if (i == 10 && !popped) { popped = true; open(2, card("원천동 마바노래방", "우만동 사아빌라", "30,000")) { order += "콜$it" }; event(OPENED, 2) }
        }
        event(CONTENT, 1)
        assertTrue(until(5) { calls().size == 2 })
        assertTrue("목록을 끝까지 읽고 나서야 콜을 읽음: ${order.indexOf("콜0")}", order.indexOf("콜0") in 1..15)
        assertTrue("그만둔 목록을 다시 안 읽음", order.indexOf("목록305") > order.indexOf("콜0"))
    }

    /** 콜 창이 뜰 때 같은 창 알림이 두 번 와도 읽던 것을 버리지 않는다 */
    @Test fun sameWindowNoticeDoesNotRestart() {
        val first = AtomicInteger()
        open(2, card("원천동 마바노래방", "우만동 사아빌라", "30,000")) { if (it == 0) first.incrementAndGet(); if (it == 3 && first.get() == 1) event(OPENED, 2) }
        event(OPENED, 2)
        repeat(1000) { if (calls().isEmpty()) Thread.sleep(5) }
        assertEquals(1, calls().size); assertEquals("처음부터 다시 읽음", 1, first.get())
    }

    /** 0.5초 안전망이 막 읽고 난 뒤에 바뀐 화면도 기다리지 않고 읽는다 */
    @Test fun changeRightAfterPollIsReadAtOnce() {
        (svc.javaClass.getDeclaredField("pollTask").apply { isAccessible = true }.get(svc) as Runnable).run()
        contentChangeIsReadAtOnce()
    }

    private fun pass(ms: Long) { shadowOf(android.os.Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS); Thread.sleep(60) }
    private fun swap(id: Int, texts: List<String>) { shown.clear(); open(id, texts); event(CONTENT, id) }

    /** [수락]·[거부] 버튼이 아직 안 그려진 카드를 읽어도 안 잡은 콜이 자동운행기록에 들어가지 않는다 (목록에는 바로 들어감) */
    @Test fun buttonsDrawnLateIsNotTaken() {
        val c = card("매탄동 가나식당", "인계동 다라아파트", "20,000")
        open(3, c); event(OPENED, 3)
        assertTrue(until(5) { calls().size == 1 }); assertTrue("버튼도 안 그려졌는데 잡은 콜로 기록", Store.trips(ctx).isEmpty())
        pass(80); swap(3, c + listOf("수락", "거부")); repeat(8) { pass(100) }
        assertEquals(1, calls().size); assertTrue("안 잡은 콜이 기록됨", Store.trips(ctx).isEmpty())
        // 진짜로 잡혀 버튼이 사라지면 기록한다 (한 번만)
        swap(3, c + "상세배차정보"); assertTrue(until(5) { pass(60); Store.trips(ctx).size == 1 })
        repeat(5) { pass(100); event(CONTENT, 3) }
        assertEquals(1, Store.trips(ctx).size); assertEquals(1, calls().size)
    }

    /** 처음부터 배정된 화면이면 화면이 더 바뀌지 않아도 0.25초 뒤 스스로 다시 보고 기록한다 */
    @Test fun assignedScreenIsRecordedByItself() {
        open(3, listOf("상세배차정보") + card("매탄동 가나식당", "인계동 다라아파트", "20,000")); event(OPENED, 3)
        assertTrue(until(5) { calls().size == 1 }); assertTrue(Store.trips(ctx).isEmpty())
        assertTrue("배정된 콜이 기록 안 됨", until(5) { pass(40); Store.trips(ctx).size == 1 })   // 시계만 흐른다 (화면 변화 없음)
    }

    /** 콜마너 '픽' 표시가 늦게 그려져도 결국 목록에 남지 않는다 */
    @Test fun pickMarkDrawnLate() {
        val cm = "com.callmaner.driver"; val c = card("매탄동 가나식당", "인계동 다라아파트", "20,000") + listOf("수락", "거부")
        svc.handleScreen(cm, c, "p"); assertEquals(1, calls().size)
        svc.handleScreen(cm, c + "픽", "p"); assertTrue(calls().toString(), calls().isEmpty())
    }

    /** 창이 계속 새로 떠도 두 번 연달아 그만두지는 않는다 → 언젠가는 꼭 읽는다 */
    @Test fun constantPopupsDoNotStopReading() {
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000")) { if (it == 1) event(OPENED, 9) }
        event(CONTENT, 1)
        assertTrue(until(5) { shadowOf(android.os.Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); calls().size == 1 })
        shown.clear(); shadowOf(svc).setWindows(emptyList())
    }

    /** 카드가 덜 그려졌을 때 읽어도 같은 콜이 두 번 남지 않는다 */
    @Test fun halfDrawnCardIsReplaced() {
        fun offer(o: String, d: String, fare: String) = svc.handleScreen(LOGI, card(o, d, fare) + listOf("수락", "거부"), "w")
        offer("매탄동 가나", "인계동 다라아파트", "20,000")
        assertEquals("덜 그려진 카드가 콜로 안 읽혀 시험이 안 됨", listOf("매탄동 가나"), calls())
        offer("매탄동 가나식당", "인계동 다라아파트 101동", "20,000"); main(); Store.flush()
        assertEquals(listOf("매탄동 가나식당"), calls())
        val find = field<android.os.HandlerThread>("findThread"); until(3) { shadowOf(find.looper).isIdle }
        assertEquals(1, CallPoints.all(ctx).size)
        // 요금이 다르면 다른 콜, 다른 곳이면 다른 콜
        offer("매탄동 가나식당 2호점", "인계동 다라아파트 101동", "35,000")
        offer("원천동 마바노래방", "우만동 사아빌라", "35,000")
        assertEquals(3, calls().size)
        // 잡은 콜, 2초 지난 콜은 건드리지 않는다
        val a = CallInfo(source = "로지", originRaw = "매탄동", destRaw = "인계동", originQueries = emptyList(), destQueries = emptyList(), capturedAt = 10_000); val b = a.copy(originRaw = "매탄동 가나식당", capturedAt = 10_500)
        assertTrue(b.completes(a)); assertFalse(b.completes(a.copy(accepted = true))); assertFalse(b.copy(capturedAt = 13_000).completes(a)); assertFalse(a.completes(b))
    }

    /** 첫 콜이 느리지 않게 미리 해 두는 분석은 아무것도 남기지 않는다 */
    @Test fun warmUpLeavesNothing() {
        svc.javaClass.getDeclaredMethod("warmUp").apply { isAccessible = true }.invoke(svc)
        assertTrue(calls().isEmpty() && CallPoints.all(ctx).isEmpty() && Store.trips(ctx).isEmpty())
        @Suppress("UNCHECKED_CAST") val cards = CallReaderService::class.java.getDeclaredField("WARM_CARDS").apply { isAccessible = true }.get(null) as List<Pair<String, List<String>>>
        for ((app, t) in cards) assertTrue("$app 준비용 카드를 못 읽음", CallParser.parse(t, app, allowFreeText = false)?.let { it.originRaw.isNotBlank() && it.destRaw.isNotBlank() } == true)
    }

    // ---- 한 앱이 대답을 안 해도 다른 앱의 콜은 바로 (기사님 기록: T맵이 앞에 있을 때 뜬 카카오 콜이 1.5~3.5초) ----

    /** 앞에 있던 앱이 멈춰 있어도 그 위에 뜬 콜카드는 바로 읽는다. 멈췄던 앱도 풀리면 읽는다 */
    @Test fun stuckAppDoesNotHoldNewCard() {
        CallReaderService.patienceMs = 80
        val hold = CountDownLatch(1); val stuck = CountDownLatch(1)
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000"), onRoot = { stuck.countDown(); hold.await(20, TimeUnit.SECONDS) })
        event(CONTENT, 1); assertTrue(stuck.await(5, TimeUnit.SECONDS))
        try {
            open(2, card("원천동 마바노래방", "우만동 사아빌라", "30,000")); event(OPENED, 2)
            assertTrue("멈춘 앱을 기다리느라 새 콜을 못 읽음", until(2) { calls().size == 1 }); assertTrue(calls().single().contains("마바노래방"))
        } finally { hold.countDown() }
        assertTrue("멈췄던 앱을 다시 안 읽음", until(5) { calls().size == 2 })
    }

    /** 글자를 가져오다 멈춰도, 알림이 한 번만 와도 마찬가지. 멈춘 앱에 자꾸 다시 묻지 않는다 */
    @Test fun stuckWindowInSameScanIsSkipped() {
        CallReaderService.patienceMs = 80
        val hold = CountDownLatch(1); val asked = AtomicInteger()
        open(2, card("원천동 마바노래방", "우만동 사아빌라", "30,000"))
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000")) { if (it == 0) { asked.incrementAndGet(); hold.await(20, TimeUnit.SECONDS) } }   // 맨 위 = 먼저 읽는 창
        event(OPENED, 7)   // 어느 창인지 모르는 변화 → 전부 읽기
        try {
            assertTrue("멈춘 앱을 기다리느라 뒤 창의 콜을 못 읽음", until(2) { calls().size == 1 })
            repeat(6) { pass(100); event(CONTENT, 1); (svc.javaClass.getDeclaredField("pollTask").apply { isAccessible = true }.get(svc) as Runnable).let { p -> field<android.os.Handler>("bg").post(p) } }
            assertEquals("대답 없는 앱에 자꾸 다시 물음", 1, asked.get())
        } finally { hold.countDown() }
        assertTrue(until(5) { pass(20); calls().size == 2 })
    }

    /** 말풍선을 보일지 정하느라 앱 이름을 물어보는 것도 콜 읽기를 막지 않는다 */
    @Test fun askingWhichAppIsShownDoesNotHoldReading() {
        val hold = CountDownLatch(1)
        open(5, listOf("지도"), onRoot = { hold.await(20, TimeUnit.SECONDS) })
        event(OPENED, 5); pass(150)
        try {
            open(2, card("원천동 마바노래방", "우만동 사아빌라", "30,000")); event(OPENED, 2)
            assertTrue(until(2) { calls().size == 1 })
        } finally { hold.countDown() }
    }

    /** 새 콜이 뜨면 기다리던 대답을 그 자리에서 제쳐 둔다 (80밀리초도 기다리지 않음) */
    @Test fun newCardWakesWaiting() {
        val hold = CountDownLatch(1); val stuck = CountDownLatch(1)   // 참을성 3초인데도 바로
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000"), onRoot = { stuck.countDown(); hold.await(20, TimeUnit.SECONDS) })
        event(CONTENT, 1); assertTrue(stuck.await(5, TimeUnit.SECONDS))
        try {
            val t = System.nanoTime()
            open(2, card("원천동 마바노래방", "우만동 사아빌라", "30,000")); event(OPENED, 2)
            assertTrue(until(2) { calls().size == 1 }); assertTrue("새 창이 떠도 앞 창을 계속 기다림", System.nanoTime() - t < 1_500_000_000L)
        } finally { hold.countDown() }
    }

    /** 오래 걸린 콜은 어디서 늦었는지, 어느 앱이 대답을 안 했는지 읽기 기록에 남는다. 빠른 콜에는 안 붙는다 */
    @Test fun slowReadIsExplained() {
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000")); event(OPENED, 1)
        assertTrue(until(5) { calls().size == 1 }); assertFalse(Store.statusLog(ctx), "🐢" in Store.statusLog(ctx))
        CallReaderService.patienceMs = 80
        val from = android.os.SystemClock.uptimeMillis(); val asked = CountDownLatch(1); val go = CountDownLatch(1)
        shown.clear(); open(1, card("원천동 마바노래방", "우만동 사아빌라", "30,000"), onRoot = { asked.countDown(); go.await(20, TimeUnit.SECONDS) }); event(CONTENT, 1)
        pass(200); assertTrue(asked.await(5, TimeUnit.SECONDS))
        shadowOf(android.os.Looper.getMainLooper()).idleFor(1300, TimeUnit.MILLISECONDS); go.countDown()
        assertTrue(until(5) { calls().size == 2 && "🐢" in Store.statusLog(ctx) })
        val line = Store.statusLog(ctx).lines().first { "🐢" in it }
        assertTrue(line, Regex("창 (1\\.\\d\\d)").containsMatchIn(line)); assertTrue(android.os.SystemClock.uptimeMillis() - from >= 1300)
    }

    /** 버튼 이름을 물어보는 동안에도 새 콜 소식을 받는다. 이름을 알게 되면 [수락]은 그대로 기록된다 */
    @Test fun askingButtonNameDoesNotHoldNotices() {
        svc.handleScreen(LOGI, card("매탄동 가나식당", "인계동 다라아파트", "20,000") + listOf("수락", "거부"), "w"); assertTrue(Store.trips(ctx).isEmpty())
        val hold = CountDownLatch(1); val asked = CountDownLatch(1)
        svc.buttonOf = { Node(1, "수락") { asked.countDown(); hold.await(5, TimeUnit.SECONDS) } }
        try {
            val t = System.nanoTime()
            svc.onAccessibilityEvent(android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED).apply { packageName = LOGI })
            assertTrue("버튼 이름을 기다리느라 알림 받는 줄이 멈춤", System.nanoTime() - t < 2_000_000_000L)
            assertTrue("버튼에 묻지 않음", asked.await(5, TimeUnit.SECONDS))
        } finally { hold.countDown() }
        assertTrue("누른 [수락]이 기록 안 됨", until(5) { Store.trips(ctx).size == 1 })
    }

    /** 먹통이 된 앱은 6초 뒤 그만두고, 풀리면 처음부터 다시 읽는다 (반쪽만 읽은 글자는 쓰지 않음) */
    @Test fun deadAppIsGivenUpAndAskedAgain() {
        CallReaderService.patienceMs = 80
        val go = CountDownLatch(1); val asked = CountDownLatch(1); val first = AtomicInteger()
        open(1, card("매탄동 가나식당", "인계동 다라아파트", "20,000")) { if (it == 0) first.incrementAndGet(); if (it == 2 && first.get() == 1) { asked.countDown(); go.await(20, TimeUnit.SECONDS) } }
        event(CONTENT, 1); assertTrue(asked.await(5, TimeUnit.SECONDS)); Thread.sleep(150)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(7, TimeUnit.SECONDS); assertTrue(calls().isEmpty()); go.countDown()
        assertTrue(until(5) { pass(20); calls().size == 1 }); assertTrue("처음부터 다시 안 읽음", first.get() >= 2)
    }
}
