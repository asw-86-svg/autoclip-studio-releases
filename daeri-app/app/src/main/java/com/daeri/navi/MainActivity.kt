package com.daeri.navi

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.daeri.navi.MapLauncher.App
import com.daeri.navi.MapLauncher.Mode
import com.daeri.navi.Store.demandKm
import com.daeri.navi.Store.bubbleKeepSec
import com.daeri.navi.Store.bubbleMode
import com.daeri.navi.Store.bubbleVibrate
import com.daeri.navi.Store.autoToLog
import com.daeri.navi.Store.useFood
import com.daeri.navi.Store.commissionRate
import com.daeri.navi.Store.netApps
import com.daeri.navi.Store.taksonRedHourly
import com.daeri.navi.Store.dayStartHour
import com.daeri.navi.Store.navApps
import com.daeri.navi.Store.callKeepDays
import com.daeri.navi.Store.reachKm
import com.daeri.navi.Store.hipass
import com.daeri.navi.Store.originApps
import com.daeri.navi.Store.homeDirMode
import com.daeri.navi.Store.homeDirFrom
import com.daeri.navi.Store.homeDirTo
import com.daeri.navi.Store.homeDirLastOn
import com.daeri.navi.Store.dayFixed
import com.daeri.navi.Store.monthFixed
import com.daeri.navi.Store.bikeMonthly
import com.daeri.navi.Store.detectPaused
import com.daeri.navi.Store.workStart
import com.daeri.navi.Store.breakStart
import com.daeri.navi.Store.homeAddress
import com.daeri.navi.Store.kakaoBubble
import com.daeri.navi.Store.kakaoKey
import com.daeri.navi.Store.kakaoJsKey
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private enum class Screen { HOME, CALL, CALLS, AUTO, LOG, DAY, EDIT, TRASH, PASTE, SETTINGS, SEARCH, MEMO, DEMAND, SHARE }

    // ---------- 색 ----------
    private val black = 0xFF000000.toInt()
    private val bg = 0xFF2B2B2E.toInt()
    private val cardBg = 0xFF1E1E21.toInt()
    private val innerBg = 0xFF28282C.toInt()
    private val line = 0xFF3A3A3F.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val grey = 0xFF9A9AA0.toInt()
    private val blue = 0xFF3D85F0.toInt()
    private val red = 0xFFE5484D.toInt()
    private val kakaoYellow = 0xFFFEE500.toInt()
    private val naverGreen = 0xFF03C75A.toInt()

    private lateinit var topBar: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var root: LinearLayout
    private lateinit var footer: LinearLayout

    private var screen = Screen.HOME
    private var lastScreen: Screen? = null
    private var logMonth: Calendar = Calendar.getInstance()
    private var logListMode = false
    private var hourOpen = false
    /** 설정의 집방향 시작/끝 시각 목록 중 펼쳐진 것 ("from" / "to" / null) */
    private var homeHourOpen: String? = null
    private var reportPreview = false
    /** 콜 상세 지도 (⊙ 버튼으로 출발/도착 확대) */
    private var callWeb: android.webkit.WebView? = null
    /** 콜 상세에서 첫 화면에 꼭 보여야 하는 마지막 줄 (자전거 줄) — 지도 높이를 여기까지 맞춤 */
    private var foldEnd: View? = null
    /** 콜 상세의 실시간 위치 끄기 */
    private var stopWatch: (() -> Unit)? = null
    /** 콜 상세를 보는 동안 받은 '지금' 내 위치 (오래된 위치로 계산한 결과가 덮어쓰지 않게) */
    @Volatile private var liveHere: Geo.Pt? = null
    /** 출발지 버튼의 작은 🚶/🚌 표시 — 내 위치가 바뀌면 바로 고침 */
    private val originModeLabels = mutableListOf<TextView>()
    /**
     * 콜 수요지도·지도 메모를 보는 동안 내 위치를 계속 따라간다 (기사님: "내 위치가 이동이 안되니?" — 전에는 열 때 한 번만 읽었음).
     * 화면을 떠나거나 앱이 뒤로 가면 render()·onPause 가 멈춘다
     */
    private fun followMe(alive: () -> Boolean, onMove: (Geo.Pt) -> Unit) {
        stopWatch?.invoke()
        var begun = false; var live = false
        fun put(p: Geo.Pt) { if (alive()) { memoHere = p; onMove(p) } }
        stopWatch = Loc.watch(this) { p -> if (begun) live = true; put(p) }
        begun = true
        // 최근 위치도 없을 때 빨리 잡기. 실시간 위치가 이미 왔으면 버린다 (예전 자리로 되돌아가지 않게)
        Loc.current(this) { p -> if (p != null && !live) put(p) }
    }
    /** 지금 위치(실시간) → 없으면 5분 안의 최근 위치 */
    private fun hereNow(): Geo.Pt? = liveHere ?: Loc.lastPt(this, 5)
    private var day: Calendar = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, -6) }
    private var showDump = false
    private var callsShown = 50
    private var dayBack = Screen.LOG
    private var askedLocation = false

    private val dayKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)
    /** 운행 기준 날짜: 새벽 (기본 6시) 전까지는 전날로 친다 */
    private fun dayKey(t: Long) = dayKeyFmt.format(Date(t - dayStartHour * 3600_000L))
    /** 달력 칸처럼 그냥 그 날짜 */
    private fun dateKey(t: Long) = dayKeyFmt.format(Date(t))
    /** 운행 기준 '오늘' 날짜의 Calendar */
    private fun bizToday() = Calendar.getInstance().apply { timeInMillis = System.currentTimeMillis() - dayStartHour * 3600_000L }
    private fun won(n: Int) = String.format(Locale.KOREA, "%,d", n)

    /** 앱 전체 글자를 10% 작게 */
    override fun attachBaseContext(base: android.content.Context) {
        // 글자 크기만 덮어쓴다. (전에는 화면 설정을 통째로 복사해서 덮어썼는데, 그러면 화면 크기까지 처음 값으로 굳어
        //  분할 화면·팝업 화면에서 앱이 전체 화면 너비로 그려져 오른쪽이 잘렸음)
        val c = android.content.res.Configuration()
        c.fontScale = base.resources.configuration.fontScale * 0.9f
        super.attachBaseContext(base.createConfigurationContext(c))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(black); setPadding(dp(8), dp(10), dp(16), dp(10))
        }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(24)) }
        scroll = ScrollView(this).apply { setBackgroundColor(bg); addView(root) }
        footer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF1A2130.toInt()) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(bg)
            addView(topBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(footer, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
        Store.cleanupJunk(this)
        Store.pruneOldCalls(this)
        // 폴드 펼침·메모리 정리 등으로 다시 띄워졌으면 보던 화면 그대로
        savedInstanceState?.let { restoreState(it) }
        // 광고 목록 새로 확인 (1시간마다). 바뀌면 홈 화면 다시 그림
        Ads.refresh(this) { runOnUiThread { if (screen == Screen.HOME && !isFinishing) render() } }
        refreshHolidays()
        if (savedInstanceState == null) handleIntent(intent) else { render(); savedInstanceState.getStringArrayList("typed")?.let { putTyped(it) } }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("screen", screen.name)
        out.putStringArrayList("back", ArrayList(backStack.map { it.name }))
        out.putLong("day", day.timeInMillis); out.putLong("logMonth", logMonth.timeInMillis)
        out.putLong("editing", editing?.id ?: -1L); out.putString("editBack", editBack.name)
        out.putString("searchQ", searchQ); out.putBoolean("logList", logListMode)
        out.putInt("scrollY", scroll.scrollY)
        // 저장 전에 적던 내용 (뒤에서 앱이 꺼졌다 다시 켜져도 남게)
        (if (screen == Screen.EDIT) formSnap?.invoke() else draft)?.let { out.putBundle("draft", it) }
        if (screen in setOf(Screen.PASTE, Screen.SETTINGS)) out.putStringArrayList("typed", ArrayList(typedTexts()))
    }

    // ---- 저장 전에 적던 내용 지키기 (기사님: "입력하고 홈으로 나갔다 들어오면 0으로 됨") ----
    /** 일지 수정: 지금 칸에 적힌 내용 / 저장하기 / 화면을 열었을 때의 내용 */
    private var formSnap: (() -> Bundle)? = null
    private var formSave: (() -> Unit)? = null
    private var formFirst = ""
    /** 저장하지 않고 다른 화면(말풍선으로 연 콜 등)으로 넘어간 일지의 적던 내용. 그 일지로 돌아오면 다시 채운다 */
    private var draft: Bundle? = null
    private fun formSig(b: Bundle) = "${b.getLong("time")}\u0001${b.getString("kind")}\u0001" + b.getStringArrayList("f").orEmpty().joinToString("\u0001") { it.trim() }
        .replace(Regex("(?<=\u0001)0(?=\u0001)"), "")   // 숫자 칸의 0 과 빈칸은 같은 것
    private fun formDirty() = screen == Screen.EDIT && formSnap?.invoke()?.let { formSig(it) != formFirst } == true

    private fun inputs(v: View = root): List<EditText> = when (v) {
        is EditText -> listOf(v)
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { inputs(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun typedTexts() = inputs().map { it.text.toString() }
    /** 설정 화면을 그렸을 때 칸에 들어 있던 저장값 — 이것과 달라진 칸이 '적던 칸' */
    private var shown = emptyList<String>()
    /** 같은 화면을 다시 그린 뒤 적던 글자를 도로 넣는다 (칸 수가 달라졌으면 어느 칸인지 모르므로 넣지 않음) */
    private fun putTyped(old: List<String>) { val now = inputs(); if (now.size == old.size) now.forEachIndexed { i, e -> if (e.text.toString() != old[i]) e.setText(old[i]) } }

    /** 앱으로 돌아왔을 때 다시 그리기. 글자를 적는 화면은 이미 그려져 있으면 건드리지 않는다 */
    private fun renderBack() {
        if (screen in setOf(Screen.EDIT, Screen.PASTE) && lastScreen == screen && root.childCount > 0) return
        render()
    }

    private fun restoreState(b: Bundle) {
        runCatching {
            screen = Screen.valueOf(b.getString("screen") ?: "HOME")
            backStack.clear(); b.getStringArrayList("back")?.forEach { backStack += Screen.valueOf(it) }
            day = Calendar.getInstance().apply { timeInMillis = b.getLong("day", timeInMillis) }
            logMonth = Calendar.getInstance().apply { timeInMillis = b.getLong("logMonth", timeInMillis) }
            val id = b.getLong("editing", -1L)
            editing = Store.trips(this).firstOrNull { it.id == id }
            editBack = Screen.valueOf(b.getString("editBack") ?: "DAY")
            searchQ = b.getString("searchQ").orEmpty(); logListMode = b.getBoolean("logList")
            draft = b.getBundle("draft")
            restoreScroll = b.getInt("scrollY", 0)
            lastScreen = null
        }.onFailure { screen = Screen.HOME; backStack.clear() }
    }

    /** 폴드 펼침·접힘, 회전: 화면을 다시 만들지 않고 그대로 둔다 (입력 중인 글자도 유지) */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        reportDialog?.takeIf { it.isShowing }?.let { fitReport(it) }
        // 넓어진 화면에 맞게 다시 그림 — 글자를 입력하는 화면(일지 수정·검색·직접 입력)은 입력한 글자가 날아가지 않게 그대로
        if (screen !in setOf(Screen.EDIT, Screen.SEARCH, Screen.PASTE)) render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        if (intent.getStringExtra("open") != null || intent.action == Intent.ACTION_SEND) render() else renderBack()
    }

    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private val redraw = Runnable {
        if (!isFinishing && screen in setOf(Screen.HOME, Screen.CALLS, Screen.AUTO)) {
            val y = scroll.scrollY; render(); scroll.post { scroll.scrollTo(0, y) }
        }
    }

    override fun onPause() {
        super.onPause()
        Store.onChange = null; ui.removeCallbacks(redraw)
        stopWatch?.invoke(); stopWatch = null; liveHere = null
    }

    override fun onResume() {
        super.onResume()
        // 대리 앱 팝업이 이 화면 위에 떠서 새 콜이 들어오면, 보고 있는 목록을 바로 새로 그림 (보던 스크롤 그대로)
        // 말풍선이 먼저 뜨게 잠깐 뒤에, 잇달아 바뀌어도 한 번만
        Store.onChange = { ui.removeCallbacks(redraw); ui.postDelayed(redraw, 200) }
        Store.cleanupJunk(this)
        if (!Loc.hasPerm(this) && !askedLocation) {
            askedLocation = true
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        }
        renderBack()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderBack()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (formDirty()) {
            AlertDialog.Builder(this).setMessage("고친 내용을 저장할까요?")
                .setPositiveButton("저장") { _, _ -> formSave?.invoke() }
                .setNegativeButton("저장 안 함") { _, _ -> formSnap = null; goBack() }
                .setNeutralButton("취소", null).show()
            return
        }
        goBack()
    }

    private fun goBack() {
        when {
            backStack.isNotEmpty() -> go(backStack.last())
            screen == Screen.HOME -> @Suppress("DEPRECATION") super.onBackPressed()
            else -> go(Screen.HOME)
        }
    }

    /** 지나온 화면들 (뒤로 가기 = 바로 전 화면) */
    private val backStack = ArrayList<Screen>()
    /** 화면별로 보던 스크롤 위치 — 뒤로 돌아오면 그 자리로 */
    private val scrollPos = HashMap<Screen, Int>()
    private var restoreScroll: Int? = null

    /**
     * 출발지 도착지 정보 화면에서 보고 있는 콜 — 보는 중에 새 콜이 수집돼도 화면이 저절로 바뀌지 않게 붙잡아 둔다
     * (기사님: 보고 있는데 새 콜로 넘어가면 짜증남). 다른 화면으로 가거나 말풍선·목록에서 콜을 열면 다시 정함
     */
    private var pinnedCall: CallInfo? = null

    private fun go(s: Screen) {
        if (s != Screen.CALL) pinnedCall = null
        if (s == screen) { render(); return }
        scrollPos[screen] = scroll.scrollY
        val idx = backStack.lastIndexOf(s)
        when {
            s == Screen.HOME -> { backStack.clear(); restoreScroll = scrollPos[s] }
            idx >= 0 -> { while (backStack.size > idx) backStack.removeAt(backStack.size - 1); restoreScroll = scrollPos[s] }  // 되돌아감
            else -> { backStack.add(screen); restoreScroll = null }                                                    // 새로 들어감
        }
        screen = s; render()
    }

    private fun handleIntent(i: Intent?) {
        // 알림·말풍선·공유로 바로 열린 화면은 그 전 기록을 버린다 (뒤로 = 홈)
        if (i?.getStringExtra("open") != null || i?.action == Intent.ACTION_SEND) {
            // 단, 일지에 적던 내용이 있으면 뒤로 = 적던 일지로
            if (formDirty() && i.getStringExtra("open") != "edit") { draft = formSnap?.invoke(); scrollPos[Screen.EDIT] = scroll.scrollY; backStack.add(Screen.EDIT) }
            else if (draft != null && Screen.EDIT in backStack) while (backStack.last() != Screen.EDIT) backStack.removeAt(backStack.size - 1)
            else backStack.clear()
            pinnedCall = null
        }
        when (i?.getStringExtra("open")) {
            "auto" -> screen = Screen.AUTO
            "call" -> { screen = Screen.CALL; pinnedCall = null }   // 말풍선·알림으로 열면 지금 콜
            "calls" -> screen = Screen.CALLS
            "log" -> { screen = Screen.LOG; logListMode = i.getBooleanExtra("list", logListMode) }
            "report" -> { screen = Screen.HOME; reportPreview = true }
            "search" -> { screen = Screen.SEARCH; searchQ = i.getStringExtra("q").orEmpty() }
            "settings" -> { screen = Screen.SETTINGS; hourOpen = i.getBooleanExtra("hourOpen", false) }
            "trash" -> screen = Screen.TRASH
            "memo" -> screen = Screen.MEMO
            "demand" -> screen = Screen.DEMAND
            "share" -> if (Share.ready) screen = Screen.SHARE
            "day" -> { day = bizToday(); dayBack = Screen.HOME; screen = Screen.DAY }
            "edit" -> {
                val id = i.getLongExtra("trip", -1L)
                editing = Store.trips(this).firstOrNull { it.id == id }
                editBack = Screen.DAY; screen = Screen.EDIT
            }
        }
        if (i?.action == Intent.ACTION_SEND) {
            i.getStringExtra(Intent.EXTRA_TEXT)?.let { if (parseAndSet(it, "공유")) { screen = Screen.CALL; pinnedCall = null } }
        }
    }

    private fun parseAndSet(text: String, source: String): Boolean {
        val c = CallParser.parse(text.lines(), source)
        if (c == null || (c.originRaw.isBlank() && c.destRaw.isBlank())) {
            toast("출발지/도착지를 찾지 못했어요. '출발:' '도착:' 처럼 적혀 있는지 확인해 주세요")
            return false
        }
        Store.setCurrent(this, c)
        pinnedCall = null
        CallReaderService.instance?.let { if (it.bubbleFor(c.pkg)) { it.showBubble(); it.bubbleEta(c) } }
        return true
    }

    // =================== 화면 그리기 ===================
    private fun render() {
        // 콜 상세는 지도를 크게 — 아래 여백 줄임
        root.setPadding(dp(12), dp(12), dp(12), if (screen == Screen.CALL) dp(6) else dp(24))
        // 콜 상세를 떠나면 실시간 위치 끄기 (배터리)
        stopWatch?.invoke(); stopWatch = null; callWeb = null; foldEnd = null; liveHere = null; memoWeb = null; demandWeb = null
        if (screen != Screen.CALL) viewCall = null
        formSnap = null; formSave = null
        // 설정은 단추 하나만 눌러도 다시 그리므로, 아직 저장하지 않은 고정비·집 주소를 도로 넣는다
        val typed = if (screen == Screen.SETTINGS && lastScreen == screen) typedTexts() else null; val before = shown
        root.removeAllViews()
        footer.removeAllViews(); footer.visibility = View.GONE
        feeStartCache = null
        // 미리보기(화면 확인용): 퇴근 리포트만 그린다
        if (reportPreview) { root.addView(dailyReport(dayKey(System.currentTimeMillis()), {}, {})); return }
        when (screen) {
            Screen.HOME -> renderHome()
            Screen.CALL -> renderCallScreen()
            Screen.CALLS -> renderCalls()
            Screen.LOG -> renderLog()
            Screen.AUTO -> renderAuto()
            Screen.DAY -> renderDay()
            Screen.EDIT -> renderEditor()
            Screen.TRASH -> renderTrash()
            Screen.PASTE -> renderPaste()
            Screen.SETTINGS -> renderSettings()
            Screen.SEARCH -> renderSearch()
            Screen.MEMO -> renderMemo()
            Screen.DEMAND -> renderDemand()
            Screen.SHARE -> renderShare()
        }
        if (screen == Screen.SETTINGS) {
            shown = typedTexts()
            if (typed != null && typed.size == before.size && typed.size == shown.size) putTyped(typed.mapIndexed { i, x -> if (x != before[i]) x else shown[i] })
        }
        if (lastScreen != screen) { val y = restoreScroll ?: 0; restoreScroll = null; scroll.post { scroll.scrollTo(0, y) } }
        lastScreen = screen
    }

    private fun setTop(title: CharSequence, back: Boolean, right: String? = null, onRight: (() -> Unit)? = null) {
        topBar.removeAllViews()
        topBar.addView(TextView(this).apply {
            text = if (back) "‹" else ""; textSize = 34f; setTextColor(blue); gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(14), 0, 0, 0)
            if (back) setOnClickListener { onBackPressed() }
            // 왼쪽 칸을 오른쪽 칸과 같은 너비로 → 제목이 화면 한가운데
        }, LinearLayout.LayoutParams(dp(96), dp(48)))
        topBar.addView(TextView(this).apply {
            text = title; textSize = 20f; setTextColor(blue); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            // 긴 제목("출발지 도착지 정보")도 한 줄에 — 좁은 화면에선 글씨를 조금 줄임
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(13, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        topBar.addView(TextView(this).apply {
            text = right.orEmpty(); textSize = 16f; setTextColor(blue); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER or Gravity.END
            if (onRight != null) setOnClickListener { onRight() }
        }, LinearLayout.LayoutParams(dp(96), dp(48)))
    }

    // ---------------- 홈 ----------------
    private fun renderHome() {
        // 앱 이름은 크게·글자 사이를 넓게, 버전은 작고 흐리게
        val name = "콜\u2009단\u2009지"
        setTop(android.text.SpannableString("$name  v" + versionName()).apply {
            setSpan(android.text.style.RelativeSizeSpan(1.3f), 0, name.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.RelativeSizeSpan(0.6f), name.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.ForegroundColorSpan(0xFF6E8FC7.toInt()), name.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }, false, "설정") { go(Screen.SETTINGS) }

        if (!serviceEnabled()) root.addView(accessibilityWarning())

        // 오늘의 운행 (출근 = 목표 입력 + 자동 읽기 켜기, 퇴근 = 끄기)
        val working = serviceEnabled() && !detectPaused
        val today = dayKey(System.currentTimeMillis())
        // 업데이트 전에 이미 출근해 있던 날도 출근한 날로 친다
        if (working) Store.addWorkDay(this, today)
        val tToday = Store.trips(this).filter { it.confirmed && dayKey(it.time) == today }
        val netToday = tToday.sumOf { it.net } - dayFix(tToday, today)
        val goal = Store.goal(this, today)
        root.addView(card().apply {
            // 마스코트(콜단지) + 한마디
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(mascot(52))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
                    addView(text("오늘의 운행", 14f, grey, bold = true))
                    addView(text(if (working) "오늘도 꿀콜만 담아 가요!" else if (serviceEnabled()) "콜은 알아서 모으고 있어요" else "접근성을 켜면 콜을 모아 드려요", 15f, white, bold = true))
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            })
            if (working) {
                // 큰 글씨 = 목표 대비 금액, 아래 작은 글씨 = 오늘 순익 (기사님 요청으로 초반 모양)
                val diff = netToday - (goal ?: 0)
                val amount = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    setOnClickListener { askGoal(today) }
                    // 기사님 요청: 초반처럼 큰 글씨 = 목표 대비 (+넘은 금액 ⬆ 파랑 / -모자란 금액 ⬇ 빨강), 아래 작은 글씨 = 오늘 순익
                    addView(TextView(this@MainActivity).apply {
                        text = if (goal == null) "목표 입력 ›" else (if (diff >= 0) "+" else "-") + won(kotlin.math.abs(diff)) + "원 " + if (diff >= 0) "⬆" else "⬇"
                        textSize = if (goal == null) 20f else 27f
                        setTextColor(if (goal == null) blue else if (diff >= 0) blue else red)
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.END; maxLines = 1
                        setAutoSizeTextTypeUniformWithConfiguration(14, if (goal == null) 20 else 27, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                    })
                    if (goal != null) addView(TextView(this@MainActivity).apply {
                        text = (if (diff >= 0) "🎯 목표 달성 · " else "") + "순익 ${won(netToday)}원"
                        textSize = 15f
                        setTextColor(white)
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.END; maxLines = 1; setPadding(0, dp(2), 0, 0)
                        setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                    })
                }
                addView(row(
                    listOf(amount, pillButton("퇴 근", innerBg, white) { clockOut(today) }),
                    weights = listOf(2.6f, 1f),
                ))
                addView(text(
                    "🟢 출근 중" + (goal?.let { " · 목표 ${won(it)}원" } ?: ""),
                    13f, grey,
                ).apply { setPadding(0, dp(8), 0, 0) })
                // 근무 시간 (출근 ~ 지금, 휴식 뺌) + 휴식 버튼 (기사님 요청)
                val onBreak = breakStart > 0
                val wt = workTime(today)
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(10), 0, 0)
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text("⏱ 근무 ${durText(wt.first)}", 15f, white, bold = true))
                        addView(text(if (onBreak) "☕ 휴식 중 · ${durText(System.currentTimeMillis() - breakStart)}째 (휴식 합계 ${durText(wt.second)})"
                            else if (wt.second > 0) "휴식 합계 ${durText(wt.second)}" else "휴식 시간은 근무 시간에서 빠져요", 12f, if (onBreak) 0xFFF5B84A.toInt() else grey))
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(smallButton(if (onBreak) "▶ 휴식 끝" else "☕ 휴식", if (onBreak) blue else innerBg) { toggleBreak(today) }.apply {
                        textSize = 15f; minHeight = dp(44); minimumHeight = dp(44)
                        background = rounded(if (onBreak) blue else innerBg, 12, if (onBreak) null else line)
                    }, LinearLayout.LayoutParams(dp(116), WRAP_CONTENT))
                })
            } else {
                addView(row(listOf(pillButton("출 근", blue, white) { clockIn(today) })))
                addView(text("⚪ 퇴근", 13f, grey).apply { setPadding(0, dp(8), 0, 0) })
            }
        })

        // 오늘 합계
        root.addView(card().apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(text("오늘 합계", 17f, white, bold = true))
                addView(badge("${tToday.size}콜", 0xFF1F3354.toInt(), blue).apply {
                    layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(10) }
                })
            })
            addView(totalsRow(tToday.sumOf { it.income }, tToday.sumOf { it.expense } + dayFix(tToday, today)))
            fixedNote(dayFixParts(tToday, today))?.let { addView(it) }
            // 오늘 교통비 (콜 사이 이동·퇴근: 버스·택시·킥보드…) — 누르면 바로 추가
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, 0)
                val sum = Store.transitSum(this@MainActivity, today)
                addView(text("🚌 오늘 교통비  ", 14f, grey))
                addView(text(won(sum) + "원", 15f, if (sum > 0) red else grey, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(smallButton("+ 교통비", innerBg) { askTransit(today) }.apply { textSize = 14f; minHeight = dp(40); minimumHeight = dp(40); background = rounded(innerBg, 12, line) },
                    LinearLayout.LayoutParams(dp(104), WRAP_CONTENT))
            })
            // 오늘 식비 (밥·커피…) — 순익에서 뺌 (설정에서 식비 넣기를 끄면 안 보임)
            if (useFood) addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
                val sum = Store.foodSum(this@MainActivity, today)
                addView(text("🍚 오늘 식비  ", 14f, grey))
                addView(text(won(sum) + "원", 15f, if (sum > 0) red else grey, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(smallButton("+ 식비", innerBg) { askTransit(today, food = true) }.apply { textSize = 14f; minHeight = dp(40); minimumHeight = dp(40); background = rounded(innerBg, 12, line) },
                    LinearLayout.LayoutParams(dp(104), WRAP_CONTENT))
            })
        })

        // '지금 콜' 칸은 뺌 (사용자 요청) — 콜 상세는 받은 콜 목록에서 열 수 있음

        // 메뉴
        val todayCalls = Store.history(this).count { dayKey(it.capturedAt) == today }
        root.addView(card(pad = 0).apply {
            addView(menuItem("📋", "받은 콜 목록", if (todayCalls > 0) "$todayCalls" else null) { callsShown = 50; go(Screen.CALLS) })
            addView(divider())
            val pending = Store.trips(this@MainActivity).count { !it.confirmed }
            addView(menuItem("🚗", "자동운행기록", if (pending > 0) "$pending" else null) { go(Screen.AUTO) })
            addView(divider())
            addView(menuItem("📅", "운행일지", null) { logMonth = bizToday(); go(Screen.LOG) })
            addView(divider())
            addView(menuItem("🗺", "콜 수요지도", null) { demandPick = ""; demandAuto = true; go(Screen.DEMAND) })
            addView(divider())
            addView(menuItem("📌", "내 지도 메모 (화장실·쪽문)", null) { go(Screen.MEMO) })
            addView(divider())
            addView(homeDirRow())
            addView(divider())
            addView(menuItem("🏠", "집으로 (대중교통 길안내)", null) {
                if (homeAddress.isBlank()) { toast("설정에서 집(복귀) 주소를 먼저 저장해 주세요"); go(Screen.SETTINGS) }
                else homeAppPicker()
            })
            // '직접 입력'·'설정' 메뉴는 뺌 (설정은 오른쪽 위, 문자·카톡 콜은 공유하기로 넣을 수 있음)
        })

        // 광고 (광고가 없으면 칸 자체가 안 보임)
        adView()?.let { root.addView(it) }
    }

    /** 직접 받는 광고 배너 — 깃허브 ads.json 에서 가져온 것 */
    private fun adView(): View? {
        val a = Ads.pick(this) ?: return null
        val open = {
            if (a.link.isNotBlank()) runCatching {
                val uri = Uri.parse(a.link)
                startActivity(Intent(if (a.link.startsWith("tel:")) Intent.ACTION_DIAL else Intent.ACTION_VIEW, uri))
            }.onFailure { toast("열 수 없어요") }
        }
        val adTag = text("광고", 11f, grey).apply {
            setPadding(dp(7), dp(1), dp(7), dp(1)); background = rounded(0x33FFFFFF, 6)
        }
        val img = a.image.takeIf { it.isNotBlank() }?.let { Ads.cachedImage(this, it) }
        return card(color = a.bg ?: cardBg).apply {
            setOnClickListener { open() }
            if (img != null) {
                setPadding(dp(10), dp(10), dp(10), dp(10))
                addView(android.widget.FrameLayout(this@MainActivity).apply {
                    addView(android.widget.ImageView(this@MainActivity).apply {
                        setImageBitmap(img); adjustViewBounds = true
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        clipToOutline = true; background = rounded(cardBg, 12)
                    }, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                    addView(adTag, android.widget.FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6); topMargin = dp(6) })
                })
            } else {
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            addView(adTag)
                            addView(text(a.title, 17f, white, bold = true).apply { setPadding(dp(8), 0, 0, 0) })
                        })
                        if (a.text.isNotBlank()) addView(text(a.text, 13f, 0xFFCCCCD2.toInt()).apply { setPadding(0, dp(6), 0, 0) })
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    if (a.link.isNotBlank()) addView(Button(this@MainActivity).apply {
                        text = a.button.ifBlank { if (a.link.startsWith("tel:")) "📞 전화" else "보기 ›" }
                        isAllCaps = false; textSize = 14f; setTextColor(white); setTypeface(typeface, Typeface.BOLD)
                        background = rounded(blue, 12); minHeight = dp(44); minimumHeight = dp(44)
                        setPadding(dp(14), 0, dp(14), 0)
                        setOnClickListener { open() }
                    }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)).apply { leftMargin = dp(10) })
                })
            }
        }
    }

    private fun clockIn(today: String) {
        if (!serviceEnabled()) { toast("먼저 접근성에서 콜단지를 켜주세요"); startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); return }
        // 이미 출근 중이 아니었으면 출근 시각 기록 (같은 영업일에 다시 누르면 처음 시각 유지)
        if (!(workStart > 0 && dayKey(workStart) == today)) workStart = System.currentTimeMillis()
        Store.addWorkDay(this, today)
        detectPaused = false
        CallReaderService.instance?.applyBubbleMode()
        askGoal(today) { toast("출근! 오늘도 안전운행 하세요") }
    }

    /** 휴식 시작 / 끝 (콜은 휴식 중에도 계속 읽음 — 근무 시간 계산에서만 뺌) */
    private fun toggleBreak(today: String) {
        val now = System.currentTimeMillis()
        if (breakStart > 0) {
            val ms = now - breakStart
            Store.addBreakMs(this, "s$workStart", ms); breakStart = 0L
            toast("휴식 끝! ${durText(ms)} 쉬었어요")
        } else {
            breakStart = now
            toast("휴식 시작 — 이 시간은 근무 시간에서 빠져요")
        }
        render()
    }

    /** 지금 휴식 중이면 끝낸다 (퇴근할 때) */
    private fun endBreak() {
        if (breakStart > 0) { Store.addBreakMs(this, "s$workStart", System.currentTimeMillis() - breakStart); breakStart = 0L }
    }

    /**
     * 이번 출근의 (근무 시간, 휴식 시간) 밀리초. 근무 = 출근 ~ 지금 − 휴식.
     * 휴식은 출근 단위로 모은다 (밤 12시를 넘겨 일해도 0분이 되지 않게)
     */
    private fun workTime(@Suppress("UNUSED_PARAMETER") today: String, now: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val start = workStart.takeIf { it > 0 && now - it in 0..24 * 3600_000L } ?: return 0L to 0L
        val rest = Store.breakMs(this, "s$start") + (if (breakStart > 0) now - breakStart else 0L)
        return (now - start - rest).coerceAtLeast(0L) to rest
    }

    private fun durText(ms: Long): String {
        val m = (ms / 60_000L).toInt()
        return if (m >= 60) "${m / 60}시간 ${m % 60}분" else "${m}분"
    }

    /** 퇴근: 먼저 퇴근 교통비(집에 가는 버스·택시)를 묻고 → 리포트 */
    private fun clockOut(today: String) = endBreak().let { askTransit(today, "🏠 퇴근 교통비 (없으면 [없음])", after = { showReport(today) }) }

    private fun showReport(today: String) = showCard { dlg ->
        dailyReport(today, onCancel = { dlg.dismiss() }) {
            dlg.dismiss()
            detectPaused = true; CallReaderService.instance?.hideBubble(); toast("수고하셨어요! 안전운행 하세요"); render()
        }
    }

    /** 가운데 뜨는 창 (퇴근 리포트 · 합계 상세보기). [scroll] = 통째로 스크롤 (false면 내용이 알아서 스크롤) */
    private fun showCard(scroll: Boolean = true, content: (android.app.Dialog) -> View) {
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        // 화면이 작아도(폴드 겉화면) 끝까지 보이게 스크롤
        dlg.setContentView((if (scroll) android.widget.ScrollView(this) else android.widget.FrameLayout(this)).apply {
            // 양옆 여백만 두고 화면 너비에 맞춤 — 폴드를 접고 펴도 화면 밖으로 나가지 않게
            setPadding(dp(12), dp(12), dp(12), dp(12)); clipToPadding = false
            addView(content(dlg), android.widget.FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dlg.show()
        fitReport(dlg)
        reportDialog = dlg
    }

    /** 리포트 창 너비: 좁은 화면(겉화면)은 꽉 차게, 넓은 화면(펼친 화면)은 너무 퍼지지 않게 540까지 */
    private fun fitReport(d: android.app.Dialog) {
        val wide = resources.configuration.screenWidthDp > 600
        d.window?.setLayout(if (wide) dp(540) else MATCH_PARENT, WRAP_CONTENT)
    }

    /** 지금 떠 있는 리포트·상세보기 창 (폴드 접고 펼 때 크기 다시 맞춤) */
    private var reportDialog: android.app.Dialog? = null

    /** 퇴근할 때 보여주는 일일 리포트 */
    private fun dailyReport(today: String, onCancel: () -> Unit, onOk: () -> Unit): View {
        val list = Store.trips(this).filter { it.confirmed && dayKey(it.time) == today }.sortedBy { it.time }
        val income = list.sumOf { it.income }
        val expense = list.sumOf { it.expense } + dayFix(list, today)
        val goal = Store.goal(this, today)
        val now = System.currentTimeMillis()
        // 출근 시각 (밤 12시를 넘겨 일해도 이번 출근 시각 그대로 — 24시간 안)
        val start = workStart.takeIf { it > 0 && (dayKey(it) == today || now - it in 0..24 * 3600_000L) } ?: list.firstOrNull()?.time ?: now
        // 시급은 휴식 뺀 근무 시간으로
        val rest = if (start == workStart) Store.breakMs(this, "s$start") + (if (breakStart > 0) now - breakStart else 0L) else 0L
        val hours = ((now - start - rest).coerceAtLeast(0L)) / 3600_000.0
        val full = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA)

        fun dash() = View(this).apply {
            background = object : android.graphics.drawable.Drawable() {
                val p = android.graphics.Paint().apply {
                    color = 0xFF9A9AA0.toInt(); strokeWidth = 1.5f * resources.displayMetrics.density; style = android.graphics.Paint.Style.STROKE
                    pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(6).toFloat(), dp(4).toFloat()), 0f)
                }
                override fun draw(c: android.graphics.Canvas) { val y = bounds.exactCenterY(); c.drawLine(0f, y, bounds.width().toFloat(), y, p) }
                override fun setAlpha(a: Int) {}
                override fun setColorFilter(f: android.graphics.ColorFilter?) {}
                @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
            }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(14)).apply { topMargin = dp(6); bottomMargin = dp(6) }
        }
        // "목표금액: 200,000원" — 콜론 위치를 맞추려고 왼쪽/오른쪽 두 칸으로
        fun line(label: String, value: String, color: Int = white) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(text("$label: ", 17f, grey).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(text(value, 17f, color, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.1f))
            setPadding(0, dp(3), 0, dp(3))
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 18, line)
            setPadding(dp(20), dp(18), dp(20), dp(16))
            addView(text("📊 일일 리포트", 19f, white, bold = true))
            addView(View(this@MainActivity).apply { setBackgroundColor(line) },
                LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(10) })
            addView(text(full.format(Date(start)) + " ~ " + SimpleDateFormat("HH:mm", Locale.KOREA).format(Date(now)), 16f, white).apply { gravity = Gravity.CENTER })
            addView(dash())
            addView(line("목표금액", goal?.let { won(it) + "원" } ?: "없음"))
            addView(line("매출금액", won(income) + "원", blue))
            addView(line("지출금액", won(expense) + "원", red))
            addView(line("수익금액", won(income - expense) + "원"))
            goal?.let { g ->
                val d = income - expense - g
                addView(line("목표대비", (if (d >= 0) "+" else "-") + won(kotlin.math.abs(d)) + "원", if (d >= 0) blue else red))
            }
            addView(dash())
            addView(line("경유금액", won(list.sumOf { it.viaFee }) + "원"))
            addView(line("팁금액", won(list.sumOf { it.tip }) + "원"))
            addView(dash())
            addView(line("대리", "${list.count { !it.isTakson }}콜"))
            addView(line("탁송", "${list.count { it.isTakson }}콜", if (list.any { it.isTakson }) 0xFFF5A623.toInt() else white))
            if (list.any { it.homeCall }) addView(line("귀가콜", "${list.count { it.homeCall }}콜", 0xFF5BB0C9.toInt()))
            if (list.any { it.solo.isNotEmpty() }) addView(line("단독배정", "${list.count { it.solo.isNotEmpty() }}콜 (프로 ${list.count { it.solo.startsWith("프로") }})", 0xFFB79CFF.toInt()))
            addView(dash())
            if (list.isEmpty()) addView(line("운행", "0콜"))
            list.groupBy { it.program.ifBlank { "기타" } }.toList().sortedByDescending { it.second.size }.forEach { (prog, l) ->
                addView(line(prog, "${l.size}콜"))
            }
            addView(dash())
            addView(line("총콜수", "${list.size}콜"))
            addView(line("콜평균", if (list.isEmpty()) "0원" else won(income / list.size) + "원"))
            addView(line("근무시간", durText((hours * 3600_000).toLong())))
            if (rest > 0) addView(line("휴식시간", durText(rest)))
            addView(line("시급", if (hours < 0.1) "-" else won(((income / hours) / 100).toInt() * 100) + "원"))
            addView(dash())
            addView(row(listOf(
                button("계속 운행", innerBg) { onCancel() },
                button("퇴근", blue) { onOk() },
            )).apply { setPadding(0, dp(6), 0, 0) })
        }
    }

    private fun askGoal(today: String, after: (() -> Unit)? = null) {
        val et = edit("예) 300000").apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            gravity = Gravity.CENTER; textSize = 22f
            Store.goal(this@MainActivity, today)?.takeIf { it > 0 }?.let { setText(it.toString()) }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
            addView(et)
            addView(text("단위: 원", 13f, grey).apply { gravity = Gravity.END })
        }
        AlertDialog.Builder(this)
            .setTitle("🎯 목표")
            .setMessage("오늘의 목표 금액을 입력하세요")
            .setView(box)
            .setPositiveButton("확인") { _, _ ->
                et.text.toString().filter { it.isDigit() }.toIntOrNull()?.let { Store.setGoal(this, today, it) }
                after?.invoke(); render()
            }
            .setNegativeButton("닫기") { _, _ -> after?.invoke(); render() }
            .show()
    }

    private fun versionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    }.getOrDefault("")

    // ---------------- 콜 상세 ----------------
    private fun renderCallScreen() {
        setTop("출발지 도착지 정보", true)
        originModeLabels.clear()
        // 운행일지에서 지도 버튼으로 연 기록이면 그 기록을 보여 준다 (지금 콜은 건드리지 않음)
        val cur = Store.current(this)
        // 보고 있던 콜이 있으면 그 콜 그대로 (배정·요금 등 바뀐 내용은 같은 콜이면 반영)
        if (viewCall == null) pinnedCall = pinnedCall?.let { p ->
            cur?.takeIf { it.key == p.key && !it.fareDiffers(p) }
                ?: Store.history(this).firstOrNull { it.key == p.key && !it.fareDiffers(p) } ?: p
        } ?: cur
        var c = viewCall ?: pinnedCall
        // 요금을 못 읽은 콜이면 저장해 둔 '읽은 글자'에서 다시 찾아 채운다 (지금 콜일 때만)
        if (c != null && c.fare.isEmpty() && viewCall == null && cur != null && c.key == cur.key) {
            val f = Store.fillFromDumps(this, c)
            if (f.fare.isNotEmpty()) { Store.setCurrent(this, f); c = f; pinnedCall = f }
        }
        // 보는 중에 새 콜이 들어왔으면 위에 알림만 (누르면 새 콜로)
        val newer = cur?.takeIf { viewCall == null && c != null && (it.key != c.key || it.fareDiffers(c)) }
        if (newer != null) root.addView(text("🔔 새 콜: ${newer.originDisplay.ifEmpty { newer.originRaw }} → ${newer.destDisplay.ifEmpty { newer.destRaw }}  ›  눌러서 보기", 14f, white, bold = true).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            background = rounded(0xFF2F5FD0.toInt(), 12); setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { pinnedCall = newer; render(); scroll.post { scroll.scrollTo(0, 0) } }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })
        if (c == null) {
            root.addView(card().apply { addView(text("아직 읽어온 콜이 없어요.", 15f, grey)) })
            return
        }
        root.addView(card().apply {
            // 한 줄로 작게: [앱 아이콘] 앱 이름 [수락 전][대리]  ···  [추천가] 12,000원
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(appIcon(c, size = 36))
                // 앱 이름은 빼고 아이콘만 (사용자 요청)
                // 표시들은 남는 칸 안에서만 (요금은 절대 안 잘리게). 표시가 많아 넘치면 잘리지 않게 그만큼 작게 줄인다
                addView(FitRow(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(badge(if (c.accepted) "배정" else "수락 전", innerBg, grey).apply {
                        textSize = 11f; setPadding(dp(6), dp(1), dp(6), dp(1)); maxLines = 1
                        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(10) }
                    })
                    addView(kindBadge(c.isTakson, small = true))
                    if (c.honey) addView(honeyBadge())
                    if (c.roundTrip) addView(roundBadge())
                    if (c.solo.isNotEmpty()) addView(soloBadge(c.solo, small = true))
                    if (c.corp) addView(corpBadge())
                    if (c.homeCall) addView(homeBadge())
                    if (c.partner) addView(partnerBadge())
                    if (c.tcall) addView(tcallBadge())
                    if (homeBound(c)) addView(homeDirBadge())
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                val fareWon = CallParser.won(c.fare)
                if (c.recommended) addView(recBadge())
                if (c.pay.isNotEmpty()) addView(payBadge(c.pay))
                if (c.fare.isNotEmpty()) addView(text(if (fareWon > 0) "${won(fareWon)}원" else c.fare, 20f, blue, bold = true).apply { maxLines = 1 })
            })
            // 카카오 추가 포인트: 금액 밑에 작게
            if (c.bonus.isNotEmpty()) addView(bonusText(c.bonus), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.END })
            // 시간당 얼마: 탁송 (요금 − 수수료 − 톨비), 대리 (요금 − 수수료) ÷ 운행 시간 (2시간 넘으면 휴게 15분 포함)
            // 운행 시간은 콜카드 값 → 지도 글씨("약 264분 운행") → 길찾기 순. 톨별·톨비별도면 톨비 안 뺌
            run {
                val fareWon = CallParser.won(c.fare)
                if (fareWon > 0) {
                    val fee = CallParser.won(c.deposit).takeIf { it > 0 } ?: Store.autoCommission(this@MainActivity, Store.programName(c.source), fareWon)
                    val txt = c.originRaw + c.destRaw + c.notes
                    val knownMin = c.driveMin.takeIf { it > 0 }
                        ?: Regex("""약\s*(\d+)\s*분\s*운행""").find(c.dInfoAtCall)?.groupValues?.get(1)?.toIntOrNull()
                    val needToll = c.isTakson && !Route.tollSeparate(txt)
                    fun line(min: Int, toll: Int) = "⏱ 시간당 약 ${won(Route.hourly(fareWon, toll, min * 60, txt, fee))}원"
                    val tv = text(if (knownMin != null && !needToll) line(knownMin, 0) else "⏱ 시간당 계산 중…", 15f, 0xFF7FD4A0.toInt(), bold = true).apply {
                        gravity = Gravity.END; setPadding(0, dp(2), 0, 0)
                    }
                    addView(tv)
                    if (knownMin == null || needToll) {
                        val cc = c
                        Thread {
                            val r = runCatching {
                                val o = Geo.resolve(this@MainActivity, cc.originQueries, allowArea = true, near = cc.atCall())
                                val d = Geo.resolve(this@MainActivity, cc.destQueries, allowArea = true, near = cc.atCall())
                                if (o == null || d == null) null
                                else Route.driveVia(this@MainActivity, o, Route.resolveVias(this@MainActivity, cc.via, cc.atCall()), d, CallParser.reservedAt(cc.notes, cc.capturedAt), cc.roundTrip)
                            }.getOrNull()
                            val min = knownMin ?: r?.let { (it.sec + 59) / 60 }
                            val toll = if (needToll && r != null && !r.estimated) r.toll else null
                            val out = when {
                                min == null || min <= 0 -> "⏱ 시간당: 운행 시간을 몰라 계산 못 했어요"
                                !needToll -> line(min, 0)
                                toll == null -> line(min, 0) + " (톨비 모름·안 뺌)"
                                else -> line(min, toll) + if (toll > 0) " (톨비 ${won(toll)}원 뺌)" else ""
                            }
                            runOnUiThread { tv.text = out }
                        }.start()
                    }
                }
            }

            // 예약 콜이면 날짜·시간·메모
            c.notes.lines().firstOrNull { it.startsWith("[예약]") }?.let { r ->
                addView(text("🗓 예약 " + r.removePrefix("[예약]").trim(), 13f, 0xFFF5A623.toInt(), bold = true).apply { setPadding(0, dp(6), 0, 0) })
            }
            // 경유지 (카카오 "서정동, 가수동 경유") — 지도에도 주황 핀
            if (c.via.isNotBlank()) addView(text(dot(0xFFF5A623.toInt(), "●  경유: ${c.via}"), 14f, white, bold = true).apply { setPadding(0, dp(6), 0, 0) })
            // 도착지 → 집 (설정에 집 주소가 있을 때, 찾는 대로 채움)
            if (homeAddress.isNotBlank() && Store.homeDirActive(this@MainActivity, c.capturedAt)) {
                val homeLine = text("", 13f, 0xFF7FD4A0.toInt(), bold = true).apply { setPadding(0, dp(4), 0, 0); visibility = View.GONE }
                addView(homeLine)
                val cc = c
                Thread {
                    val home = Store.homePt(this@MainActivity)
                    val d = home?.let { runCatching { Geo.resolve(this@MainActivity, cc.destQueries, allowArea = true, near = cc.atCall()) }.getOrNull() }
                    if (home != null && d != null) {
                        val near = Route.straightKm(d, home) <= Route.HOME_NEAR_KM
                        val s = "🏠 도착지 → 집: " + Route.homeLabel(d, home) + if (near) "  (집방향)" else ""
                        runOnUiThread { if (homeLine.isAttachedToWindow || !isFinishing) { homeLine.text = s; homeLine.visibility = View.VISIBLE } }
                    }
                }.start()
            }
            // 지도: 출발(파란 핀) / 도착(빨간 핀)
            addView(mapView(c))

            // 맨 아래: 왼쪽 출발지 / 오른쪽 도착지 — 줄마다 나란히 (이름표 / 주소 / 버튼), 빈 칸 없이 촘촘하게
            fun pair(left: View, right: View, top: Int) = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(top), 0, 0)
                addView(left, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
                addView(right, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            }
            // 주소를 누르면 복사 (내비·문자에 붙여넣기)
            fun addrText(a: String) = text(a.split(" ").joinToString(" ") { w -> w.toList().joinToString("\u2060") }, 15f, white, bold = true).apply {
                maxLines = 3
                setOnClickListener {
                    (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("주소", a))
                    toast("복사했어요: $a")
                }
            }
            addView(pair(text(dot(blue, "●  출발지  (누르면 복사)"), 12f, blue, bold = true), text(dot(red, "●  도착지  (누르면 복사)"), 12f, red, bold = true), 8))
            // 주소 + [⌖][카카오][네이버]: 칸이 넓으면(폴드 펼친 화면) 버튼을 주소 바로 옆에, 좁으면 주소 아래에
            val cc = c
            addView(AddrNavBlock(this@MainActivity,
                addrText(cc.originDisplay.ifEmpty { cc.originRaw }.ifEmpty { "(없음)" }), addrText(cc.destDisplay.ifEmpty { cc.destRaw }.ifEmpty { "(없음)" }),
                // 설정에서 고른 길안내 앱 (출발지·도착지 따로, 2개까지)
                navGroup(blue, *originApps.map { a ->
                    navBtn(a.pkg, originIcon(cc), a.short, appColor(a), appTextColor(a)) { toOrigin(a, cc) } }.toTypedArray()) { callWeb?.evaluateJavascript("focusPoint('o')", null) },
                navGroup(red, *navApps.map { a ->
                    navBtn(a.pkg, "🚗", a.short, appColor(a), appTextColor(a)) { fullRoute(a, cc) } }.toTypedArray()) { callWeb?.evaluateJavascript("focusPoint('d')", null) },
            ), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            // 🚲 공유 자전거 앱 바로 열기 (출발지까지 이동용)
            addView(bikeRow().also { foldEnd = it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            // 📞 콜에 적힌 전화번호 (전화 칸·메모·적요) — 누르면 전화 걸기 화면 (기사님 요청)
            cc.phones.distinctBy { it.second.filter { ch -> ch.isDigit() } }.take(3).forEach { (label, num) ->
                addView(button("📞 $label  $num", 0xFF1F3354.toInt(), white) {
                    runCatching { startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + num.filter { ch -> ch.isDigit() }))) }
                        .onFailure { toast("전화 앱을 열 수 없어요") }
                }.apply { gravity = Gravity.CENTER_VERTICAL or Gravity.START; setPadding(dp(16), 0, dp(16), 0); textSize = 16f },
                    LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
            }
            // 📝 메모·적요 원문 (콜카드에 적힌 그대로)
            CallParser.memoText(cc.notes).takeIf { it.isNotEmpty() }?.let { memo ->
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; background = rounded(innerBg, 10); setPadding(dp(14), dp(10), dp(14), dp(10))
                    addView(text("📝 메모·적요 (누르면 복사)", 12f, grey, bold = true))
                    addView(text(memo, 15f, white).apply { setPadding(0, dp(4), 0, 0); setTextIsSelectable(false) })
                    setOnClickListener {
                        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("memo", memo))
                        toast("메모를 복사했어요")
                    }
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            }
            // 콜카드에 적힌 그대로 (대리/탁송·주소가 이상할 때 확인용) — 다듬은 주소와 다를 때만
            val rawO = cc.originRaw.replace('\n', ' ').trim(); val rawD = cc.destRaw.replace('\n', ' ').trim()
            if (rawO != cc.originDisplay || rawD != cc.destDisplay)
                addView(text("원문: $rawO → $rawD", 11f, grey).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(6), 0, 0) })
        })
    }

    /** [🚲][카카오T][일레클][지쿠][스윙] — 깔린 앱은 아이콘, 안 깔린 앱은 이름 (누르면 플레이스토어) */
    private fun bikeRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = rounded(innerBg, 10)
        addView(TextView(this@MainActivity).apply { text = "🚲"; textSize = 22f; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(0, dp(48), 0.8f))
        BikeApps.all.forEach { b ->
            val pkg = BikeApps.pkg(this@MainActivity, b)
            val icon = pkg?.let { p -> iconCache.getOrPut(p) { runCatching { packageManager.getApplicationIcon(p) }.getOrNull() } }
            val v: View = if (icon != null) android.widget.LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                addView(android.widget.ImageView(this@MainActivity).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(30), dp(30)))
                addView(text(b.name, 10f, white).apply { gravity = Gravity.CENTER })
            } else text(b.name, 13f, grey, bold = true).apply { gravity = Gravity.CENTER }
            v.contentDescription = "${b.name} 자전거 앱 열기"
            v.setOnClickListener { if (!BikeApps.open(this@MainActivity, b)) toast("${b.name} 앱을 열 수 없어요") }
            // 길게 누르면 휴대폰에 깔린 앱 중에서 직접 고르기 (자동으로 못 찾을 때)
            v.setOnLongClickListener { pickBikeApp(b); true }
            addView(v, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
    }

    private fun pickBikeApp(b: BikeApps.Bike) {
        val apps = BikeApps.launchable(this)
        if (apps.isEmpty()) { toast("앱 목록을 못 읽었어요"); return }
        android.app.AlertDialog.Builder(this)
            .setTitle("${b.name} 버튼으로 열 앱 고르기")
            .setItems(apps.map { it.first }.toTypedArray()) { _, i ->
                BikeApps.choose(this, b, apps[i].second); toast("${b.name} 버튼 → ${apps[i].first}"); render()
            }
            .setNegativeButton("취소", null).show()
    }

    /** 지도앱 버튼을 얇게 (콜 상세에서 지도를 크게 보이도록) */
    private fun slim(b: Button) = b.apply { minHeight = dp(42); minimumHeight = dp(42); setPadding(0, 0, 0, 0); textSize = 14f }


    /**
     * 지도 핀 옆 글씨 (카카오 콜카드처럼): 출발 "도보 714m(약12분)" 또는 "🚌 약 35분", 도착 "약 23분 운행".
     * 콜카드에 적힌 값이 있으면 그대로, 없으면 내 위치·주소로 계산. 백그라운드에서 호출.
     */
    /** 인터넷 없이 바로 쓸 수 있는 시간 표시 (콜카드에 적힌 값) */
    private fun pinInfoQuick(c: CallInfo): Pair<String, String> =
        (if (c.walkMin in 1..Route.WALK_LIMIT_MIN) "도보 ${dist((c.walkKm * 1000).toInt())}(약${c.walkMin}분)" else "") to
            (if (c.driveMin > 0) "약 ${c.driveMin}분 운행" else "")

    private fun pinInfo(c: CallInfo, o: Geo.Pt?, d: Geo.Pt?, here: Geo.Pt?): Pair<String, String> {
        val oInfo = if (o != null) originInfo(c, o, here) else ""
        val dInfo = when {
            c.driveMin > 0 -> "약 ${c.driveMin}분 운행"
            c.dInfoAtCall.isNotEmpty() -> c.dInfoAtCall
            o != null && d != null -> Route.destLabel(this, o, d, Route.resolveVias(this, c.via), CallParser.reservedAt(c.notes, c.capturedAt), c.roundTrip)
            else -> ""
        }
        return oInfo to dInfo
    }

    private fun dist(m: Int) = if (m < 1000) "${(m + 5) / 10 * 10}m" else String.format(Locale.KOREA, "%.1fkm", m / 1000.0)

    /**
     * 출발지까지: 걸어서 20분 이하면 "도보 714m(약12분)", 넘으면 차로 "🚗 약 N분 · 5.2km".
     * 내 위치를 알면 내 위치 기준, 모르면 콜카드에 적힌 도보 거리로. 백그라운드에서 호출 (길찾기 인터넷 사용).
     */
    /** 콜을 받았을 때 기준: 콜카드에 적힌 도보 시간(20분 이하) → 대기위치에서 계산 → 콜카드 도보 거리로 어림 */
    private fun originAtCall(c: CallInfo, o: Geo.Pt): String = when {
        c.walkMin in 1..Route.WALK_LIMIT_MIN -> originInfo(c, o, null)
        // (예전 버전이 '🚗 차'로 저장해 둔 것은 쓰지 않고 대기위치로 다시 계산)
        // (핀이 틀렸을 때 저장된 "약 235분 · 73.1km"가 핀을 바로잡은 뒤에도 남지 않게, 거리가 많이 다르면 다시 계산)
        c.oInfoAtCall.isNotEmpty() && !c.oInfoAtCall.startsWith("🚗") && Route.sameDistance(c.oInfoAtCall, if (c.recvLat != 0.0) Route.straightKm(Geo.Pt(c.recvLat, c.recvLng, "", ""), o) else null) -> c.oInfoAtCall
        c.recvLat != 0.0 -> originInfo(c, o, Geo.Pt(c.recvLat, c.recvLng, "", ""))
        else -> originInfo(c, o, null)
    }

    private fun originInfo(c: CallInfo, o: Geo.Pt, here: Geo.Pt?): String {
        if (here == null) {
            if (c.walkMin in 1..Route.WALK_LIMIT_MIN) return "도보 ${dist((c.walkKm * 1000).toInt())}(약${c.walkMin}분)"
            if (c.walkMin > Route.WALK_LIMIT_MIN) return Route.transitLabel(c.walkKm / 1.25)
            return ""
        }
        val km = Route.straightKm(here, o)
        val walk = Route.walkSec(km)
        return if (walk <= Route.WALK_LIMIT_MIN * 60) "도보 ${dist((km * 1250).toInt())}(약${(walk + 59) / 60}분)"
        else Route.transitLabel(km)   // 걸어서 20분 넘으면 대중교통 (기사님은 차가 없음)
    }

    /** 주소 + 오른쪽 ⊙ 버튼 (누르면 지도에서 그 위치로 확대) */
    private fun addrRow(addr: String, color: Int, vararg extra: View, onFocus: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, 0)
        // 주소는 되도록 한 줄 — 길면 글씨를 18 → 12까지 줄이고, 그래도 길면 두 줄로 (뒷부분이 잘려 안 보이는 일 없게)
        // 두 줄이 될 때 "매송고\n색로"처럼 낱말 중간에서 끊기지 않게 글자 사이에 '줄 안 바꿈'(U+2060)
        val keepWords = addr.split(" ").joinToString(" ") { w -> w.toList().joinToString("\u2060") }
        addView(FitAddrText(this@MainActivity, addr, keepWords).apply {
            setTextColor(white); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        // 오른쪽: [⌖][카카오][네이버] 붙여서 한 덩어리
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(innerBg, 12)
            addView(TextView(this@MainActivity).apply {
                text = "⌖"; textSize = 24f; setTextColor(color); gravity = Gravity.CENTER
                setOnClickListener { onFocus() }
                contentDescription = "지도에서 보기"
            }, LinearLayout.LayoutParams(dp(42), dp(46)))
            extra.forEach { addView(it, LinearLayout.LayoutParams(dp(44), dp(46))) }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) })
    }


    /** [⌖][카카오][네이버] 작은 버튼 묶음 — 넓은 화면에서도 벌어지지 않게 칸 크기 고정, 왼쪽 정렬 */
    private fun navGroup(color: Int, vararg btns: View, onFocus: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START or Gravity.CENTER_VERTICAL
        // 칸이 좁은 폰(320dp)에선 칸 너비에 맞춰 줄고, 넓은 화면(폴드 펼침)에선 190dp 를 넘지 않게
        addView(MaxWidthRow(this@MainActivity, dp(190)).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(innerBg, 10)
            addView(TextView(this@MainActivity).apply {
                text = "⌖"; textSize = 26f; setTextColor(color); gravity = Gravity.CENTER
                setOnClickListener { onFocus() }; contentDescription = "지도에서 보기"
            }, LinearLayout.LayoutParams(0, dp(52), 0.9f))
            btns.forEach { addView(it, LinearLayout.LayoutParams(0, dp(52), 1f)) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }


    /** 한 칸: "● 출발지" / 주소(최대 3줄, 낱말 단위) / [⌖][카카오][네이버] */
    private fun addrCol(label: String, addr: String, color: Int, vararg extra: View, onFocus: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(dot(color, "●  $label"), 13f, color, bold = true))
        val keepWords = addr.split(" ").joinToString(" ") { w -> w.toList().joinToString("\u2060") }
        // 두 칸의 버튼 줄이 나란히 오도록 주소는 늘 2줄 높이 (길면 3줄)
        addView(text(keepWords, 15f, white, bold = true).apply { minLines = 2; maxLines = 3; setPadding(0, dp(4), 0, dp(6)) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(innerBg, 12)
            addView(TextView(this@MainActivity).apply {
                text = "⌖"; textSize = 18f; setTextColor(color); gravity = Gravity.CENTER
                setOnClickListener { onFocus() }
                contentDescription = "지도에서 보기"
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
            extra.forEach { addView(it, LinearLayout.LayoutParams(0, dp(34), 1f)) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /**
     * 주소 옆 작은 지도앱 버튼 — 휴대폰에 깔린 카카오맵/네이버지도 앱 아이콘 + 오른쪽 아래 작은 🚌/🚗.
     * 앱 아이콘을 못 가져오면 예전처럼 색 버튼 (🚌 + 앱 이름)
     */
    private fun navBtn(pkg: String, mode: String, name: String, color: Int, textColor: Int, onClick: () -> Unit): View {
        val icon = iconCache.getOrPut(pkg) { runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull() }
        if (icon == null) return TextView(this).apply {
            text = "$mode$name"
            textSize = 13f; setTextColor(textColor); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER; background = rounded(color, 10)
            setOnClickListener { onClick() }
        }
        return android.widget.FrameLayout(this).apply {
            setOnClickListener { onClick() }
            contentDescription = "$name $mode"
            addView(android.widget.ImageView(this@MainActivity).apply { setImageDrawable(icon) },
                android.widget.FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
            addView(TextView(this@MainActivity).apply { text = mode; textSize = 11f; if (mode == "🚶" || mode == "🚌") originModeLabels += this },
                android.widget.FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.BOTTOM))
        }
    }

    /** 앱 안의 작은 지도 (Leaflet + 무료 지도). 출발·도착 위치를 찾으면 핀을 찍는다 */
    @android.annotation.SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun mapView(c: CallInfo): View {
        val web = android.webkit.WebView(this)
        callWeb = web
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.setBackgroundColor(0xFF1E1E21.toInt())
        // 지도를 움직일 때 바깥 화면이 같이 스크롤되지 않게
        web.setOnTouchListener { v, e ->
            if (e.action == android.view.MotionEvent.ACTION_DOWN) v.parent.requestDisallowInterceptTouchEvent(true)
            if (e.action == android.view.MotionEvent.ACTION_UP || e.action == android.view.MotionEvent.ACTION_CANCEL) v.parent.requestDisallowInterceptTouchEvent(false)
            false
        }
        var loaded = false
        var pending: String? = null
        // 지도 서버(OpenStreetMap)가 요구하는 출처(Referer)를 주려고, 앱 안 파일을 https 주소로 연다
        val host = "appassets.androidplatform.net"
        web.settings.userAgentString = web.settings.userAgentString + " DaeriNavi/" + versionName()
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldInterceptRequest(view: android.webkit.WebView, req: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                if (req.url.host != host) return null
                val path = req.url.path.orEmpty().removePrefix("/assets/")
                val mime = when {
                    path.endsWith(".html") -> "text/html"
                    path.endsWith(".js") -> "application/javascript"
                    path.endsWith(".css") -> "text/css"
                    path.endsWith(".png") -> "image/png"
                    else -> "application/octet-stream"
                }
                return runCatching { android.webkit.WebResourceResponse(mime, "utf-8", assets.open(path)) }.getOrNull()
            }
            override fun onPageFinished(view: android.webkit.WebView, url: String) {
                loaded = true
                pending?.let { view.evaluateJavascript(it, null) }
            }
        }
        // 카카오 JavaScript 키가 있으면 카카오 지도 (도메인 https://appassets.androidplatform.net 등록 필요)
        // 휴대폰이 다크 모드면 어두운 지도, 아니면 밝은 지도
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        web.loadUrl("https://$host/assets/map.html?dark=" + (if (dark) "1" else "0") + kakaoJsKey.takeIf { it.isNotBlank() }?.let { "&kakao=" + Uri.encode(it) }.orEmpty())
        Thread {
            // 출발·도착을 동시에 찾는다 (전에 찾은 주소는 저장된 위치로 바로)
            // (콜카드의 "약 6분 운행"과 핀 거리가 안 맞으면 틀린 쪽을 다시 찾는다)
            val t0 = System.currentTimeMillis()
            // 가게를 못 찾으면 그 동네 위치(대략)라도 핀을 찍는다 (기사님: 수원평동 스마트진단 — 카카오 검색에 없어 도착 핀이 안 나옴)
            val (o, d) = Geo.resolvePair(this, c.originQueries, c.destQueries, c.atCall(), c.directMin)
            fun js(p: Geo.Pt?) = if (p == null) "null,null" else "${p.lat},${p.lng}"
            // 못 찾았으면 이유(카카오 키 오류 등)를 지도에 글자로
            val why = if (o == null || d == null) Geo.errorSince(t0).replace("\\", "").replace("'", "") else ""
            fun q(t: String) = "'" + t.replace("\\", "").replace("'", "").replace("\n", " ") + "'"
            // 핀부터 바로 찍고, 걸리는 시간(길찾기)은 계산되는 대로 붙인다
            val quick = pinInfoQuick(c)
            // 경유지: "서정동, 가수동" → 한 곳씩 찾아서 주황 핀 (동네 이름만 있으면 대략 위치)
            val vias = c.via.split(Regex("""\s*[,→>]\s*""")).map { it.trim() }.filter { it.length >= 2 }.take(3).mapNotNull { v ->
                runCatching { Geo.resolve(this, CallParser.candidates(v).ifEmpty { listOf(v) }, allowArea = true, near = c.atCall()) }.getOrNull()?.let { p -> "addVia(${p.lat},${p.lng},${q(v)});" }
            }
            fun approx(p: Geo.Pt?) = if (p?.label?.endsWith("(대략)") == true) " (대략)" else ""
            val call = "setPoints(${js(o)},${js(d)},'$why',${q(c.originDisplay.ifEmpty { c.originRaw } + approx(o))},${q(c.destDisplay.ifEmpty { c.destRaw } + approx(d))},${q(quick.first)},${q(quick.second)});" + vias.joinToString("")
            runOnUiThread {
                if (isFinishing || callWeb !== web) return@runOnUiThread
                if (loaded) web.evaluateJavascript(call, null) else pending = (pending ?: "") + call
                // 핀을 보낸 다음에 시간 계산 (순서가 뒤바뀌지 않게)
                // 출발지 시간은 여러 번 계산될 수 있다(처음 + 내 위치가 바뀔 때마다).
                // 늦게 끝난 '예전 위치' 계산이 '지금 위치' 결과를 덮어쓰지 않게 번호를 매겨 가장 나중에 시작한 것만 쓴다
                val seq = java.util.concurrent.atomic.AtomicInteger(0)
                fun applyOrigin(n: Int, here: Geo.Pt?, info: String?) {
                    if (callWeb !== web || n != seq.get()) return
                    if (info != null) { if (loaded) web.evaluateJavascript("updateInfo('o',${q(info)});", null) else pending = (pending ?: "") + "updateInfo('o',${q(info)});" }
                    if (here != null && o != null) {
                        val walk = Route.walkSec(Route.straightKm(here, o)) <= Route.WALK_LIMIT_MIN * 60
                        originModeLabels.forEach { it.text = if (walk) "🚶" else "🚌" }
                    }
                }
                val first = seq.incrementAndGet()
                // 출발 핀 옆 시간 = 콜을 받았을 때(대기위치) 기준 — 콜카드에 적힌 도보 시간, 없으면 대기위치에서 계산.
                // 둘 다 모를 때만 지금 위치로 (지금 위치는 지도의 파란 점과 길안내 버튼에만 씀)
                val atCall = o != null && (c.walkMin > 0 || c.recvLat != 0.0 || c.oInfoAtCall.isNotEmpty())
                Thread {
                    val here0 = if (atCall) null else hereNow()
                    val (live, dInfo) = pinInfo(c, o, d, here0)
                    val oInfo = if (atCall && o != null) originAtCall(c, o) else live
                    runOnUiThread {
                        if (callWeb !== web) return@runOnUiThread
                        applyOrigin(first, here0, oInfo)
                        val u = "updateInfo('d',${q(dInfo)});"
                        if (loaded) web.evaluateJavascript(u, null) else pending = (pending ?: "") + u
                    }
                }.start()
                // 실시간 내 위치: 지도에 파란 점 + 출발지까지 시간 다시 계산 (100m 넘게 움직였거나 1분 지나면)
                stopWatch?.invoke()
                var lastCalc: Geo.Pt? = null; var lastAt = 0L
                stopWatch = Loc.watch(this) { here ->
                    if (callWeb !== web) return@watch
                    liveHere = here
                    val me = "setMe(${here.lat},${here.lng});"
                    if (loaded) web.evaluateJavascript(me, null) else pending = (pending ?: "") + me
                    val moved = lastCalc?.let { Route.straightKm(it, here) * 1000 } ?: Double.MAX_VALUE
                    // 콜 받을 때 기준 시간이면 글씨는 그대로 두고 🚶/🚌 표시만 지금 위치로
                    if (atCall) { applyOrigin(seq.get(), here, null); return@watch }
                    if (o != null && (moved > 100 || System.currentTimeMillis() - lastAt > 60_000)) {
                        lastCalc = here; lastAt = System.currentTimeMillis()
                        val n = seq.incrementAndGet()
                        Thread {
                            val info = originInfo(c, o, here)
                            runOnUiThread { applyOrigin(n, here, info) }
                        }.start()
                    }
                }
            }
        }.start()
        return android.widget.FrameLayout(this).apply {
            background = rounded(innerBg, 14)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(360)).apply { topMargin = dp(8) }
            // 화면이 배치되면 남는 높이만큼 지도를 키워서 자전거 줄까지 한 화면에 (최소 220)
            // 그 아래(전화번호·메모·원문)는 밑으로 내리면 보임 (기사님 요청)
            val box = this
            post {
                val end = foldEnd
                // 자전거 줄 아래 끝의 위치 (화면 맨 위에서부터) = 부모들을 따라 올라가며 top 을 더함
                var endBottom = root.height
                if (end != null) {
                    var y = end.height; var v: View? = end
                    while (v != null && v !== root) { y += v.top; v = v.parent as? View }
                    if (v === root) endBottom = y + dp(28)   // 카드 아래 여백
                }
                val extra = scroll.height - minOf(endBottom, root.height)
                if (scroll.height > 0) {
                    val h = (box.height + extra - dp(4)).coerceAtLeast(dp(220))
                    if (kotlin.math.abs(h - box.height) > dp(4)) box.layoutParams = (box.layoutParams as LinearLayout.LayoutParams).apply { height = h }
                }
            }
            addView(web, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    private fun locLabel(p: Geo.Pt?) =
        p?.let { "📍 지도 위치: ${it.label}" } ?: "📍 정확한 위치를 못 찾음 → 누르면 지도앱 검색창에 주소가 들어간 채로 열려요"

    // ---------------- 받은 콜 목록 ----------------
    private fun renderCalls() {
        val hist = Store.history(this)
        setTop("받은 콜 목록" + if (hist.isNotEmpty()) " (${hist.size})" else "", true, "목록삭제") {
            confirm("받은 콜 목록 ${hist.size}개를 모두 지울까요?\n(운행일지는 지워지지 않아요)") { Store.clearHistory(this); render() }
        }
        if (hist.isEmpty()) {
            root.addView(card().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(mascot(110).apply { (layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(10); gravity = Gravity.CENTER_HORIZONTAL } })
                addView(text("아직 받은 콜이 없어요.", 15f, grey).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(10)) })
            })
            return
        }
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.KOREA)
        hist.take(callsShown).forEach { h ->
            root.addView(card().apply {
                setOnClickListener { openCall(h) }
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(appIcon(h))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                        // 앱 이름은 빼고(아이콘으로 앎) 표시만: [대리/탁송][프로단독][수락 전] / 받은 시각
                        addView(FitRow(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            addView(kindBadge(h.isTakson, small = true).apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = 0 })
                            if (h.honey) addView(honeyBadge())
                            if (h.solo.isNotEmpty()) addView(soloBadge(h.solo, small = true))
                            if (h.corp) addView(corpBadge())
                            if (h.homeCall) addView(homeBadge())
                            if (h.partner) addView(partnerBadge())
                            if (h.tcall) addView(tcallBadge())
                            if (homeBound(h)) addView(homeDirBadge())
                            if (!h.accepted) addView(badge("수락 전", innerBg, grey).apply {
                                textSize = 11f; maxLines = 1
                                setPadding(dp(7), dp(2), dp(7), dp(2))
                                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
                            })
                        })
                        addView(text(fmt.format(Date(h.capturedAt)), 14f, grey).apply { maxLines = 1; setPadding(0, dp(6), 0, 0) })
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    if (h.fare.isNotEmpty()) addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        // 추천가·결제 표시는 '요금' 글자 줄에 (금액 줄이 넓어져 왼쪽 표시·금액이 잘리지 않게)
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL or Gravity.END
                            if (h.recommended) addView(recBadge())
                            if (h.pay.isNotEmpty()) addView(payBadge(h.pay))
                            addView(text("요금", 12f, grey).apply { gravity = Gravity.END })
                        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.END })
                        addView(text(CallParser.won(h.fare).takeIf { it > 0 }?.let { won(it) } ?: h.fare, 22f, blue, bold = true).apply {
                            maxLines = 1; gravity = Gravity.END; setPadding(0, dp(2), 0, 0)
                        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.END })
                        if (h.bonus.isNotEmpty()) addView(bonusText(h.bonus), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.END })
                    })
                })
                addView(space(10))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(6), dp(10), dp(6))
                    background = rounded(innerBg, 12)
                    addView(addressBox(h, oneLine = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(android.widget.ImageView(this@MainActivity).apply {
                        setImageResource(R.drawable.ic_map)
                        scaleType = android.widget.ImageView.ScaleType.CENTER
                        background = rounded(cardBg, 14, line)
                        setOnClickListener { openCall(h) }
                    }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { leftMargin = dp(8) })
                })
            })
        }
        // 한꺼번에 다 그리면 버벅이므로 50개씩 더 보기
        if (hist.size > callsShown) {
            root.addView(button("더 보기 (${hist.size - callsShown}개 남음)", innerBg) { callsShown += 50; render() })
        }
    }

    /** 운행일지 기록의 지도 보기용 콜 (받은 콜 목록·지금 콜에는 넣지 않고 화면에만 씀) */
    private var viewCall: CallInfo? = null

    /** 운행일지 기록 → 출발지 도착지 정보 화면(지도). 받은 콜 기록이 남아 있으면 그걸로, 없으면(직접 입력 등) 적힌 주소로 */
    private fun openTripMap(t: Store.Trip) {
        if (t.origin.isBlank() && t.dest.isBlank()) { toast("주소가 없는 기록이에요"); return }
        fun q(a: String) = if (a.isBlank()) emptyList() else CallParser.candidates(a).ifEmpty { listOf(a) }
        viewCall = Store.history(this).firstOrNull { t.callKey.isNotEmpty() && it.key == t.callKey }
            ?: CallInfo(t.program, t.origin, t.dest, q(t.origin), q(t.dest), if (t.fare > 0) won(t.fare) else "", accepted = true, capturedAt = t.time, pkg = t.pkg,
                notes = if (t.isTakson) "[탁송]" else "", via = t.via, recvArea = t.recvArea, recvLat = t.recvLat, recvLng = t.recvLng, corp = t.corp)
        go(Screen.CALL)
    }

    private fun openCall(h: CallInfo) {
        Store.setCurrent(this, h)
        pinnedCall = h
        // 목록에서 지난 콜을 열어 보기만 한 것 → 말풍선은 띄우지 않는다 (대리 앱으로 돌아가면 그 콜 말풍선이 떠서 헷갈림)
        go(Screen.CALL)
    }

    private val iconCache = HashMap<String, android.graphics.drawable.Drawable?>()

    /** 대리 / 탁송 구분 표시 (탁송 = 주황) */
    private fun kindBadge(takson: Boolean, small: Boolean = false) = TextView(this).apply {
        text = if (takson) "탁송" else "대리"; textSize = if (small) 11f else 12f; setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (takson) 0xFF1A1A1A.toInt() else 0xFFBFD4FF.toInt())
        setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(if (takson) 0xFFF5A623.toInt() else 0xFF1F3354.toInt(), 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 카카오 단독배정 표시 (보라): "프로단독" / "단독" */
    private fun soloBadge(solo: String, small: Boolean = false) = TextView(this).apply {
        text = if (solo.startsWith("프로")) "프단" else "단독"; textSize = if (small) 11f else 12f; setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setTextColor(white); setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(0xFF7B4DDB.toInt(), 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 카카오 귀가지원콜 표시 (청록) */
    private fun homeBadge() = TextView(this).apply {
        text = "귀가콜"; textSize = 11f; setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setTextColor(white); setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(0xFF3A88A1.toInt(), 6)   // 카카오 '귀가지원 콜' 화면 윗줄 색 (기사님)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 카카오 '법인' 콜 표시 (회색 — 카카오 운행 상세 정보의 '법인' 칸처럼) */
    private fun corpBadge(small: Boolean = true) = TextView(this).apply {
        text = "법인"; textSize = if (small) 11f else 12f; setTextColor(0xFFD0D0D0.toInt()); setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(0xFF4A4A4F.toInt(), 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 카카오 '제휴' 콜 표시 (초록) */
    private fun partnerBadge() = TextView(this).apply {
        text = "제휴"; textSize = 11f; setTextColor(white); setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(0xFF2E8B57.toInt(), 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 도착지가 집에서 5km 안인 콜 (저장된 위치만 써서 바로 판단) */
    private fun homeBound(c: CallInfo): Boolean {
        if (!Store.homeDirActive(this, c.capturedAt)) return false
        val home = Store.homePtCached(this) ?: return false
        val d = Geo.cachedOnly(this, c.destQueries) ?: return false
        return Route.straightKm(d, home) <= Route.HOME_NEAR_KM
    }

    private fun homeDirBadge() = TextView(this).apply {
        text = "🏠"; textSize = 11f; contentDescription = "집방향"; setTextColor(white); setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(0xFF2D6A4F.toInt(), 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 꿀콜 (탁송 시간당 기준 이상 = 빨간 말풍선) */
    /** 왕복 콜 표시 (하늘색): 그 금액에 갔다가 돌아오는 콜 */
    private fun roundBadge() = TextView(this).apply {
        text = "왕복"; textSize = 11f; setTextColor(black); setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(0xFF5AC8FA.toInt(), 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    private fun honeyBadge() = TextView(this).apply {
        text = "꿀"; textSize = 11f; setTextColor(white); setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setPadding(dp(8), dp(2), dp(8), dp(2)); background = rounded(red, 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 마스코트 그림 (콜단지 캐릭터) */
    private fun mascot(sizeDp: Int) = android.widget.ImageView(this).apply {
        setImageResource(R.drawable.mascot); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** 카카오 'T 전화' 콜 표시 (하늘색) */
    private fun tcallBadge() = TextView(this).apply {
        text = "T전화"; textSize = 11f; setTextColor(white); setTypeface(typeface, Typeface.BOLD); maxLines = 1
        setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(0xFF1E88E5.toInt(), 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
    }

    /** 금액 옆 빨간 '추천가' 표시 */
    /** 결제 방식 표시 (현금·카드·복합·후불·선불) — 요금 앞 */
    private fun payBadge(pay: String) = TextView(this).apply {
        text = pay; textSize = 12f; setTypeface(typeface, Typeface.BOLD); maxLines = 1
        val c = when (pay) { "현금" -> 0xFF2E9D5B; "카드" -> 0xFF3B6FD8; "복합" -> 0xFF8A5CD6; "후불" -> 0xFFD9822B; else -> 0xFF6B7280 }.toInt()
        setTextColor(white); setPadding(dp(7), dp(2), dp(7), dp(2)); background = rounded(c, 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(6) }
    }

    /** 금액 밑 작은 추가 포인트 "+2,000P" (카카오) */
    private fun bonusText(b: String) = text(b, 12f, 0xFFF2B33D.toInt(), bold = true).apply { maxLines = 1; gravity = Gravity.END }

    private fun recBadge() = TextView(this).apply {
        text = "추천가"; textSize = 11f; setTextColor(white); setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(6), dp(2), dp(6), dp(2)); background = rounded(red, 6)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(6) }
    }

    /** 설치된 대리 앱의 진짜 아이콘 (없으면 글자 아이콘) */
    /** 직접 입력한 일지처럼 앱 정보가 없는 기록: 같은 프로그램 이름으로 읽힌 다른 기록·콜에서 그 앱을 찾아 아이콘을 쓴다 */
    private val programPkg = HashMap<String, String>()
    private fun pkgForProgram(source: String): String {
        val name = Store.programName(source)
        if (name.isBlank()) return ""
        return programPkg.getOrPut(name) {
            Store.trips(this).lastOrNull { it.pkg.isNotEmpty() && Store.programName(it.program) == name }?.pkg
                ?: Store.history(this).firstOrNull { it.pkg.isNotEmpty() && Store.programName(it.source) == name }?.pkg
                // 그 앱으로 읽힌 콜이 아직 없으면: 휴대폰에 설치된 앱 중에서 이름으로 찾는다
                ?: installedPkgFor(name)
                ?: ""
        }.also { if (it.isEmpty()) programPkg.remove(name) }
    }

    private fun installedPkgFor(name: String): String? = runCatching {
        val keys = when (name) {
            "카카오대리" -> listOf("kakao.driver", "kakaomobility.driver")
            "로지" -> listOf("logi")
            "콜마너" -> listOf("callmaner")
            "I-Driver" -> listOf("idrive", "i-drive", "idriver")
            "T맵대리" -> listOf("tmap.driver", "tmapdriver", "tmap.daeri")
            else -> return null
        }
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }
        apps.firstOrNull { p -> keys.any { it in p.lowercase() } }
    }.getOrNull()

    private fun appIcon(h: CallInfo, size: Int = 56): View {
        val pkg = h.pkg.ifEmpty { pkgForProgram(h.source) }
        val icon = if (pkg.isEmpty()) null else iconCache.getOrPut(pkg) {
            runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()
        }
        if (icon == null) return iconBox(appEmoji(h.source)).apply {
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); if (size < 56) { textSize = 15f; background = rounded(innerBg, 10) }
        }
        val pad = if (size < 56) dp(3) else dp(8)
        return android.widget.ImageView(this).apply {
            setImageDrawable(icon)
            setPadding(pad, pad, pad, pad)
            background = rounded(innerBg, if (size < 56) 10 else 16, line)
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        }
    }

    private fun appEmoji(source: String) = when {
        "콜마너" in source -> "콜"
        "로지" in source -> "로"
        "카카오" in source -> "K"
        "T맵" in source || "TMAP" in source.uppercase() || "티맵" in source -> "T"
        "드라이브" in source || "IDRIVE" in source.uppercase().replace("-", "") || "driver" in source.lowercase() -> "i"
        else -> "✍"
    }

    // ---------------- 운행일지 ----------------
    private val monthFmt = SimpleDateFormat("yyyy년 M월", Locale.KOREA)
    private val ymFmt = SimpleDateFormat("yyyy-MM", Locale.KOREA)

    /** 새로 정해진 임시공휴일 받아 오기 (사흘마다). 달력을 보고 있었으면 바로 빨갛게 */
    private fun refreshHolidays() = Holidays.refresh(applicationContext) { runOnUiThread { if (screen == Screen.LOG && !isFinishing) render() } }

    private fun renderLog() {
        refreshHolidays()
        setTop("운행일지", true, "🔍 검색") { go(Screen.SEARCH) }
        dayBack = Screen.LOG
        val ym = ymFmt.format(logMonth.time)
        val monthTrips = Store.trips(this).filter { it.confirmed && ymFmt.format(Date(it.time - dayStartHour * 3600_000L)) == ym }

        // 월 이동 + 달력/목록
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(4))
            addView(TextView(this@MainActivity).apply {
                text = "‹"; textSize = 30f; setTextColor(blue); gravity = Gravity.CENTER
                setOnClickListener { logMonth.add(Calendar.MONTH, -1); render() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            // 년·월 글자를 누르면 원하는 년·월로 바로 이동 (기사님 요청)
            addView(text(monthFmt.format(logMonth.time) + " ▾", 20f, white, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { pickLogMonth() }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(TextView(this@MainActivity).apply {
                text = "›"; textSize = 30f; setTextColor(blue); gravity = Gravity.CENTER
                setOnClickListener { logMonth.add(Calendar.MONTH, 1); render() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(Button(this@MainActivity).apply {
                text = if (logListMode) "달력" else "목록"; isAllCaps = false; setTextColor(blue); textSize = 15f
                background = rounded(cardBg, 10, line)
                setOnClickListener { logListMode = !logListMode; render() }
            }, LinearLayout.LayoutParams(dp(96), dp(44)).apply { leftMargin = dp(8) })
        })

        val byDay = monthTrips.groupBy { dayKey(it.time) }
        if (logListMode) renderLogList(byDay) else renderCalendar(byDay)

        // 월 합계 (아래 고정)
        footer.visibility = View.VISIBLE
        footer.setPadding(dp(16), dp(6), dp(16), dp(6))
        // 월고정비·구독료 한 달 치 + 일고정비 말일까지 (일을 하든 안 하든 — 기사님: "말일까지 했으면 좋겠는데").
        // 기록을 시작하기 전 날·달과 아직 안 온 달은 안 뺀다
        val started = ym >= feeStart().take(7) && (ym <= dayKey(System.currentTimeMillis()).take(7) || monthTrips.isNotEmpty())
        val fixDays = if (started) monthKeys().count { it >= feeStart() } else 0
        val fixed = listOf("일고정비 ${won(dayFixed)}×${fixDays}일" to dayFixed * fixDays, "월고정비" to if (started) monthFixed else 0) +
            BikeApps.all.map { "${it.name} 구독료" to if (started) Store.bikeFee(this, it.name) else 0 } +
            listOf("교통비" to Store.transitMonthSum(this, ym), "식비" to Store.foodMonthSum(this, ym))
        footer.addView(summaryBlock("${logMonth.get(Calendar.MONTH) + 1}월 합계", monthTrips, fixed.filter { it.second > 0 }))
    }

    /** 보고 있는 달의 날짜들 "yyyy-MM-01" ~ 말일 */
    private fun monthKeys(): List<String> = ymFmt.format(logMonth.time).let { ym ->
        (1..java.time.YearMonth.parse(ym).lengthOfMonth()).map { "%s-%02d".format(ym, it) }
    }

    private fun renderCalendar(byDay: Map<String, List<Store.Trip>>) {
        val cal = logMonth.clone() as Calendar
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1
        val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val todayKey = dayKey(System.currentTimeMillis())

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded(cardBg, 12) }
        grid.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { i, d ->
                addView(text(d, 15f, if (i == 0) red else if (i == 6) blue else grey, bold = true).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(6))
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        })
        val cells = ((firstDow + days + 6) / 7) * 7
        var rowView = LinearLayout(this)
        val allCells = ArrayList<View>()
        for (i in 0 until cells) {
            if (i % 7 == 0) {
                // 기준선 맞춤을 끄지 않으면 칸 너비가 정해지기 전에 한 번 더 재면서 금액 글씨(FitRow)가 괜히 작아진다
                rowView = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
                grid.addView(rowView)
            }
            val d = i - firstDow + 1
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(3), 0, dp(2))
                background = rounded(cardBg, 0, line)
            }
            if (d in 1..days) {
                val c2 = logMonth.clone() as Calendar
                c2.set(Calendar.DAY_OF_MONTH, d)
                val key = dateKey(c2.timeInMillis)
                val dow = i % 7
                val holiday = Holidays.short(this, key)
                val date = TextView(this).apply {
                    text = "$d"; textSize = 15f; gravity = Gravity.CENTER
                    setTextColor(if (key == todayKey) white else if (dow == 0 || holiday != null) red else if (dow == 6) blue else white)
                    if (key == todayKey) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(blue) }
                }
                if (holiday == null) cell.addView(date, LinearLayout.LayoutParams(dp(30), dp(30)))
                // 공휴일 이름은 날짜 옆에 (기사님: "밑에다 하지말고 날짜옆에"). 칸이 좁으면 두 줄로, 그래도 넓으면 이름만 줄인다
                else cell.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
                    val circle = if (key == todayKey) dp(24) else WRAP_CONTENT
                    addView(date, LinearLayout.LayoutParams(circle, circle))
                    val name = text(holiday, 9f, red).apply { setPadding(0, 0, 0, 0); includeFontPadding = false }
                    val left = (resources.displayMetrics.widthPixels - dp(24)) / 7 - dp(if (' ' in holiday) 8 else 4) - maxOf(circle, date.paint.measureText("$d").toInt())
                    if (name.paint.measureText(holiday) > left) name.apply {
                        text = Holidays.twoLines(holiday); setLineSpacing(0f, 0.9f)
                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, minOf(textSize, dp(11).toFloat()))   // 두 줄이 날짜 줄 높이 안에
                    }
                    addView(FitRow(this@MainActivity).apply { addView(name) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(2) })
                }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(30)))
                val list = byDay[key].orEmpty()
                // 콜 없는 날은 자리만 (숨김) — 금액 줄 높이가 옆 칸과 같게
                cell.addView(text("${list.size}콜", 11f, white).apply { gravity = Gravity.CENTER; includeFontPadding = false; if (list.isEmpty()) visibility = View.INVISIBLE })
                // 콜이 없어도 나간 돈(고정비·교통비·식비)이 있으면 마이너스로 (빨강)
                val fix = dayFix(list, key)
                val net = list.sumOf { it.net } - fix
                // 금액이 칸보다 넓으면(큰 글씨·마이너스) 글씨를 줄여 끝자리가 안 잘리게
                cell.addView(FitRow(this).apply {
                    gravity = Gravity.CENTER
                    addView(text(if (list.isNotEmpty() || fix > 0) won(net) else " ", 11f, if (net < 0) red else blue).apply { maxLines = 1; includeFontPadding = false })
                })
                cell.setOnClickListener { day = c2; go(Screen.DAY) }
            }
            rowView.addView(cell, LinearLayout.LayoutParams(0, dp(84), 1f))
            allCells += cell
        }
        root.addView(grid)
        // 화면 아래 남는 공간만큼 달력 칸을 키워서 합계 칸 바로 위까지 채운다 (칸 높이 84 → 최대 150)
        grid.post {
            val extra = scroll.height - root.height
            val rows = cells / 7
            // 반대로 합계 칸이 커서 달력이 넘치면 칸을 줄여 스크롤 없이 한 화면에 (최소 56, 글자가 크면 글자가 다 보일 만큼)
            if (scroll.height > 0 && (extra > dp(4) || extra < 0) && rows > 0) {
                val dayCells = allCells.mapNotNull { c -> (c as? LinearLayout)?.takeIf { it.childCount == 3 } }
                // 칸이 낮아지면(6줄인 달·작은 화면) 날짜 동그라미를 줄여서 "N콜"과 금액이 잘리지 않게
                // (칸이 낮아 이미 눌린 높이 말고, 글자가 다 보일 때의 높이로 잰다)
                fun full(v: View): Int = if (v is TextView) v.paddingTop + v.paddingBottom + (v.layout?.height ?: v.height)
                    else v.paddingTop + v.paddingBottom + full((v as LinearLayout).getChildAt(0))
                val texts = dayCells.maxOfOrNull { c -> c.paddingTop + c.paddingBottom + (1 until c.childCount).sumOf { full(c.getChildAt(it)) } } ?: 0
                // 날짜 줄은 아무리 줄여도 공휴일 이름이 다 보일 만큼은 둔다
                val low = maxOf(dp(20), dayCells.maxOfOrNull { c -> (c.getChildAt(0) as? LinearLayout)?.let { full(it.getChildAt(1)) } ?: 0 } ?: 0)
                val h = (dp(84) + Math.floorDiv(extra, rows)).coerceAtMost(dp(150)).coerceAtLeast(maxOf(dp(56), texts + low))
                val circle = (h - texts).coerceIn(low, maxOf(low, dp(30)))
                allCells.forEach { c -> c.layoutParams = (c.layoutParams as LinearLayout.LayoutParams).apply { height = h } }
                if (circle != dp(30)) dayCells.forEach { c ->
                    val top = c.getChildAt(0)
                    val date = ((top as? LinearLayout)?.getChildAt(0) ?: top) as TextView
                    date.includeFontPadding = false
                    if (circle < dp(24)) date.textSize = 13f
                    top.layoutParams = LinearLayout.LayoutParams(if (top === date) circle else WRAP_CONTENT, circle)
                    if (top !== date && date.background != null) minOf(circle, dp(24)).let { date.layoutParams = LinearLayout.LayoutParams(it, it) }
                }
                grid.requestLayout()
            }
        }
    }

    private fun renderLogList(byDay: Map<String, List<Store.Trip>>) {
        if (byDay.isEmpty()) {
            root.addView(card().apply { addView(text("이 달에는 기록이 없어요.", 15f, grey)) })
            return
        }
        // 하루 = 두 줄 (한 화면에 많이): "01(일)  4콜   수입: 148,000" / "순익: 148,000   지출: 0"
        val dFmt = SimpleDateFormat("dd(E)", Locale.KOREA)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 14)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }
        // 콜이 없던 날도 고정비가 나갔으면 같이 보여줌 (줄을 다 더하면 달력·월 합계와 맞게)
        val rows = monthKeys().map { it to byDay[it].orEmpty() }.filter { (k, l) -> l.isNotEmpty() || dayFix(l, k) > 0 }
        rows.forEachIndexed { idx, (key, list) ->
            val biz = dayKeyFmt.parse(key)!!
            val dow = Calendar.getInstance().apply { time = biz }.get(Calendar.DAY_OF_WEEK)
            val inc = list.sumOf { it.income }; val exp = list.sumOf { it.expense } + dayFix(list, key)
            fun cell(t: String, size: Float, color: Int, bold: Boolean = false, end: Boolean = false, w: Float) =
                text(t, size, color, bold = bold).apply { maxLines = 1; if (end) gravity = Gravity.END } to LinearLayout.LayoutParams(0, WRAP_CONTENT, w)
            fun line(vararg cells: Pair<View, LinearLayout.LayoutParams>) = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
                cells.forEach { (v, lp) -> addView(v, lp) }
            }
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { day = Calendar.getInstance().apply { time = biz }; go(Screen.DAY) }
                addView(line(
                    LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
                        val holiday = Holidays.short(this@MainActivity, key)
                        addView(text(dFmt.format(biz), 17f, if (dow == 1 || holiday != null) red else if (dow == 7) blue else white, bold = true).apply { maxLines = 1 })
                        // 공휴일 이름은 날짜 바로 옆. "N콜" 은 어느 줄이나 같은 자리에서 끝난다
                        addView(if (holiday == null) View(this@MainActivity) else FitRow(this@MainActivity).apply { addView(text(holiday, 10f, red).apply { maxLines = 1 }) },
                            LinearLayout.LayoutParams(0, if (holiday == null) 1 else WRAP_CONTENT, 1f).apply { leftMargin = dp(4); rightMargin = dp(4) })
                        addView(text("${list.size}콜", 14f, grey).apply { maxLines = 1; gravity = Gravity.END }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(12) })
                    } to LinearLayout.LayoutParams(0, WRAP_CONTENT, 2f),
                    cell("수입:", 14f, blue, bold = true, w = 0.8f),
                    cell(won(inc), 15f, blue, bold = true, end = true, w = 1.2f),
                ))
                addView(line(
                    cell("순익:", 14f, grey, w = 0.7f),
                    cell(won(inc - exp), 15f, white, bold = true, end = true, w = 1.3f),
                    cell("지출:", 14f, red, bold = true, w = 0.8f).let { (v, lp) -> v.setPadding(dp(14), 0, 0, 0); v to lp },
                    cell(won(exp), 15f, red, bold = true, end = true, w = 1.2f),
                ).apply { setPadding(0, dp(2), 0, 0) })
            })
            if (idx < rows.size - 1) box.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(MATCH_PARENT, 1))
        }
        root.addView(box)
    }

    // ---------------- 자동운행기록 (자동으로 잡힌 콜 → [일지에 추가]) ----------------
    private var trashBack = Screen.DAY

    private fun renderAuto() {
        val todayKey = dayKey(System.currentTimeMillis())
        val all = Store.trips(this)
        val pending = all.filter { !it.confirmed }
        // 아직 일지에 안 넣은 콜만 (일지에 등록하면 여기서 사라지고 운행일지로 감 — 기사님 요청)
        val shown = pending.sortedByDescending { it.time }
        setTop("자동운행기록", true, if (pending.isNotEmpty()) "목록삭제" else null) {
            confirm("자동운행기록 ${pending.size}개를 지울까요?\n(삭제된 기록에서 30일 동안 되살릴 수 있어요)") {
                pending.forEach { Store.deleteTrip(this, it.id) }; render()
            }
        }
        if (shown.isEmpty()) {
            root.addView(card().apply {
                addView(text("일지에 넣을 콜이 없어요.", 15f, grey))
            })
        }
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA)
        shown.forEach { t ->
            /** 지도 버튼과 주소 칸이 같이 쓴다 */
            fun map() {
                val h = Store.history(this).firstOrNull { it.key == t.callKey }
                if (h != null) openCall(h) else navigate(App.KAKAO, listOf(t.dest).filter { it.isNotBlank() })
            }
            root.addView(card().apply {
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(appIcon(CallInfo(t.program, "", "", emptyList(), emptyList(), pkg = t.pkg)))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            addView(kindBadge(t.isTakson, small = true).apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = 0 })
                            if (t.solo.isNotEmpty()) addView(soloBadge(t.solo, small = true))
                            if (t.corp) addView(corpBadge())
                            if (t.homeCall) addView(homeBadge())
                        })
                        addView(text(f.format(Date(t.time)), 13f, grey).apply { maxLines = 1; setPadding(0, dp(6), 0, 0) })
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(text("요금", 12f, grey).apply { gravity = Gravity.END })
                        addView(text(won(t.fare), 22f, blue, bold = true).apply { maxLines = 1 })
                    })
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = rounded(innerBg, 12)
                    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
                    // 주소를 눌러도 지도 (기사님: "여기서도 주소 누르면 지도 나오게")
                    setOnClickListener { map() }
                    listOfNotNull(
                        dot(blue, "●  ${t.origin.ifEmpty { "(출발지 없음)" }}"),
                        if (t.via.isNotEmpty()) dot(0xFFF5A623.toInt(), "●  ${t.via} 경유") else null,
                        dot(red, "●  ${t.dest.ifEmpty { "(도착지 없음)" }}"),
                    ).forEach { line ->
                        addView(text(line, 15f, white).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(5), 0, dp(5)) })
                    }
                })
                addView(row(listOf(
                    android.widget.ImageView(this@MainActivity).apply {
                        setImageResource(R.drawable.ic_map); scaleType = android.widget.ImageView.ScaleType.CENTER
                        background = rounded(innerBg, 12); minimumHeight = dp(52)
                        setOnClickListener { map() }
                    },
                    smallButton("삭제", 0xFF3A2224.toInt(), red) {
                        confirm("이 기록을 지울까요?") { Store.deleteTrip(this@MainActivity, t.id); render() }
                    },
                    if (t.confirmed) smallButton("✓ 일지에 추가됨 · 수정", 0xFF1F3354.toInt(), blue) { openEditor(t) }
                    else smallButton("일지에 추가", blue) { openEditor(t) },
                ), weights = listOf(0.7f, 1.2f, 2.6f)))
            })
        }
        // 휴지통은 항상 보이게
        root.addView(button("🗑 휴지통 (${Store.trash(this).size})", innerBg) { trashBack = Screen.AUTO; go(Screen.TRASH) })

        // 일일 합계 (오늘 일지에 넣은 것)
        val today = dayKey(System.currentTimeMillis())
        val done = Store.trips(this).filter { it.confirmed && dayKey(it.time) == today }
        footer.visibility = View.VISIBLE
        footer.setPadding(dp(16), dp(12), dp(16), dp(14))
        footer.addView(summaryBlock("오늘 운행일지 합계", done, dayFixParts(done, today)))
    }

    // ---------------- 하루 기록 ----------------
    private fun renderDay() {
        setTop("운행일지 상세", true, "+ 일지입력") { openEditor(null) }
        // ‹ 2026-11-28 › 날짜 넘기기
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
            fun arrow(t: String, d: Int) = TextView(this@MainActivity).apply {
                text = t; textSize = 26f; setTextColor(blue); gravity = Gravity.CENTER
                setOnClickListener { day = (day.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, d) }; render() }
            }
            addView(arrow("‹", -1), LinearLayout.LayoutParams(dp(56), dp(44)))
            // 날짜 옆에 공휴일 이름. 화살표는 날마다 같은 자리 (이름이 길면 글씨를 줄인다)
            addView(FitRow(this@MainActivity).apply {
                gravity = Gravity.CENTER
                addView(text(SimpleDateFormat("yyyy-MM-dd (E)", Locale.KOREA).format(day.time), 19f, white, bold = true).apply { maxLines = 1 })
                Holidays.name(this@MainActivity, dateKey(day.timeInMillis))?.let { n ->
                    addView(text(n, 12f, red).apply { maxLines = 1 }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) }) }
            }, LinearLayout.LayoutParams(minOf(dp(320), resources.displayMetrics.widthPixels - dp(24 + 112)), WRAP_CONTENT))
            addView(arrow("›", 1), LinearLayout.LayoutParams(dp(56), dp(44)))
        })
        val key = dateKey(day.timeInMillis)
        val list = Store.trips(this).filter { it.confirmed && dayKey(it.time) == key }.sortedBy { it.time }
        if (list.isEmpty()) {
            root.addView(card().apply { addView(text("이 날은 기록이 없어요.", 15f, grey)) })
        }
        val hm = SimpleDateFormat("HH:mm", Locale.KOREA)
        val dFmt = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)
        // 영업일 안에서 달력 날짜별로 나눠 보여줌: "2026-11-28 10:00 ~ 24:00" / "2026-11-29 00:00 ~ 09:59"
        list.groupBy { dFmt.format(Date(it.time)) }.toSortedMap().forEach { (date, items) ->
            val first = date == dFmt.format(day.time)
            val range = if (dayStartHour == 0) "00:00 ~ 24:00"
                else if (first) "%02d:00 ~ 24:00".format(dayStartHour) else "00:00 ~ %02d:59".format(dayStartHour - 1)
            root.addView(text("$date   $range", 13f, grey).apply { setPadding(dp(6), dp(4), 0, dp(6)) })
            items.forEach { t ->
                root.addView(dayCard(t, hm))
                // 다음 콜까지 기다린 시간 (이 콜 운행이 끝난 시각 → 다음 콜 잡은 시각, 자정을 넘겨도 같은 영업일이면 이어서)
                list.getOrNull(list.indexOf(t) + 1)?.let { nx -> nextGap(t, nx) }?.let { root.addView(gapPill(it, beforeDate = t === items.last())) }
            }
        }
        // 이 날 교통비 (넣기·지우기)
        root.addView(button("🚌 이 날 교통비  ${won(Store.transitSum(this, key))}원  (넣기·고치기)", innerBg) { askTransit(key) })
        if (useFood) root.addView(button("🍚 이 날 식비  ${won(Store.foodSum(this, key))}원  (넣기·고치기)", innerBg) { askTransit(key, food = true) })
        root.addView(button("🗑 휴지통 (${Store.trash(this).size})", innerBg) { trashBack = Screen.DAY; go(Screen.TRASH) })
        // 아래 일일 합계는 글씨 크기 그대로 (카드만 작게)
        footer.visibility = View.VISIBLE
        footer.setPadding(dp(16), dp(10), dp(16), dp(12))
        footer.addView(summaryBlock("일일 합계", list, dayFixParts(list, key)))
    }

    /** 카드와 카드 사이에 걸치는 "다음 콜까지 1시간 24분" (카드 간격은 그대로) */
    private fun gapPill(t: String, beforeDate: Boolean = false) = text(t, 11f, 0xFFB8BCC4.toInt()).apply {
        maxLines = 1; gravity = Gravity.CENTER; includeFontPadding = false
        setPadding(dp(10), 0, dp(10), 0)
        background = rounded(0xFF101114.toInt(), 10)
        // 다음 카드보다 위에 그려지게 (그림자는 없이)
        outlineProvider = null; elevation = dp(8).toFloat()
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, dp(20)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = -dp(14); bottomMargin = if (beforeDate) dp(2) else -dp(6) }   // 다음이 날짜 줄이면 붙지 않게
    }

    /** 하루 기록 카드: [앱 아이콘] 프로그램 · 시각 · 표시들 / 순익 (누르면 수정), 아래 출발·도착 상자 (누르면 지도) */
    private fun dayCard(t: Store.Trip, hm: SimpleDateFormat) = card().apply {
        // 촘촘하게 (한 화면에 더 많이)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(8)
        setOnClickListener { openEditor(t) }
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(appIcon(CallInfo(t.program, "", "", emptyList(), emptyList(), pkg = t.pkg), size = 40))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
                // 앱 이름 옆 빈 곳에 실제 운행 시각 (기사님: "운행시간 위치를 어플 옆에 빈공간에 넣고 대기위치 문구 빼")
                addView(FitRow(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(text(t.program.ifEmpty { "직접 입력" }, 15f, white, bold = true).apply { maxLines = 1 })
                    driveLine(t)?.let { addView(text(it, 11f, 0xFF7FD4A0.toInt(), bold = true).apply { maxLines = 1; layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) } }) }
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(2), 0, 0)
                    addView(text(hm.format(Date(t.time)), 13f, grey))
                    addView(kindBadge(t.isTakson, small = true).apply { textSize = 10f })
                    if (t.solo.isNotEmpty()) addView(soloBadge(t.solo, small = true).apply { textSize = 10f })
                    if (t.corp) addView(corpBadge().apply { textSize = 10f })
                    if (t.homeCall) addView(homeBadge().apply { textSize = 10f })
                    if (t.rec) addView(recBadge().apply { textSize = 10f; (layoutParams as LinearLayout.LayoutParams).apply { rightMargin = 0; leftMargin = dp(6) } })
                    if (t.partner) addView(TextView(this@MainActivity).apply {
                        text = "제휴"; textSize = 10f; setTextColor(white); setTypeface(typeface, Typeface.BOLD); maxLines = 1
                        setPadding(dp(6), dp(1), dp(6), dp(1)); background = rounded(0xFF2E8B57.toInt(), 6)
                        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(6) }
                    })
                    if (t.tcall) addView(tcallBadge().apply { textSize = 10f; setPadding(dp(6), dp(1), dp(6), dp(1)) })
                })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                // 기사님: "여기서는 순익으로 표시해줘야지" — 손님이 낸 돈이 아니라 지출을 뺀 실제로 번 돈
                addView(text("순익", 11f, grey).apply { gravity = Gravity.END })
                addView(text(won(t.net), 19f, if (t.net < 0) red else white, bold = true).apply { maxLines = 1 })
                // 그 안에 들어 있는 팁 (기사님: "팁 받은건 표시가 안되네?")
                if (t.tip > 0) addView(text("팁 ${won(t.tip)}", 11f, 0xFF7FB2FF.toInt()).apply { gravity = Gravity.END })
                if (t.expense > 0) addView(text("지출 ${won(t.expense)}", 11f, red).apply { gravity = Gravity.END })
            })
        })
        addView(LinearLayout(this@MainActivity).apply {
          orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
          background = rounded(innerBg, 10)
          layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
          // 주소 글자를 눌러도 지도 (기사님: "글자 눌러도 지도 열리게"). 주소가 없는 기록은 카드처럼 수정
          if (t.origin.isNotBlank() || t.dest.isNotBlank()) setOnClickListener { openTripMap(t) }
          addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(4), dp(6))
            fun line(label: String, color: Int, v: String) = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(1), 0, dp(1))
                addView(text(label, 13f, color, bold = true), LinearLayout.LayoutParams(dp(36), WRAP_CONTENT))
                addView(text(v, 13f, white).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            addView(line("출발", blue, t.origin.ifEmpty { "-" }))
            if (t.via.isNotEmpty()) addView(line("경유", 0xFFF5A623.toInt(), t.via))
            addView(line("도착", red, t.dest.ifEmpty { "-" }))
            if (t.pickupMin > 0) addView(text("⏳ 콜 잡고 운행 시작까지 ${durText(t.pickupMin * 60_000L)}", 11f, 0xFFF5C46B.toInt(), bold = true).apply { setPadding(0, dp(2), 0, 0) })
          }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
          // 지도 버튼: 누르면 이 기록의 출발지·도착지 지도 (카드의 다른 곳을 누르면 수정)
          addView(android.widget.ImageView(this@MainActivity).apply {
              setImageResource(R.drawable.ic_map); scaleType = android.widget.ImageView.ScaleType.CENTER
              background = rounded(0xFF1F3354.toInt(), 10); contentDescription = "지도 보기"
              setOnClickListener { openTripMap(t) }
          }, LinearLayout.LayoutParams(dp(52), dp(46)).apply { rightMargin = dp(8); leftMargin = dp(4); topMargin = dp(6); bottomMargin = dp(6) })
        })
    }

    // ---------------- 운행일지 검색 ----------------
    private var searchQ = ""
    private var searchShown = 50

    /** 검색어(띄어쓰기로 여러 개 = 모두 들어간 것)로 운행일지 찾기. 주소·가게·프로그램·메모·금액·날짜 */
    private fun searchTrips(q: String): List<Store.Trip> {
        val words = q.trim().lowercase().replace(",", "").split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val ymd = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA); val md = SimpleDateFormat("M월 d일 M/d", Locale.KOREA)
        return Store.trips(this).filter { it.confirmed }.filter { t ->
            val biz = t.time - dayStartHour * 3600_000L
            val hay = listOf(ymd.format(Date(biz)), md.format(Date(biz)), t.origin, t.via, t.dest, t.program, t.memo,
                t.fare.toString(), t.net.toString(), if (t.isTakson) "탁송" else "대리", t.recvArea, t.solo, if (t.solo.isNotEmpty()) "단독" else "", if (t.homeCall) "귀가지원 귀가" else "").joinToString(" ").lowercase().replace(",", "")
            // 띄어쓰기 차이("다농 마트" / "다농마트")도 찾도록 공백 없는 것도 같이 본다
            val compact = hay.replace(" ", "")
            words.all { it in hay || it in compact }
        }.sortedByDescending { it.time }
    }

    private fun renderSearch() {
        setTop("운행일지 검색", true)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun show() {
            results.removeAllViews()
            footer.removeAllViews(); footer.visibility = View.GONE
            val found = searchTrips(searchQ)
            if (searchQ.isBlank()) {
                return
            }
            if (found.isEmpty()) { results.addView(card().apply { addView(text("'$searchQ' 로 찾은 기록이 없어요.", 15f, grey)) }); return }
            val f = SimpleDateFormat("yyyy-MM-dd (E) HH:mm", Locale.KOREA)
            found.take(searchShown).forEach { t ->
                results.addView(card().apply {
                    setOnClickListener { openEditor(t) }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        addView(text(f.format(Date(t.time)) + "  " + t.program, 13f, grey).apply { maxLines = 1 })
                        addView(kindBadge(t.isTakson, small = true))
                        if (t.solo.isNotEmpty()) addView(soloBadge(t.solo, small = true))
                        if (t.corp) addView(corpBadge())
                        if (t.homeCall) addView(homeBadge())
                        addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
                        addView(text("${won(t.fare)}원", 16f, blue, bold = true))
                    })
                    // 주소 줄 + 오른쪽 지도 버튼 (기사님: 검색 화면에도 지도) — 카드의 다른 곳을 누르면 수정
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            if (t.origin.isNotEmpty()) addView(text(dot(blue, "●  ${t.origin}"), 14f, white).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                            if (t.via.isNotEmpty()) addView(text(dot(0xFFF5A623.toInt(), "●  ${t.via}"), 14f, white).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                            if (t.dest.isNotEmpty()) addView(text(dot(red, "●  ${t.dest}"), 14f, white).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                            if (t.memo.isNotEmpty()) addView(text("📝 ${t.memo}", 13f, grey).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                        if (t.origin.isNotBlank() || t.dest.isNotBlank()) addView(android.widget.ImageView(this@MainActivity).apply {
                            setImageResource(R.drawable.ic_map); scaleType = android.widget.ImageView.ScaleType.CENTER
                            background = rounded(0xFF1F3354.toInt(), 10); contentDescription = "지도 보기"
                            setOnClickListener { openTripMap(t) }
                        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(8) })
                    })
                })
            }
            if (found.size > searchShown) results.addView(button("더 보기 (${found.size - searchShown}개 남음)", innerBg) { searchShown += 50; show() })
            footer.visibility = View.VISIBLE
            footer.setPadding(dp(16), dp(10), dp(16), dp(12))
            footer.addView(summaryBlock("검색 합계", found))
        }
        val box = edit("🔍  주소·가게·프로그램·메모·금액·날짜").apply {
            setText(searchQ); setSelection(searchQ.length)
            textSize = 17f; minHeight = dp(54)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { searchQ = e?.toString().orEmpty(); searchShown = 50; show() }
            })
        }
        root.addView(box)
        root.addView(results)
        show()
        if (searchQ.isBlank()) box.post { box.requestFocus(); (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(box, 0) }
    }

    // ---------------- 삭제된 기록 (30일 보관, 되살리기) ----------------
    /** 휴지통에서 골라 둔 기록 (선택 삭제용) */
    private val trashPicked = HashSet<Long>()

    private fun renderTrash() {
        val list = Store.trash(this)
        trashPicked.retainAll(list.map { it.trip.id }.toSet())
        if (list.isEmpty()) setTop("휴지통", true)
        else setTop("휴지통 (${list.size})", true, "전체삭제") {
            confirm("휴지통의 기록 ${list.size}건을 전부 완전히 지울까요?\n되살릴 수 없어요.") { Store.emptyTrash(this); trashPicked.clear(); toast("휴지통을 비웠어요"); render() }
        }
        root.addView(text("30일이 지나면 완전히 지워져요.", 13f, grey).apply { setPadding(dp(6), 0, dp(6), dp(8)) })
        if (list.isEmpty()) { root.addView(card().apply { addView(text("삭제된 기록이 없어요.", 15f, grey)) }); return }
        val allPicked = trashPicked.size == list.size
        root.addView(row(listOf(
            button(if (allPicked) "선택 해제" else "전체 선택", innerBg) {
                if (allPicked) trashPicked.clear() else trashPicked.addAll(list.map { it.trip.id }); render()
            },
            button("선택 삭제 (${trashPicked.size})", if (trashPicked.isEmpty()) innerBg else 0xFF4A2A2C.toInt(), if (trashPicked.isEmpty()) grey else white) {
                if (trashPicked.isEmpty()) toast("지울 기록을 눌러서 골라 주세요")
                else confirm("고른 ${trashPicked.size}건을 완전히 지울까요?\n되살릴 수 없어요.") {
                    Store.purgeTrash(this, trashPicked.toSet()); trashPicked.clear(); toast("지웠어요"); render()
                }
            },
        )))
        root.addView(space(10))
        val f = SimpleDateFormat("MM-dd HH:mm", Locale.KOREA)
        list.forEach { x ->
            val t = x.trip
            val picked = t.id in trashPicked
            root.addView(card().apply {
                if (picked) background = rounded(cardBg, 20, blue)
                setOnClickListener { val y = scroll.scrollY; if (!trashPicked.remove(t.id)) trashPicked += t.id; render(); scroll.post { scroll.scrollTo(0, y) } }
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(text(if (picked) "☑" else "☐", 20f, if (picked) blue else grey).apply { setPadding(0, 0, dp(8), 0) })
                    addView(text(f.format(Date(t.time)) + "  " + t.program, 14f, grey), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(text("순익 ${won(t.net)}", 15f, white, bold = true))
                })
                if (t.title.isNotEmpty()) addView(text(t.title, 14f, white).apply { maxLines = 2 })
                addView(text("${f.format(Date(x.deletedAt))} 삭제 · ${x.reason}", 12f, 0xFFE5A0A0.toInt()))
                addView(row(listOf(
                    button("되살리기", blue) { Store.restoreTrip(this@MainActivity, t.id); toast("되살렸어요"); render() },
                    button("완전 삭제", 0xFF4A2A2C.toInt()) { confirm("완전히 지울까요? 되살릴 수 없어요.") { Store.purgeTrash(this@MainActivity, t.id); render() } },
                )))
            })
        }
    }

    // ---------------- 새일지 등록 / 일지 수정 ----------------
    private var editing: Store.Trip? = null
    private var editBack = Screen.DAY

    private fun openEditor(t: Store.Trip?) {
        editing = t
        editBack = screen
        if (t == null) draft = null
        go(Screen.EDIT)
    }

    private fun renderEditor() {
        val t = editing
        if (t == null) setTop("새일지 등록", true)
        else setTop("일지 수정", true, "삭제") { confirm("이 기록을 지울까요?\n(휴지통에서 30일 동안 되살릴 수 있어요)") { Store.deleteTrip(this, t.id); go(editBack) } }
        val kept = draft?.takeIf { it.getLong("id") == (t?.id ?: -1L) }; draft = null
        val cal = Calendar.getInstance().apply {
            timeInMillis = t?.time ?: run {
                val now = Calendar.getInstance()
                if (dayKey(now.timeInMillis) == dateKey(day.timeInMillis)) now.timeInMillis
                else (day.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }.timeInMillis
            }
        }
        val dFmt = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)
        val tFmt = SimpleDateFormat("HH:mm", Locale.KOREA)

        // ---- 운행 정보 ----
        root.addView(sectionTitle("운행 정보"))
        val dateBtn = smallButton(dFmt.format(cal.time), innerBg)
        val timeBtn = smallButton(tFmt.format(cal.time), innerBg)
        // 원천징수율: 2027년 1월 1일에 '받는' 돈부터 3.3% → 2.2% (소득세법 제129조 개정, 로지 안내 12/31). 운행한 날이 아니라 돈 받은 날 기준이라
        // 2026년 12월 운행은 언제 받았는지에 따라 달라서 둘 다 보여준다
        val tax33 = smallButton("3.3%", innerBg); val tax22 = smallButton("2.2%", innerBg)
        val tax0 = smallButton("0원", innerBg); var taxRow: LinearLayout? = null
        fun drawTaxRate() {
            val ym = cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH); val jan = 2027 * 12; val both = ym == jan - 1
            tax33.visibility = if (ym < jan) View.VISIBLE else View.GONE
            tax22.visibility = if (ym >= jan - 1) View.VISIBLE else View.GONE
            // 단추가 셋일 때는 좁은 화면에서도 글자가 꺾이거나 금액이 잘리지 않게 간격을 줄인다
            listOf(tax33, tax22, tax0).forEach { val p = if (both) 0 else dp(4); it.setPadding(p, it.paddingTop, p, it.paddingBottom) }
            taxRow?.let { r -> for (i in 0 until r.childCount) r.getChildAt(i).apply {
                layoutParams = (layoutParams as LinearLayout.LayoutParams).apply { if (i == 0) weight = if (both) 1.8f else 1.6f else leftMargin = dp(if (both) 6 else 10) }
            } }
        }
        drawTaxRate()
        dateBtn.setOnClickListener {
            android.app.DatePickerDialog(this, { _, y, m, d ->
                cal.set(y, m, d); dateBtn.text = dFmt.format(cal.time); drawTaxRate()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        timeBtn.setOnClickListener {
            android.app.TimePickerDialog(this, { _, h, mi ->
                cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, mi); timeBtn.text = tFmt.format(cal.time)
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }
        val origin = edit("출발지").apply { setText(t?.origin.orEmpty()) }
        val via = edit("경유지 (없으면 비워두세요)").apply { setText(t?.via.orEmpty()) }
        val dest = edit("도착지").apply { setText(t?.dest.orEmpty()) }
        root.addView(card().apply {
            addView(formRow("일시", row(listOf(dateBtn, timeBtn), weights = listOf(1.4f, 1f))))
            addView(formRow(dot(blue, "● 출발"), origin))
            addView(formRow(dot(0xFFF5A623.toInt(), "● 경유"), via))
            addView(formRow(dot(red, "● 도착"), dest))
        })

        // ---- 요금 · 비용 ----
        root.addView(sectionTitle("요금 · 비용"))
        val fare = numEdit(t?.fare).apply { setTextColor(blue) }
        // 프로그램: 누르면 목록에서 고르기
        val program = edit("눌러서 선택").apply {
            setText(t?.program.orEmpty())
            isFocusable = false; isCursorVisible = false; isLongClickable = false
            setCompoundDrawablesWithIntrinsicBounds(null, null, null, null)
        }
        val programMark = text("▼", 14f, grey).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dp(14), 0) }
        val programRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(0xFF2A2A2E.toInt(), 10)
            program.background = null
            addView(program, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(programMark)
        }
        val programList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun foldProgram(open: Boolean) {
            programList.removeAllViews()
            programMark.text = if (open) "▲" else "▼"
            if (!open) return
            val names = listOf("카카오대리", "로지", "콜마너", "I-Driver", "T맵대리", "직접 입력…"); val now = program.text.toString()
            programList.addView(foldList(names, now.takeIf { it.isNotEmpty() }?.let { if (it in names) it else names.last() }, { it }) { n ->
                foldProgram(false)
                if (n != names.last()) program.setText(n)
                else {
                    val et = edit("프로그램 이름").apply { setText(program.text) }
                    AlertDialog.Builder(this).setTitle("직접 입력")
                        .setView(LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(et) })
                        .setPositiveButton("확인") { _, _ -> program.setText(et.text.toString().trim()) }
                        .setNegativeButton("취소", null).show()
                }
            })
        }
        val pick = View.OnClickListener { foldProgram(programList.childCount == 0) }
        program.setOnClickListener(pick); programRow.setOnClickListener(pick)
        // 프로그램을 바꾸면(예: 카카오대리 ↔ 콜마너) 수수료도 다시 계산 — 직접 고친 수수료는 그대로
        program.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { fare.text = fare.text }
        })
        // 대리 / 탁송
        var kind = t?.kind?.ifEmpty { "대리" } ?: "대리"
        val kindRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun drawKind() {
            kindRow.removeAllViews()
            listOf("대리", "탁송").forEachIndexed { i, k ->
                kindRow.addView(smallButton(k, if (kind == k) (if (k == "탁송") 0xFFF5A623.toInt() else blue) else innerBg,
                    if (kind == k && k == "탁송") 0xFF1A1A1A.toInt() else white) { kind = k; drawKind() },
                    LinearLayout.LayoutParams(0, dp(50), 1f).apply { if (i > 0) leftMargin = dp(8) })
            }
        }
        drawKind()
        val viaFee = numEdit(t?.viaFee)
        val tip = numEdit(t?.tip)
        val commission = numEdit(t?.commission).apply { setTextColor(red) }
        val insurance = numEdit(t?.insurance)
        val transport = numEdit(t?.transport)
        val ride = numEdit(t?.ride)
        val tax = numEdit(t?.tax)
        var transportMode = t?.transportMode.orEmpty()
        // 톨비 [자동계산]: 위에 적힌 출발·경유·도착 주소로 길을 찾아 톨비를 넣는다
        val modeBtn = smallButton("자동계산", innerBg)
        modeBtn.setOnClickListener {
            val (o, vi, d) = Triple(origin.text.toString().trim(), via.text.toString().trim(), dest.text.toString().trim())
            if (o.isEmpty() || d.isEmpty()) { toast("출발지·도착지를 먼저 적어 주세요"); return@setOnClickListener }
            modeBtn.text = "계산 중…"
            Thread {
                val toll = runCatching { Route.tollFor(this, o, vi, d) }.getOrNull()
                runOnUiThread {
                    modeBtn.text = "자동계산"
                    if (toll == null) toast("톨비를 계산하지 못했어요 (주소·인터넷 확인)")
                    else { transport.setText(toll.toString()); toast(if (toll > 0) "톨비 ${won(toll)}원" else "톨비 없는 길이에요 (0원)") }
                }
            }.start()
        }
        fun add(e: EditText, n: Int) = e.setText(((e.text.toString().toIntOrNull() ?: 0) + n).toString())
        fun put(e: EditText, n: Int) = e.setText(n.toString())
        // 원천징수: (요금 + 경유비 − 수수료) 의 3.3% 또는 2.2% — 업체가 세금을 떼고 줄 때
        fun putTax(per1000: Int) {
            fun n(e: EditText) = e.text.toString().filter { it.isDigit() }.toIntOrNull() ?: 0
            put(tax, Math.round((n(fare) + n(viaFee) - n(commission)).coerceAtLeast(0) * per1000 / 1000.0).toInt())
        }
        tax33.setOnClickListener { putTax(33) }; tax22.setOnClickListener { putTax(22) }; tax0.setOnClickListener { put(tax, 0) }

        root.addView(card().apply {
            addView(formRow("요금", fare))
            addView(formRow("프로그램", programRow)); addView(programList)
            addView(formRow("종류", kindRow))
            addView(formDivider())
            addView(formRow("경유비", row(listOf(viaFee, smallButton("+1000", 0xFF1F3354.toInt(), blue) { add(viaFee, 1000) }, smallButton("+5000", 0xFF1F3354.toInt(), blue) { add(viaFee, 5000) }), weights = listOf(1.6f, 1f, 1f))))
            addView(formRow("팁", row(listOf(tip, smallButton("+1000", 0xFF1F3354.toInt(), blue) { add(tip, 1000) }, smallButton("+5000", 0xFF1F3354.toInt(), blue) { add(tip, 5000) }), weights = listOf(1.6f, 1f, 1f))))
            addView(formDivider())
            addView(formRow("수수료", row(listOf(commission, smallButton("0원", innerBg) { put(commission, 0) }), weights = listOf(2.6f, 1f))))
            addView(formRow("보험료", row(listOf(insurance, smallButton("1000", innerBg) { put(insurance, 1000) }, smallButton("5000", innerBg) { put(insurance, 5000) }), weights = listOf(1.6f, 1f, 1f))))
            addView(formRow("톨비", row(listOf(transport, modeBtn), weights = listOf(1.6f, 1.2f))))
            addView(formRow("교통비", row(listOf(ride, smallButton("+1000", 0xFF1F3354.toInt(), blue) { add(ride, 1000) }, smallButton("+5000", 0xFF1F3354.toInt(), blue) { add(ride, 5000) }), weights = listOf(1.6f, 1f, 1f))))
            addView(formRow("원천징수", row(listOf(tax, tax33, tax22, tax0), weights = listOf(1.6f, 1f, 1f, 1f)).also { taxRow = it })); drawTaxRate()
        })

        // ---- 메모 ----
        root.addView(sectionTitle("메모"))
        val memo = edit("특이사항 (예: 대기 20분, 우천)").apply { setText(t?.memo.orEmpty()) }
        root.addView(card().apply { addView(memo) })

        // ---- 정산 (아래 고정) ----
        val inTv = text("0", 20f, blue, bold = true)
        val outTv = text("0", 20f, red, bold = true)
        val netTv = text("0", 20f, white, bold = true)
        fun v(e: EditText) = e.text.toString().filter { it.isDigit() }.toIntOrNull() ?: 0
        fun recalc() {
            val i = v(fare) + v(viaFee) + v(tip)
            val o = v(commission) + v(insurance) + v(transport) + v(ride) + v(tax)
            inTv.text = won(i); outTv.text = won(o); netTv.text = won(i - o)
        }
        // 요금을 바꾸면 수수료 자동 계산 (수수료를 직접 고치기 전까지)
        var commissionTouched = t != null && t.commission != Store.autoCommission(this, t.program, t.fare)
        var settingCommission = false
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { recalc() }
        }
        listOf(viaFee, tip, insurance, transport, ride, tax).forEach { it.addTextChangedListener(watcher) }
        commission.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { if (!settingCommission) commissionTouched = true; recalc() }
        })
        fare.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (!commissionTouched) {
                    settingCommission = true
                    val c = Store.autoCommission(this@MainActivity, program.text.toString().trim(), v(fare))
                    commission.setText(if (c > 0) c.toString() else "0")
                    settingCommission = false
                }
                recalc()
            }
        })
        recalc()

        fun save(zeroCommission: Boolean) {
            if (zeroCommission) { settingCommission = true; commission.setText("0"); settingCommission = false }
            // 화면을 열어 둔 사이 기록된 것(운행 시작·종료 등)을 지우지 않게, 이 화면에 없는 값은 지금 저장된 것에서
            val t = t?.let { o -> Store.trips(this).firstOrNull { it.id == o.id } ?: o }
            Store.upsertTrip(this, Store.Trip(
                id = t?.id ?: System.currentTimeMillis(), time = cal.timeInMillis,
                origin = origin.text.toString().trim(), via = via.text.toString().trim(), dest = dest.text.toString().trim(),
                program = program.text.toString().trim(),
                fare = v(fare), viaFee = v(viaFee), tip = v(tip),
                commission = v(commission), insurance = v(insurance), transport = v(transport), transportMode = transportMode, ride = v(ride), tax = v(tax),
                memo = memo.text.toString().trim(), callKey = t?.callKey.orEmpty(),
                confirmed = true, pkg = t?.pkg.orEmpty(), kind = kind,
                recvArea = t?.recvArea.orEmpty(), recvLat = t?.recvLat ?: 0.0, recvLng = t?.recvLng ?: 0.0, solo = t?.solo.orEmpty(), rec = t?.rec ?: false, partner = t?.partner ?: false, homeCall = t?.homeCall ?: false, tcall = t?.tcall ?: false, startAt = t?.startAt ?: 0L, endAt = t?.endAt ?: 0L, corp = t?.corp ?: false,
            ))
            toast(if (t != null && !t.confirmed) "운행일지에 추가했어요" else "저장했어요")
            go(editBack)
        }

        footer.visibility = View.VISIBLE
        footer.setPadding(dp(16), dp(10), dp(16), dp(12))
        footer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(text("정산", 17f, white, bold = true), LinearLayout.LayoutParams(dp(56), WRAP_CONTENT))
            listOf(Triple("수입", inTv, blue), Triple("지출", outTv, red), Triple("순익", netTv, white)).forEach { (l, tv, _) ->
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(l, 12f, grey)); addView(tv)
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        })
        // 카카오·T맵(수수료 빠진 금액으로 들어오는 앱)이면 '수수료 0원 저장'은 필요 없다 (기사님 요청) → 버튼 숨김
        val zeroBtn = button("수수료 0원 저장", innerBg) { save(true) }
        fun updZero() { zeroBtn.visibility = if (program.text.toString().trim() in netApps) View.GONE else View.VISIBLE }
        updZero()
        program.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = updZero()
        })
        footer.addView(row(listOf(
            button("저장", blue) { save(false) },
            zeroBtn,
        ), weights = listOf(1.2f, 1f)))

        // 저장 전에 적던 내용: 화면이 새로 만들어져도 남게
        val fields = listOf(origin, via, dest, program, fare, viaFee, tip, commission, insurance, transport, ride, tax, memo)
        val snap = {
            Bundle().apply {
                putLong("id", t?.id ?: -1L); putLong("time", cal.timeInMillis); putString("kind", kind); putBoolean("touched", commissionTouched)
                putStringArrayList("f", ArrayList(fields.map { it.text.toString() })); putString("first", formFirst)
            }
        }
        formFirst = ""; formFirst = formSig(snap()); formSnap = snap; formSave = { save(false) }
        kept?.let { b ->
            b.getString("first")?.takeIf { it.isNotEmpty() }?.let { formFirst = it }
            cal.timeInMillis = b.getLong("time"); dateBtn.text = dFmt.format(cal.time); timeBtn.text = tFmt.format(cal.time); drawTaxRate()
            kind = b.getString("kind") ?: kind; drawKind()
            b.getStringArrayList("f")?.takeIf { it.size == fields.size }?.forEachIndexed { i, x -> if (fields[i].text.toString() != x) fields[i].setText(x) }
            // 요금을 도로 넣을 때 자동 계산된 수수료가 적던 수수료를 덮지 않게 한 번 더
            b.getStringArrayList("f")?.getOrNull(fields.indexOf(commission))?.let { if (commission.text.toString() != it) commission.setText(it) }
            commissionTouched = b.getBoolean("touched"); recalc()
        }
    }

    private fun sectionTitle(s: String) = text(s, 14f, grey, bold = true).apply { setPadding(dp(6), dp(6), 0, dp(6)) }

    private fun formRow(label: CharSequence, v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        addView(text(label, 15f, 0xFFBBBBC0.toInt(), bold = true).apply { gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(dp(80), WRAP_CONTENT))
        // 줄 간격을 좁게: 입력칸·버튼 높이 50 → 42
        fun slim(x: View) {
            if (x is EditText) { x.minHeight = dp(42); x.minimumHeight = dp(42); x.setPadding(dp(12), dp(6), dp(12), dp(6)) }
            else if (x is Button) { x.minHeight = dp(42); x.minimumHeight = dp(42) }
            else if (x is TextView) { x.minHeight = minOf(x.minHeight.takeIf { it > 0 } ?: dp(42), dp(42)); x.minimumHeight = 0 }
            if (x is android.view.ViewGroup) for (i in 0 until x.childCount) slim(x.getChildAt(i))
        }
        slim(v)
        // 이름과 입력칸 높이를 맞추려고 안쪽 위 여백을 없앤다
        if (v is LinearLayout && v.orientation == LinearLayout.HORIZONTAL) {
            for (i in 0 until v.childCount) (v.getChildAt(i).layoutParams as? LinearLayout.LayoutParams)?.topMargin = 0
        }
        addView(v, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun formDivider() = View(this).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(6) }
    }

    private fun numEdit(value: Int?) = edit("0").apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        if (value != null && value > 0) setText(value.toString())
    }

    private fun smallButton(label: String, color: Int, textColor: Int = white, onClick: (() -> Unit)? = null) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 15f; setTextColor(textColor); setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(50); minimumHeight = dp(50); setPadding(dp(4), 0, dp(4), 0)
        background = rounded(color, 12)
        if (onClick != null) setOnClickListener { onClick() }
    }

    /** 고르는 칸을 누르면 바로 아래로 펼쳐지는 목록. 고른 것은 파란 글자 + ✓ (기사님: "탭설정은 이런식으로", "모든 탭설정" — 창으로 따로 띄우지 않는다) */
    private fun <T> foldList(items: List<T>, sel: T?, name: (T) -> String, onPick: (T) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(0xFF2A2A2E.toInt(), 12, line)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        items.forEachIndexed { i, v ->
            if (i > 0) addView(View(this@MainActivity).apply { setBackgroundColor(line) },
                LinearLayout.LayoutParams(MATCH_PARENT, 1).apply { leftMargin = dp(14); rightMargin = dp(14) })
            addView(TextView(this@MainActivity).apply {
                text = name(v) + if (v == sel) "  ✓" else ""
                textSize = 16f; setTextColor(if (v == sel) blue else white)
                if (v == sel) setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(18), 0)
                minHeight = dp(46)
                setOnClickListener { onPick(v) }
            })
        }
    }

    /** 지금 펼쳐 둔 칸을 닫는 일 (한 번에 하나만 펼친다) */
    private var closePick: (() -> Unit)? = null
    /** 고르는 칸 하나: [0.7km ▼] → 누르면 아래로 목록, 고르면 닫힘. 화면 전체를 다시 그리지 않아 다른 칸에 쓰던 글이 그대로 남는다 */
    private fun <T> pickBox(items: List<T>, sel: () -> T, name: (T) -> String, open: Boolean = false, set: (T) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        fun draw(on: Boolean) {
            removeAllViews()
            addView(button(name(sel()) + "  " + if (on) "▲" else "▼", innerBg) {
                closePick?.invoke(); closePick = null
                if (!on) { draw(true); closePick = { draw(false) } }
            }.apply { background = rounded(innerBg, 12, line); gravity = Gravity.CENTER_VERTICAL or Gravity.START; setPadding(dp(18), 0, dp(18), 0) })
            if (on) addView(foldList(items, sel(), name) { closePick = null; set(it); draw(false) })
        }
        draw(open); if (open) closePick = { draw(false) }
    }

    private fun chip(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label; textSize = 12f; setTextColor(0xFFCCCCCC.toInt()); maxLines = 1; isSingleLine = true
        setPadding(dp(2), dp(8), dp(2), dp(8)); background = rounded(innerBg, 14, line)
        setOnClickListener { onClick() }
    }

    // ---------------- 직접 입력 ----------------
    private fun renderPaste() {
        setTop("직접 입력", true)
        root.addView(card().apply {
            addView(text("✍️ 문자·카톡으로 받은 콜 붙여넣기", 16f, white, bold = true))
            val et = edit("예) 출발: 수원시 권선구 권선로 308-5\n     도착: 대전 유성구 용산1로 99", multi = true)
            addView(et)
            addView(row(listOf(
                button("클립보드 붙여넣기", innerBg) {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    et.setText(cm.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity) ?: "")
                },
                button("분석하기", blue) { if (parseAndSet(et.text.toString(), "직접 입력")) go(Screen.CALL) },
            )))
        })
    }

    // ---------------- 설정 ----------------
    private fun renderSettings() {
        setTop("설정", true); closePick = null
        root.addView(if (serviceEnabled()) card().apply {
            addView(text("✅ 접근성(자동 읽기) 허용됨", 16f, white, bold = true))
        } else accessibilityWarning())

        // 말풍선(출/도) 표시 설정
        root.addView(card().apply {
            addView(text("말풍선(출/도) 표시", 16f, white, bold = true))
            addView(pickBox(listOf(0, 1, 2), { bubbleMode }, { listOf("항상", "대리 앱 볼 때만", "안 띄움")[it] }) { i ->
                bubbleMode = i
                CallReaderService.instance?.applyBubbleMode()
                toast(when (i) { 0 -> "말풍선을 항상 보여줘요"; 1 -> "대리 앱 화면에서만 보여줘요"; else -> "말풍선을 안 띄워요 (콜 읽기·기록은 계속)" })
            })
            addView(text("말풍선 보이는 시간", 15f, white, bold = true).apply { setPadding(0, dp(14), 0, 0) })
            val keeps = linkedMapOf(10 to "10초", 30 to "30초", 60 to "1분", 300 to "5분")
            addView(pickBox(keeps.keys.toList(), { bubbleKeepSec }, { keeps[it] ?: "${it}초" }) { sec ->
                bubbleKeepSec = sec
                toast("콜이 들어오면 말풍선을 ${keeps[sec]} 동안 보여줘요")
            })
            addView(button("새 콜일 때 진동: " + if (bubbleVibrate) "켜짐" else "꺼짐", if (bubbleVibrate) blue else innerBg) {
                bubbleVibrate = !bubbleVibrate
                toast(if (bubbleVibrate) "새 콜이 오면 짧게 진동해요" else "진동을 껐어요")
                render()
            })
            addView(button(
                "카카오T 대리 콜에도 말풍선 띄우기: " + if (kakaoBubble) "켜짐" else "꺼짐",
                if (kakaoBubble) blue else innerBg,
            ) {
                kakaoBubble = !kakaoBubble
                toast(if (kakaoBubble) "카카오 콜도 말풍선을 바꿔요" else "카카오 콜은 말풍선을 안 바꿔요 (목록·일지 기록은 계속)")
                render()
            })
        })

        root.addView(card().apply {
            addView(button("수락한 콜 바로 일지에 넣기: " + if (autoToLog) "켜짐" else "꺼짐", if (autoToLog) blue else innerBg) {
                autoToLog = !autoToLog
                toast(if (autoToLog) "수락한 콜이 바로 운행일지에 들어가요" else "자동운행기록에서 [일지에 추가]를 눌러야 들어가요")
                render()
            })
            addView(space(12))
            // 받은 콜 목록 자동 정리
            addView(text("받은 콜 목록 자동 정리", 16f, white, bold = true))
            addView(text("운행일지는 지워지지 않아요.", 12f, grey))
            addView(pickBox(listOf(0, 3, 7, 30), { callKeepDays }, { if (it == 0) "끔" else "${it}일" }) { d ->
                callKeepDays = d
                val n = Store.pruneOldCalls(this@MainActivity)
                toast(if (d == 0) "자동 정리 꺼짐" else "${d}일 지난 콜은 지워요" + if (n > 0) " (지금 ${n}개 지움)" else "")
            })
            addView(space(12))
            // 콜 수요지도(대리)에서 못 가는 먼 콜 빼기 (기사님: "직선거리 0.7로 하거나 설정에서 설정 가능하게")
            addView(text("콜 수요지도: 대리 손님까지 거리", 16f, white, bold = true))
            addView(pickBox(listOf(0.3, 0.5, 0.7, 1.0, 1.5, 2.0, 3.0, 0.0), { reachKm }, { if (it == 0.0) "제한없음" else Demand.kmText(it) }) { v ->
                reachKm = v; toast(if (v == 0.0) "먼 콜도 다 세요" else "${Demand.kmText(v)} 안의 콜만 세요")
            })
            addView(space(12))
            addView(text("하루가 바뀌는 시각", 16f, white, bold = true))
            addView(pickBox((0 until 24).toList(), { dayStartHour }, { "%02d시".format(it) }, open = hourOpen) { h -> dayStartHour = h; toast("%02d시에 하루가 바뀌어요".format(h)) })
            hourOpen = false
        })

        root.addView(card().apply {
            addView(text("고정비", 16f, white, bold = true))
            fun money(v: Int) = edit("0").apply { inputType = InputType.TYPE_CLASS_NUMBER; if (v > 0) setText(v.toString()) }
            val mf = money(monthFixed); val df = money(dayFixed)
            val bfs = BikeApps.all.map { it to money(Store.bikeFee(this@MainActivity, it.name)) }
            addView(row(listOf(
                LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; addView(text("월고정비 (원)", 13f, grey)); addView(mf) },
                LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; addView(text("일고정비 (원)", 13f, grey)); addView(df) },
            )))
            addView(text("🚲 자전거 월 구독료 (원)", 13f, grey).apply { setPadding(0, dp(10), 0, 0) })
            bfs.chunked(2).forEach { pair -> addView(row(pair.map { (b, e) ->
                LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; addView(text(b.name, 13f, grey)); addView(e) }
            })) }
            addView(button("고정비 저장", blue) {
                monthFixed = mf.text.toString().filter { it.isDigit() }.toIntOrNull() ?: 0
                dayFixed = df.text.toString().filter { it.isDigit() }.toIntOrNull() ?: 0
                bfs.forEach { (b, e) -> Store.setBikeFee(this@MainActivity, b.name, e.text.toString().filter { it.isDigit() }.toIntOrNull() ?: 0) }
                toast("월 ${won(monthFixed)}원 · 일 ${won(dayFixed)}원 · 자전거 ${won(bikeMonthly)}원 저장했어요"); render()
            })
            // 식비 넣기 켜기·끄기 (기사님 요청)
            addView(space(12))
            addView(button("🍚 식비 넣기: " + if (useFood) "켜짐" else "꺼짐", if (useFood) blue else innerBg) {
                useFood = !useFood
                toast(if (useFood) "홈에 식비 칸이 생기고 순익에서 식비를 빼요" else "식비 칸을 숨기고 순익에서 식비를 안 빼요 (넣어 둔 식비는 남아 있어요)")
                render()
            })
        })

        root.addView(card().apply {
            fun pick(list: List<App>, cur: List<App>, set: (List<App>) -> Unit) = row(list.map { a ->
                val on = a in cur
                button(a.label, if (on) blue else innerBg, white) {
                    set(when {
                        on && cur.size > 1 -> cur - a
                        on -> cur
                        cur.size >= 2 -> listOf(cur.last(), a)
                        else -> cur + a
                    })
                    render()
                }.apply { textSize = 13f; setPadding(0, 0, 0, 0) }
            })
            addView(text("길안내 앱 (각각 2개까지)", 13f, grey))
            addView(text("출발지까지 (🚶 도보 · 🚌 버스)", 15f, white, bold = true).apply { setPadding(0, dp(10), 0, 0) })
            addView(pick(App.values().filter { !it.nav }, originApps) { originApps = it })
            addView(text("도착지까지 (🚗 운행)", 15f, white, bold = true).apply { setPadding(0, dp(10), 0, 0) })
            addView(pick(App.values().toList(), navApps) { navApps = it })
        })

        root.addView(card().apply {
            addView(text("집 주소", 13f, grey))
            val home = edit("예) 경기 수원시 팔달구 효원로 241").apply { setText(homeAddress) }
            addView(home)
            // 집방향 표시(🏠, 도착지→집 시간): 끔 / 항상 / 시간 지정 — 홈 화면에서도 켜고 끌 수 있음
            addView(text("🏠 집방향 표시", 13f, grey).apply { setPadding(0, dp(10), 0, 0) })
            fun keepHome() { home.text.toString().trim().let { if (it != homeAddress) homeAddress = it } }
            addView(pickBox(listOf(0, 1, 2), { homeDirMode }, { listOf("끔", "항상", "시간 지정")[it] }) { m -> keepHome(); homeDirMode = m; homeHourOpen = null; render() })
            if (homeDirMode == 2) {
                fun pick(which: String, cur: Int) = button((if (which == "from") "시작 " else "끝 ") + "%02d시  ".format(cur) + if (homeHourOpen == which) "▲" else "▼", innerBg) {
                    keepHome(); homeHourOpen = if (homeHourOpen == which) null else which; render()
                }.apply { textSize = 15f; minHeight = dp(46); background = rounded(innerBg, 12, line) }
                addView(row(listOf(pick("from", homeDirFrom), pick("to", homeDirTo))))
                homeHourOpen?.let { which ->
                    val cur = if (which == "from") homeDirFrom else homeDirTo
                    addView(foldList((0 until 24).toList(), cur, { "%02d시".format(it) }) { h ->
                        keepHome(); if (which == "from") homeDirFrom = h else homeDirTo = h
                        homeHourOpen = null; render()
                    })
                }
            }
            addView(text("수수료율 (%)", 13f, grey).apply { setPadding(0, dp(10), 0, 0) })
            val rate = edit("20").apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(commissionRate.toString()) }
            addView(rate)
            addView(button("저장", blue) {
                homeAddress = home.text.toString().trim()
                // 집 위치를 미리 찾아 저장 → 받은 콜 목록의 '집방향' 표시가 바로 나옴
                Thread { Store.homePt(this@MainActivity) }.start()
                rate.text.toString().toIntOrNull()?.let { commissionRate = it }
                toast("저장했어요")
            })
            // 탁송 빨간 말풍선 기준
            addView(button("톨비 계산: " + if (hipass) "하이패스 요금" else "일반(현금) 요금", if (hipass) blue else innerBg) { hipass = !hipass; render() }.apply { textSize = 15f })
            addView(text("탁송 콜 빨간 말풍선 (시간당)", 13f, grey).apply { setPadding(0, dp(14), 0, 0) })
            addView(pickBox(listOf(0, 15000, 20000, 25000, 30000), { taksonRedHourly }, { if (it == 0) "끔" else "${won(it)}원 이상" }) { taksonRedHourly = it })
            // 요금이 '수수료 빠진 금액(실제수익)'으로 나오는 앱 → 수수료 0원
            addView(text("수수료가 이미 빠진 요금으로 나오는 앱", 13f, grey).apply { setPadding(0, dp(14), 0, 0) })
            addView(row(listOf("카카오대리", "T맵대리", "콜마너", "I-Driver").map { app ->
                val on = app in netApps
                smallButton((if (on) "✓" else "") + app.removeSuffix("대리"), if (on) blue else innerBg) {
                    netApps = if (on) netApps - app else netApps + app; render()
                }.apply { textSize = 13f }
            }))
            addView(button("이미 넣은 기록도 고치기 (위 앱들 수수료 0원)", innerBg) {
                val fix = Store.trips(this@MainActivity).filter { it.program in netApps && it.commission > 0 && it.commission == it.fare * commissionRate / 100 }
                if (fix.isEmpty()) { toast("고칠 기록이 없어요"); return@button }
                confirm("${fix.size}건의 수수료(자동 계산된 것만)를 0원으로 바꿀까요?\n직접 입력한 수수료는 그대로 둬요. 바뀌기 전 상태는 백업돼요.") {
                    fix.forEach { Store.upsertTrip(this@MainActivity, it.copy(commission = 0)) }
                    toast("${fix.size}건 고쳤어요"); render()
                }
            })
            // 카카오 키는 앱에 들어 있음 — 잘 되는지만 확인
            addView(button("🔑 카카오 연결 시험", innerBg) {
                toast("카카오에 물어보는 중…")
                Thread {
                    val r = Geo.testKey(kakaoKey)
                    runOnUiThread { if (!isFinishing) AlertDialog.Builder(this@MainActivity).setTitle("카카오 연결 시험").setMessage(r).setPositiveButton("확인", null).show() }
                }.start()
            })
        })

        // 운행일지 데이터 상태 + 백업에서 되살리기
        root.addView(card().apply {
            val all = Store.trips(this@MainActivity)
            addView(text("📒 운행일지 데이터", 16f, white, bold = true))
            addView(text("일지 ${all.count { it.confirmed }}건 · 일지에 안 넣은 자동운행기록 ${all.count { !it.confirmed }}건 · 휴지통 ${Store.trash(this@MainActivity).size}건", 14f, 0xFF7FB2FF.toInt()))
            addView(button("🗑 휴지통 (${Store.trash(this@MainActivity).size})", innerBg) { trashBack = Screen.SETTINGS; go(Screen.TRASH) })
            val pts = CallPoints.all(this@MainActivity)
            addView(text("📍 콜 포인트 기록 ${pts.size}건 (대기위치 ${pts.count { it.recvArea.isNotEmpty() }}건)", 13f, 0xFF7FB2FF.toInt()).apply { setPadding(0, dp(6), 0, 0) })
            addView(button("백업에서 되살리기", innerBg) {
                val list = Store.backups(this@MainActivity)
                if (list.isEmpty()) { toast("아직 백업이 없어요"); return@button }
                val names = list.map { "${it.label} · 일지 ${it.confirmed}건 · 자동 ${it.pending}건" }.toTypedArray()
                AlertDialog.Builder(this@MainActivity).setTitle("어느 때로 되살릴까요?").setItems(names) { _, i ->
                    confirm("${list[i].label} 백업에만 있는 기록을 지금 기록에 더할까요?\n(지금 기록은 그대로 남아요)") {
                        val n = Store.mergeBackup(this@MainActivity, list[i])
                        toast(if (n > 0) "${n}건을 되살렸어요" else "되살릴 기록이 없어요 (이미 다 있어요)")
                        render()
                    }
                }.show()
            })
        })

        root.addView(card().apply {
            addView(text("🛠 주소가 이상하거나 콜을 못 읽을 때", 16f, white, bold = true))
            val all = "[읽기 기록]\n" + Store.statusLog(this@MainActivity) + "\n\n" + Store.dumps(this@MainActivity).joinToString("\n\n") { (app, at, body) ->
                "[$app ${SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(at))}]\n$body"
            }
            addView(row(listOf(
                button(if (showDump) "숨기기" else "읽은 글자 보기", innerBg) { showDump = !showDump; render() },
                button("복사하기", innerBg) {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("dump", all))
                    toast("복사했어요")
                },
            )))
            if (showDump) addView(text(all.ifEmpty { "(아직 없음)" }, 11f, 0xFFCCCCCC.toInt()).apply { setTextIsSelectable(true) })
        })
    }

    private fun serviceEnabled(): Boolean {
        if (CallReaderService.instance != null) return true
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return list.contains("$packageName/") && list.contains("CallReaderService")
    }

    private fun accessibilityWarning() = card(0xFF3A1717.toInt()).apply {
        addView(text("⚠️ 자동 읽기(접근성)가 꺼져 있어요", 17f, white, bold = true))
        addView(text(
            "1) [접근성 설정 열기] → 설치된 앱 → '콜단지' 켜기\n" +
                "2) 회색으로 눌리지 않으면: [앱 정보 열기] → 오른쪽 위 ⋮ → '제한된 설정 허용' 후 1)번 다시",
            14f, white,
        ))
        addView(button("접근성 설정 열기", blue) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        addView(button("앱 정보 열기 (제한된 설정 허용)", innerBg) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
    }

    // =================== 도착시간 (도보 1순위) ===================
    private fun etaViews(): Pair<TextView, TextView> {
        val big = text("🚶 도보 시간 계산 중…", 21f, white, bold = true).apply {
            setPadding(dp(12), dp(10), dp(12), dp(2))
            background = rounded(0xFF22314A.toInt(), 10)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        }
        val small = text("", 14f, 0xFFD6E2F5.toInt()).apply {
            setPadding(dp(12), dp(2), dp(12), dp(10))
            background = rounded(0xFF22314A.toInt(), 10)
        }
        return big to small
    }

    private fun computeEta(c: CallInfo, big: TextView, small: TextView) {
        val again = View.OnClickListener { big.text = "🚶 다시 계산 중…"; computeEta(c, big, small) }
        big.setOnClickListener(again); small.setOnClickListener(again)
        Loc.current(this) { here ->
            Thread {
                val (o, d) = Geo.resolvePair(this, c.originQueries, c.destQueries, c.atCall(), c.directMin, allowArea = false)
                val walkKm = if (here != null && o != null) Route.straightKm(here, o) else null
                val drive1 = if (here != null && o != null) Route.drive(this, here, o) else null
                val leg2 = if (o != null && d != null) Route.drive(this, o, d) else null
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    val (b, s) = etaText(here, o, walkKm, drive1, leg2)
                    big.text = b; small.text = s
                }
            }.start()
        }
    }

    private fun dur(sec: Int): String {
        val m = (sec + 59) / 60
        return if (m >= 60) "${m / 60}시간 ${m % 60}분" else "${m}분"
    }

    private fun km(meters: Int) = if (meters < 1000) "${meters}m" else String.format(Locale.KOREA, "%.1fkm", meters / 1000.0)

    private fun etaText(here: Geo.Pt?, o: Geo.Pt?, walkKm: Double?, drive1: Route.Info?, leg2: Route.Info?): Pair<String, String> {
        val now = System.currentTimeMillis()
        val hm = SimpleDateFormat("HH:mm", Locale.KOREA)
        val big: String
        val sb = StringBuilder()
        var walkSec = 0
        if (walkKm != null) {
            // 걸어서 20분 이하면 도보, 넘으면 대중교통(대략)
            val t = Route.toOrigin(walkKm)
            walkSec = t.sec
            big = if (t.walk) "🚶 출발지까지 걸어서 ${dur(t.sec)}" else "🚌 출발지까지 대중교통 약 ${dur(t.sec)}"
            sb.append("   ${km((walkKm * 1250).toInt())} · ${hm.format(Date(now + t.sec * 1000L))} 도착")
            if (!t.walk) sb.append("  (🚶 걸어서 ${dur(Route.walkSec(walkKm))})")
            drive1?.let { sb.append("  (🚗 차로 ${dur(it.sec)})") }
            sb.append("\n")
        } else {
            big = if (here == null) "🚶 지금 위치를 몰라요" else "🚶 출발지 위치를 못 찾았어요"
            sb.append(if (here == null) "   위치 권한·GPS를 확인해 주세요\n" else "")
        }
        if (leg2 != null) {
            sb.append("🚗 출발지 → 도착지  ${km(leg2.meters)} · ${dur(leg2.sec)}")
            if (leg2.toll > 0) sb.append(" · 톨비 ${won(leg2.toll)}원")
            sb.append("\n🏁 도착지 도착 예정  ${hm.format(Date(now + (walkSec + leg2.sec) * 1000L))}")
            if (walkKm == null) sb.append(" (지금 출발지에서 출발 기준)")
        } else {
            sb.append("🏁 ${if (o == null) "출발지" else "도착지"} 위치를 못 찾아 도착 예정 시간은 계산 못 했어요")
        }
        if (leg2?.estimated != false) sb.append("\n※ 대략적인 시간이에요")
        return big to sb.toString()
    }

    /** 콜을 받았던 곳(대기위치). 같은 이름 동네가 여러 곳일 때 이 근처로 찾는다 */
    private fun CallInfo.atCall(): Geo.Pt? = if (recvLat != 0.0) Geo.Pt(recvLat, recvLng, "", "") else null

    // =================== 지도 동작 ===================
    private fun resolveAsync(queries: List<String>, done: (Geo.Pt?) -> Unit) {
        if (queries.isEmpty()) { done(null); return }
        Thread {
            val pt = Geo.resolve(this, queries)
            runOnUiThread { if (!isFinishing) done(pt) }
        }.start()
    }

    private fun appColor(a: App) = when (a) { App.KAKAO -> kakaoYellow; App.NAVER -> naverGreen; App.KAKAONAVI -> 0xFF2D7BF6.toInt(); App.TMAP -> 0xFFE6007E.toInt() }
    private fun appTextColor(a: App) = if (a == App.KAKAO) black else white

    private fun navigate(app: App, queries: List<String>, mode: Mode = Mode.CAR) {
        if (queries.isEmpty()) { toast("주소가 없어요"); return }
        resolveAsync(queries) { pt ->
            if (pt != null) MapLauncher.route(this, app, null, pt, mode)
            else { toast("정확한 위치를 못 찾아 지도 검색으로 엽니다"); MapLauncher.search(this, app, queries.first()) }
        }
    }

    /** 출발지 버튼 표시: 걸어갈 거리면 🚶, 아니면 🚌 (모르면 🚌) */
    private fun originIcon(c: CallInfo): String {
        val here = hereNow()
        val o = Geo.cachedOnly(this, c.originQueries)
        if (here != null && o != null) return if (Route.walkSec(Route.straightKm(here, o)) <= Route.WALK_LIMIT_MIN * 60) "🚶" else "🚌"
        if (c.walkMin > 0) return if (c.walkMin <= Route.WALK_LIMIT_MIN) "🚶" else "🚌"
        return "🚌"
    }

    /** 출발지까지: 걸어서 20분 이하면 도보 길안내, 넘으면 대중교통 (콜카드 도보 시간 → 없으면 내 위치로 계산) */
    private fun toOrigin(app: App, c: CallInfo) {
        if (c.originQueries.isEmpty()) { toast("주소가 없어요"); return }
        resolveAsync(c.originQueries) { pt ->
            if (pt == null) { toast("정확한 위치를 못 찾아 지도 검색으로 엽니다"); MapLauncher.search(this, app, c.originQueries.first()); return@resolveAsync }
            // 지금 내 위치 기준 (콜카드의 도보 시간은 콜이 왔을 때 기준이라 그다음)
            val here = hereNow()
            val walk = when {
                here != null -> Route.walkSec(Route.straightKm(here, pt)) <= Route.WALK_LIMIT_MIN * 60
                c.walkMin > 0 -> c.walkMin <= Route.WALK_LIMIT_MIN
                else -> false
            }
            MapLauncher.route(this, app, null, pt, if (walk) Mode.WALK else Mode.TRANSIT)
        }
    }

    private fun fullRoute(app: App, c: CallInfo) {
        resolveAsync(c.originQueries) { o ->
            resolveAsync(c.destQueries) { d ->
                if (o != null && d != null) {
                    // 왕복 콜: 출발 → 도착지(경유) → 다시 출발지 로 연다 (내비 앱은 지금 위치에서 도착지를 거쳐 출발지로)
                    if (c.roundTrip) Thread {
                        val vias = if (c.via.isBlank()) emptyList() else runCatching { Route.resolveVias(this, c.via) }.getOrDefault(emptyList())
                        runOnUiThread { toast("왕복: 도착지를 거쳐 출발지로 돌아오는 길로 엽니다"); MapLauncher.routeVia(this, app, o, vias + d, o) }
                    }.start()
                    // 경유지가 있으면 지도 앱에도 경유지를 넣어서 연다
                    else if (c.via.isBlank()) MapLauncher.route(this, app, o, d)
                    else Thread {
                        val vias = runCatching { Route.resolveVias(this, c.via) }.getOrDefault(emptyList())
                        runOnUiThread {
                            if (vias.isEmpty()) toast("경유지 위치를 못 찾아 출발→도착만 엽니다")
                            MapLauncher.routeVia(this, app, o, vias, d)
                        }
                    }.start()
                }
                else { toast("출발지/도착지 위치를 못 찾아 도착지만 엽니다"); navigate(app, c.destQueries) }
            }
        }
    }

    private fun goHome(app: App) {
        val home = homeAddress
        if (home.isBlank()) { toast("설정에서 집 주소를 먼저 저장해 주세요"); return }
        resolveAsync(CallParser.candidates(home).ifEmpty { listOf(home) }) { pt ->
            if (pt != null) MapLauncher.route(this, app, null, pt, Mode.TRANSIT)
            else MapLauncher.search(this, app, home)
        }
    }

    // =================== 작은 도우미들 ===================
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    private fun rounded(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radiusDp).toFloat()
        stroke?.let { setStroke(dp(1), it) }
    }

    private fun text(s: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun card(color: Int = cardBg, pad: Int = 16) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(pad), dp(if (pad == 0) 4 else 14), dp(pad), dp(if (pad == 0) 4 else 14))
        background = rounded(color, 18)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) }
    }

    private fun button(label: String, color: Int, textColor: Int = white, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 15f; setTextColor(textColor)
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(56)
        background = rounded(color, 12)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun pillButton(label: String, color: Int, textColor: Int, onClick: () -> Unit) =
        button(label, color, textColor, onClick).apply {
            textSize = 19f; minHeight = dp(60)
            background = rounded(color, 16, if (color == innerBg) line else null)
        }

    private fun row(views: List<View>, weights: List<Float>? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        isBaselineAligned = false
        views.forEachIndexed { i, v ->
            v.layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, weights?.getOrNull(i) ?: 1f).apply {
                topMargin = dp(8); if (i > 0) leftMargin = dp(10)
            }
            addView(v)
        }
    }

    private fun badge(s: String, color: Int, textColor: Int) = TextView(this).apply {
        text = s; textSize = 14f; setTextColor(textColor); setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(12), dp(4), dp(12), dp(4)); background = rounded(color, 14)
    }

    private fun iconBox(emoji: String) = TextView(this).apply {
        text = emoji; textSize = 22f; gravity = Gravity.CENTER; setTextColor(white); setTypeface(typeface, Typeface.BOLD)
        background = rounded(innerBg, 16)
        layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply { leftMargin = dp(84); rightMargin = dp(16) }
    }

    /** 집으로: 카카오맵 / 네이버지도 앱 아이콘을 눌러서 고르기 */
    private fun homeAppPicker() {
        var dlg: AlertDialog? = null
        fun appTile(pkg: String, name: String, app: App) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = rounded(innerBg, 16)
            val icon = iconCache.getOrPut(pkg) { runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull() }
            if (icon != null) addView(android.widget.ImageView(this@MainActivity).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(64), dp(64)))
            else addView(text(name.take(1), 30f, white, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(64), dp(64)))
            addView(text(name, 13f, grey).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
            setOnClickListener { dlg?.dismiss(); goHome(app) }
            contentDescription = "$name 으로 집까지 길안내"
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(8))
            addView(text("🏠 집으로", 18f, white, bold = true))
            addView(text(homeAddress, 13f, grey).apply { setPadding(0, 0, 0, dp(14)) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(appTile(MapLauncher.KAKAO, "카카오맵", App.KAKAO), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
                addView(appTile(MapLauncher.NAVER, "네이버지도", App.NAVER), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            })
        }
        dlg = AlertDialog.Builder(this).setView(body).setNegativeButton("닫기", null).show()
    }

    private fun homeDirText() = when (homeDirMode) {
        1 -> "켜짐 (항상)"
        2 -> "켜짐 (%02d시~%02d시)".format(homeDirFrom, homeDirTo)
        else -> "꺼짐"
    }

    // =================== 내 지도 메모 ===================
    private var memoWeb: android.webkit.WebView? = null
    private var memoFilter: String? = null   // null = 전체
    private var memoHere: Geo.Pt? = null
    /** 방금 저장한 글 — 화면을 다시 그릴 때 그 핀을 크게 보여 준다 */
    private var memoFocus: Long? = null
    private val memoIcons = mapOf("화장실" to "🚻", "쪽문" to "🚪", "기타" to "📍")
    private val memoColors = mapOf("화장실" to 0xFF3D85F0.toInt(), "쪽문" to 0xFF1BA94C.toInt(), "기타" to 0xFFF5A623.toInt())

    private fun memoJs(fit: Boolean): String {
        val day = SimpleDateFormat("MM.dd", Locale.KOREA)
        val arr = org.json.JSONArray(Store.memos(this).filter { memoFilter == null || it.kind == memoFilter }.map { m ->
            org.json.JSONArray(listOf(m.id.toString(), m.lat, m.lng, m.kind, m.text, day.format(Date(m.at))))
        })
        return "setMemos($arr,$fit);"
    }

    /** 지도에 내 위치·핀을 그리고, 십자(지도 가운데)나 현재 위치에 글을 쓴다. 글은 이 휴대폰에만 저장 */
    private fun renderMemo() {
        val all = Store.memos(this)
        setTop("내 지도 메모", true)
        root.setPadding(dp(12), dp(8), dp(12), dp(6))
        // 종류 고르기 (보기 거르기)
        root.addView(row((listOf<String?>(null) + Store.MEMO_KINDS).map { k ->
            val n = if (k == null) all.size else all.count { it.kind == k }
            val on = memoFilter == k
            smallButton((if (k == null) "전체" else "${memoIcons[k]} $k") + " $n", if (on) (memoColors[k] ?: blue) else innerBg, if (on && k == "기타") black else white) {
                memoFilter = k; render()
            }.apply { textSize = 13f; setPadding(0, 0, 0, 0) }
        }))
        val web = android.webkit.WebView(this)
        memoWeb = web
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.setBackgroundColor(0xFF1E1E21.toInt())
        web.setOnTouchListener { v, e ->
            if (e.action == android.view.MotionEvent.ACTION_DOWN) v.parent.requestDisallowInterceptTouchEvent(true)
            if (e.action == android.view.MotionEvent.ACTION_UP || e.action == android.view.MotionEvent.ACTION_CANCEL) v.parent.requestDisallowInterceptTouchEvent(false)
            false
        }
        var loaded = false
        var pending = ""
        fun js(code: String) { if (loaded) web.evaluateJavascript(code, null) else pending += code }
        val host = "appassets.androidplatform.net"
        web.settings.userAgentString = web.settings.userAgentString + " DaeriNavi/" + versionName()
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldInterceptRequest(view: android.webkit.WebView, req: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                if (req.url.host != host) return null
                val path = req.url.path.orEmpty().removePrefix("/assets/")
                val mime = when {
                    path.endsWith(".html") -> "text/html"
                    path.endsWith(".js") -> "application/javascript"
                    path.endsWith(".css") -> "text/css"
                    path.endsWith(".png") -> "image/png"
                    else -> "application/octet-stream"
                }
                return runCatching { android.webkit.WebResourceResponse(mime, "utf-8", assets.open(path)) }.getOrNull()
            }
            override fun onPageFinished(view: android.webkit.WebView, url: String) { loaded = true; if (pending.isNotEmpty()) { view.evaluateJavascript(pending, null); pending = "" } }
        }
        // 지도 → 앱: 글 고치기 / 십자 위치 받기
        web.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface fun edit(id: String) { runOnUiThread { Store.memos(this@MainActivity).firstOrNull { it.id.toString() == id }?.let { askMemo(it.lat, it.lng, it) } } }
            @android.webkit.JavascriptInterface fun picked(lat: Double, lng: Double) { runOnUiThread { askMemo(lat, lng, null) } }
            @android.webkit.JavascriptInterface fun noLoc() { runOnUiThread { toast("내 위치를 아직 몰라요 (위치 권한·GPS 확인)") } }
        }, "App")
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        web.loadUrl("https://$host/assets/memo.html?dark=" + (if (dark) "1" else "0") + kakaoJsKey.takeIf { it.isNotBlank() }?.let { "&kakao=" + Uri.encode(it) }.orEmpty())
        // 처음엔 내 위치로, 모르면 핀들이 다 보이게
        Loc.lastPt(this, 10)?.let { memoHere = it }
        val known = memoHere ?: Loc.lastPt(this)
        val focus = memoFocus; memoFocus = null
        js(memoJs(known == null && focus == null))
        known?.let { js("setMe(${it.lat},${it.lng},${focus == null});") }
        focus?.let { js("showMemo('$it');") }
        // 내 위치 점은 계속 따라오고(글쓰기도 그 자리에), 지도는 처음 한 번만 맞춘다 — 핀을 보는 중에 지도가 움직이면 불편함
        var first = focus == null
        followMe({ memoWeb === web }) { here ->
            js("setMe(${here.lat},${here.lng},${first && (known == null || Geo.kmBetween(known, here) > 1)});"); first = false
        }
        // 지도 높이: 화면에서 위 제목·버튼, 아래 글쓰기 버튼을 뺀 나머지
        val h = (resources.displayMetrics.heightPixels - dp(240)).coerceAtLeast(dp(260))
        root.addView(android.widget.FrameLayout(this).apply {
            background = rounded(innerBg, 16); clipToOutline = true
            addView(web, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, h).apply { topMargin = dp(8) })
        // 아래 고정: 글쓰기
        footer.visibility = View.VISIBLE
        footer.setPadding(dp(12), dp(8), dp(12), dp(10))
        footer.addView(row(listOf(
            button("📍 현재위치에 글쓰기", blue) {
                val here = memoHere ?: Loc.lastPt(this)
                if (here != null) askMemo(here.lat, here.lng, null)
                else { toast("내 위치 찾는 중…"); Loc.current(this) { p -> if (p != null) { memoHere = p; askMemo(p.lat, p.lng, null) } else toast("내 위치를 못 찾았어요. 지도 가운데(＋)에 써 주세요") } }
            }.apply { textSize = 15f },
            button("＋ 지도 가운데에 글쓰기", innerBg) { web.evaluateJavascript("pickCenter();", null) }.apply { textSize = 15f },
        )))
    }

    // ---------------- 콜 수요지도 (쌓인 콜로 동네 등급) ----------------
    private var demandWeb: android.webkit.WebView? = null
    private var demandTakson = false
    private var demandSlot = Demand.Slot.ALL
    private var demandWeek = Demand.Week.ALL
    private var demandShown = 10
    /** 요일·시간을 지금에 맞춰 저절로 고른다. 손으로 고르면 꺼지고, 홈에서 다시 들어오면 켜진다 */
    private var demandAuto = true
    /** 지도나 목록에서 고른 동네 (지도 아래에 길찾기 버튼이 나온다) */
    private var demandPick = ""
    /** 목록을 등급순 대신 내 위치에서 가까운 순으로 */
    private var demandNear = false
    /** 수요지도에 모임 기사들의 콜까지 같이 볼지 */
    private var demandTogether = false
    private val gradeColors = mapOf('S' to red, 'A' to 0xFFF08C00.toInt(), 'B' to 0xFF2F80ED.toInt(), 'C' to 0xFF6B7785.toInt())

    @android.annotation.SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun renderDemand() {
        setTop("콜 수요지도", true)
        root.setPadding(dp(12), dp(4), dp(12), dp(12))
        // 폰에 있는 콜은 모두: 받은 콜 목록에만 남아 있는 콜도 넣고 센다
        runCatching { CallPoints.importCalls(this, Store.history(this)) }
        val group = if (Share.ready) Share.group(this) else null
        if (group == null) demandTogether = false
        fun load() = CallPoints.all(this).let { if (demandTogether && group != null) Share.merge(group.code, it, Share.others(this)) else it }
        var pts = load()
        Loc.lastPt(this, 10)?.let { memoHere = it }   // 전에 이 화면을 열었던 자리가 아니라 지금 자리부터
        var drawnAt: Geo.Pt? = null   // 거리·목록을 마지막으로 셈한 자리
        var sent = ""                 // 지도에 마지막으로 보낸 동네들
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val state = text("", 13f, 0xFFF5A623.toInt()).apply { visibility = View.GONE; setPadding(dp(4), dp(6), dp(4), 0) }

        val web = android.webkit.WebView(this)
        demandWeb = web
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.setBackgroundColor(0xFF1E1E21.toInt())
        web.setOnTouchListener { v, e ->
            if (e.action == android.view.MotionEvent.ACTION_DOWN) v.parent.requestDisallowInterceptTouchEvent(true)
            if (e.action == android.view.MotionEvent.ACTION_UP || e.action == android.view.MotionEvent.ACTION_CANCEL) v.parent.requestDisallowInterceptTouchEvent(false)
            false
        }
        var loaded = false
        var pending = ""
        fun js(code: String) { if (loaded) web.evaluateJavascript(code, null) else pending += code }
        val host = "appassets.androidplatform.net"
        web.settings.userAgentString = web.settings.userAgentString + " DaeriNavi/" + versionName()
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldInterceptRequest(view: android.webkit.WebView, req: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                if (req.url.host != host) return null
                val path = req.url.path.orEmpty().removePrefix("/assets/")
                val mime = when {
                    path.endsWith(".html") -> "text/html"
                    path.endsWith(".js") -> "application/javascript"
                    path.endsWith(".css") -> "text/css"
                    path.endsWith(".png") -> "image/png"
                    else -> "application/octet-stream"
                }
                return runCatching { android.webkit.WebResourceResponse(mime, "utf-8", assets.open(path)) }.getOrNull()
            }
            override fun onPageFinished(view: android.webkit.WebView, url: String) { loaded = true; if (pending.isNotEmpty()) { view.evaluateJavascript(pending, null); pending = "" } }
        }
        web.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface fun noLoc() { runOnUiThread { toast("내 위치를 아직 몰라요 (위치 권한·GPS 확인)") } }
            @android.webkit.JavascriptInterface fun picked(name: String) { runOnUiThread { if (demandWeb === web) onPick(name) } }
        }, "App")
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        web.loadUrl("https://$host/assets/demand.html?dark=" + (if (dark) "1" else "0") + kakaoJsKey.takeIf { it.isNotBlank() }?.let { "&kakao=" + Uri.encode(it) }.orEmpty())

        // 고른 동네까지 길찾기 (기사님: "가까운 콜지 클릭하면 지도앱으로 경로 검색 가능하게")
        val pick = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var shown: Demand.Result? = null
        fun drawPick() {
            pick.removeAllViews()
            shown?.let { r -> (r.graded + r.few).firstOrNull { it.name == demandPick } }?.let { pick.addView(demandRoute(it)) } ?: run { demandPick = "" }
        }
        onPick = { demandPick = it; drawPick() }

        var folded = ""   // 펼쳐 둔 목록 (반경·시간·요일)
        var rest = emptyList<View>()   // 목록에서 셋째 줄부터 (지도 높이를 잴 때 뺀다)
        val wide = resources.configuration.screenWidthDp >= 600
        val frame = android.widget.FrameLayout(this).apply {
            tag = "demandMap"
            background = rounded(innerBg, 16); clipToOutline = true
            addView(web, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, (resources.displayMetrics.heightPixels * if (wide) 0.62f else 0.53f).toInt().coerceAtLeast(dp(260))).apply { topMargin = dp(8) }
        }
        // 지도는 남는 자리를 다 쓴다 (기사님: "불필요한거 지웠으면 지도를 늘려야지"): 화면 높이 − 단추 줄 − 아래 목록(두 줄까지).
        // 목록을 펼치거나 동네를 눌러 길찾기 칸이 생겨도 지도 크기는 그대로 둔다
        fun fitMap() {
            val room = scroll.height; val w = scroll.width - root.paddingLeft - root.paddingRight
            if (folded.isNotEmpty() || room <= 0 || w <= 0) return
            fun high(v: View): Int { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); return v.measuredHeight }
            val below = high(body) - rest.sumOf { it.measuredHeight } + if (rest.isEmpty()) 0 else dp(14)
            // 딱 맞으면 그대로 (밀 것이 없게), 목록이 길어 지도가 작아지겠으면 지도를 먼저 키우고 목록은 밀어서 본다
            val fit = room - root.paddingTop - root.paddingBottom - high(head) - dp(8) - below
            val big = (room * if (wide) 0.70f else 0.60f).toInt()
            val h = (if (rest.isEmpty() && fit >= big * 0.94f) fit else maxOf(fit, big)).coerceAtLeast(dp(260))
            if (h != frame.layoutParams.height) { frame.layoutParams.height = h; frame.requestLayout() }
        }
        // 고르는 줄만 다시 그리고 지도는 그대로 둔다 (누를 때마다 지도를 새로 열면 느림)
        fun draw(fit: Boolean) {
            head.removeAllViews(); body.removeAllViews(); rest = emptyList()
            fun seg(label: String, on: Boolean, color: Int, pick: () -> Unit) = smallButton(label, if (on) color else innerBg, if (on) white else grey) { if (!on) { pick(); demandShown = 10; draw(true) } }
                .apply { minHeight = dp(46); minimumHeight = dp(46); setPadding(0, 0, 0, 0) }
            // 대리와 탁송은 요금이 달라서 절대 섞지 않는다 (기사님 요청)
            head.addView(row(listOf(
                seg("대리", !demandTakson, blue) { demandTakson = false }.apply { textSize = 17f },
                seg("탁송", demandTakson, 0xFFE07B00.toInt()) { demandTakson = true }.apply { textSize = 17f },
            )))
            // 누구 콜로 볼지: 모임에 안 들어갔으면 [다 같이]가 모임 들어가기 화면으로 간다
            val who = listOf("내 콜만", if (group == null) "다 같이 (모임 들어가기)" else "다 같이 — ${group.name} ${group.members}명") + (if (group != null) listOf("모임 설정") else emptyList())
            // 내 위치를 모르면 반경을 못 재니 전체를 보여준다
            val here = memoHere ?: Loc.lastPt(this)
            drawnAt = here
            val around = here?.takeIf { demandKm > 0 }
            fun km(a: Demand.Area) = here?.let { Geo.kmBetween(it, Geo.Pt(a.lat, a.lng, "", "")) }
            // 요일·시간은 지금에 맞춘다 (손으로 고르기 전까지)
            val nowSlot = Demand.nowSlot(); val nowWeek = Demand.nowWeek(dayStartHour)
            if (demandAuto) { demandSlot = nowSlot; demandWeek = nowWeek }
            fun inside(a: Demand.Area) = around == null || km(a)!! <= demandKm
            val best = Demand.best(pts, demandTakson, demandSlot, demandWeek, dayStartHour, reachKm, ::inside)
            val r = best.r
            // 단추 셋이 한 줄, 누르면 바로 아래로 목록이 펼쳐진다 (설정의 '하루가 바뀌는 시각'과 같은 방식). 한 번에 하나만 펼친다
            val lists = LinkedHashMap<String, View>()
            val picks = ArrayList<View>()
            fun <T> fold(id: String, label: String, all: Boolean, items: List<T>, name: (T) -> String, sel: T, set: (T) -> Unit) {
                val open = folded == id
                val mark = android.text.SpannableString("$label " + if (open) "▲" else "▼").apply { setSpan(android.text.style.RelativeSizeSpan(0.7f), length - 1, length, 0) }
                picks += smallButton("", innerBg, if (all) grey else 0xFF7FB2FF.toInt()) { folded = if (open) "" else id; draw(false) }.apply {
                    text = mark; textSize = 14f; maxLines = 1; minHeight = dp(42); minimumHeight = dp(42); background = rounded(innerBg, 12, if (open) blue else line); setPadding(0, 0, 0, 0)
                }
                if (open) lists[id] = foldList(items, sel, name) { folded = ""; set(it); demandShown = 10; draw(true) }
            }
            fold("km", if (demandKm > 0) "반경 ${Demand.kmText(demandKm)}" else "거리 전체", demandKm == 0.0, listOf(1.0, 3.0, 5.0, 10.0, 20.0, 0.0), { if (it > 0) "반경 ${Demand.kmText(it)}" else "거리 전체" }, demandKm) { demandKm = it }
            if (Share.ready) fold("who", if (demandTogether) "다 같이" else "내 콜만", !demandTogether, who, { it }, who[if (demandTogether) 1 else 0]) {
                val i = who.indexOf(it)
                if (i == 2 || (i == 1 && group == null)) root.post { go(Screen.SHARE) } else { demandTogether = i == 1; pts = load() }
            }
            fold("slot", demandSlot.label, demandSlot == Demand.Slot.ALL, Demand.Slot.values().toList(), { it.label + if (it == nowSlot) " (지금)" else "" }, demandSlot) { demandSlot = it; demandAuto = false }
            fold("week", demandWeek.label, demandWeek == Demand.Week.ALL, Demand.Week.values().toList(), { it.label + if (it == nowWeek) " (오늘)" else "" }, demandWeek) { demandWeek = it; demandAuto = false }
            picks.chunked(if (picks.size > 3) 2 else 3).forEach { head.addView(row(it)) }
            lists.values.forEach { head.addView(it) }

            // 이동하면서 다시 셈할 때 동네가 그대로면 동그라미를 다시 그리지 않는다 (깜빡임 방지)
            val areas = Demand.js(r, demandTakson, fit && around == null)
            if (fit || areas != sent) { js(areas); sent = areas }
            js(if (around != null) "around(${around.lat},${around.lng},$demandKm,$fit);" else "around(0,0,0,false);")
            shown = r
            drawPick()
            if (demandPick.isNotEmpty()) js("keepArea(${Demand.quote(demandPick)});")

            if (r.total == 0) {
                body.addView(card().apply {
                    addView(text(if (pts.none { it.takson == demandTakson }) "아직 쌓인 ${if (demandTakson) "탁송" else "대리"} 콜이 없어요." else "고른 시간·요일에는 콜이 없어요.", 15f, grey).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)) })
                })
                fitMap()
                return
            }
            val graded = r.graded.filter(::inside); val few = r.few.filter(::inside)
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), 0, dp(8))
                addView(text(if (demandTakson) "탁송이 많이 나오는 동네" else "기다리기 좋은 동네", 16f, white, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                // 누를 때마다 등급순 ↔ 가까운순
                if (graded.size > 1) addView(text(if (demandNear) "⇅ 가까운순" else "⇅ 등급순", 13f, if (demandNear) 0xFF7FB2FF.toInt() else grey, bold = true).apply {
                    maxLines = 1; gravity = Gravity.CENTER; background = rounded(innerBg, 10, line); setPadding(dp(10), dp(7), dp(10), dp(7))
                    setOnClickListener { if (here == null && !demandNear) toast("내 위치를 아직 몰라요 (위치 권한·GPS 확인)") else { demandNear = !demandNear; demandShown = 10; draw(false) } }
                })
            })
            // 고른 요일·시간의 콜이 모자란 동네는 더 넓은 기록으로 등급을 매긴다 → 무엇으로 매겼는지 알려준다
            val wider = graded.count { !it.own }
            if (wider > 0) {
                val (what, used) = when {
                    best.slot != demandSlot && best.week != demandWeek -> "" to "모든 요일·시간으로"
                    best.slot != demandSlot -> "${demandSlot.label} " to "하루 전체로"
                    else -> "${demandWeek.label} " to "모든 요일로"
                }
                body.addView(text(what + if (wider == graded.size) "콜이 모자라서 $used 매긴 등급이에요." else "콜이 모자란 ${wider}곳은 $used 매겼어요.", 13f, 0xFFF5A623.toInt()).apply { setPadding(dp(4), 0, dp(4), dp(6)) })
            }
            // 반경 안에 등급 난 곳이 없으면 가장 가까운 곳 셋을 대신 보여준다
            val none = graded.isEmpty() && r.graded.isNotEmpty()
            if (none) body.addView(text("반경 ${Demand.kmText(demandKm)} 안에는 등급 난 동네가 없어요. 가장 가까운 곳이에요.", 14f, 0xFFF5A623.toInt()).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
            if (r.graded.isNotEmpty()) body.addView(card(pad = 0).apply {
                (if (none) r.graded.sortedBy { km(it) }.take(3) else if (demandNear && here != null) graded.sortedBy { km(it) } else graded).take(demandShown).forEachIndexed { i, a ->
                    if (i > 0) addView(divider())
                    addView(demandRow(a, a.sub, km(a)) { onPick(a.name); js("showArea(${Demand.quote(a.name)});"); scroll.smoothScrollTo(0, 0) })
                }
                if (graded.size > demandShown) {
                    addView(divider())
                    addView(text("더 보기 (${graded.size - demandShown}곳)", 15f, 0xFF7FB2FF.toInt(), bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(13), 0, dp(13)); setOnClickListener { demandShown += 20; draw(false) } })
                }
                rest = (3 until childCount).map { getChildAt(it) }   // 동네 두 줄 + 사이 줄 다음부터
            })
            // 셈법 설명 글은 두지 않는다 (기사님: "이런 설명은 안넣어도 될것 같은데"). 화면이 평소와 다르게 나올 때만 까닭을 한 줄
            val why = when {
                demandKm > 0 && here == null -> "내 위치를 아직 몰라서 전체를 보여줘요."
                r.graded.size in 1 until Demand.MIN_AREAS -> "견줄 동네가 ${Demand.MIN_AREAS}곳은 있어야 등급이 나와요."
                else -> null
            }
            if (why != null) body.addView(text(why, 12f, grey).apply { setPadding(dp(4), 0, dp(4), 0) })
            fitMap()
        }

        root.addView(head)
        root.addView(frame)
        root.addView(pick)
        root.addView(state)
        root.addView(body)
        draw(true)
        // 화면 크기가 정해지거나 바뀌면(분할 화면 등) 다시 맞춘다
        scroll.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                if (demandWeb !== web || frame.parent !== root) { v.removeOnLayoutChangeListener(this); return }
                if (b - t != ob - ot || r - l != or - ol) v.post { if (frame.parent === root) fitMap() }
            }
        })
        (memoHere ?: Loc.lastPt(this))?.let { js("setMe(${it.lat},${it.lng},false);") }
        followMe({ demandWeb === web }) { here ->
            js("moveMe(${here.lat},${here.lng});")
            // 처음 알았으면 지도부터 맞추고, 그 뒤로는 100m 움직일 때마다 거리·목록만 다시 (고르는 목록을 펼쳐 둔 동안은 기다림)
            val from = drawnAt
            if (from == null) draw(true) else if (folded.isEmpty() && Geo.kmBetween(from, here) > 0.1) draw(false)
        }
        // 전에 다른 도시로 잘못 저장된 출발지를 새 규칙으로 다시 찾는다 (한 번만, 화면을 보는 동안 뒤에서)
        Demand.fixPlaces(this, { n, all ->
            runOnUiThread { if (demandWeb === web) { state.visibility = View.VISIBLE; state.text = "전에 저장된 위치 다시 확인하는 중… $n / $all" } }
        }) { changed ->
            runOnUiThread {
                if (demandWeb !== web || isFinishing) return@runOnUiThread
                pts = load()
                state.text = "틀리게 저장됐던 위치 ${changed}개를 바로잡았어요"
                state.visibility = if (changed > 0) View.VISIBLE else View.GONE
                draw(true)
            }
        }
    }

    private var onPick: (String) -> Unit = {}

    /** 내 위치에서 "350m" / "1.2km" / "24km" */
    private fun farText(km: Double) = when { km < 1 -> "${(km * 100).toInt() * 10}m"; km < 10 -> "%.1fkm".format(km); else -> "%.0fkm".format(km) }

    /** 고른 동네까지 길찾기 칸: [S] 인계동까지 / 1.2km · 도보 약 20분 / [카카오맵][네이버지도] (설정에서 고른 '출발지까지' 앱) */
    private fun demandRoute(a: Demand.Area) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = rounded(0xFF1F3354.toInt(), 14); setPadding(dp(14), dp(6), dp(8), dp(6))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        val km = (memoHere ?: Loc.lastPt(this@MainActivity))?.let { Geo.kmBetween(it, Geo.Pt(a.lat, a.lng, "", "")) }
        // 걸어서 20분 안이면 도보, 넘으면 대중교통 (출발지 버튼과 같은 기준)
        val go = km?.let { Route.toOrigin(it) }
        val mode = if (go?.walk == true) "🚶" else "🚌"
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("${a.short} 길찾기", 16f, white, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(text(if (km == null) "콜이 가장 몰린 자리로 안내" else "직선 ${farText(km)} · $mode 약 ${durText(go!!.sec * 1000L)}", 13f, 0xFFB9C7DD.toInt()).apply { maxLines = 2; setPadding(0, 0, 0, 0) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        originApps.forEach { app ->
            addView(navBtn(app.pkg, mode, app.short, appColor(app), appTextColor(app)) {
                MapLauncher.route(this@MainActivity, app, null, Geo.Pt(a.lat, a.lng, a.short, ""), if (go?.walk == true) Mode.WALK else Mode.TRANSIT)
            }, LinearLayout.LayoutParams(dp(68), dp(48)).apply { leftMargin = dp(6) })
        }
        originModeLabels.clear()   // 콜 화면의 🚶/🚌 표시와 섞이지 않게
    }

    // ---------------- 콜 같이 보기 (모임) ----------------
    private fun renderShare() {
        setTop("콜 같이 보기", true)
        val g = Share.group(this)
        if (g == null) {
            root.addView(card().apply {
                addView(text("아는 기사끼리 콜을 모아서 봐요", 18f, white, bold = true))
                addView(text("모임에 들어가면 여럿이 받은 콜로 수요지도 등급이 나와요.", 14f, grey))
                val code = edit("초대 번호 8자리").apply { inputType = InputType.TYPE_CLASS_NUMBER; textSize = 20f; gravity = Gravity.CENTER; (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14) }
                addView(code)
                addView(button("모임 들어가기", blue) {
                    val c = Share.cleanCode(code.text.toString())
                    if (c == null) toast("초대 번호 숫자 8개를 넣어 주세요") else shareSoon()
                })
                addView(button("새 모임 만들기", innerBg) { shareSoon() })
            })
        } else {
            root.addView(card().apply {
                addView(text(g.name, 20f, white, bold = true))
                addView(text("기사 ${g.members}명 · 모인 콜 ${won(g.calls)}개", 15f, grey))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = rounded(innerBg, 12); setPadding(dp(14), dp(10), dp(10), dp(10))
                    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text("초대 번호", 12f, grey)); addView(text(g.codeText, 22f, white, bold = true).apply { maxLines = 1 })
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(smallButton("초대 보내기", blue) {
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "콜단지 '${g.name}' 초대 번호: ${g.codeText}\n콜단지 → 콜 수요지도 → 다 같이 에서 넣으세요."), "초대 보내기"))
                    }.apply { textSize = 14f; setPadding(dp(14), 0, dp(14), 0) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                })
                addView(button("내 콜 보내기: " + if (g.send) "켜짐" else "꺼짐", if (g.send) blue else innerBg) { Share.save(this@MainActivity, g.copy(send = !g.send)); render() })
                if (g.sentAt > 0) addView(text("마지막으로 보낸 때 ${SimpleDateFormat("M.d HH:mm", Locale.KOREA).format(Date(g.sentAt))}", 12f, grey).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
            })
        }
        root.addView(card().apply {
            fun line(mark: String, color: Int, title: String, body: String) {
                addView(text("$mark  $title", 15f, color, bold = true)); addView(text(body, 14f, 0xFFD0D3D8.toInt()).apply { setPadding(0, dp(2), 0, dp(10)); setLineSpacing(dp(3).toFloat(), 1f) })
            }
            line("○", 0xFF7BD88F.toInt(), "보내는 것", "출발 동네, 콜 받은 동네, 손님까지 거리\n시각, 요금, 대리/탁송\n겹친 콜을 거르는 번호 (주소는 안 보임)")
            line("✕", red, "안 보내는 것", "손님 전화번호, 상세 주소, 도착지\n운행일지, 수입, 내 이름, 내 정확한 위치")
        })
        if (g != null) root.addView(button("모임 나가기 (보낸 콜도 지우기)", innerBg, red) { confirm("모임에서 나가고 내가 보낸 콜도 지울까요?\n내 폰에 있는 콜과 운행일지는 그대로 남아요.") { shareSoon() } })
    }

    /** 서버를 만들기 전 (미리보기) */
    private fun shareSoon() = toast("모임 서버를 준비하고 있어요")

    /** 등급 목록 한 줄: [S] 영통동 (수원시 영통구)  23콜 / 평균 요금 · 많이 나오는 시간 */
    private fun demandRow(a: Demand.Area, sub: String, km: Double?, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(9), dp(16), dp(9))
        setOnClickListener { onClick() }
        addView(text(a.grade?.toString() ?: "–", 19f, white, bold = true).apply {
            gravity = Gravity.CENTER; setPadding(0, 0, 0, 0); background = rounded(gradeColors[a.grade] ?: 0xFF4A4A52.toInt(), 10)
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0)
            addView(text(android.text.SpannableString("${a.short}  " + listOf(km?.let(::farText).orEmpty(), a.city).filter { it.isNotEmpty() }.joinToString(" · ")).apply {
                setSpan(android.text.style.RelativeSizeSpan(0.72f), a.short.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(android.text.style.ForegroundColorSpan(grey), a.short.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, a.short.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }, 18f, white).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, 0, 0, 0) })
            if (sub.isNotEmpty()) addView(text(sub, 13f, grey).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(1), 0, 0) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.END
            if (!demandTakson) addView(text("시간당", 12f, grey).apply { setPadding(0, 0, 0, 0) })
            addView(text(if (demandTakson) "${a.n}콜" else "%.1f콜".format(a.perHour), 18f, white, bold = true).apply { maxLines = 1; setPadding(0, 0, 0, 0) })
        })
    }

    /** 글쓰기 / 고치기 창: 종류(화장실·쪽문·기타) + 글. 고칠 때는 [삭제]도 */
    private fun askMemo(lat: Double, lng: Double, old: Store.Memo?) {
        var kind = old?.kind ?: memoFilter ?: Store.MEMO_KINDS[0]
        val et = edit("예) 1층 상가 화장실, 비번 1234*", multi = true).apply { setText(old?.text.orEmpty()) }
        val kindRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun draw() {
            kindRow.removeAllViews()
            Store.MEMO_KINDS.forEach { k ->
                val on = k == kind
                kindRow.addView(smallButton("${memoIcons[k]} $k", if (on) memoColors[k]!! else innerBg, if (on && k == "기타") black else white) { kind = k; draw() }
                    .apply { textSize = 14f; minHeight = dp(42); minimumHeight = dp(42) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = dp(4) })
            }
        }
        draw()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
            addView(kindRow); addView(et)
        }
        val b = AlertDialog.Builder(this).setTitle(if (old == null) "📌 여기에 글쓰기" else "📌 글 고치기").setView(box)
            .setPositiveButton("저장") { _, _ ->
                val t = et.text.toString().trim()
                val m = Store.Memo(old?.id ?: System.currentTimeMillis(), lat, lng, kind, t.ifEmpty { kind }, old?.at ?: System.currentTimeMillis())
                Store.saveMemo(this, m)
                if (memoFilter != null && memoFilter != kind) memoFilter = null
                memoFocus = m.id
                toast("저장했어요"); render()
            }
            .setNegativeButton("닫기", null)
        if (old != null) b.setNeutralButton("삭제") { _, _ -> confirm("이 글을 지울까요?") { Store.deleteMemo(this, old.id); toast("지웠어요"); render() } }
        b.show()
    }

    /** 홈 화면: 🏠 집방향 표시 [켜기/끄기] — 켜면 설정에서 고른 방식(항상 / 시간 지정)으로 */
    private fun homeDirRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(iconBox("🧭"))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, 0, 0)
            addView(text("집방향 표시", 18f, white, bold = true))
            addView(text(homeDirText() + if (homeAddress.isBlank()) " · 설정에 집 주소 필요" else "", 13f, if (homeDirMode != 0) 0xFF7FD4A0.toInt() else grey))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val on = homeDirMode != 0
        addView(button(if (on) "끄기" else "켜기", if (on) innerBg else blue, white) {
            homeDirMode = if (on) 0 else homeDirLastOn
            toast("집방향 표시 " + homeDirText()); render()
        }.apply { textSize = 15f; minHeight = dp(44); background = rounded(if (on) innerBg else blue, 12, if (on) line else null) },
            LinearLayout.LayoutParams(dp(84), WRAP_CONTENT))
    }

    private fun menuItem(emoji: String, label: String, badgeText: String?, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setOnClickListener { onClick() }
        addView(iconBox(emoji))
        addView(text(label, 18f, white, bold = true).apply { setPadding(dp(16), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (badgeText != null) addView(badge(badgeText, red, white).apply {
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(10) }
        })
        addView(text("›", 26f, grey))
    }

    /** 출발(파란 점) / 도착(빨간 점) 두 줄 */
    private fun addressBox(c: CallInfo, oneLine: Boolean = false) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, dp(4))
        val o = c.originDisplay.ifEmpty { c.originRaw.replace('\n', ' ') }.ifEmpty { "(없음)" }
        val d = c.destDisplay.ifEmpty { c.destRaw.replace('\n', ' ') }.ifEmpty { "(없음)" }
        listOfNotNull(dot(blue, "●  $o"), c.via.takeIf { it.isNotBlank() }?.let { dot(0xFFF5A623.toInt(), "●  $it 경유") }, dot(red, "●  $d")).forEach { s ->
            addView(text(s, 15f, white).apply {
                if (oneLine) { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(1), 0, dp(1)) }
            })
        }
    }

    /** 맨 앞 ● 만 색칠 */
    private fun dot(color: Int, s: String) = android.text.SpannableString(s).apply {
        setSpan(android.text.style.ForegroundColorSpan(color), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun totalsRow(income: Int, expense: Int, showNet: Boolean = true) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
        setPadding(0, dp(2), 0, 0)
        val cols = mutableListOf(Triple("수입", income, blue), Triple("지출", expense, red))
        if (showNet) cols += Triple("순익", income - expense, white)
        cols.forEach { (label, v, color) ->
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(label, 13f, grey).apply { includeFontPadding = false })
                // 아주 좁은 화면·큰 글씨에서만 글자를 줄여 한 줄에
                addView(FitRow(this@MainActivity).apply { addView(text(won(v), 20f, color, bold = true).apply { includeFontPadding = false; maxLines = 1 }) },
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (label != "순익") rightMargin = dp(6) })
        }
    }

    /** 처음 기록한 날(운행 또는 출근). 앱을 쓰기 전 날까지 고정비를 빼지 않게. 기록이 없으면 오늘 (render 할 때마다 새로 찾음) */
    private var feeStartCache: String? = null
    private fun feeStart(): String = feeStartCache ?: listOfNotNull(
        Store.trips(this).filter { it.confirmed && it.time > 0 }.minOfOrNull { it.time }?.let { dayKey(it) },
        Store.workDays(this).minOrNull(),
        dayKey(System.currentTimeMillis()),
    ).min().also { feeStartCache = it }

    /**
     * 고정비(일고정비 + 월고정비 하루 몫)를 빼는 날 = 처음 기록한 날부터 오늘까지 날마다.
     * 기사님: "고정비는 일을 하든 안하든 빼야되" (12/10 "일 안해도 고정비는 계속 내는거야").
     * 아직 안 온 날은 안 뺀다 (그날 콜을 미리 적어 둔 날은 뺀다)
     */
    private fun feeDay(list: List<Store.Trip>, key: String) =
        list.isNotEmpty() || (key >= feeStart() && key <= dayKey(System.currentTimeMillis()))

    /** 월고정비·자전거 구독료의 그날 몫 */
    private fun monthShare(key: String): Int = runCatching {
        dayShare(monthFixed + bikeMonthly, key.substring(8).toInt(), java.time.YearMonth.parse(key.take(7)).lengthOfMonth())
    }.getOrDefault(0)

    /** 그날 운행과 따로 나가는 돈을 항목별로: 일고정비 + 월고정비 하루 몫 + 교통비(버스·택시 등) + 식비 (0원은 뺌) */
    private fun dayFixParts(list: List<Store.Trip>, key: String): List<Pair<String, Int>> {
        val fee = feeDay(list, key)
        val share = if (bikeMonthly > 0 && monthFixed > 0) "월고정비·자전거 하루몫" else if (bikeMonthly > 0) "자전거 하루몫" else "월고정비 하루몫"
        return listOf(
            "일고정비" to if (fee) dayFixed else 0,
            share to if (fee) monthShare(key) else 0,
            "교통비" to Store.transitSum(this, key),
            "식비" to Store.foodSum(this, key),
        ).filter { it.second > 0 }
    }
    private fun dayFix(list: List<Store.Trip>, key: String) = dayFixParts(list, key).sumOf { it.second }

    private val transitModes = listOf("버스", "지하철", "시외버스", "기차", "택시", "킥보드", "기타")
    /** 교통수단마다 자주 쓰는 금액 버튼 */
    private val transitPresets = mapOf(
        "버스" to listOf(1650, 1000, 5000), "지하철" to listOf(1550, 1000, 5000), "시외버스" to listOf(1000, 5000, 10000),
        "기차" to listOf(1000, 5000, 10000), "택시" to listOf(1000, 5000, 10000), "킥보드" to listOf(500, 1000, 5000), "기타" to listOf(1000, 5000, 10000),
    )

    private val foodModes = listOf("점심", "저녁", "야식", "커피·음료", "간식", "기타")
    private val foodPresets = mapOf(
        "점심" to listOf(1000, 5000, 10000), "저녁" to listOf(1000, 5000, 10000), "야식" to listOf(1000, 5000, 10000),
        "커피·음료" to listOf(500, 1000, 5000), "간식" to listOf(500, 1000, 5000), "기타" to listOf(1000, 5000, 10000),
    )

    /** 교통비(food=true면 식비) 넣기: 교통수단은 누르면 아래로 펼쳐지는 목록에서 고르고, 그 아래에 금액 칸·버튼·그 교통수단으로 넣은 내역 */
    private fun askTransit(dayKeyStr: String, title: String? = null, startMode: String? = null, openList: Boolean = false, after: (() -> Unit)? = null, food: Boolean = false) {
        val kind = if (food) "food" else "transit"
        val word = if (food) "식비" else "교통비"
        val modes = if (food) foodModes else transitModes
        val presets = if (food) foodPresets else transitPresets
        @Suppress("NAME_SHADOWING") val title = title ?: if (food) "🍚 식비" else "🚌 교통비"
        var mode = startMode ?: modes[0]
        val et = edit("0").apply { inputType = InputType.TYPE_CLASS_NUMBER; gravity = Gravity.CENTER; textSize = 22f }
        fun add(n: Int) = et.setText(((et.text.toString().toIntOrNull() ?: 0) + n).toString())
        var dlg: AlertDialog? = null
        val had = Store.transit(this, dayKeyStr, kind)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var open = openList
        fun draw() {
            // 고른 교통수단 한 줄 — 누르면 아래로 목록이 펼쳐지고, 고르면 닫힌다 (설정의 '하루가 바뀌는 시각'과 같은 방식)
            tabs.removeAllViews()
            fun label(m: String) = m + had.count { it.mode == m }.let { n -> if (n > 0) "  (${n}건)" else "" }
            tabs.addView(button(label(mode) + "  " + if (open) "▲" else "▼", innerBg) { open = !open; draw() }
                .apply { background = rounded(innerBg, 12, line); gravity = Gravity.CENTER_VERTICAL or Gravity.START; setPadding(dp(18), 0, dp(18), 0) })
            if (open) tabs.addView(foldList(modes, mode, ::label) { m -> mode = m; open = false; draw() })
            // 탭 아래: 금액 버튼 + 이 교통수단으로 넣은 내역
            panel.removeAllViews()
            panel.addView(row(presets[mode].orEmpty().map { n -> smallButton("+" + won(n), 0xFF1F3354.toInt(), blue) { add(n) } }))
            val mine = had.withIndex().filter { it.value.mode == mode }
            if (mine.isNotEmpty()) {
                panel.addView(text("오늘 넣은 $mode (누르면 지움)", 12f, grey).apply { setPadding(0, dp(10), 0, dp(2)) })
                val hm = SimpleDateFormat("HH:mm", Locale.KOREA)
                mine.forEach { (i, x) ->
                    panel.addView(text("${hm.format(Date(x.at))}  ${won(x.amount)}원   ✕", 15f, white).apply {
                        setPadding(0, dp(5), 0, dp(5))
                        setOnClickListener { Store.removeTransit(this@MainActivity, dayKeyStr, i, kind); dlg?.dismiss(); render(); askTransit(dayKeyStr, title, mode, false, after, food) }
                    })
                }
            }
            if (had.isNotEmpty()) panel.addView(text((if (mine.isNotEmpty()) "$mode ${won(mine.sumOf { it.value.amount })}원 · " else "") + "전체 합계 ${won(had.sumOf { it.amount })}원", 13f, 0xFF7FD4A0.toInt(), bold = true).apply { setPadding(0, dp(6), 0, 0) })
        }
        draw()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
            addView(tabs)
            addView(et)
            addView(panel)
        }
        dlg = AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("넣기") { _, _ ->
                et.text.toString().filter { it.isDigit() }.toIntOrNull()?.takeIf { it > 0 }?.let { Store.addTransit(this, dayKeyStr, it, mode, kind); toast("$word ${won(it)}원 ($mode) 넣었어요") }
                render(); after?.invoke()
            }
            .setNegativeButton(if (after != null) "없음" else "닫기") { _, _ -> render(); after?.invoke() }
            .show()
    }

    /** 운행일지: 년·월 고르기 창 (년 · 월 돌리개 + [이번 달]) */
    private fun pickLogMonth() {
        val nowYear = Calendar.getInstance().get(Calendar.YEAR)
        val firstYear = minOf(2020, logMonth.get(Calendar.YEAR))
        val years = (firstYear..nowYear + 1).toList()
        // 가운데 글자에도 '년'·'월'이 붙도록 글자 목록으로 (setFormatter 는 처음에 숫자만 보이는 문제가 있음)
        val yp = android.widget.NumberPicker(this).apply {
            minValue = 0; maxValue = years.size - 1; displayedValues = years.map { "${it}년" }.toTypedArray()
            value = years.indexOf(logMonth.get(Calendar.YEAR)).coerceAtLeast(0)
            wrapSelectorWheel = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val mp = android.widget.NumberPicker(this).apply {
            minValue = 1; maxValue = 12; displayedValues = (1..12).map { "${it}월" }.toTypedArray()
            value = logMonth.get(Calendar.MONTH) + 1
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(8), dp(16), 0)
            addView(yp, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = dp(12) })
            addView(mp, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        AlertDialog.Builder(this).setTitle("📅 몇 년 몇 월로 갈까요?").setView(box)
            .setPositiveButton("이동") { _, _ ->
                logMonth = (logMonth.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.YEAR, years[yp.value]); set(Calendar.MONTH, mp.value - 1) }
                render()
            }
            .setNeutralButton("이번 달") { _, _ -> logMonth = bizToday(); render() }
            .setNegativeButton("닫기", null)
            .show()
    }

    /** 홈 "오늘 합계" 아래: "지출에 일고정비·교통비 N원 포함" */
    private fun fixedNote(parts: List<Pair<String, Int>>): View? =
        if (parts.isEmpty()) null else text("지출에 ${parts.joinToString("·") { it.first }} ${won(parts.sumOf { it.second })}원 포함", 12f, grey).apply { includeFontPadding = false; setPadding(0, dp(2), 0, 0) }

    /**
     * 화면 아래 합계 칸: 제목·콜 수와 수입/지출/순익만. 나머지는 [상세보기] 창에
     * (기사님: "이 밑에 있는 상세는 상세보기로 해서 넣어주면 어때? 지금은 너무 조잡해").
     * [fixed] = 콜과 따로 나가는 돈(고정비·교통비·식비)의 항목별 금액
     */
    private fun summaryBlock(title: String, list: List<Store.Trip>, fixed: List<Pair<String, Int>> = emptyList()) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val more = list.isNotEmpty() || fixed.isNotEmpty()
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            // 제목·콜 수는 남는 칸 안에서만 (좁은 화면에서도 [상세보기]가 밀려나지 않게)
            addView(FitRow(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(title, 18f, white, bold = true).apply { maxLines = 1 })
                addView(badge("${list.size}콜", 0xFF1F3354.toInt(), blue).apply {
                    maxLines = 1
                    layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(10) }
                })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (more) addView(text("상세보기 ›", 14f, white, bold = true).apply {
                maxLines = 1; setPadding(dp(14), dp(7), dp(12), dp(7)); background = rounded(0xFF2A3550.toInt(), 16, 0xFF43557F.toInt())
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) })
        })
        addView(totalsRow(list.sumOf { it.income }, list.sumOf { it.expense } + fixed.sumOf { it.second }))
        // 합계 칸 아무 데나 눌러도 열린다
        if (more) setOnClickListener { showCard(scroll = false) { dlg -> summaryDetail(title, list, fixed) { dlg.dismiss() } } }
    }

    /** [상세보기] 창: 탁송·대리 표 + 수입에서 순익까지 영수증처럼 한 줄씩 + 실제 운행 시간. 길면 가운데만 스크롤 (제목·[닫기]는 늘 보임) */
    private fun summaryDetail(title: String, list: List<Store.Trip>, fixed: List<Pair<String, Int>>, onClose: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardBg, 18, line)
        // 펼친 화면은 세로가 짧다 → 줄 간격을 좁혀 스크롤 없이 한눈에
        val wide = resources.configuration.screenWidthDp > 600
        val vPad = dp(if (wide) 2 else 3)
        setPadding(dp(20), dp(if (wide) 14 else 18), dp(20), dp(if (wide) 12 else 16)); clipToPadding = false
        val amber = 0xFFF5A623.toInt(); val green = 0xFF7FD4A0.toInt()
        val body = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        fun rule(gap: Int) = body.addView(View(this@MainActivity).apply { setBackgroundColor(line) },
            LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply { topMargin = dp(if (wide) gap * 2 / 3 else gap); bottomMargin = topMargin })
        // 왼쪽 이름, 오른쪽 끝 맞춤 금액
        fun item(label: CharSequence, value: String, color: Int, size: Float = 16f, labelColor: Int = 0xFFCFCFD4.toInt(), bold: Boolean = false) = body.addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, vPad, 0, vPad)
            addView(text(label, size, labelColor, bold = bold).apply { includeFontPadding = false }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(text(value, size, color, bold = true).apply { maxLines = 1; includeFontPadding = false })
        })
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(text(title, 19f, white, bold = true))
            addView(badge("${list.size}콜", 0xFF1F3354.toInt(), blue).apply {
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(10) }
            })
        })
        // 스크롤 막대는 숫자를 가리지 않게 오른쪽 여백에
        addView(android.widget.ScrollView(this@MainActivity).apply {
            setPadding(0, 0, dp(14), 0); scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY; addView(body)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f).apply { rightMargin = -dp(14) })
        rule(12)
        // 탁송·대리 따로: 콜 순익 = 콜마다 드는 돈(수수료·보험료·톨비·원천징수)만 뺀 금액
        if (list.isNotEmpty()) {
            fun cols(a: String, b: String, c: String, size: Float, color: Int, bold: Boolean) = body.addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false; setPadding(0, vPad, 0, vPad)
                listOf(a to 1.2f, b to 1f, c to 1f).forEachIndexed { i, (t, w) ->
                    addView(FitRow(this@MainActivity).apply {
                        gravity = if (i == 0) Gravity.START else Gravity.END
                        addView(text(t, size, color, bold = bold).apply { maxLines = 1; includeFontPadding = false })
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, w).apply { if (i > 0) leftMargin = dp(8) })
                }
            })
            cols("", "매출", "콜 순익", 13f, grey, false)
            val (tak, dae) = list.partition { it.isTakson }
            for ((name, l, color) in listOf(Triple("🚚 탁송", tak, amber), Triple("🚗 대리", dae, white)))
                if (l.isNotEmpty()) cols("$name ${l.size}콜", won(l.sumOf { it.income }), won(l.sumOf { it.net }), 16f, color, true)
            rule(10)
        }
        // 수입 − 콜마다 드는 돈 = 콜 순익, 콜 순익 − 고정비·교통비·식비 = 순익
        // 받은 팁은 수입에 이미 들어 있으므로 줄을 따로 만들지 않고 "수입" 옆에 작게 (기사님: "팁 받은건 표시가 안되네?")
        val tips = list.sumOf { it.tip }
        item(if (tips <= 0) "수입" else android.text.SpannableString("수입  팁 ${won(tips)} 포함").apply {
            setSpan(android.text.style.RelativeSizeSpan(0.82f), 2, length, 0); setSpan(android.text.style.ForegroundColorSpan(0xFF7FB2FF.toInt()), 2, length, 0)
        }, won(list.sumOf { it.income }), blue)
        listOf("톨비" to list.sumOf { it.transport }, "콜 교통비" to list.sumOf { it.ride }, "수수료" to list.sumOf { it.commission }, "보험료" to list.sumOf { it.insurance }, "원천징수" to list.sumOf { it.tax })
            .filter { it.second > 0 }.forEach { (n, v) -> item(n, "-" + won(v), red) }
        if (list.isNotEmpty() && fixed.isNotEmpty()) { rule(6); item("콜 순익", won(list.sumOf { it.net }), white, labelColor = white, bold = true) }
        fixed.forEach { (n, v) -> item(n, "-" + won(v), red) }
        rule(6)
        item("순익", won(list.sumOf { it.net } - fixed.sumOf { it.second }), white, size = 20f, labelColor = white, bold = true)
        // 실제 운행 시간 (시작·종료를 둘 다 읽은 기록만)
        list.filter { it.driveMin > 0 }.takeIf { it.isNotEmpty() }?.let { l ->
            val m = l.sumOf { it.driveMin }
            rule(10)
            item("⏱ 실제 운행 (${l.size}콜)", durText(m * 60_000L), green)
            item("⏱ 시간당", won((l.sumOf { it.net } * 60L / m).toInt()) + "원", green)
        }
        addView(button("닫기", 0xFF34343A.toInt()) { onClose() }.apply { minHeight = dp(50); minimumHeight = dp(50) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
    }

    /** "⏱ 20:50 ~ 21:25 (35분)" — 대리 앱에서 읽은 실제 운행 시각. 모르면 null */
    private fun driveLine(t: Store.Trip): String? {
        if (t.startAt == 0L && t.endAt == 0L) return null
        val hm = SimpleDateFormat("HH:mm", Locale.KOREA)
        return "⏱ " + (if (t.startAt > 0) hm.format(Date(t.startAt)) else "?") + " ~ " + (if (t.endAt > 0) hm.format(Date(t.endAt)) else "운행 중") +
            if (t.driveMin > 0) " (${t.driveMin}분)" else ""
    }

    private fun confirm(msg: String, onYes: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg)
            .setPositiveButton("확인") { _, _ -> onYes() }
            .setNegativeButton("취소", null).show()
    }

    private fun edit(hint: String, multi: Boolean = false) = EditText(this).apply {
        this.hint = hint; setHintTextColor(0xFF777777.toInt()); setTextColor(white); textSize = 15f
        gravity = if (multi) Gravity.TOP or Gravity.START else Gravity.CENTER_VERTICAL or Gravity.START
        if (multi) { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; minLines = 3 }
        else inputType = InputType.TYPE_CLASS_TEXT
        background = rounded(0xFF2A2A2E.toInt(), 10)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        minHeight = dp(50)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
    }
}

