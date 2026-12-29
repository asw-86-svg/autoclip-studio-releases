package com.daeri.navi

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import com.daeri.navi.Store.bubbleKeepSec
import com.daeri.navi.Store.bubbleMode
import com.daeri.navi.Store.bubbleVibrate
import com.daeri.navi.Store.detectPaused
import com.daeri.navi.Store.taksonRedHourly
import com.daeri.navi.Store.kakaoBubble
import kotlin.math.abs

/**
 * 접근성 서비스: 대리 프로그램 화면의 글자를 읽어 콜 정보를 뽑고,
 * 화면 위에 '출/도' 말풍선 버튼을 띄운다. (화면을 읽기만 하고 누르거나 수락하지 않음)
 */
class CallReaderService : AccessibilityService() {

    companion object {
        /** 이벤트 없이도 화면을 다시 읽는 간격 */
        const val POLL_MS = 500L
        /** 버튼 없는 카드를 '잡은 콜'로 믿기까지 지켜보는 시간 */
        const val SURE_MS = 250L
        /** 창 하나를 읽는 데 이만큼 넘게 걸리면 그 창은 따로 읽게 두고 다음 창으로 넘어간다 */
        @Volatile internal var patienceMs = 80L
        /** 창 하나를 이만큼 읽어도 안 끝나면 그만두고 다시 */
        const val GIVE_UP_MS = 6_000L
        /** 콜 하나 읽는 데 이만큼 넘게 걸리면 어디서 늦었는지 읽기 기록에 남긴다 */
        const val SLOW_MS = 500L
        /** 글자 한 자를 동그라미 안에 그린다 (말풍선의 노란 '제' 표시) */
        class CircleTag(private val bg: Int, private val fg: Int) : android.text.style.ReplacementSpan() {
            private fun size(p: android.graphics.Paint) = (p.descent() - p.ascent()) * 0.95f
            override fun getSize(p: android.graphics.Paint, t: CharSequence?, s: Int, e: Int, fm: android.graphics.Paint.FontMetricsInt?) = size(p).toInt()
            override fun draw(c: android.graphics.Canvas, t: CharSequence, s: Int, e: Int, x: Float, top: Int, y: Int, bottom: Int, p: android.graphics.Paint) {
                val d = size(p); val cy = y + (p.ascent() + p.descent()) / 2f
                val old = p.color; val oldSize = p.textSize; val oldAlign = p.textAlign
                p.color = bg; c.drawCircle(x + d / 2f, cy, d / 2f, p)
                p.color = fg; p.textSize = oldSize * 0.72f; p.textAlign = android.graphics.Paint.Align.CENTER
                c.drawText(t, s, e, x + d / 2f, cy - (p.ascent() + p.descent()) / 2f, p)
                p.color = old; p.textSize = oldSize; p.textAlign = oldAlign
            }
        }

        /** 제휴 콜이면 "출 → 도" 의 '도' 옆에 빨간 (제) */
        fun bubbleText(lines: List<String>, partner: Boolean, red: Boolean = false, home: Boolean = false): CharSequence {
            val sb = android.text.SpannableStringBuilder()
            lines.forEachIndexed { i, l ->
                if (i > 0) sb.append("\n")
                val mark = "출 → 도"
                if (l.startsWith("경유 ")) {
                    // 경유 줄: '경유' 글자를 노란 바탕으로 크게 눈에 띄게
                    val st = sb.length
                    sb.append(" 경유 ")
                    sb.setSpan(android.text.style.BackgroundColorSpan(0xFFFFC400.toInt()), st, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(android.text.style.ForegroundColorSpan(0xFF000000.toInt()), st, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.append(" ").append(l.removePrefix("경유 "))
                } else if ((partner || home) && l.startsWith(mark)) {
                    sb.append(mark)
                    // 귀가지원콜: 청록 동그라미 안에 흰 '귀'
                    if (home) {
                        val st = sb.length
                        sb.append(" 귀")
                        sb.setSpan(CircleTag(0xFF14B8A6.toInt(), 0xFFFFFFFF.toInt()), st + 1, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    // 제휴: 파란·빨간 말풍선 모두 노란 동그라미 안에 검은 '제' (기사님: 노란색 제로 통일)
                    if (partner) {
                        val st = sb.length
                        sb.append(" 제")
                        sb.setSpan(CircleTag(0xFFFFC400.toInt(), 0xFF000000.toInt()), st + 1, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    sb.append(l.removePrefix(mark))
                } else sb.append(l)
            }
            return sb
        }

        /** 경유지를 말풍선용으로 짧게: "인천 송림동 297-29, 서정동" → "송림동 · 서정동" */
        fun shortVia(via: String): String =
            via.split(Regex("""\s*[,→>]\s*""")).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ") { v ->
                v.split(" ").firstOrNull { t -> Regex("""[가-힣](동|읍|면|리|가)$""").containsMatchIn(t) } ?: v.split(" ").take(2).joinToString(" ")
            }

        /** 말풍선 모양 (캡처 테스트에서도 같은 모양을 쓰려고 따로 둠) */
        val BUBBLE_BLUE = 0xEE1E6FE0.toInt()
        val BUBBLE_RED = 0xEED93025.toInt()

        fun makeBubbleView(ctx: android.content.Context): TextView {
            fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
            return TextView(ctx).apply {
                text = "출/도"
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setLineSpacing(dp(2).toFloat(), 1f)
                setTextColor(0xFFFFFFFF.toInt())
                gravity = Gravity.CENTER
                minWidth = dp(64); minHeight = dp(64)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(32).toFloat()
                    setColor(BUBBLE_BLUE)
                    setStroke(dp(2), 0xFFFFFFFF.toInt())
                }
                elevation = dp(6).toFloat()
            }
        }

        @Volatile var instance: CallReaderService? = null
            private set

        /** 화면 앱이 바뀐 걸로 치지 않는 것 (상단바·키보드 등) */
        private val SYSTEM_PKGS = setOf(
            "com.android.systemui", "com.samsung.android.honeyboard", "com.google.android.inputmethod.korean",
            "com.google.android.inputmethod.latin", "com.samsung.android.app.aodservice",
        )

        private val IGNORE_PKGS = setOf(
            "com.android.systemui", "com.sec.android.app.launcher", "com.google.android.apps.nexuslauncher",
            "com.samsung.android.honeyboard", "com.google.android.inputmethod.korean",
            "com.google.android.inputmethod.latin", "com.samsung.android.app.aodservice",
        )
        /** 분석 준비용 가짜 콜카드 (앱마다 한 장, 실제 손님 아님) */
        private val WARM_CARDS = listOf(
            "카카오T 대리" to listOf("프로 단독배정", "출발", "가나동 준비아파트", "도착", "경기 수원시 준비로 1-2", "약 26분 운행", "실제 \n 수익", "카드 | 확정 | 27,200", "넘기기", "단독배정 수락"),
            "로지" to listOf("상세배차정보", "출발지", "탁송)수원준비로1-3", "도착지", "분당준비센터/홍길동", "요금", "25,000", "적요", "준비"),
            "콜마너" to listOf("출발지", "수원시 팔달구 가나동 준비노래방", "도착지", "용인시 기흥구 가나동", "요금", "현금45K(+3K)", "수락", "거부"),
            "T맵대리" to listOf("출발", "가나동 준비호텔 2", "도착", "경기 용인시 수지구 준비로 3", "도보 13분", "약 26분 운행", "31,000원", "콜 수락하기"),
        )
        private val SKIP_WINDOWS = setOf(
            android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD,
            android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
            android.view.accessibility.AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER,
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    // 화면 읽기는 뒤쪽 전용 스레드에서 (콜단지·대리앱 화면이 버벅이지 않게)
    // 지도 앱 등이 같이 바빠도 밀리지 않게 우선순위를 올린다 (기사님: "콜 읽는 속도를 최대한 빠르게")
    private val scanThread = android.os.HandlerThread("daeri-scan", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val bg = Handler(scanThread.looper)
    /**
     * 읽은 콜의 주소·동네 이름을 인터넷으로 찾아 저장하는 줄. 화면 읽기(bg)와 반드시 따로 —
     * 같은 줄에 있으면 앞 콜 주소를 찾는 몇 초 동안 다음 콜카드를 못 읽는다 (기사님: 콜 읽는 시간이 너무 느려)
     */
    private val findThread = android.os.HandlerThread("daeri-find").apply { start() }
    private val find = Handler(findThread.looper)
    /** 말풍선 시간 계산 전용. 여러 줄이라 앞 콜 계산이 안 끝나도 새 콜은 바로 시작하고, 출발지·도착지를 동시에 찾는다 */
    private val calc = java.util.concurrent.ThreadPoolExecutor(0, Int.MAX_VALUE, 20L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue<Runnable>()) { r ->
        Thread(r, "daeri-bubble").apply { isDaemon = true }
    }
    /** 이번 읽기를 부른 화면 변화가 일어난 때 (콜카드가 뜨고 읽을 때까지 걸린 시간을 읽기 기록에 남기려고) */
    @Volatile private var seenAt = 0L
    /** 그 변화를 안드로이드가 콜단지에 알려 준 때 */
    @Volatile private var heardAt = 0L
    private var scanFrom = 0L
    private var scanHeard = 0L
    @Volatile private var pendingAt = 0L
    /**
     * 이벤트로 읽을 때는 바뀐 창만 읽는다 (분할 화면: 한쪽 앱의 1초마다 바뀌는 '남은시간' 때문에 양쪽 창을 매번 통째로 읽느라
     * 새 콜카드 읽기가 늦어지던 것). 새 창·팝업이 뜨거나 어느 창인지 모르면 전부. 0.5초 안전망은 언제나 전부.
     */
    private val dirtyWins = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var dirtyAll = true
    /** 방금 새로 뜬 창 — 다른 창보다 먼저 읽는다 */
    @Volatile private var firstWin = -1
    /** 다른 화면을 읽는 중에 새 창이 떴다 → 읽던 것을 그만두고 새 창부터 (그만둔 화면은 바로 이어서 다시 읽음) */
    @Volatile private var cutIn = false
    @Volatile private var readingWin = -1
    @Volatile private var mayStop = true
    /** 마지막 읽기가 끝난 때와 걸린 시간 */
    private var scanEnd = 0L
    private var scanCost = 0L
    private val plan = Any()
    private val scanTask = object : Runnable {
        override fun run() {
            val only: Set<Int>? = synchronized(plan) {
                // 첫 변화는 바로 읽고, 변화가 이어질 때만 앞 읽기 뒤에 조금 쉰다 (가벼운 콜카드는 짧게, 긴 목록은 읽은 시간만큼 —
                // 글자를 가져오는 동안 대리 앱이 멈칫하므로 쉬지 않고 읽으면 [수락] 버튼이 버벅인다)
                val ready = scanEnd + if (dirtyAll) 30L else scanCost.coerceIn(60L, 150L)
                if (android.os.SystemClock.uptimeMillis() < ready) { pendingAt = ready; bg.postAtTime(this, ready); return }
                pendingAt = 0L
                scanFrom = seenAt; scanHeard = heardAt; seenAt = 0L
                val wins = HashSet(dirtyWins); dirtyWins.removeAll(wins)
                (if (dirtyAll) null else wins).also { dirtyAll = false }
            }
            scan(only)
        }
    }

    /**
     * 안전망: 이벤트가 안 와도 0.5초마다 화면에 떠 있는 대리 앱 창을 다시 읽는다.
     * (다른 앱이 앞에 있을 때 카카오가 위에 띄우는 단독배정 카드처럼, 알림 없이 잠깐 떴다 사라지는 콜을 놓치지 않게)
     */
    /** 지금 읽기가 0.5초 안전망에서 온 것인지 (이때는 숨겨진 말풍선을 다시 띄우지 않음) */
    @Volatile private var polling = false
    private val pollTask = object : Runnable {
        override fun run() {
            polling = true; scanFrom = android.os.SystemClock.uptimeMillis(); scanHeard = scanFrom; runCatching { scan() }; polling = false
            bg.postDelayed(this, POLL_MS)
        }
    }
    private var bubble: TextView? = null

    override fun onServiceConnected() {
        instance = this
        bg.removeCallbacks(pollTask); bg.postDelayed(pollTask, POLL_MS)
        // 저장해 둔 콜을 미리 읽어 둔다 (첫 콜카드가 파일 읽기를 기다리지 않게)
        Store.later { Store.history(this); CallPoints.all(this); warmUp() }
        // 앱을 다시 켰을 때 지난 콜로 빈 '출/도' 말풍선을 띄우지 않는다 (새 콜이 오면 뜸)
    }

    /** 글자 분석을 미리 몇 번 해 둔다: 켜고 나서 첫 콜만 유난히 느린 것(처음 쓰는 코드 준비)을 없애려고. 저장·표시는 하지 않음 */
    private fun warmUp() = repeat(3) {
        for ((app, t) in WARM_CARDS) {
            CallParser.looksLikeCall(t.joinToString("\n")); CallParser.parseViaDetail(t); CallParser.parseRideDetail(t)
            CallParser.parse(t, app, allowFreeText = false)?.let { CallParser.looksLikeAddress(it.originRaw); it.key; it.originQueries; it.destQueries }
        }
    }

    override fun onDestroy() {
        hideBubble()
        bg.removeCallbacks(pollTask)
        scanThread.quitSafely(); findThread.quitSafely(); calc.shutdown(); readers.shutdown()
        instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val type = event.eventType
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) return
        val pkg = event.packageName?.toString()
        readFor(event, type, pkg)
        // '대리 앱 볼 때만' 모드: 화면에 떠 있는 앱 창이 바뀌면 말풍선 보이기/숨기기 (콜카드 읽기를 먼저 맡긴 다음에)
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) updateForeground()
    }

    /** 누른 버튼 (시험에서 바꿔 끼울 수 있게) */
    internal var buttonOf: (AccessibilityEvent) -> AccessibilityNodeInfo? = { it.source }

    private fun readFor(event: AccessibilityEvent, type: Int, pkg: String?) {
        if (pkg != null && (pkg == packageName || pkg in IGNORE_PKGS || !isCallApp(pkg))) return
        // 기사님이 대리 앱에서 [수락]/[즉시배차]를 누르면 → 지금 콜을 자동운행기록에
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            if (pkg != null) {
                // 버튼 글자가 이벤트에 없으면(카카오 등) 누른 버튼 안쪽 글자까지 확인
                val words = ArrayList<String>()
                event.text?.forEach { words += it.toString() }
                event.contentDescription?.let { words += it.toString() }
                val ev = @Suppress("DEPRECATION") AccessibilityEvent.obtain(event)
                later {
                    runCatching { buttonOf(ev)?.let { collect(it, words, 0, intArrayOf(0)) } }
                    bg.post { handleClick(pkg, words) }
                }
            }
            dirtyAll = true
            schedule(450L)
            return
        }
        if (seenAt == 0L) { heardAt = android.os.SystemClock.uptimeMillis(); seenAt = event.eventTime }
        // 대리 앱이 알림으로만 콜을 알려줄 때 (화면이 홈이어도)
        if (type == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            if (pkg != null) readNotification(event, pkg)
            // 대리 앱 알림이 오면 콜 카드가 같이 뜨는 경우가 많다 → 바로 화면도 읽기
            dirtyAll = true
            schedule(0L)
            return
        }
        // 새 화면·팝업이든 화면 안 내용이든 바로 읽는다. 변화가 계속 이어질 때 쉬는 시간은 scanTask 에서
        val windowChange = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val opened = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || windowChange && Build.VERSION.SDK_INT >= 28 && event.windowChanges and AccessibilityEvent.WINDOWS_CHANGE_ADDED != 0
        synchronized(plan) {
            if (windowChange || event.windowId < 0) dirtyAll = true else dirtyWins += event.windowId
            // 지금 읽고 있는 바로 그 창이면 그만두지 않는다 (한 창이 뜰 때 알림이 두 번 온다)
            if (opened && event.windowId >= 0) { firstWin = event.windowId; if (event.windowId != readingWin) cutIn = true }
        }
        if (cutIn) synchronized(gate) { gate.notifyAll() }   // 다른 창의 대답을 기다리는 중이면 깨운다
        schedule(0L)
    }

    private fun schedule(delay: Long): Unit = synchronized(plan) {
        val at = android.os.SystemClock.uptimeMillis() + delay
        val p = pendingAt
        if (p != 0L && p <= at) return // 이미 더 빨리 읽기로 예약됨
        bg.removeCallbacks(scanTask)
        pendingAt = at
        bg.postAtTime(scanTask, at)
    }

    private val ACCEPT_WORDS = setOf("수락", "콜수락", "수락하기", "콜수락하기", "즉시배차", "단독배정확인", "단독배정수락", "배차")
    private val ASSIGNED_WORDS = listOf("배정완료", "도착알림", "고객과통화", "고객과메시지", "운행시작", "운행을시작", "배차완료")
    private val CANCEL_WORDS = listOf("취소되었습니다", "거부성공", "거부되었습니다", "배차가취소", "오더거부성공")

    /** 지금 콜을 '배정'으로 바꾸고 자동운행기록에 넣는다 */
    /** 배정 완료 화면 주소를 못 읽어 짐작으로 기록한 콜 (나중에 화면을 제대로 읽어 다르면 뺀다) */
    @Volatile private var guessedKey: String? = null

    /**
     * 카카오 '배정 완료' 화면인데 주소를 못 읽었을 때: 화면의 금액으로 받은 콜 목록(최근 30분, 같은 앱)에서 그 콜을 찾아 기록.
     * 금액이 있는데 맞는 콜이 없으면 기록하지 않는다 (기사님: 구의동을 잡았는데 방금 본 다른 콜이 기록됨).
     * 금액도 못 읽었으면 방금 본 콜이 3분 안의 것일 때만 그걸로.
     */
    private fun acceptAssigned(pkg: String, texts: List<String>) {
        val fare = texts.firstNotNullOfOrNull { t -> Regex("""^\s*(\d{1,3}(?:,\d{3})+)\s*$""").find(t.substringAfterLast('|'))?.groupValues?.get(1) }?.let { CallParser.won(it) } ?: 0
        val cur = Store.current(this)
        val now = System.currentTimeMillis()
        if (fare > 0) {
            // 최근 3분 안에 본 같은 앱·같은 금액 콜이 딱 하나일 때만. 실제로 잡으면 카드를 보고 몇 초 안에 배정 화면이 뜬다
            // (귀가지원콜 자동수락처럼 카드 없이 배정되는 콜에, 한참 전에 본 같은 금액 콜이 잘못 기록되지 않게)
            val same = Store.history(this).filter { it.pkg == pkg && now - it.capturedAt < 3 * 60_000L && CallParser.won(it.fare) == fare }
            if (same.size != 1) {
                status("⚠️ 배정 완료 화면 ${"%,d".format(fare)}원: 같은 금액 콜이 ${if (same.isEmpty()) "없어" else "${same.size}개라 어느 건지 몰라"} 기록 안 함")
                return
            }
            val h = same.first()
            if (cur != null && cur.key == h.key) { acceptCurrent(pkg, "배정 완료 화면 ${"%,d".format(fare)}원"); guessedKey = cur.key; return }
            Store.setCurrent(this, h.copy(accepted = true), takenAt = now); guessedKey = h.key
            status("🚗 ${h.source} 배정 완료 화면 ${"%,d".format(fare)}원 → 받은 콜 목록에서 찾아 기록: ${h.originDisplay} → ${h.destDisplay}")
            return
        }
        // 주소도 금액도 못 읽었으면 방금(1분 안) 본 콜일 때만
        if (cur == null || cur.pkg != pkg || now - cur.capturedAt > 60_000L) { status("⚠️ 배정 완료 화면 주소·금액을 못 읽고 1분 안에 본 콜도 없어 기록 안 함"); return }
        acceptCurrent(pkg, "배정 완료 화면"); guessedKey = cur.key
        status("⚠️ 배정 완료 화면 주소를 못 읽어 방금 콜로 기록")
    }

    private fun acceptCurrent(pkg: String, why: String) {
        val cur = Store.current(this) ?: run { status("⚠️ 수락($why)을 봤지만 지금 콜이 없어요"); return }
        if (cur.accepted) return
        if (cur.pkg != pkg) { status("⚠️ 수락($why)을 봤지만 지금 콜이 다른 앱 콜이에요 (${cur.source})"); return }
        if (System.currentTimeMillis() - cur.capturedAt > 30 * 60_000L) { status("⚠️ 수락($why)을 봤지만 지금 콜이 30분 넘게 지났어요"); return }
        Store.setCurrent(this, cur.copy(accepted = true), takenAt = System.currentTimeMillis())
        status("🚗 ${cur.source} 콜 수락($why) → 자동운행기록에 넣었어요: ${cur.originDisplay} → ${cur.destDisplay}")
    }

    /** 배차취소·거부가 확인되면 방금 넣은 기록을 뺀다 */
    private fun cancelCurrent(pkg: String) {
        val cur = Store.current(this) ?: return
        if (!cur.accepted || cur.pkg != pkg || System.currentTimeMillis() - cur.capturedAt > 10 * 60_000L) return
        Store.unrecordCall(this, cur.key)
        status("↩ ${cur.source} 배차취소/거부 → 자동운행기록에서 뺐어요")
    }

    private val callAppCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** 대리·탁송 앱만 읽는다. 카톡·문자·브라우저·채팅앱 등은 '출발/도착' 글자가 있어도 무시 */
    private fun isCallApp(pkg: String): Boolean = callAppCache.getOrPut(pkg) {
        // 최강대리기사 같은 기록·관리용 앱은 대리 앱이 아니므로 읽지 않는다
        if ("choigang" in pkg.lowercase() || appLabel(pkg).let { "최강" in it }) false
        else if (listOf("callmaner", "logi", "kakao.driver", "kakaomobility.driver", "daeri", "takson", "tmap.driver", "tmapdriver", "tmap.daeri", "idrive", "i-drive").any { it in pkg.lowercase() }) true
        else appLabel(pkg).let { label ->
            // 아이드라이브(앱 이름에 '드라이브')도 대리 앱
            listOf("대리", "로지", "콜마너", "탁송", "기사", "드라이버", "드라이브", "커넥트").any { it in label } ||
                "driver" in label.lowercase() || "idrive" in label.lowercase().replace("-", "").replace(" ", "")
        }
    }

    private fun readNotification(event: AccessibilityEvent, pkg: String) {
        val texts = ArrayList<String>()
        event.text?.forEach { t -> t?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it } }
        (event.parcelableData as? android.app.Notification)?.extras?.let { ex ->
            listOf("android.title", "android.text", "android.bigText", "android.subText", "android.summaryText").forEach { k ->
                ex.getCharSequence(k)?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }
            }
            ex.getCharSequenceArray("android.textLines")?.forEach { l -> l?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it } }
        }
        // 알림 모양을 앱이 직접 그린 경우(카카오 단독배정 등): 그 안의 글자까지 꺼내 읽는다
        (event.parcelableData as? android.app.Notification)?.let { n ->
            @Suppress("DEPRECATION")
            listOfNotNull(n.contentView, n.bigContentView, n.headsUpContentView).forEach { rv ->
                runCatching {
                    val v = rv.apply(applicationContext, android.widget.FrameLayout(applicationContext))
                    fun walk(x: android.view.View) {
                        if (x is android.widget.TextView) x.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }
                        if (x is android.view.ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
                    }
                    walk(v)
                }
            }
        }
        val uniq = texts.distinct()
        if (uniq.isEmpty()) return
        bg.post {
            Store.addDump(this, appName(pkg) + " 알림", uniq)
            // 알림은 대리 앱에서 온 것만 받으므로 '출발: / 도착:' 같은 자유 글 형식도 허용
            val call = CallParser.parse(uniq, appName(pkg), allowFreeText = true)?.copy(pkg = pkg) ?: return@post
            if (call.originRaw.isBlank() || call.destRaw.isBlank()) return@post
            // 알림 글은 자유 형식이라 주소처럼 보일 때만 콜로 (로지 '우선배차 소속회사그룹…' 안내 알림 등은 무시)
            if (!CallParser.looksLikeAddress(call.originRaw) || !CallParser.looksLikeAddress(call.destRaw)) return@post
            // 이미 지금 콜이고 그 콜 말풍선을 한 번이라도 띄웠으면 그대로 (콜단지에서 열어만 본 콜이면 아래로 내려가 띄운다)
            if (call.key == Store.current(this)?.key && call.key == shownKey) return@post
            Store.setCurrent(this, call.copy(accepted = false))
            if (bubbleFor(pkg)) handler.post { showBubble(); pulse(); bubbleEta(call); keepBubble() }
        }
    }

    private val hm = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA)
    private fun status(msg: String) = Store.setStatus(this, "${hm.format(java.util.Date())} $msg")

