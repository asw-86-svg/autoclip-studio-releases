package com.daeri.navi

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.daeri.navi.Store.homeAddress
import com.daeri.navi.Store.homeDirMode
import com.daeri.navi.Store.homeDirFrom
import com.daeri.navi.Store.homeDirTo
import com.daeri.navi.Store.dayStartHour
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.json.JSONObject
import java.io.File

/** 집(복귀) 주소 기능 미리보기: 콜 상세 '도착지 → 집', 🏠집방향 표시, 말풍선 3줄, 홈 '집으로' 메뉴 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class HomePreviewTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val out = File("build/screens").apply { mkdirs() }

    /** 찾은 위치를 미리 저장 (인터넷 없이 미리보기) */
    private fun geo(queries: List<String>, lat: Double, lng: Double) {
        val k = queries.take(3).joinToString("|")
        ctx.getSharedPreferences("geo5", android.content.Context.MODE_PRIVATE).edit()
            .putString(k, JSONObject().put("lat", lat).put("lng", lng).put("label", queries.first()).put("q", queries.first()).put("t", System.currentTimeMillis()).toString()).commit()
    }

    private fun setup() {
        ctx.homeAddress = "곡반정동 518-5"
        geo(CallParser.candidates("곡반정동 518-5"), 37.2470, 127.0230)
    }

    private fun render(name: String, open: String, h: Int, w: Int = 1080) {
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", open)).setup().get()
        val root = act.window.decorView
        repeat(3) {
            Thread.sleep(400)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val callHome = CallInfo("카카오T 대리", "인계동 영포화로 인계점", "수원시 권선구 권선동 964", listOf("인계동 영포화로 인계점"),
        listOf("수원시 권선구 권선동 964"), "24,800", pkg = "com.kakao.driver", solo = "프로 단독배정", recvArea = "수원시 팔달구 인계동")
    private val callFar = CallInfo("카카오T 대리", "진안동 월드메르디앙1단지아파트", "평택시 신장동 송탄소방서", listOf("진안동 월드메르디앙1단지아파트"),
        listOf("평택시 신장동 송탄소방서"), "28,000", pkg = "com.kakao.driver", partner = true, recvArea = "화성시 병점구 진안동", capturedAt = System.currentTimeMillis() - 600_000)

    @Test fun homePreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        setup()
        geo(callHome.originQueries, 37.2640, 127.0310); geo(callHome.destQueries, 37.2560, 127.0110)
        geo(callFar.originQueries, 37.2050, 127.0350); geo(callFar.destQueries, 37.0800, 127.0600)
        Store.setCurrent(ctx, callFar)
        Store.setCurrent(ctx, callHome)
        render("home_call", "call", 2400)
        render("home_calls", "calls", 1900)
        render("home_menu", "home", 3300)
        // 말풍선 3줄
        val v = CallReaderService.makeBubbleView(ctx)
        v.text = CallReaderService.bubbleText(listOf("출 - 🚶5분", "출 → 도 🚗18분", "도 → 집 🚶약19분 🏠"), partner = false)
        v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth + 40, v.measuredHeight + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF202020.toInt()); c.translate(20f, 20f); v.draw(c)
        File(out, "home_bubble.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 시간 지정(22시~04시) 설정 화면 + 홈 화면 켜기/끄기 줄 */
    @Test fun homeDirSettings() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        setup()
        ctx.homeDirMode = 2; ctx.homeDirFrom = 22; ctx.homeDirTo = 4
        render("homedir_settings", "settings", 6000)
        render("homedir_home", "home", 3300)
    }

    /** '집으로' 누르면 뜨는 앱 아이콘 고르기 창 */
    @Test fun homeAppPicker() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        setup()
        val spm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        for ((pkg, file) in listOf(MapLauncher.KAKAO to "kakaomap", MapLauncher.NAVER to "navermap")) {
            spm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            spm.setApplicationIcon(pkg, android.graphics.drawable.BitmapDrawable(ctx.resources, android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/icons/$file.png"))))
        }
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "home")).setup().get()
        val m = MainActivity::class.java.getDeclaredMethod("homeAppPicker").apply { isAccessible = true }
        m.invoke(act)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val dlg = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        val v = dlg.window!!.decorView
        val w = 960
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, w, v.measuredHeight)
        val bmp = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF111111.toInt()); v.draw(c)
        File(out, "home_picker.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 꿀콜 표시: 받은 콜 목록 + 콜 상세 */
    @Test fun honeyPreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val now = System.currentTimeMillis()
        Store.setCurrent(ctx, CallInfo("I-Driver", "자배)탁)수원.고색동1191", "인천.간석동235-12", listOf("수원 고색동 1191"), listOf("인천 간석동 235-12"), "40,000",
            pkg = "com.idrive.driver", notes = "[탁송]", recvArea = "수원시 권선구 고색동", capturedAt = now - 900_000))
        Store.setCurrent(ctx, CallInfo("로지", "탁송)경기 양평군 양평읍 중앙로 208", "경기 수원시 고색동 도이치오토월드", listOf("경기 양평군 양평읍 중앙로 208"),
            listOf("경기 수원시 고색동 도이치오토월드"), "50,000", pkg = "com.logi", honey = true, recvArea = "양평군 양평읍", capturedAt = now))
        render("honey_calls", "calls", 1400)
        render("honey_call", "call", 2400)
    }

    /** 마스코트: 홈 화면(퇴근 상태) + 빈 받은 콜 목록 */
    @Test fun mascotPreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        Store.clearHistory(ctx)
        render("mascot_home", "home", 1500)
        render("mascot_calls_empty", "calls", 1100)
    }

    /** 교통비: 홈 화면 줄 + 넣기 창 */
    @Test fun transitPreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val now = System.currentTimeMillis()
        with(Store) { ctx.dayStartHour = 0 }
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(java.util.Date(now))
        Store.upsertTrip(ctx, Store.Trip(id = 1, time = now, origin = "인계동", dest = "망포동", program = "카카오대리", fare = 24800))
        Store.addTransit(ctx, today, 1650, "버스"); Store.addTransit(ctx, today, 1650, "버스"); Store.addTransit(ctx, today, 8900, "시외버스")
        render("transit_home", "home", 2600)
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "home")).setup().get()
        MainActivity::class.java.getDeclaredMethod("clockOut", String::class.java).apply { isAccessible = true }.invoke(act, today)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val v = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().window!!.decorView
        val w = 960
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, w, v.measuredHeight)
        val bmp = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF111111.toInt()); v.draw(c)
        File(out, "transit_dialog.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }        // 교통수단 목록을 펼친 모습
        MainActivity::class.java.declaredMethods.first { it.name.startsWith("askTransit") && it.parameterTypes.size == 6 }.apply { isAccessible = true }
            .invoke(act, today, "🚌 교통비", "버스", true, null, false)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val v2 = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().window!!.decorView
        v2.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v2.layout(0, 0, w, v2.measuredHeight)
        val bmp2 = Bitmap.createBitmap(w, v2.measuredHeight, Bitmap.Config.ARGB_8888)
        val c2 = Canvas(bmp2); c2.drawColor(0xFF111111.toInt()); v2.draw(c2)
        File(out, "transit_dialog_open.png").outputStream().use { bmp2.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 설정: 길안내 앱 고르기 (카카오내비 + 티맵 고른 상태) */
    @Test fun navAppsPreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        with(Store) { ctx.originApps = listOf(MapLauncher.App.NAVER); ctx.navApps = listOf(MapLauncher.App.KAKAONAVI, MapLauncher.App.TMAP) }
        render("navapps_settings", "settings", 2600)
    }

    /** 내 지도 메모: 화면(지도 칸은 휴대폰에서만 그려짐) + 글쓰기 창 */
    @Test fun memoPreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val now = System.currentTimeMillis()
        Store.saveMemo(ctx, Store.Memo(1, 37.25071, 127.07859, "화장실", "1층 상가 화장실\n비번 1234*", now))
        Store.saveMemo(ctx, Store.Memo(2, 37.2517, 127.0772, "쪽문", "아파트 뒤 쪽문 (밤 12시까지)", now))
        Store.saveMemo(ctx, Store.Memo(3, 37.2498, 127.0801, "기타", "대기하기 좋은 편의점", now))
        render("memo_screen", "memo", 2673)
        val act = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "memo")).setup().get()
        MainActivity::class.java.getDeclaredMethod("askMemo", Double::class.java, Double::class.java, Store.Memo::class.java).apply { isAccessible = true }
            .invoke(act, 37.25071, 127.07859, Store.memos(ctx).first())
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val v = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().window!!.decorView
        val w = 960
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, w, v.measuredHeight)
        val bmp = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF111111.toInt()); v.draw(c)
        File(out, "memo_dialog.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 기사님 화면(12월 25일 밤)과 같은 기록: 다음 콜까지 1시간 27분 / 9분 */
    @Test fun gapPreview() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        ctx.dayStartHour = 9
        val c = java.util.Calendar.getInstance().apply { add(java.util.Calendar.HOUR_OF_DAY, -9); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        fun at(h: Int, m: Int) = c + (h * 60 + m) * 60_000L
        fun trip(id: Long, t: Long, s: Long, e: Long, o: String, d: String, fare: Int, area: String) =
            Store.upsertTrip(ctx, Store.Trip(id = id, time = t, origin = o, dest = d, program = "카카오대리", kind = "대리", fare = fare, pkg = "com.kakao.driver", startAt = s, endAt = e, recvArea = area, solo = "프로 단독배정"))
        trip(1, at(22, 31), at(22, 35), at(23, 38), "여울동 동탄사랑의언약교회", "경기 양주시 고읍동 산내들마을한양수자인", 60000, "화성시 동탄구 여울동")
        trip(2, at(25, 5), at(25, 9), at(26, 9), "옥정동 혜자족발보쌈 본점", "서울 동작구 사당동 라온하우스", 51200, "양주시 옥정동")
        trip(3, at(26, 18), at(26, 24), at(27, 10), "남현동 남현소공원 공영주차장", "경기 수원 영통구 영통동 신나무실5단지", 34400, "동작구 사당동")
        render("gap_day", "day", 2600)
    }
}