/**
 * 주소 맞춤: 칸 폭이 정해질 때(onMeasure) 18 → 15까지 줄여서 한 줄이 되면 그 크기,
 * 그래도 길면 15로 두 줄(낱말 단위로 끊김, 최대 3줄). 글자가 잘려 안 보이는 일이 없다.
 */
class FitAddrText(ctx: android.content.Context, private val addr: String, private val twoLine: String) : TextView(ctx) {
    private var lastW = -1
    init { text = addr; textSize = 18f; maxLines = 2 }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && w > 0 && w != lastW) {
            lastW = w
            val dm = resources.displayMetrics
            val pnt = android.text.TextPaint(paint)
            var chosen = -1f
            var sp = 18f
            while (sp >= 15f) {
                pnt.textSize = sp * dm.scaledDensity
                if (android.text.StaticLayout.Builder.obtain(addr, 0, addr.length, pnt, w).build().lineCount == 1) { chosen = sp; break }
                sp -= 1f
            }
            if (chosen > 0) { text = addr; maxLines = 1; paint.textSize = chosen * dm.scaledDensity; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, chosen) }
            else { text = twoLine; maxLines = 3; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f) }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** 최대 너비가 있는 가로 줄 (넓은 화면에서 버튼이 너무 벌어지지 않게) */