    /** 뒤쪽 스레드에서 실행 */
    private fun scan(only: Set<Int>? = null) {
        val t = android.os.SystemClock.uptimeMillis()
        cutIn = false
        var whole = true
        try { whole = scanInner(only) } catch (e: Throwable) { status("⚠️ 읽기 오류: ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}") }
        // 그만둔 바로 다음 읽기는 끝까지 간다 (새 창이 계속 떠도 아무것도 못 읽는 일이 없게)
        mayStop = whole; readingWin = -1
        // 0.5초 안전망 읽기는 세지 않는다 (바로 뒤에 뜬 콜이 기다리지 않게)
        if (!polling) { scanEnd = android.os.SystemClock.uptimeMillis(); scanCost = scanEnd - t }
        if (!whole) { synchronized(plan) { dirtyAll = true; scanEnd = 0L }; schedule(0L) }
    }

    // ---- 창마다 따로 읽기 ----
    // 글자는 그 앱이 대답해 줘야 읽힌다. 앱이 멈칫하면 안드로이드는 5초까지 기다리므로, 창을 한 줄로 읽으면 T맵이 멈칫하는 동안
    // 그 위에 뜬 카카오 콜까지 못 읽는다 (기사님 읽기 기록: 카카오 콜 몇 개만 1.5~3.5초)
    private val readers = java.util.concurrent.ThreadPoolExecutor(0, Int.MAX_VALUE, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue<Runnable>()) { r ->
        Thread({ runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY) }; r.run() }, "daeri-read").apply { isDaemon = true }
    }
    private inner class Reading(val key: Int) {
        val seen = scanFrom; val heard = scanHeard; val poll = polling
        val from = android.os.SystemClock.uptimeMillis()
        var rootAt = 0L; var doneAt = 0L
        var win = -1; var pkg = ""
        val texts = ArrayList<String>(); val imgs = ArrayList<String>()
        /** 그만 읽기 (새 창이 떠서) / 다 읽음 / 기다리지 않고 넘어감 / 읽는 동안 또 바뀜 */
        @Volatile var stop = false
        @Volatile var late = false
        var done = false; var again = false
    }
    /** 앱에 물어보는 일은 모두 여기서 (대답이 늦어도 콜 읽는 줄·알림 받는 줄이 멈추지 않게) */
    private fun later(job: () -> Unit) { try { readers.execute { runCatching(job) } } catch (_: java.util.concurrent.RejectedExecutionException) {} }   // 거절 = 서비스가 꺼지는 중
    private val gate = Object()
    /** 아직 대답을 못 받은 창 (읽는 줄에서만 만짐). 이 창에는 대답이 올 때까지 다시 묻지 않는다 */
    private val flying = HashMap<Int, Reading>()
    /** 창 번호 → 앱. 창의 앱은 바뀌지 않으므로 대리 앱이 아닌 창에는 다시 묻지 않는다 */
    private val winApp = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val ACTIVE = -1
    private fun readable(pkg: String) = pkg.isNotEmpty() && pkg != packageName && pkg !in IGNORE_PKGS && isCallApp(pkg)

    /** 창 하나를 읽기 시작하고 잠깐 기다린다. null = 대답을 기다리는 중인 창이라 건너뜀 */
    private fun read(key: Int, only: Set<Int>?, skip: Set<Int>, root: () -> AccessibilityNodeInfo?): Reading? {
        flying[key]?.let { if (!polling) it.again = true; return null }
        val r = Reading(key); flying[key] = r; readingWin = key
        later {
            try {
                val n = root()
                r.rootAt = android.os.SystemClock.uptimeMillis()
                if (n != null) {
                    r.win = n.windowId; r.pkg = n.packageName?.toString().orEmpty()
                    if (key == ACTIVE && readingWin == ACTIVE) readingWin = r.win
                    if (r.pkg.isNotEmpty()) winApp[r.win] = r.pkg
                    if (r.win !in skip && (only == null || r.win in only) && readable(r.pkg)) collect(n, r.texts, 0, intArrayOf(0), r.imgs) {
                        // 앱이 먹통이면 칸마다 5초씩 기다리게 된다 → 그만두고 처음부터 다시 묻는다
                        // 새 창이 뜨면 읽는 쪽에서 바로 그만둔다. 기다리지 않고 넘어간 창은 콜 창과 따로 읽히므로 그대로 끝까지
                        if (cutIn && mayStop && !r.late || android.os.SystemClock.uptimeMillis() - r.from > GIVE_UP_MS) r.stop = true
                        r.stop
                    }
                }
            } catch (_: Throwable) {}
            r.doneAt = android.os.SystemClock.uptimeMillis()
            synchronized(gate) { r.done = true; gate.notifyAll(); if (r.late) bg.post { finish(r) } }
        }
        synchronized(gate) {
            val end = System.nanoTime() + patienceMs * 1_000_000L
            while (!r.done && !(cutIn && mayStop)) { val left = (end - System.nanoTime()) / 1_000_000L; if (left <= 0) break; gate.wait(left) }
            if (cutIn && mayStop) r.stop = true
            if (r.done) flying.remove(key) else r.late = true
        }
        return r
    }

    /** 늦게 끝난 창 처리 (읽는 줄에서) */
    private fun finish(r: Reading) {
        flying.remove(r.key)
        if (!r.stop) {
            polling = r.poll; scanFrom = r.seen; scanHeard = r.heard
            try { deliver(r) } catch (e: Throwable) { status("⚠️ 읽기 오류: ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}") }
            polling = false
            if (!r.poll) { scanEnd = android.os.SystemClock.uptimeMillis(); scanCost = scanEnd - r.from }
        }
        // 읽다가 그만둔 창은 쉬지 않고 바로 이어서 다시 읽는다
        if (r.again || r.stop) { synchronized(plan) { if (r.key >= 0) dirtyWins += r.key else dirtyAll = true; if (r.stop) scanEnd = 0L }; schedule(0L) }
    }

    /** 읽은 창 하나를 처리 */
    private fun deliver(r: Reading) {
        if (r.texts.isEmpty()) return
        readMs = r.doneAt - r.from; reading = r
        screenImages = r.imgs.distinct().take(60)
        // 그림으로 된 탁송 표시(콜마너 초록 '탁'): 그림 이름에 tak·consign 이 있으면 '탁' 글자로 넣어 준다
        if (r.imgs.any { isTakMark(it) }) r.texts += "탁"
        // 콜마너 '픽' 표시가 그림이면 (이름에 pick 낱말) '픽' 글자로 넣어 준다 → 아래에서 수집 안 함
        if ("callmaner" in r.pkg.lowercase() && r.imgs.any { isPickMark(it) }) r.texts += "픽"
        try { handleScreen(r.pkg, r.texts, "${r.pkg}#${r.win}", live = true) } finally { reading = null }
    }

    /** false = 새 창이 떠서 중간에 그만둠 */
    private fun scanInner(only: Set<Int>? = null): Boolean {
        // 지금 화면 + 다른 앱 위에 떠 있는 팝업 창까지 모두 읽는다. 방금 뜬 창 → 지금 화면 → 나머지 순서로, 창 하나씩 읽고 바로 처리
        // 안 읽을 창(바뀌지 않은 창·키보드·콜단지 말풍선·분할선·대리 앱이 아닌 창)은 내용을 가져오지도 않는다 (창마다 시간이 걸림)
        val all = runCatching { windows }.getOrDefault(emptyList())
        if (winApp.size > 200) winApp.keys.retainAll(all.map { it.id }.toSet())
        val list = all.filter { (only == null || it.id in only) && it.type !in SKIP_WINDOWS }
        val done = HashSet<Int>()
        /** true = 그만두기 */
        fun one(key: Int, root: () -> AccessibilityNodeInfo?): Boolean {
            if (cutIn && mayStop) return true
            if (key in done || winApp[key]?.let { !readable(it) } == true) return false
            val r = read(key, only, HashSet(done), root) ?: return false
            if (r.stop) return true
            if (r.late) return false
            // 한 창에서 콜을 읽었다고 멈추지 않고 나머지 창도 읽는다.
            // (분할 화면에 대리 앱 두 개를 띄우면, 위쪽 앱에 떠 있는 콜 때문에 아래쪽 앱의 새 콜카드를 못 읽던 것 — 기사님: 콜카드 씹힘)
            if (r.win >= 0) { done += r.win; deliver(r) }
            return false
        }
        list.firstOrNull { it.id == firstWin }?.let { w -> firstWin = -1; if (one(w.id) { w.root }) return false }
        val active = list.firstOrNull { it.isActive }
        if (active != null) { if (one(active.id) { active.root }) return false }
        if ((active == null || active.id !in done && active.id !in flying) && (only == null || list.size < only.size) && one(ACTIVE) { rootInActiveWindow }) return false
        for (w in list) if (one(w.id) { w.root }) return false
        return true
    }
    /** 이번 창의 글자를 가져오는 데 걸린 시간 (읽기 기록에 남기려고) */
    private var readMs = 0L
    private var reading: Reading? = null

    /** 콜 하나가 오래 걸렸으면 어디서 늦었는지 (읽기 기록에만) */
    private fun whySlow(handleAt: Long, saveAt: Long): String {
        val r = reading ?: return ""
        val now = android.os.SystemClock.uptimeMillis()
        val wait = flying.values.filter { it !== r && now - it.from >= patienceMs }.map { appName(winApp[it.key].orEmpty()) }.distinct()
        return "🐢 늦은 곳: 알림 ${sec2(r.heard - r.seen)} · 차례 ${sec2(r.from - r.heard)} · 창 ${sec2(r.rootAt - r.from)} · 글자 ${sec2(r.doneAt - r.rootAt)} · 넘김 ${sec2(handleAt - r.doneAt)} · 분석 ${sec2(saveAt - handleAt)} · 저장 ${sec2(now - saveAt)}" +
            (if (r.poll) " (안전망)" else "") + if (wait.isEmpty()) "" else " · 대답 없는 앱: ${wait.joinToString()}"
    }

    /** 앱(창)마다 마지막으로 본 콜 — 다른 창에 계속 떠 있는 예전 카드가 '지금 콜'을 계속 뺏어 가지 않게 */
    private val lastKeyByPkg = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** 창마다: 버튼이 안 보여 '잡은 콜'로 읽힌 카드와 처음 본 때 */
    private val takenSeen = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    /**
     * 방금 뜬 카드는 [수락]·[거부] 버튼이 아직 안 그려졌을 수 있다 → 잠시 뒤에 다시 봐도 버튼이 없을 때만 '잡은 콜'.
     * (바로 읽으면서 안 잡은 콜이 자동운행기록에 들어가지 않게. 말풍선·목록은 기다리지 않음)
     */
    private fun sureTaken(win: String, c: CallInfo): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        val seen = takenSeen[win]
        if (seen?.first == c.key) return now - seen.second >= SURE_MS
        if (Store.history(this).any { it.accepted && it.key == c.key && c.capturedAt - it.capturedAt < 12 * 3600_000L }) return true   // 이미 잡은 콜
        takenSeen[win] = c.key to now
        bg.postDelayed({ synchronized(plan) { dirtyAll = true }; schedule(0L) }, SURE_MS)
        return false
    }
    /** 창마다 마지막으로 새로 들어온 콜 */
    private val lastNew = java.util.concurrent.ConcurrentHashMap<String, CallInfo>()
    /** 덜 그려진 카드에서 읽어 뺀 콜 (뒤에서 위치를 찾아 다시 넣지 않게) */
    private val halves = java.util.concurrent.CopyOnWriteArrayList<CallInfo>()
    private val lastDumpShape = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val REJECT_WORDS = setOf("거부", "거절", "배차취소", "취소", "넘기기")
    /** 기사님이 [거부]/[배차취소]를 누른 콜 (자동배차 시간이 끝나도 기록 안 함) */
    private val rejectedKeys = java.util.Collections.synchronizedSet(HashSet<String>())

    /** 수락 버튼을 누른 것 (클릭 글자) */
    internal fun handleClick(pkg: String, words: List<String>) {
        // 버튼에 남은 시간이 붙어 있어도 ("2) 콜 수락하기", "콜 수락하기 (5)", "수락 10초") 버튼 이름만 본다
        val n = words.map {
            it.replace(Regex("""\s+"""), "")
                .replace(Regex("""^\(?\d+\)"""), "")
                .replace(Regex("""\(\d+\)$|\d+초$"""), "")
        }
        // 버튼 하나를 누른 경우만 (카드 전체를 누르면 안쪽에 [수락] 글자가 있어도 무시)
        // 버튼 글자가 수락 버튼 이름과 '정확히' 같을 때만 (확인·화면 글자로 짐작하지 않음)
        val accept = n.size <= 2 && n.any { it in ACCEPT_WORDS }
        val reject = n.size <= 2 && n.any { it in REJECT_WORDS }
        // [넘기기][단독배정 확인] 두 버튼이 든 줄 전체가 눌린 걸로 오면 어느 쪽인지 알 수 없다 → 수락으로 보지 않는다
        // 카카오는 버튼을 눌러도 다른 기사에게 먼저 가거나 넘길 수 있다 → 버튼으로는 기록하지 않고 '배정 완료' 화면이 떴을 때만 기록
        //   (기사님: 잡지 않은 프로 단독배정 콜이 자동운행기록에 들어옴. 실제로 잡은 콜은 전부 '배정 완료 화면'으로 기록되고 있었음)
        // 운행 시작·종료 버튼 → 잡은 기록에 실제 운행 시각
        when {
            n.size <= 3 && n.any { w -> START_WORDS.any { it == w } } -> driveMark(pkg, true, "버튼 ${words.firstOrNull().orEmpty()}")
            n.size <= 3 && n.any { w -> END_WORDS.any { it == w } } -> driveMark(pkg, false, "버튼 ${words.firstOrNull().orEmpty()}")
        }
        // 운행 중일 때 누른 버튼은 이름을 기록에 남긴다 (앱마다 다른 시작·종료 버튼 이름을 찾으려고)
        if (n.size in 1..3 && n.all { it.length in 2..12 } && Store.trips(this).any { it.pkg == pkg && System.currentTimeMillis() - it.time < 8 * 3600_000L && it.endAt == 0L })
            status("👆 ${appName(pkg)} 버튼: ${words.joinToString(" / ").take(40)}")
        if (accept && !reject && "kakao" !in pkg.lowercase()) acceptCurrent(pkg, "수락 버튼")
        else if (reject) Store.current(this)?.takeIf { it.pkg == pkg }?.let { cur ->
            rejectedKeys += cur.key
            // 이미 자동운행기록에 들어갔으면(10분 안) 뺀다
            if (cur.accepted) cancelCurrent(pkg)
        }
    }

    /** 운행 시작으로 보는 버튼·화면 글자 (띄어쓰기 없이). 앱마다 확인하며 늘려 간다 */
    private val START_WORDS = listOf("운행시작", "운행개시", "운행시작하기", "고객탑승", "탑승완료", "픽업완료", "출발처리", "운행출발")
    /** 운행 종료로 보는 버튼·화면 글자. '완료' 한 글자는 목록 탭 이름과 같아서 빼 둠 */
    private val END_WORDS = listOf("운행종료", "운행완료", "완료처리", "도착완료", "하차완료", "운행종료하기", "운행끝")

    private fun driveMark(pkg: String, start: Boolean, why: String, fare: Int = 0) {
        val t = Store.markDrive(this, pkg, Store.programName(appName(pkg)), start, fare = fare) ?: return
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.KOREA)
        status(if (start) "⏱ 운행 시작 ${hm.format(java.util.Date(t.startAt))} ($why): ${t.origin}"
               else "🏁 운행 종료 ${hm.format(java.util.Date(t.endAt))}" + (if (t.driveMin > 0) " · ${t.driveMin}분" else "") + " ($why): ${t.origin}")
    }

    /** 대리 앱 화면 한 장의 글자를 처리. true = 이번 읽기는 여기서 끝 */
    /** win = 읽은 창 이름 (같은 앱의 목록 창과 카드 창을 따로 기억하려고). 모르면 앱 이름 */
    /** live = 폰 화면에서 방금 읽은 글자 (카드가 아직 덜 그려졌을 수 있음) */
    internal fun handleScreen(pkg: String, texts: List<String>, win: String = pkg, live: Boolean = false): Boolean {
        // 읽은 글자를 남기는 일(큰 글을 풀고 다시 묶음)은 콜 처리가 끝난 다음에 맡긴다 — 같은 순간에 몰리지 않게
        val at = System.currentTimeMillis()
        val dump = texts + screenImages.map { if ('#' in it) "〔칸〕 $it" else "〔그림〕 $it" }
        screenImages = emptyList()
        try { return handle(pkg, texts, win, live) } finally {
            // 그림 이름도 같이 남긴다 (〔그림〕 줄) — 글자로 안 읽히는 표시를 찾을 때 씀
            // 같은 창에 숫자만 바뀐 같은 화면이면 읽기 기록 파일을 다시 열지 않는다 (분할 화면에서 매번 열고 저장하느라 느려지던 것)
            val shape = dump.joinToString("\n").replace(Regex("""\d+"""), "#")
            if (lastDumpShape.put(win, shape) != shape) Store.later { Store.addDump(this, appName(pkg), dump, at) }
        }
    }

    private fun handle(pkg: String, texts: List<String>, win: String, live: Boolean): Boolean {
        val handleAt = android.os.SystemClock.uptimeMillis()
        run {
            val joined = texts.joinToString("\n")
            val looks = CallParser.looksLikeCall(joined)
            // "취소 되었습니다", "오더거부 성공" → 방금 자동배차로 넣은 기록 빼기
            val n = joined.replace(Regex("""\s+"""), "")
            // 카카오 '경유지 상세주소' 창 → 지금 콜의 경유지를 자세하게
            CallParser.parseViaDetail(texts)?.let { via ->
                Store.current(this)?.takeIf { it.pkg == pkg && it.via != via }?.let { cur ->
                    Store.updateVia(this, cur.key, via)
                    status("🟠 경유지 자세히: $via")
                }
            }
            // 카카오 '운행 상세 정보'(끝난 운행): '법인'이면 그 운행 기록에 법인 표시. 새 콜이 아니므로 여기서 끝
            CallParser.parseRideDetail(texts)?.let { d ->
                if (Store.markCorp(this, d)) status("🏢 법인 콜 표시: ${d.origin} → ${d.dest}")
                return false
            }
            if (CANCEL_WORDS.any { it in n }) cancelCurrent(pkg)
            // 카카오 '운행 중' 화면 = 운행 시작, '운행 완료'·'결제 완료' 화면 = 운행 종료
            if (texts.any { CallParser.norm(it) == "운행중" } && ("운행종료" in n || "도착지" in n || "경유지" in n)) driveMark(pkg, true, "운행 중 화면")
            if (texts.any { CallParser.norm(it).let { t -> t == "운행완료" || t == "결제완료" || t == "운행이완료되었습니다" } }) {
                // "20,800P" 처럼 화면에 보이는 금액 → 그 금액의 기록을 종료
                val amt = texts.firstNotNullOfOrNull { Regex("""^\s*(\d{1,3}(?:,\d{3})+)\s*P?\s*$""").find(it)?.groupValues?.get(1) }?.let { CallParser.won(it) } ?: 0
                driveMark(pkg, false, "운행 완료 화면", amt)
            }
            // 카카오 '배정 완료' 화면인데 주소를 못 읽었으면: 방금 본 같은 앱 콜을 '수락'으로 (확실한 배정 화면 글자일 때만)
            val assignedScreen = "배정완료" in n && ("고객과통화" in n || "도착알림" in n || "고객과메시지" in n)
            if (!looks) { if (assignedScreen) acceptAssigned(pkg, texts); return false }
            // 콜마너 '픽' 콜 카드는 수집하지 않는다 (기사님: 픽이라고 되어 있으면 수집하지 마)
            if (isPickCard(pkg, texts)) {
                if (lastPickStatus.put(win, n) != n) status("⛔ 콜마너 픽 콜이라 수집 안 함")
                // '픽' 표시가 늦게 그려져 방금 콜로 넣었으면 뺀다
                lastNew.remove(win)?.takeIf { !it.accepted && System.currentTimeMillis() - it.capturedAt < 2000L && CallParser.norm(it.originRaw) in n && CallParser.norm(it.destRaw) in n }?.let { c ->
                    halves += c; Store.dropHalf(this, c)
                    handler.post { if (bubbleCall === c) resetBubble.run() }
                }
                return false
            }
            val parsed = CallParser.parse(texts, appName(pkg), allowFreeText = false)?.copy(pkg = pkg)
            if (parsed == null || parsed.originRaw.isBlank() || parsed.destRaw.isBlank()) {
                // 이미 수락으로 기록된 콜이면 조용히 (운행 중 배정 화면이 계속 바뀌어 기록이 이 줄로 도배되던 것)
                if (assignedScreen && Store.current(this)?.let { it.pkg == pkg && it.accepted } != true) acceptAssigned(pkg, texts)
                return false
            }
            // 출발·도착 둘 다 주소처럼 안 보이면 콜이 아닌 안내 글자 (로지 밤 12시 '우선배차 소속회사그룹…' 등) → 받은 콜 목록에 안 넣음
            if (!CallParser.looksLikeAddress(parsed.originRaw) && !CallParser.looksLikeAddress(parsed.destRaw)) {
                status("⛔ 콜 아님 (주소가 아님): ${parsed.originRaw.take(20)} → ${parsed.destRaw.take(20)}")
                return false
            }
            // 자동배차 화면(로지 'N초 후 자동취소', I-Driver 'N초 자동배차 중')은 기록하지 않는다.
            // 숫자가 0이 되어도 배차된 게 아니다 (기사님 화면: 아무것도 안 눌렀고 안 잡혔는데 기록됨) → [즉시배차]를 눌렀을 때만 기록.
            // 로지는 상세배차정보 화면이 뜨면 그때 배정
            // 카카오는 진짜 배정 화면(고객과 통화·도착알림·배정취소·운행 중/완료 버튼)일 때만 '잡은 콜' (콜 카드가 덜 읽혀 수락 버튼이 안 보여도 기록되지 않게)
            val kakaoNotAssigned = "kakao" in pkg.lowercase() && listOf("고객과통화", "고객과메시지", "도착알림", "배정취소", "운행종료", "운행완료").none { it in n }
            val taken = parsed.accepted && !parsed.autoDispatch && !kakaoNotAssigned
            if (!taken) takenSeen.remove(win)
            val call = if (taken && (!live || "kakao" in pkg.lowercase() || sureTaken(win, parsed))) parsed else parsed.copy(accepted = false)
            // 콜창을 닫은 뒤 나오는 목록·메뉴 화면 글자로 덮어쓰지 않도록 출발·도착 둘 다 있어야 새 콜
            if (call.originRaw.isBlank() || call.destRaw.isBlank()) return false
            val cur = Store.current(this)
            // 자동배차 창이 끝나 가며 요금 칸이 사라지고 도착지 밑에 모르는 안내가 붙은 모습: 새 콜이 아니라 방금 그 콜 (요금·도착지를 지우지 않게)
            if (cur != null && call.fadedFrom(cur)) return true
            // 분할 화면의 다른 창에 계속 떠 있는 예전 카드: 이미 읽은 것이니 지금 콜을 바꾸지 않는다 (배정 화면이면 아래로 가서 기록)
            // 창마다 따로 (카카오는 콜 대기 목록 창 위에 콜 카드 창이 따로 뜬다 — 앱 하나로 기억하면 두 창이 서로 '새 콜'로 번갈아 뺏음)
            // 출발·도착이 같아도 요금이 다르면 예전 카드가 아니라 새 콜 (기사님: 같은 길 다른 금액이 수집 안 됨)
            val fareNow = CallParser.won(call.fare)
            val prevInApp = lastKeyByPkg.put(win, call.key + "\u0001" + fareNow)
            val prevKey = prevInApp?.substringBefore("\u0001")
            val prevFare = prevInApp?.substringAfter("\u0001", "0")?.toIntOrNull() ?: 0
            val staleCard = prevKey == call.key && !(prevFare > 0 && fareNow > 0 && prevFare != fareNow)
            if (cur != null && call.key != cur.key && staleCard &&
                (!call.accepted || Store.history(this).any { it.key == call.key && it.accepted })) return false
            // 출발·도착이 같아도 요금이 다르면 새 콜로 (같은 콜로 보면 처음 요금이 그대로 남았음)
            val sameAsCur = cur != null && call.key == cur.key && !call.fareDiffers(cur)
            if (sameAsCur && call.accepted && !cur!!.accepted) {
                Store.setCurrent(this, cur.copy(accepted = true, fare = call.fare.ifEmpty { cur.fare }, deposit = call.deposit.ifEmpty { cur.deposit }), takenAt = System.currentTimeMillis())
                status("🚗 ${call.source} 배정 → 자동운행기록에 넣었어요")
            }
            if (sameAsCur) {
                // 같은 콜: 처음 읽을 때 화면이 덜 그려져 요금 등을 못 읽었으면 이번에 읽은 것으로 빈 칸만 채운다
                val now = Store.current(this) ?: cur!!
                val filled = now.filledFrom(call).let { f ->
                    // 카드가 다 그려지기 전에 읽어 적요가 짧게 들어갔으면(탁송 표시 등이 빠짐) 방금 읽은 긴 것으로
                    if (call.capturedAt - now.capturedAt in 0..2000L && call.notes.length > now.notes.length) f.copy(notes = call.notes) else f
                }
                if (filled != now) {
                    Store.setCurrent(this, filled)
                    if (now.fare.isEmpty() && filled.fare.isNotEmpty()) status("💰 ${call.source} 요금 읽음: ${filled.fare}")
                    // 처음 읽을 때 요금·운행 시간을 못 읽어 꿀콜 계산이 0원으로 됐으면 다시 계산 (기사님: 꿀인데 파란 말풍선)
                    if ((now.fare.isEmpty() && filled.fare.isNotEmpty()) || (now.driveMin == 0 && filled.driveMin > 0) || (now.walkMin == 0 && filled.walkMin > 0) || now.isTakson != filled.isTakson) {
                        val again = Store.current(this) ?: filled
                        if (bubbleFor(pkg)) handler.post { if (bubbleCall?.key == again.key) bubbleEta(again) } else honeyOnly(again)
                    }
                }
                // 5분 유지 타이머 다시 시작, 말풍선이 숨겨져 있으면 다시 띄운다
                // (0.5초 안전망 읽기는 말풍선을 건드리지 않음 — 시간이 지나 숨긴 말풍선이 계속 다시 뜨지 않게)
                // 단, 이 콜 말풍선을 아직 한 번도 안 띄웠으면(콜단지 목록에서 열어 본 콜이 대리 앱에 다시 뜬 경우,
                //  처음 읽은 게 0.5초 안전망이었던 경우 등) 안전망 읽기라도 띄운다 — 기사님: 수집은 됐는데 말풍선이 안 뜰 때가 있음
                val never = call.key != shownKey
                if (bubbleFor(pkg) && (never || !polling)) handler.post {
                    keepBubble()
                    if (bubble == null || never) {
                        showBubble(); if (never) { pulse(); expandedUntil = System.currentTimeMillis() + 10_000 }
                        bubbleEta(Store.current(this)?.takeIf { it.key == call.key } ?: call)
                    }
                }
                if (!bubbleFor(pkg) && never) honeyOnly(call)
                return true
            }
            // 배정 완료 화면을 제대로 읽었는데, 그 전에 주소를 못 읽어 '방금 본 콜'로 잘못 기록해 둔 게 있으면 뺀다
            if (call.accepted && assignedScreen && cur != null && cur.key == guessedKey && cur.key != call.key) {
                Store.unrecordCall(this, cur.key); guessedKey = null
                status("↩ 배정 완료 화면을 읽어 보니 다른 콜이라 짐작으로 넣은 기록을 뺐어요: ${cur.originDisplay}")
            }
            // 카드가 덜 그려졌을 때 먼저 읽은 것이면 빼고, 다 그려진 이 콜로 바꾼다 (바로 읽으니 같은 콜이 두 번 들어가지 않게)
            val saveAt = android.os.SystemClock.uptimeMillis()
            lastNew.put(win, call)?.takeIf { call.completes(it) }?.let { halves += it; Store.dropHalf(this, it) }
            Store.setCurrent(this, call)
            if (bubbleFor(pkg)) handler.post { showBubble(); pulse(); expandedUntil = System.currentTimeMillis() + 10_000; bubbleEta(call); keepBubble() }
            else honeyOnly(call)
            saveRecvLoc(call)
            val took = if (scanFrom > 0) android.os.SystemClock.uptimeMillis() - scanFrom else 0
            status("✅ ${appName(pkg)} 콜 읽음: ${call.originDisplay} → ${call.destDisplay}" + if (took in 1..60_000) " (${sec2(took)}초, 화면 ${sec2(readMs)}초)" else "")
            if (took >= SLOW_MS) whySlow(handleAt, saveAt).takeIf { it.isNotEmpty() }?.let { status(it) }
            return true
        }
    }

    /** 콜 받은 곳 = 콜을 읽은 순간의 내 위치 → 동네 이름으로 저장 */
    private val VIA_MIN_KM = 0.5

    private fun saveRecvLoc(call: CallInfo) {
        // 콜 상세를 열면 바로 핀이 찍히도록 출발·도착 위치를 미리 찾아 둔다 (찾은 위치는 저장됨)
        find.post {
            val o0 = runCatching { Geo.resolvePair(this, call.originQueries, call.destQueries, Loc.lastPt(this), call.directMin, allowArea = false).first }.getOrNull()
            // 로지 "탑동434-1/톨포>도이치오토월드>" 처럼 안내 글 없이 '>' 로만 붙은 곳: 출발지에서 500m 넘게 떨어져 있으면 경유지
            if (call.via.isEmpty() && o0 != null) runCatching {
                val vias = CallParser.arrowSegments(call.originRaw).filter { seg ->
                    val v = Geo.resolve(this, CallParser.candidates(seg).ifEmpty { listOf(seg) } + seg)
                    v != null && Route.straightKm(o0, v) > VIA_MIN_KM
                }
                if (vias.isNotEmpty()) {
                    val via = vias.joinToString(", ")
                    Store.updateVia(this, call.key, via)
                    status("🟠 경유지 찾음 ('>' 뒤): $via")
                    handler.post { Store.current(this)?.takeIf { it.key == call.key && bubbleCall?.key == call.key }?.let { bubbleEta(it) } }
                }
            }
        }
        Loc.current(this) { here ->
            if (here == null) return@current
            find.post {
                val area = runCatching { Geo.areaName(this, here.lat, here.lng) }.getOrDefault("")
                Store.setRecvLoc(this, call.key, area, here.lat, here.lng)
                // 콜 포인트: 받은 곳 + 출발지(손님 위치) 동네
                val o = runCatching { Geo.resolvePair(this, call.originQueries, call.destQueries, Geo.Pt(here.lat, here.lng, "", ""), call.directMin).first }.getOrNull()
                // 콜 받을 때 시간: 대기위치 → 출발지 (콜카드에 도보 시간이 있으면 그걸 씀), 출발지 → 도착지 (콜카드에 운행 시간이 있으면 그걸 씀)
                runCatching {
                    val d = runCatching { Geo.resolve(this, call.destQueries) }.getOrNull()
                    // 위에서 '>' 뒤 경유지를 찾았으면 그 경유지까지 넣어서
                    val viaNow = call.via.ifEmpty { Store.history(this).firstOrNull { it.key == call.key }?.via.orEmpty() }
                    val oInfo = if (o != null && !o.label.endsWith("(대략)") && call.walkMin !in 1..Route.WALK_LIMIT_MIN) Route.originLabel(this, here, o) else ""
                    val dInfo = if (o != null && d != null && call.driveMin == 0) Route.destLabel(this, o, d, Route.resolveVias(this, viaNow), CallParser.reservedAt(call.notes, call.capturedAt), call.roundTrip) else ""
                    if (oInfo.isNotEmpty() || dInfo.isNotEmpty()) Store.setTimesAtCall(this, call.key, oInfo, dInfo)
                }
                val oArea = o?.let { runCatching { Geo.areaName(this, it.lat, it.lng) }.getOrDefault("") }.orEmpty()
                if (halves.none { it === call }) runCatching {
                    CallPoints.upsert(this, call) { p ->
                        p.copy(recvLat = here.lat, recvLng = here.lng, recvArea = p.recvArea.ifEmpty { area },
                            oLat = o?.lat ?: p.oLat, oLng = o?.lng ?: p.oLng, oArea = oArea.ifEmpty { p.oArea }, rough = o?.label?.endsWith("(대략)") ?: p.rough)
                    }
                }
                if (halves.any { it === call }) Store.dropHalf(this, call)
            }
        }
    }

    /** 카카오T 대리 콜은 설정에서 켜지 않으면 말풍선을 바꾸지 않는다 (콜카드에 지도가 이미 나옴) */
    fun bubbleFor(pkg: String) = kakaoBubble || "kakao" !in pkg.lowercase()

    /** 마지막으로 콜을 본 뒤 5분 동안 말풍선 내용 유지, 그 뒤엔 작은 '출/도'로 */
    // 설정한 시간(10초/30초/1분/5분)이 지나면 말풍선을 숨기고, 다음 콜이 오면 다시 띄운다
    /** 마지막으로 말풍선을 띄운 콜 (시간이 지나 숨겨도 남는다 — 같은 콜을 0.5초마다 다시 띄우지 않게) */
    @Volatile private var shownKey: String? = null

    private val resetBubble = Runnable {
        bubbleCall = null
        timeLines = emptyList()
        hideBubble()
    }

    private fun keepBubble() {
        handler.removeCallbacks(resetBubble)
        handler.postDelayed(resetBubble, bubbleKeepSec * 1000L)
    }

    /** 새 콜이 잡히면 이 시각까지 말풍선을 크게 펼쳐 출발지·도착지까지 보여준다 */
    private var expandedUntil = 0L
    private var timeLines: List<String> = emptyList()
    private var bubbleCall: CallInfo? = null
    /** 탁송 시간당 금액이 기준 이상이면 빨간 말풍선 */
    private var bubbleRed = false

    private fun renderBubble() {
        val c = bubbleCall ?: return
        val b = bubble ?: return
        val expanded = System.currentTimeMillis() < expandedUntil
        val lines = ArrayList<String>()
        // 출발지·도착지 이름은 빼고 시간만 (새 콜 직후엔 '시간 계산 중…')
        lines += timeLines.ifEmpty { if (expanded) listOf("시간 계산 중…") else listOf("출/도") }
        // 귀가콜은 말풍선엔 표시 안 함 (기사님: 목록에만)
        b.text = bubbleText(lines, c.partner, bubbleRed)
        b.textSize = 13f
        (b.background as? GradientDrawable)?.setColor(if (bubbleRed) BUBBLE_RED else BUBBLE_BLUE)
    }

    /** 말풍선: "출 - 🚶12분"(걸어서 20분 넘으면 🚌) / "출 → 도 🚗55분" */
    fun bubbleEta(call: CallInfo) {
        bubbleCall = call
        shownKey = call.key
        // 콜카드에 시간이 적혀 있으면(카카오·T맵 "도보 13분", "약 26분 운행") 계산을 기다리지 않고 바로 보여 준다
        val quick = ArrayList<String>()
        when {
            call.walkMin in 1..Route.WALK_LIMIT_MIN -> quick += "출 - 🚶${call.walkMin}분"
            call.walkMin > Route.WALK_LIMIT_MIN -> quick += "출 - 🚌약${(Route.transitSec(call.walkKm / 1.25) + 59) / 60}분"
        }
        if (call.driveMin > 0 && !call.isTakson) {
            if (quick.isEmpty()) quick += "출 - …"
            quick += "출 → 도 🚗${shortDur(call.driveMin * 60)}"
        }
        timeLines = quick
        // 대리 꿀콜도 카드의 운행 시간으로 바로 판단 (기록·저장은 아래 계산에서)
        bubbleRed = !call.isTakson && !call.noHoney && call.driveMin > 0 && run {
            val fareWon = CallParser.won(call.fare)
            val fee = CallParser.won(call.deposit).takeIf { it > 0 } ?: Store.autoCommission(this, Store.programName(call.source), fareWon)
            Route.perMinute(fareWon, fee, call.driveMin * 60) >= Route.DAERI_HONEY_PER_MIN && Route.honeyNetOk(fareWon - fee)
        }
        // 콜 목록에서 열어 띄운 말풍선도 설정한 시간이 지나면 숨김
        keepBubble()
        renderBubble()
        if (expandedUntil > System.currentTimeMillis()) {
            handler.postDelayed({ renderBubble() }, expandedUntil - System.currentTimeMillis() + 50)
        }
        linesDone = false
        val asked = android.os.SystemClock.uptimeMillis()
        // 콜카드에 도보 시간이 있으면 내 위치를 기다릴 필요가 없다
        if (call.walkMin > 0) { calcLines(call, Loc.lastPt(this), asked); return }
        // 위치를 새로 잡는 데 몇 초 걸릴 수 있다 (최대 8초) → 기다리지 말고 조금 전 위치로 먼저 보여 주고, 새 위치가 다르면 고친다
        var waiting = true; var first: Geo.Pt? = null; var early = false
        Loc.current(this) { here ->
            waiting = false
            val moved = here != null && first?.let { Route.straightKm(it, here) > 0.15 } != false
            if (!early || moved || first == null) calcLines(call, here, asked)
        }
        if (waiting) { early = true; first = Loc.lastPt(this, 10); calcLines(call, first, asked, waitLoc = first == null) }
    }

    /** 말풍선 계산 번호: 늦게 끝난 옛 계산이 새 계산 글자를 덮지 않게 */
    private var calcNo = 0
    private var shownNo = 0
    /** 지금 콜의 시간이 다 채워졌는지 (먼저 나온 줄만 보여 주는 중이면 false) */
    private var linesDone = false

    /** 말풍선 글자 계산 (뒤에서). 출발지까지 시간이 먼저 나오면 그 줄부터 보여 준다. waitLoc = 내 위치를 잡는 중 */
    private fun calcLines(call: CallInfo, here: Geo.Pt?, asked: Long, waitLoc: Boolean = false) {
        val no = ++calcNo
        fun show(lines: List<String>, red: Boolean?, last: Boolean) = handler.post {
            if (no < shownNo || bubbleCall?.key != call.key || Store.current(this)?.key != call.key || (!last && linesDone)) return@post
            shownNo = no; timeLines = lines; if (red != null) bubbleRed = red; if (last) linesDone = true
            renderBubble()
        }
        // 접근성을 끄는 순간이면 계산 줄이 닫혀 있다 → 그냥 그만둔다
        runCatching { calc.execute {
            runCatching {
                val lines = ArrayList<String>()
                val saved = (Store.current(this)?.takeIf { it.key == call.key } ?: Store.history(this).firstOrNull { it.key == call.key })
                // 콜 받은 자리(대기위치)를 알면 거기서, 모르면 지금 위치에서
                val from = if (saved != null && saved.recvLat != 0.0) Geo.Pt(saved.recvLat, saved.recvLng, "", "") else here
                val savedDriveSec = Route.atCallMin(saved?.dInfoAtCall) * 60
                val byCard = call.driveMin > 0 && !call.isTakson   // 운행 시간이 콜카드에 있어 길찾기가 필요 없음
                // 도착지는 출발지를 찾는 동안 같이 찾아 둔다
                val dest = if (byCard || call.directMin > 0) null else java.util.concurrent.FutureTask { Geo.resolve(this, call.destQueries, allowArea = true) }.also { calc.execute(it) }
                // 1줄: 출발지까지 — 콜카드에 "도보 1.0km / 약 16분"이 있으면 그대로
                val o = if (call.walkMin > 0) null else if (call.directMin > 0) Geo.resolvePair(this, call.originQueries, call.destQueries, from, call.directMin).first else Geo.resolve(this, call.originQueries, allowArea = true)
                when {
                    call.walkMin in 1..Route.WALK_LIMIT_MIN -> lines += "출 - 🚶${call.walkMin}분"
                    call.walkMin > Route.WALK_LIMIT_MIN -> lines += "출 - 🚌약${(Route.transitSec(call.walkKm / 1.25) + 59) / 60}분"
                    // 콜 받았을 때 계산해 둔 값이 있으면 그대로 (운행 중에 다시 떠도 숫자가 안 바뀌게 — 상세 화면과 같은 값)
                    Route.atCallMin(saved?.oInfoAtCall) > 0 && !saved!!.oInfoAtCall.startsWith("🚗") ->
                        lines += "출 - " + (if (saved.oInfoAtCall.startsWith("도보")) "🚶" else "🚌약") + "${Route.atCallMin(saved.oInfoAtCall)}분"
                    from != null && o != null -> {
                        val t = Route.toOrigin(Route.straightKm(from, o))
                        val min = (t.sec + 59) / 60
                        lines += "출 - " + (if (t.walk) "🚶${min}분" else "🚌약${min}분") + if (o.label.endsWith("(대략)")) "(대략)" else ""
                    }
                    o == null -> lines += "출 - 위치 못 찾음"
                    waitLoc -> lines += "출 - 위치 잡는 중…"
                    else -> lines += "출 - 내 위치 모름"
                }
                // 경유지가 있으면 둘째 줄에 크게 (로지는 출발지 칸에 '>'로 붙어 있어 보기 어려움)
                if (call.via.isNotBlank()) lines += "경유 " + shortVia(call.via)
                // 예약 콜: 출발 예정 시각 (기사님: 카카오 예약콜 — 지금 걸리는 시간만 보면 예약인지 모름)
                CallParser.reservedAt(call.notes, call.capturedAt)?.takeIf { it > System.currentTimeMillis() }?.let { at ->
                    lines += "🗓 예약 " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.KOREA).format(java.util.Date(at))
                }
                // 2줄: 출발→도착 — 콜카드에 "약 18분 운행"이 있으면 그대로
                if (!byCard) show(lines + "출 → 도 …", null, last = false)
                var route: Route.Info? = null
                // 예약 콜이면 예약 시각의 예상 교통으로
                val resvAt = CallParser.reservedAt(call.notes, call.capturedAt)
                if (byCard) lines += "출 → 도 🚗${shortDur(call.driveMin * 60)}"
                else {
                    val o2 = o ?: Geo.resolve(this, call.originQueries, allowArea = true)
                    val d = dest?.get() ?: Geo.resolve(this, call.destQueries, allowArea = true)
                    // 경유지가 있으면 경유지를 거쳐서 (로지 '경유지가 있는 오더')
                    route = if (o2 != null && d != null) Route.driveVia(this, o2, Route.resolveVias(this, call.via), d, resvAt, call.roundTrip) else null
                    val sec = if (call.driveMin > 0) call.driveMin * 60 else if (savedDriveSec > 0) savedDriveSec else route?.sec ?: 0
                    lines += (if (sec > 0) "출 → 도 🚗${shortDur(sec)}" else "출 → 도 ${if (d == null) "도착지 못 찾음" else "-"}") +
                        (if (call.via.isNotBlank() && sec > 0) " (경유)" else "") + (if (call.roundTrip && sec > 0) " (왕복)" else "") + if (Route.future(resvAt) && sec > 0) " (예약)" else ""
                }
                // 탁송: (요금 − 톨비) 시간당 기준 이상이면 말풍선을 빨간색으로
                var red = false
                val limit = taksonRedHourly
                if (!call.isTakson) {
                    // 대리: (요금 − 수수료) ÷ 운행 시간(분) 이 1,000원 이상이면 꿀콜 (말풍선도 빨간색)
                    val sec = if (call.driveMin > 0) call.driveMin * 60 else if (savedDriveSec > 0) savedDriveSec else route?.sec ?: 0
                    red = daeriHoney(call, sec)
                } else if (limit > 0) {
                    val sec = if (call.driveMin > 0) call.driveMin * 60 else if (savedDriveSec > 0) savedDriveSec else route?.sec ?: 0
                    // 수수료 먼저 빼고(로지 입금액이 있으면 그 금액, 없으면 설정한 수수료율 20%) → 톨비 빼고 → 시간당
                    val fareWon = CallParser.won(call.fare)
                    val fee = CallParser.won(call.deposit).takeIf { it > 0 } ?: Store.autoCommission(this, Store.programName(call.source), fareWon)
                    val perHour = Route.hourly(fareWon, route?.toll ?: 0, sec, call.originRaw + call.destRaw + call.notes, fee)
                    val net = Route.taksonNet(fareWon, route?.toll ?: 0, call.originRaw + call.destRaw + call.notes, fee)
                    red = perHour >= limit && Route.honeyNetOk(net) && !call.noHoney
                    if (red) Store.setHoney(this, call.key)
                    if (perHour > 0) status("🚚 탁송 시간당 ${"%,d".format(perHour)}원 (요금 ${"%,d".format(fareWon)} − 수수료 ${"%,d".format(fee)} − 톨비 ${route?.toll ?: 0}원, ${sec / 60}분${Route.restNote(sec)})" + if (red) " → 빨간 말풍선" else if (perHour >= limit) " → 순익 ${"%,d".format(net)}원이라 꿀 아님" else "")
                }
                // 3줄: 도착지 → 집 (설정에 집 주소가 있을 때)
                runCatching {
                    val home = if (Store.homeDirActive(this)) Store.homePt(this) else null
                    val d = if (home != null) Geo.resolve(this, call.destQueries, allowArea = true) else null
                    if (home != null && d != null) {
                        val near = Route.straightKm(d, home) <= Route.HOME_NEAR_KM
                        lines += "도 → 집 " + Route.homeLabel(d, home).substringBefore(" · ") + if (near) " 🏠" else ""
                    }
                }
                if (lines.any { "못 찾음" in it }) status("📍 위치 못 찾음 (출발 ${call.originQueries.firstOrNull()} / 도착 ${call.destQueries.firstOrNull()}) ${Geo.lastError}")
                show(lines, red, last = true)
                val took = android.os.SystemClock.uptimeMillis() - asked
                if (took >= 2_000) status("⏱ 말풍선 시간 계산에 ${sec1(took)}초 걸림: ${call.originDisplay}")
            }.onFailure { status("⚠️ 말풍선 계산 오류: ${it.javaClass.simpleName} ${it.message.orEmpty().take(80)}") }
        } }
    }

    private fun sec2(ms: Long) = String.format(java.util.Locale.KOREA, "%.2f", ms / 1000.0)
    private fun sec1(ms: Long) = String.format(java.util.Locale.KOREA, "%.1f", ms / 1000.0)

    /** 대리 꿀콜 판단 + 저장. 분당 순익 = (요금 − 수수료) ÷ 운행 분 (카카오·T맵은 수수료 0) */
    private fun daeriHoney(call: CallInfo, sec: Int): Boolean {
        val fareWon = CallParser.won(call.fare)
        val fee = CallParser.won(call.deposit).takeIf { it > 0 } ?: Store.autoCommission(this, Store.programName(call.source), fareWon)
        val perMin = Route.perMinute(fareWon, fee, sec)
        val okNet = Route.honeyNetOk(fareWon - fee)
        val honey = perMin >= Route.DAERI_HONEY_PER_MIN && okNet && !call.noHoney
        if (honey) Store.setHoney(this, call.key)
        if (perMin > 0) status("🚗 대리 분당 ${"%,d".format(perMin)}원 (요금 ${"%,d".format(fareWon)} − 수수료 ${"%,d".format(fee)}, ${(sec + 59) / 60}분)" +
            if (honey) " → 꿀콜" else if (call.noHoney && perMin >= Route.DAERI_HONEY_PER_MIN) " → 카카오 제휴콜이라 꿀 표시 안 함" else if (!okNet && perMin >= Route.DAERI_HONEY_PER_MIN) " → 순익 ${"%,d".format(fareWon - fee)}원이라 꿀 아님" else "")
        return honey
    }

    /** 말풍선을 안 띄우는 콜(카카오 말풍선 끔)도 꿀콜 표시는 계산한다 */
    private fun honeyOnly(call: CallInfo) {
        // 콜카드에 운행 시간이 있으면 바로, 없으면 주소를 인터넷으로 찾아야 하니 화면 읽기와 다른 줄에서
        (if (call.driveMin > 0) bg else find).post {
            runCatching {
                if (call.isTakson) return@runCatching   // 탁송은 톨비 계산이 필요 — 말풍선을 띄울 때만
                var sec = call.driveMin * 60
                if (sec <= 0) {
                    val o = Geo.resolve(this, call.originQueries, allowArea = true); val d = Geo.resolve(this, call.destQueries, allowArea = true)
                    if (o != null && d != null) sec = Route.driveVia(this, o, Route.resolveVias(this, call.via), d, CallParser.reservedAt(call.notes, call.capturedAt), call.roundTrip).sec
                }
                daeriHoney(call, sec)
            }
        }
    }

    private fun shortDur(sec: Int): String {
        val m = (sec + 59) / 60
        return if (m >= 60) "${m / 60}시간${if (m % 60 > 0) " ${m % 60}분" else ""}" else "${m}분"
    }

    /** 방금 읽은 화면의 그림 이름들 ('읽은 글자'에 같이 남김) */
    @Volatile private var screenImages: List<String> = emptyList()
    /**
     * 글자 없는 칸의 이름이 탁송 표시인가: 이름을 낱말로 쪼개서(ivTakIcon → iv·tak·icon, tv_consign → tv·consign)
     * tak / taksong / takson / consign 낱말이 있으면 탁송. ("take", "stake" 같은 낱말은 아님)
     */
    internal fun isTakMark(name: String): Boolean =
        name.substringBefore('#').replace(Regex("""([a-z0-9])([A-Z])"""), "$1_$2").lowercase().split(Regex("""[^a-z]+"""))
            .any { it in setOf("tak", "taksong", "takson", "consign", "consignment") }

    internal fun isPickMark(name: String): Boolean =
        name.substringBefore('#').replace(Regex("""([a-z0-9])([A-Z])"""), "$1_$2").lowercase().split(Regex("""[^a-z]+"""))
            .any { it == "pick" }

    private val lastPickStatus = HashMap<String, String>()

    /** 콜마너 콜 카드의 '픽' 표시: 따로 떨어진 '픽' 글자, 또는 주소 앞에 붙은 '픽' (픽 경기 평택시 …) */
    internal fun isPickCard(pkg: String, texts: List<String>): Boolean =
        "callmaner" in pkg.lowercase() && texts.any { t ->
            val x = CallParser.norm(t).replace(Regex("""[\u200b\u2060\u00a0()\[\]]"""), "")
            x == "픽" || x == "픽콜" || (x.startsWith("픽") && !x.startsWith("픽업") && CallParser.looksLikeAddress(t.trim().removePrefix("픽").trim()))
        }

    /** imgs = 글자 없는 그림 칸의 이름(id) 모으는 곳 — 그림으로 된 표시(탁송 등)를 알아보려고 */
    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int, count: IntArray, imgs: MutableList<String>? = null, stop: () -> Boolean = { false }) {
        if (node == null || depth > 60 || count[0] > 900 || stop()) return
        count[0]++
        val t = node.text?.toString()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        if (t != null) out += t
        else if (imgs != null && node.isVisibleToUser) {
            // 글자 없는 칸: 그림이면 이름만, 그림이 아닌 빈 칸(글자 없는 표시 — 콜마너 초록 '탁' 같은 것)은 "이름#종류" 로 남긴다 (맨 끝 칸만)
            val cls = node.className?.toString().orEmpty().substringAfterLast('.')
            val id = node.viewIdResourceName?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            if (id != null) {
                if (cls.contains("Image")) imgs.add(id)
                else if (node.childCount == 0) imgs.add("$id#$cls")
            }
        }
        for (i in 0 until node.childCount) collect(node.getChild(i), out, depth + 1, count, imgs, stop)
    }

    private fun appName(pkg: String): String = when {
        "callmaner" in pkg -> "콜마너"
        "logi" in pkg -> "로지"
        "kakao" in pkg -> "카카오T 대리"
        "tmap" in pkg.lowercase() -> "T맵대리"
        else -> appLabel(pkg)
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    // ---------------- 말풍선 버튼 ----------------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    /**
     * 지금 실제로 떠 있는 앱 창들 중 대리 앱이 있는지 직접 확인한다.
     * (말풍선 자신의 변화나 토스트 같은 신호로 판단하면 스스로 숨어버리는 문제가 있었음)
     * 화면 분할이면 둘 중 하나라도 대리 앱이면 보인다.
     */
    private fun updateForeground() {
        // 창 변화가 몰려 와도 한 번만. 앱이 대답을 늦게 할 수 있으므로 콜 읽는 줄이 아닌 곳에서 묻는다
        if (fgAsked) { fgAgain = true; return }
        fgAsked = true
        handler.postDelayed({
            later {
                val appPkgs = runCatching {
                    windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
                        .mapNotNull { w -> winApp[w.id] ?: w.root?.packageName?.toString()?.also { winApp[w.id] = it } }
                }.getOrNull().orEmpty()
                handler.post {
                    fgAsked = false
                    if (fgAgain) { fgAgain = false; updateForeground() }   // 묻는 동안 창이 또 바뀌었으면 한 번 더
                    if (appPkgs.isEmpty()) return@post
                    val call = appPkgs.any { it != packageName && it !in SYSTEM_PKGS && isCallApp(it) }
                    if (call != fgIsCallApp) { fgIsCallApp = call; applyBubbleMode() }
                }
            }
        }, 100L)
    }
    // 아래 둘은 메인 줄에서만
    private var fgAsked = false
    private var fgAgain = false

    /** 지금 화면에 떠 있는 앱이 대리 앱인지 */
    @Volatile private var fgIsCallApp = true

    /** 설정(항상 / 대리 앱 볼 때만 / 안 띄움)에 맞춰 말풍선을 보이거나 숨긴다 */
    fun applyBubbleMode() {
        val mode = bubbleMode
        // 퇴근 상태(출근 전)면 말풍선을 띄우지 않는다
        if (mode == 2 || detectPaused) { hideBubble(); return }
        // 보이는 시간(10초 등)이 지나 숨긴 말풍선은 대리 앱을 다시 열어도 띄우지 않는다 — 다음 새 콜에서만
        if (bubble == null && bubbleCall != null) showBubble()
        bubble?.visibility = if (mode == 1 && !fgIsCallApp) View.GONE else View.VISIBLE
    }

    fun showBubble() {
        if (bubbleMode == 2 || detectPaused) return
        if (bubble != null) { applyBubbleVisibility(); return }
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val v = makeBubbleView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = dp(200) }
        bubbleLp = lp

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    if (moved) { lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt(); wm.updateViewLayout(v, lp) }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        val (w, h) = screenSize()
                        Store.setBubbleFrac(this,
                            lp.x.toFloat() / (w - v.width).coerceAtLeast(1),
                            lp.y.toFloat() / (h - v.height).coerceAtLeast(1))
                        placeBubble()
                    } else openApp()
                }
            }
            true
        }
        runCatching { wm.addView(v, lp); bubble = v }
        // 크기가 정해진 뒤 저장된 비율 위치로, 내용이 바뀌어 크기가 바뀌어도 화면 안에 있도록
        v.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or2, ob ->
            if (r - l != or2 - ol || b - t != ob - ot) handler.post { placeBubble() }
        }
        v.post { placeBubble() }
        applyBubbleVisibility()
    }

    private fun applyBubbleVisibility() {
        bubble?.visibility = if (bubbleMode == 1 && !fgIsCallApp) View.GONE else View.VISIBLE
    }

    private var bubbleLp: WindowManager.LayoutParams? = null

    private fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    /** 저장된 비율 위치를 지금 화면 크기에 맞춰 적용 (폴드를 접고 펴도 화면 안에) */
    private fun placeBubble() {
        val v = bubble ?: return
        val lp = bubbleLp ?: return
        val (w, h) = screenSize()
        val (fx, fy) = Store.bubbleFrac(this)
        val maxX = (w - v.width).coerceAtLeast(0)
        val maxY = (h - v.height - dp(24)).coerceAtLeast(0)
        lp.x = (fx * maxX).toInt().coerceIn(0, maxX)
        lp.y = (fy * maxY).toInt().coerceIn(dp(24).coerceAtMost(maxY), maxY)
        runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).updateViewLayout(v, lp) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // 폴드 접기/펴기, 화면 회전 → 말풍선을 새 화면 안으로
        handler.postDelayed({ placeBubble() }, 300)
        handler.postDelayed({ placeBubble() }, 1200)
    }

    fun hideBubble() {
        val v = bubble ?: return
        runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(v) }
        bubble = null
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java).putExtra("open", "call")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    private fun pulse() {
        bubble?.animate()?.scaleX(1.3f)?.scaleY(1.3f)?.setDuration(180)?.withEndAction {
            bubble?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(180)?.start()
        }?.start()
        if (bubbleVibrate && !detectPaused) runCatching {
            @Suppress("DEPRECATION")
            val vib = getSystemService(VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createOneShot(80, 120))
        }
    }
}
