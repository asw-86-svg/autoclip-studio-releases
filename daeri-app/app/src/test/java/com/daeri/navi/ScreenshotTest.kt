package com.daeri.navi

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.view.View
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 실제 앱 화면을 그려서 PNG 로 저장한다 (올리기 전에 눈으로 확인용).
 * SCREENSHOTS=1 gradle testDebugUnitTest --tests '*ScreenshotTest*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {

    private val out = File(System.getProperty("user.dir"), "build/screens").apply { mkdirs() }

    private fun seed() {
        val ctx = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        with(Store) { ctx.monthFixed = 300000; ctx.dayFixed = 10000; ctx.dayStartHour = 0; ctx.workStart = now - 5 * 3600_000L }
        Store.upsertTrip(ctx, Store.Trip(
            id = 1L, time = now, origin = "인계동 포포인츠 바이 쉐라톤 수원", dest = "경기 수원 영통구 망포동 힐스테이트영통아파트",
            program = "카카오대리", fare = 16800, commission = 0, callKey = "k1", recvArea = "수원시 팔달구 인계동",
            pkg = "com.kakao.driver", rec = true, startAt = now + 5 * 60_000, endAt = now + 27 * 60_000,
        ))
        Store.upsertTrip(ctx, Store.Trip(id = 4L, time = now - 1_800_000L, origin = "구월동 인천문화예술회관 공영주차장", dest = "경기 오산시 갈곶동 힐스테이트오산더퍼스트아파트",
            program = "카카오대리", fare = 47200, callKey = "k4", pkg = "com.kakao.driver", solo = "프로 단독배정", recvArea = "남동구 구월동", corp = true))
        Store.upsertTrip(ctx, Store.Trip(id = 5L, time = now - 2_400_000L, origin = "감이동 양꼬치훠궈", dest = "인천 부평구 십정동 동암교회",
            program = "콜마너", fare = 56000, commission = 11200, transport = 3800, callKey = "k5", pkg = "com.callmaner.driver", partner = true))
        val spm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        for ((pkg, icon) in listOf("com.kakao.driver" to "kakaodriver", "com.callmaner.driver" to "callmaner")) {
            spm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            spm.setApplicationIcon(pkg, android.graphics.drawable.BitmapDrawable(ctx.resources, android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/icons/$icon.png"))))
        }
        Store.setCurrent(ctx, CallInfo("로지", "탁송)매송고색로882", "강원 춘천시 석사동)춘천시 스무숲3길 6/톨포",
            listOf("경기 수원시 권선구 매송고색로 882"), listOf("춘천시 스무숲3길 6"), "55000원", pkg = "com.logi.test", recommended = true, solo = "", recvArea = "수원시 권선구 고색동", recvLat = 37.25, recvLng = 126.98))
        Store.upsertTrip(ctx, Store.Trip(id = 2L, time = now - 3600_000L, origin = "서천동 남촌홍어", dest = "인계동 수원센트럴아이파크자이", program = "카카오대리", fare = 22400, commission = 4480, callKey = "k2"))
        Store.deleteTrip(ctx, 2L)
        Store.upsertTrip(ctx, Store.Trip(id = 3L, time = now - 600_000L, origin = "고덕동 에이스퍼스트고덕", dest = "경기 오산시 누읍로 20",
            program = "카카오대리", fare = 36800, commission = 7360, callKey = "k3", confirmed = false, via = "서정동, 가수동"))
    }

    /** 운행일지 검색 결과에도 지도 버튼 */
    @Test fun searchWithMap() = shot("search_map", "search") { it.putExtra("q", "카카오") }

    private fun shot(name: String, open: String, h: Int = 2340, w: Int = 1080, waitMs: Long = 0, tap: String = "", extra: (Intent) -> Unit = {}) {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        if (name !in setOf("call_kakao", "call_long", "call_resv", "calls_icons", "in_call_side", "in_call_tmap", "call_via", "call_partner", "call_tcall", "call_honey", "call_badges", "call_badges_many", "call_round", "home_notrip", "call_hourly", "call_hourly_daeri", "call_memo", "call_bonus") && !(name.startsWith("p_") && name.endsWith("_call"))) seed()
        val intent = Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("open", open)
        extra(intent)
        val act = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        val root = act.window.decorView
        // 그 글자로 시작하는 칸을 눌러 펼친 모습
        fun find(v: View): View? = if ((v as? android.widget.TextView)?.text?.startsWith(tap) == true && v.hasOnClickListeners()) v else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        if (tap.isNotEmpty()) find(root)!!.performClick()
        // 인터넷으로 계산하는 글자(톨비 등)를 기다린다
        if (waitMs > 0) Thread.sleep(waitMs)
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        // 화면이 그려진 뒤 실행되는 일(post)까지 처리하고 다시 배치 — 실제 휴대폰과 같게
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun bubble() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val v = CallReaderService.makeBubbleView(RuntimeEnvironment.getApplication())
        v.text = CallReaderService.bubbleText(listOf("출 - 🚶5분", "출 → 도 🚗43분"), partner = true)
        v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth + 40, v.measuredHeight + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF7A2A2A.toInt()); c.translate(20f, 20f); v.draw(c)
        File(out, "bubble.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 로지 경유 콜 → 말풍선 둘째 줄에 노란 '경유' (빨간 = 탁송 시간당 기준 이상) */
    @Test fun bubbleVia() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val v = CallReaderService.makeBubbleView(RuntimeEnvironment.getApplication())
        v.text = CallReaderService.bubbleText(listOf("출 - 🚌약22분", "경유 " + CallReaderService.shortVia("인천 송림동 297-29"), "출 → 도 🚗1시간 25분 (경유)"), partner = false)
        (v.background as android.graphics.drawable.GradientDrawable).setColor(CallReaderService.BUBBLE_RED)
        v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth + 40, v.measuredHeight + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF202020.toInt()); c.translate(20f, 20f); v.draw(c)
        File(out, "bubble_via.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 꿀콜(빨간 말풍선) + 제휴: (제)가 빨간 바탕에서도 보여야 한다 */
    @Test fun bubbleRedPartner() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val v = CallReaderService.makeBubbleView(RuntimeEnvironment.getApplication())
        v.text = CallReaderService.bubbleText(listOf("출 - 🚶11분", "출 → 도 🚗17분"), partner = true, red = true)
        (v.background as android.graphics.drawable.GradientDrawable).setColor(CallReaderService.BUBBLE_RED)
        v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth + 40, v.measuredHeight + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF202020.toInt()); c.translate(20f, 20f); v.draw(c)
        File(out, "bubble_red_partner.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 탁송 시간당 기준 이상 → 빨간 말풍선 */
    @Test fun bubbleRed() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val v = CallReaderService.makeBubbleView(RuntimeEnvironment.getApplication())
        v.text = CallReaderService.bubbleText(listOf("출 - 🚶8분", "출 → 도 🚗1시간 40분"), partner = false)
        (v.background as android.graphics.drawable.GradientDrawable).setColor(CallReaderService.BUBBLE_RED)
        v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth + 40, v.measuredHeight + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF202020.toInt()); c.translate(20f, 20f); v.draw(c)
        File(out, "bubble_red.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun editor() = shot("editor", "edit", 3900) { it.putExtra("trip", 1L) }
    @Test fun editorProgram() = shot("editor_program", "edit", 3900, tap = "카카오대리") { it.putExtra("trip", 1L) }
    @Test fun newEditor() = shot("editor_new", "edit", 3900)
    /** 콜마너 일지는 '수수료 0원 저장' 버튼이 있음 (카카오·T맵은 없음) */
    @Test fun editorCallmaner() = shot("editor_cm", "edit", 3900) { it.putExtra("trip", 5L) }
    @Test fun day() = shot("day", "day", 2600)
    /** 출근만 하고 콜 0개: 일고정비가 오늘 지출에 들어간다 */
    @Test fun homeNoTrip() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val app = RuntimeEnvironment.getApplication()
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "${app.packageName}/.CallReaderService")
        with(Store) { app.dayFixed = 10000; app.monthFixed = 300000; app.dayStartHour = 0; app.detectPaused = false }
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date())
        Store.setGoal(app, today, 200000)
        shot("home_notrip", "home", 2340, 1080)
    }

    /** 출근 중 홈: 큰 글씨 오늘 순익, 아래 목표까지 남은 금액 */
    @Test fun homeGoal() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val app = RuntimeEnvironment.getApplication()
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "${app.packageName}/.CallReaderService")
        seed()
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date(System.currentTimeMillis() - with(Store) { app.dayStartHour } * 3600_000L))
        Store.setGoal(app, today, 200000)
        with(Store) { app.detectPaused = false }
        shot("home_goal", "home")
        // 목표를 넘긴 날 (목표 달성 크게)
        Store.setGoal(app, today, 10000)
        shot("home_goal_done", "home")
        // 긴 금액도 안 잘리게
        Store.setGoal(app, today, 1)
        shot("home_goal_long", "home")
    }

    /** 홈: 오늘 식비 넣은 모습 (순익에서 빠짐) */
    @Test fun homeFood() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val app = RuntimeEnvironment.getApplication()
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "${app.packageName}/.CallReaderService")
        seed()
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date(System.currentTimeMillis() - with(Store) { app.dayStartHour } * 3600_000L))
        Store.addTransit(app, today, 1650, "버스")
        Store.addTransit(app, today, 9000, "저녁", "food")
        Store.addTransit(app, today, 2000, "커피·음료", "food")
        with(Store) { app.detectPaused = false }
        shot("home_food", "home", 2600)
    }

    /** 퇴근 상태 홈: 접근성 켜짐 / 꺼짐 (콜은 출근과 상관없이 모은다) */
    @Test fun homeOffDuty() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val app = RuntimeEnvironment.getApplication()
        with(Store) { app.detectPaused = true }
        shot("off_home0", "home")
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "${app.packageName}/.CallReaderService")
        shot("off_home1", "home")
    }

    /** 설정: 고정비 카드의 식비 넣기 켜기·끄기 */
    @Test fun settingsFood() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        shot("settings_food", "settings", 5200)
    }

    @Test fun home() = shot("home", "home")
    @Test fun call() = shot("call", "call", 2673)
    @Test fun calls() = shot("calls", "calls")
    @Test fun auto() = shot("auto", "auto", 2600)
    @Test fun trash() = shot("trash", "trash")
    @Test fun settings() = shot("settings", "settings", 5200)
    @Test fun settingsBike() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val app = RuntimeEnvironment.getApplication()
        Store.setBikeFee(app, "카카오T", 9900); Store.setBikeFee(app, "지쿠", 15000)
        shot("settings_bike", "settings", 7000)
    }
    @Test fun log() = shot("log", "log", 2673)
    @Test fun logList() = logListAt("log_list")
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun smallLogList() = logListAt("p_small_log_list", 1280, 640)
    private fun logListAt(name: String, h: Int = 2340, w: Int = 1080) {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 21) }
        for (d in 0 until 12) {
            val t = cal.timeInMillis + d * 86_400_000L
            if (t > System.currentTimeMillis()) break
            for (k in 0 until (2 + d % 4)) Store.upsertTrip(ctx, Store.Trip(id = 1000L + d * 10 + k, time = t + k * 3_600_000L, origin = "출발 $d-$k", dest = "도착 $d-$k",
                program = if (k % 2 == 0) "카카오대리" else "로지", fare = 25000 + k * 7000, commission = if (k % 2 == 0) 0 else 5000))
        }
        shot(name, "log", h, w) { it.putExtra("list", true) }
    }
    @Test fun search() = shot("search", "search") { it.putExtra("q", "수원") }
    @Test fun searchEmpty() = shot("search_empty", "search")
    /** 지도 미리보기용: 실제로 받았던 카카오 콜 */
    @Test fun callKakao() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        seed()
        val ctx = RuntimeEnvironment.getApplication()
        // 미리보기용: 휴대폰에 카카오맵·네이버지도가 깔려 있는 것처럼 (아이콘은 사용자 화면에서 딴 것)
        val spm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        for ((pkg, file) in listOf(MapLauncher.KAKAO to "kakaomap", MapLauncher.NAVER to "navermap", "com.kakao.driver" to "kakaodriver")) {
            spm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            val bmp = android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/icons/$file.png"))
            spm.setApplicationIcon(pkg, android.graphics.drawable.BitmapDrawable(ctx.resources, bmp))
        }
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "수원시 영통구 영통동 1012-4", "화성시 동탄구 영천동 701-12",
            listOf("수원시 영통구 영통동 1012-4"), listOf("화성시 동탄구 영천동 701-12"), "12,000", pkg = "com.kakao.driver", partner = true, solo = "프로 단독배정"))
        shot("call_kakao", "call", 2673)
    }

    /** 콜마너 장거리 탁송: 상세에 시간당 금액 */
    @Test fun callHourly() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        val c = CallParser.parse(listOf("16,300원", "위치 : 평동", "자동", "0.5", "4시간23분", "375km", "현금130", "탁", "수원도이치오토월드",
            "(진도군)지산면길은리·톨포]진도군길은길50-2", "닫기", "수락"), "콜마너", allowFreeText = false)!!
        Store.setCurrent(ctx, c.copy(dInfoAtCall = "약 264분 운행 · 375.2km", recvArea = "수원시 권선구 평동"))
        shot("call_hourly", "call", 2673, waitMs = if (System.getenv("NET") == "1") 12000 else 0)
    }

    /** 대리콜: 톨비 안 빼고 시간당 (운행 시간은 길찾기로) */
    @Test fun callHourlyDaeri() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "수원시 영통구 영통동 1012-4", "화성시 동탄구 영천동 701-12",
            listOf("수원시 영통구 영통동 1012-4"), listOf("화성시 동탄구 영천동 701-12"), "25,000", pkg = "com.kakao.driver"))
        shot("call_hourly_daeri", "call", 2673, waitMs = if (System.getenv("NET") == "1") 12000 else 0)
    }

    /** 로지 예약 탁송 콜 */
    @Test fun callResv() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        val c = CallParser.parse(listOf("171", "2:19", "현금100K", "탁", "11/30(월)18:00)30일18시-19시출발/1톤스틱)부안군번영로57-1",
            "(진주시)톨포]진주향양로75번길14", "닫기", "수락"), "로지", allowFreeText = false)!!
        Store.setCurrent(ctx, c.copy(pkg = "com.logi"))
        shot("call_resv", "call", 2673)
    }

    /** 대리 앱 5개 아이콘이 받은 콜 목록에 어떻게 나오는지 (아이콘은 기사님 화면 사진에서 딴 것, 아이드라이브는 사진이 없어 글자) */
    @Test fun callsIcons() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        Store.clearHistory(ctx)
        val spm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        val apps = listOf(
            Triple("com.logi.d1", "로지", "logi"), Triple("com.callmaner.driver", "콜마너", "callmaner"),
            Triple("com.tmap.driver", "T맵대리", "tmap"), Triple("com.idrive.driver", "I-Driver", "idriver"),
            Triple("com.kakao.driver", "카카오T 대리", "kakaodriver"))
        val now = System.currentTimeMillis()
        apps.forEachIndexed { i, (pkg, name, icon) ->
            if (icon.isNotEmpty()) {
                spm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
                val bmp = android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/icons/$icon.png"))
                spm.setApplicationIcon(pkg, android.graphics.drawable.BitmapDrawable(ctx.resources, bmp))
            }
            Store.setCurrent(ctx, CallInfo(name, "인계동 출발지 ${i + 1}", "영통동 도착지 ${i + 1}", listOf("인계동 출발지 ${i + 1}"), listOf("영통동 도착지 ${i + 1}"),
                "${20 + i},000", pkg = pkg, capturedAt = now - (5 - i) * 60_000L, pay = listOf("현금", "카드", "복합", "후불", "카드")[i],
                recommended = i == 4, honey = i == 4, homeCall = i == 4, partner = i == 4, bonus = if (i == 4) "+2,000P" else ""))
        }
        shot("calls_icons", "calls", 3000)
    }

    /** 콜 상세: 📞 전화번호 버튼 + 📝 메모·적요 칸 */
    @Test fun callMemo() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        val c = CallParser.parse(listOf("상세배차정보", "요금", "45000원", "메모", "고객 010-1234-5678 도착하면 전화", "적요", "[테스트탁송 1600-0000 12:03]\n고객과의 거리: 500미터",
            "전화", "0508-0000-0001", "출발지", "인계동 나혜석거리", "도착지", "경기 오산시 내삼미로 142"), "로지")!!
        Store.setCurrent(ctx, c.copy(pkg = "com.logi"))
        shot("call_memo", "call", 2673)
    }

    /** 카카오 추가 포인트: 금액 밑에 작게 */
    @Test fun callBonus() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "서현동 LG에클라트2차 주차장", "경기 수원 장안구 이목동 수원장안힐스테이트아파트",
            listOf("서현동 LG에클라트2차 주차장"), listOf("경기 수원 장안구 이목동 수원장안힐스테이트아파트"), "36,800", pkg = "com.kakao.driver",
            recommended = true, pay = "카드", bonus = "+2,000P"))
        shot("call_bonus", "call", 2673)
    }

    /** 긴 주소는 잘리지 않고 두 줄로 */
    @Test fun callLong() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        Store.setCurrent(ctx, CallInfo("카카오T 대리", "송파구 문정동 르피에드문정오피스텔", "경기 화성시 효행구 봉담읍 화성봉담2그랑드비체아파트",
            listOf("송파구 문정동 르피에드문정오피스텔"), listOf("경기 화성시 효행구 봉담읍 화성봉담2그랑드비체아파트"), "24,000", pkg = "com.kakao.driver"))
        shot("call_long", "call", 2673)
    }
    @Test fun homeAd() {
        Ads.setJson(RuntimeEnvironment.getApplication(), """{"ads":[{"id":"t1","title":"○○ 대리기사 보험","text":"하루 3,000원부터 · 24시간 상담","link":"tel:01000000000","button":"📞 전화"}]}""")
        shot("home_ad", "home", 4400)
    }
    @Test fun report() {
        val ctx = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date(now))
        Store.setGoal(ctx, day, 200000)
        Store.upsertTrip(ctx, Store.Trip(id = 11L, time = now - 120_000L, origin = "가락동 다농마트", dest = "경기 수원시 영통구 매영로 366",
            program = "카카오대리", fare = 32000, commission = 6400, viaFee = 5000, tip = 2000, callKey = "k11"))
        Store.upsertTrip(ctx, Store.Trip(id = 12L, time = now - 60_000L, origin = "탁송 매송고색로 882", dest = "춘천시 스무숲3길 6",
            program = "로지", fare = 55000, commission = 11000, callKey = "k12"))
        shot("report", "report")
    }

    // ---- 다른 안드로이드 폰 크기 ----
    // 작은 폰 (구형·미니, 320×640dp)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun smallHome() = shot("p_small_home", "home", 1280, 640)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun smallCall() = callKakaoAt("p_small_call", 1280, 640)
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun smallDay() = shot("p_small_day", "day", 1280, 640)
    // 보급형 갤럭시 A (360×740dp)
    @Config(qualifiers = "w360dp-h740dp-xxhdpi") @Test fun aHome() = shot("p_a_home", "home", 2220, 1080)
    @Config(qualifiers = "w360dp-h740dp-xxhdpi") @Test fun aCall() = callKakaoAt("p_a_call", 2220, 1080)
    @Config(qualifiers = "w360dp-h740dp-xxhdpi") @Test fun aDay() = shot("p_a_day", "day", 2220, 1080)
    // 큰 폰 (갤럭시 S 울트라 등, 412×915dp)
    @Config(qualifiers = "w412dp-h915dp-xxhdpi") @Test fun bigHome() = shot("p_big_home", "home", 2745, 1236)
    @Config(qualifiers = "w412dp-h915dp-xxhdpi") @Test fun bigCall() = callKakaoAt("p_big_call", 2745, 1236)
    @Config(qualifiers = "w412dp-h915dp-xxhdpi") @Test fun bigDay() = shot("p_big_day", "day", 2745, 1236)

    // 갤럭시 Z 폴드8: 겉화면 5.5" 1248×1972 (10:16, 넓은 겉화면 ≈ 466×737dp) / 안쪽 7.6" 1848×2448 (4:3 ≈ 733×971dp)
    @Config(qualifiers = "w466dp-h737dp-xxhdpi") @Test fun fold8CoverHome() = shot("p_f8c_home", "home", 2211, 1398)
    @Config(qualifiers = "w466dp-h737dp-xxhdpi") @Test fun fold8CoverCall() = callKakaoAt("p_f8c_call", 2211, 1398)
    @Config(qualifiers = "w466dp-h737dp-xxhdpi") @Test fun fold8CoverDay() = shot("p_f8c_day", "day", 2211, 1398)
    @Config(qualifiers = "w733dp-h971dp-xxhdpi") @Test fun fold8InnerHome() = shot("p_f8i_home", "home", 2913, 2199)
    @Config(qualifiers = "w733dp-h971dp-xxhdpi") @Test fun fold8InnerCall() = callKakaoAt("p_f8i_call", 2913, 2199)
    @Config(qualifiers = "w733dp-h971dp-xxhdpi") @Test fun fold8InnerDay() = shot("p_f8i_day", "day", 2913, 2199)

    // 폴드6 펼친 화면: 지도 버튼이 주소 바로 옆 (기사님 화면 사진의 두 콜)
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerCallSide() = callKakaoAt("in_call_side", 2460, 2115,
        CallInfo("카카오T 대리", "용인시 기흥구 영덕동 996", "평택시 칠원동 620", listOf("용인시 기흥구 영덕동 996"), listOf("평택시 칠원동 620"), "24,800",
            pkg = "com.kakao.driver", recvArea = "수원시 영통구 영통동"))
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerCallTmap() = callKakaoAt("in_call_tmap", 2460, 2115,
        CallInfo("T맵대리", "구월동 제은교회", "수원시 권선구 고색동 수원금호리첸시아퍼스티지1단지오피스텔", listOf("구월동 제은교회"),
            listOf("수원시 권선구 고색동 수원금호리첸시아퍼스티지1단지오피스텔"), "32,800", pkg = "com.tmap.driver", recvArea = "남동구 구월동"))

    /** 경유지 있는 카카오 콜 (기사님 화면 사진의 콜 + 경유) */
    @Test fun callHoney() = callKakaoAt("call_honey", 2673, 1080,
        CallInfo("로지", "탁송)경기 양평군 양평읍 중앙로 208", "경기 수원시 고색동 도이치오토월드", listOf("경기 양평군 양평읍 중앙로 208"),
            listOf("경기 수원시 고색동 도이치오토월드"), "50,000", pkg = "com.logi", honey = true, recvArea = "양평군 양평읍"))
    /** 표시가 많은 콜 (기사님 화면: 대리·꿀·프단·추천가 + 30,400원) — 표시가 잘리지 않아야 한다 */
    @Test fun callBadges() = callKakaoAt("call_badges", 2673, 1080,
        CallInfo("카카오T 대리", "반송동 다은공영주차장", "경기 용인 기흥구 마북동 e편한세상구성역플랫폼시티아파트", listOf("반송동 다은공영주차장"),
            listOf("경기 용인 기흥구 마북동 e편한세상구성역플랫폼시티아파트"), "30,400", pkg = "com.kakao.driver", honey = true, solo = "프로 단독배정", recommended = true, recvArea = "화성시 동탄구 반송동"))
    @Test fun callBadgesMany() = callKakaoAt("call_badges_many", 2673, 1080,
        CallInfo("카카오T 대리", "반송동 다은공영주차장", "경기 용인 기흥구 마북동 e편한세상구성역플랫폼시티아파트", listOf("반송동 다은공영주차장"),
            listOf("경기 용인 기흥구 마북동 e편한세상구성역플랫폼시티아파트"), "130,400", pkg = "com.kakao.driver", honey = true, solo = "프로 단독배정", recommended = true, partner = true, homeCall = true, recvArea = "화성시 동탄구 반송동"))
    /** 왕복 콜 (기사님 화면): [왕복] 표시 */
    @Test fun callRound() = callKakaoAt("call_round", 2673, 1080,
        CallInfo("로지", "탁송)건당Xd탁/왕복/수원SKV1 상세:경기 수원시 권선구 평동 4-11 수원SKV1모터스", "서울 노원구 중계동)톨포]노원로330", listOf("경기 수원시 권선구 평동 4-11"),
            listOf("서울 노원구 노원로 330"), "50,000", pkg = "com.logi", recvArea = "수원시 권선구 평동"))
    @Test fun callTcall() = callKakaoAt("call_tcall", 2673, 1080,
        CallInfo("카카오T 대리", "수원시권선구 권선동 권선동 964", "화성시병점구 진안동 월드메르디앙1단지아파트", listOf("수원시 권선구 권선동 964"),
            listOf("화성시 병점구 진안동 월드메르디앙1단지아파트"), "16,000", pkg = "com.kakao.driver", tcall = true, solo = "프로 단독배정", recvArea = "수원시 권선구 권선동"))
    @Test fun callPartner() = callKakaoAt("call_partner", 2673, 1080,
        CallInfo("카카오T 대리", "수원시권선구 평동 평동SDR골프아카데미", "평택시 신장동 송탄소방서", listOf("수원시 권선구 평동 평동SDR골프아카데미"),
            listOf("평택시 신장동 송탄소방서"), "28,000", pkg = "com.kakao.driver", partner = true, via = "매산동", recvArea = "화성시 병점구 진안동"))
    @Test fun callVia() = callKakaoAt("call_via", 2673, 1080,
        CallInfo("카카오T 대리", "인계동 영포화로 인계점", "경기 화성 병점구 기산동 행복마을참누리에듀파크아파트", listOf("인계동 영포화로 인계점"),
            listOf("경기 화성 병점구 기산동 행복마을참누리에듀파크아파트"), "24,800", accepted = true, pkg = "com.kakao.driver", solo = "프로 단독배정",
            via = "망포동", recvArea = "수원시 팔달구 인계동"))

    private fun callKakaoAt(name: String, h: Int, w: Int, call: CallInfo? = null) {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val ctx = RuntimeEnvironment.getApplication()
        val spm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        for ((pkg, file) in listOf(MapLauncher.KAKAO to "kakaomap", MapLauncher.NAVER to "navermap", "com.kakao.driver" to "kakaodriver")) {
            spm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            spm.setApplicationIcon(pkg, android.graphics.drawable.BitmapDrawable(ctx.resources, android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/icons/$file.png"))))
        }
        for ((pkg, file) in listOf("com.tmap.driver" to "tmap")) {
            spm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            spm.setApplicationIcon(pkg, android.graphics.drawable.BitmapDrawable(ctx.resources, android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/icons/$file.png"))))
        }
        Store.setCurrent(ctx, call ?: CallInfo("카카오T 대리", "수원시 영통구 영통동 1012-4", "화성시 동탄구 영천동 701-12",
            listOf("수원시 영통구 영통동 1012-4"), listOf("화성시 동탄구 영천동 701-12"), "12,000", pkg = "com.kakao.driver", solo = "프로 단독배정", recvArea = "수원시 영통구 영통동"))
        shot(name, "call", h, w)
    }

    // ---- 폴드6 펼친 화면 (약 705 × 820dp) ----
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerHome() = shot("in_home", "home", 2460, 2115)
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerCall() = shot("in_call", "call", 2460, 2115)
    /** 분할 화면(왼쪽 위 작은 칸, 약 350×400dp): 제목·지도·주소가 칸 너비 안에 다 들어와야 한다 */
    @Config(qualifiers = "w350dp-h400dp-xxhdpi") @Test fun splitCall() = shot("split_call", "call", 1200, 1050)
    @Config(qualifiers = "w350dp-h400dp-xxhdpi") @Test fun splitHome() = shot("split_home", "home", 1200, 1050)
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerCalls() = shot("in_calls", "calls", 2460, 2115)
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerLog() = shot("in_log", "log", 2460, 2115)
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerEditor() = shot("in_editor", "edit", 2460, 2115) { it.putExtra("trip", 1L) }
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerSettings() = shot("in_settings", "settings", 2460, 2115)
    @Config(qualifiers = "w705dp-h820dp-xxhdpi") @Test fun innerReport() = reportDialog("in_report", 2115)

    /** 폴드6 겉화면처럼 좁은 화면에서 퇴근 리포트 창 */
    @Config(qualifiers = "w320dp-h860dp-xxhdpi")
    @Test fun reportDialogNarrow() = reportDialog("report_narrow", 960)

    private fun reportDialog(name: String, w: Int) {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        seed()
        val ctx = RuntimeEnvironment.getApplication()
        with(Store) { ctx.detectPaused = false }
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup().get()
        act.javaClass.getDeclaredMethod("clockOut", String::class.java).apply { isAccessible = true }
            .invoke(act, java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date()))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val dlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val v = dlg.window!!.decorView
        val h = 2580
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
        v.layout(0, 0, w, v.measuredHeight)
        val bmp = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF000000.toInt()); v.draw(c)
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun settingsPick() { with(Store) { RuntimeEnvironment.getApplication().callKeepDays = 30 }; shot("settings_pick", "settings", 5200, tap = "0.7km") }
    @Test fun settingsTail() { with(Store) { RuntimeEnvironment.getApplication().taksonRedHourly = 20000 }; shot("settings_tail", "settings", 7600, tap = "20,000원 이상") }
    @Test fun settingsHomeHour() { with(Store) { RuntimeEnvironment.getApplication().homeDirMode = 2 }; shot("settings_homehour", "settings", 9000, tap = "시작 ") }
    @Test fun settingsHour() = shot("settings_hour", "settings", 5600) { it.putExtra("hourOpen", true) }
}