/**
 * 콜 상세 맨 아래: 왼쪽 출발지 / 오른쪽 도착지 — 주소 + [⌖][카카오][네이버].
 * 칸이 넓으면(폴드 펼친 화면 등) 버튼을 주소 바로 옆(첫 줄 높이)에, 좁으면(일반 폰) 주소 아래에.
 * 두 칸의 버튼은 늘 같은 높이에 나란히.
 */
class AddrNavBlock(ctx: android.content.Context, private val oAddr: View, private val dAddr: View, private val oNav: View, private val dNav: View) : android.view.ViewGroup(ctx) {
    private val den = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * den).toInt()
    /** 버튼이 주소 옆에 있는지 (넓은 화면) */
    var inline = false; private set
    private var addrTop = 0
    private var navTop = 0
    init { addView(oAddr); addView(dAddr); addView(oNav); addView(dNav) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val colW = (w - dp(16)) / 2
        val navW = minOf(colW, dp(140))
        // 주소 칸이 150dp 이상 남을 때만 옆으로 (좁은 폰에서 주소가 한 글자씩 꺾이지 않게)
        inline = colW - navW - dp(8) >= dp(150)
        val un = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val navSpec = MeasureSpec.makeMeasureSpec(navW, MeasureSpec.EXACTLY)
        oNav.measure(navSpec, un); dNav.measure(navSpec, un)
        val aSpec = MeasureSpec.makeMeasureSpec(if (inline) colW - navW - dp(8) else colW, MeasureSpec.AT_MOST)
        oAddr.measure(aSpec, un); dAddr.measure(aSpec, un)
        // 두 줄로 꺾인 주소는 칸 끝까지 차지하므로, 가장 긴 줄 너비로 줄여서 버튼이 주소에 바로 붙게
        if (inline) for (a in listOf(oAddr, dAddr)) {
            val lay = (a as? TextView)?.layout ?: continue
            if (lay.lineCount < 2) continue
            val widest = (0 until lay.lineCount).maxOf { lay.getLineWidth(it) }
            val tw = kotlin.math.ceil(widest).toInt() + a.paddingLeft + a.paddingRight
            if (tw < a.measuredWidth) a.measure(MeasureSpec.makeMeasureSpec(tw, MeasureSpec.EXACTLY), un)
        }
        val navH = maxOf(oNav.measuredHeight, dNav.measuredHeight)
        val addrH = maxOf(oAddr.measuredHeight, dAddr.measuredHeight)
        val h = if (inline) {
            // 버튼 가운데 = 주소 첫 줄 가운데
            val first = (oAddr as? TextView)?.let { it.paddingTop + it.lineHeight / 2 } ?: (addrH / 2)
            addrTop = dp(2) + maxOf(0, navH / 2 - first); navTop = dp(2) + maxOf(0, first - navH / 2)
            maxOf(addrTop + addrH, navTop + navH)
        } else {
            addrTop = dp(2); navTop = addrTop + addrH + dp(6)
            navTop + navH
        }
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val colW = (r - l - dp(16)) / 2
        listOf(oAddr to oNav, dAddr to dNav).forEachIndexed { i, (a, n) ->
            val x = i * (colW + dp(16))
            a.layout(x, addrTop, x + a.measuredWidth, addrTop + a.measuredHeight)
            val nx = if (inline) x + a.measuredWidth + dp(8) else x
            n.layout(nx, navTop, nx + n.measuredWidth, navTop + n.measuredHeight)
        }
    }
}

class MaxWidthRow(ctx: android.content.Context, private val maxW: Int) : LinearLayout(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val spec = if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && w > maxW)
            MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.EXACTLY)
        else if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.EXACTLY)
        else MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        super.onMeasure(spec, heightMeasureSpec)
    }
}

/** 가로로 늘어놓은 작은 표시(글자)들이 칸 너비를 넘으면, 잘리지 않도록 글자·여백을 같은 비율로 줄여서 다 보이게 하는 줄 */
class FitRow(ctx: android.content.Context) : LinearLayout(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (w > 0 && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            fun need(): Int {
                var n = 0
                for (k in 0 until childCount) getChildAt(k).let { v ->
                    v.measure(free, free)
                    n += v.measuredWidth + ((v.layoutParams as? LayoutParams)?.let { it.leftMargin + it.rightMargin } ?: 0)
                }
                return n
            }
            // 글자 폭은 픽셀로 반올림돼서 비율만큼 딱 줄지 않을 때가 있다 → 다 들어갈 때까지 되풀이 (원래의 55%까지만)
            var n = need(); var total = 1f
            while (n > w && total > 0.56f) {
                val f = (w.toFloat() / n * 0.98f).coerceAtLeast(0.55f / total)
                total *= f
                for (k in 0 until childCount) (getChildAt(k) as? android.widget.TextView)?.let { t ->
                    t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.textSize * f)
                    t.setPadding((t.paddingLeft * f).toInt(), t.paddingTop, (t.paddingRight * f).toInt(), t.paddingBottom)
                    (t.layoutParams as? LayoutParams)?.let { lp -> lp.leftMargin = (lp.leftMargin * f).toInt() }
                }
                n = need()
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/**
 * 앞 콜 운행이 끝난 뒤 다음 콜을 잡을 때까지 (기사님: "전 콜 끝나고 다음콜 잡을때까지 시간을 알려줘야지" — 전에는 받은 시각끼리 빼서 운행 시간까지 들어갔음).
 * 끝난 시각을 모르거나, 운행 중에 다음 콜을 잡았으면 null (안 보임)
 */
internal fun nextGap(prev: Store.Trip, next: Store.Trip): String? = if (prev.endAt > 0) gapText(prev.endAt, next.time) else null

/** 두 시각 사이 간격 글자. 1분도 안 되면 null */
internal fun gapText(from: Long, to: Long): String? {
    val m = to / 60_000 - from / 60_000   // 화면에 보이는 시:분끼리 뺀 값과 같게
    if (m < 1) return null
    return "다음 콜까지 " + listOf(if (m >= 60) "${m / 60}시간" else "", if (m % 60 > 0) "${m % 60}분" else "").filter { it.isNotEmpty() }.joinToString(" ")
}

/** 월고정비 [monthly]원 가운데 [day]일에 뺄 몫 ([days]일인 달). 한 달 치를 다 더하면 [monthly]와 1원도 안 틀리게 반올림 차이는 말일에 더한다 */
internal fun dayShare(monthly: Int, day: Int, days: Int): Int {
    if (monthly <= 0) return 0
    val one = (monthly + days / 2) / days
    return if (day < days) one else (monthly - one * (days - 1)).coerceAtLeast(0)
}
