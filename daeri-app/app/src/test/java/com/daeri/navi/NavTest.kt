package com.daeri.navi

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 뒤로 가기 = 바로 전 화면 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NavTest {
    private fun MainActivity.screen(): String = javaClass.getDeclaredField("screen").let { it.isAccessible = true; it.get(this).toString() }
    private fun MainActivity.go(s: String) {
        val enumCls = Class.forName("com.daeri.navi.MainActivity\$Screen")
        val v = enumCls.enumConstants.first { it.toString() == s }
        javaClass.getDeclaredMethod("go", enumCls).let { it.isAccessible = true; it.invoke(this, v) }
    }

    @Test fun 목록에서_콜상세_뒤로가면_목록() {
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java)).setup().get()
        assertEquals("HOME", a.screen())
        a.go("CALLS"); a.go("CALL")
        a.onBackPressed(); assertEquals("CALLS", a.screen())
        a.onBackPressed(); assertEquals("HOME", a.screen())
    }

    @Test fun 운행일지_하루_수정_뒤로() {
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java)).setup().get()
        a.go("LOG"); a.go("DAY"); a.go("EDIT")
        a.onBackPressed(); assertEquals("DAY", a.screen())
        a.onBackPressed(); assertEquals("LOG", a.screen())
        a.onBackPressed(); assertEquals("HOME", a.screen())
    }

    @Test fun 자동운행기록에서_지도_뒤로() {
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java)).setup().get()
        a.go("AUTO"); a.go("CALL")
        a.onBackPressed(); assertEquals("AUTO", a.screen())
    }

    @Suppress("UNCHECKED_CAST")
    private fun MainActivity.search(q: String): List<Store.Trip> =
        javaClass.getDeclaredMethod("searchTrips", String::class.java).let { it.isAccessible = true; it.invoke(this, q) as List<Store.Trip> }

    @Test fun 운행일지_검색() {
        val ctx = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        Store.upsertTrip(ctx, Store.Trip(id = 101, time = now, origin = "가락동 다농마트", dest = "경기 수원시 영통구 매영로 366", program = "카카오대리", fare = 32000, confirmed = true))
        Store.upsertTrip(ctx, Store.Trip(id = 102, time = now - 3600_000, origin = "동탄역", dest = "오산시 누읍로 20", program = "로지", fare = 25000, memo = "대기 20분", confirmed = true))
        Store.upsertTrip(ctx, Store.Trip(id = 103, time = now, origin = "다농마트", dest = "x", program = "로지", fare = 9000, confirmed = false)) // 일지에 안 넣은 건 제외
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup().get()
        assertEquals(listOf(101L), a.search("다농마트").map { it.id })
        assertEquals(listOf(101L), a.search("다농 마트").map { it.id })      // 띄어쓰기 달라도
        assertEquals(listOf(101L), a.search("32,000").map { it.id })        // 금액
        assertEquals(listOf(102L), a.search("동탄 로지").map { it.id })      // 두 단어 모두
        assertEquals(listOf(102L), a.search("대기").map { it.id })           // 메모
        assertEquals(0, a.search("부산").size)
        assertEquals(0, a.search("  ").size)
    }

    /** 폴드 펼침 등으로 앱이 다시 띄워져도 보던 화면 그대로 (영어 이름: 람다 포함) */
    @Test fun keepsScreenAfterRecreate() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java)).setup()
        ctl.get().go("CALLS"); ctl.get().go("CALL")
        ctl.recreate()
        assertEquals("CALL", ctl.get().screen())
        ctl.get().onBackPressed(); assertEquals("CALLS", ctl.get().screen())
    }

    /** 폴드 펼침(화면 크기 바뀜): 다시 띄우지 않고 그 화면 그대로 */
    @Test fun keepsScreenOnUnfold() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java)).setup()
        val a = ctl.get()
        a.go("CALLS"); a.go("CALL")
        val cfg = android.content.res.Configuration(a.resources.configuration).apply { screenWidthDp = 840; screenHeightDp = 900; smallestScreenWidthDp = 840 }
        ctl.configurationChange(cfg)
        assertEquals(a, ctl.get())               // 같은 화면(다시 만들지 않음)
        assertEquals("CALL", ctl.get().screen())
    }

    /** 기사님: "글자 눌러도 지도 열리게" — 운행일지 카드의 주소 칸 = 지도, 그 밖의 곳 = 수정 */
    @Test fun dayAddressTextOpensMap() {
        val ctx = RuntimeEnvironment.getApplication()
        with(Store) { ctx.dayStartHour = 0 }
        val now = System.currentTimeMillis()
        Store.upsertTrip(ctx, Store.Trip(id = 1, time = now, origin = "포일동 가나센터 후문", via = "내손동", dest = "수원시 영통구 망포동 다라아파트", program = "카카오대리", fare = 37_600, recvArea = "의왕시 포일동"))
        Store.upsertTrip(ctx, Store.Trip(id = 2, time = now - 1000, origin = "", dest = "", program = "직접 입력", fare = 11_000))
        fun all(v: android.view.View): List<android.view.View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
        /** 손가락으로 누른 것처럼: 글자에서 위로 올라가며 처음 만나는 누를 수 있는 칸이 눌린다 */
        fun press(a: MainActivity, find: (android.view.View) -> Boolean) {
            var v = all(a.window.decorView).last(find)
            while (!v.hasOnClickListeners()) v = v.parent as android.view.View
            v.performClick(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        fun text(s: String) = { v: android.view.View -> (v as? android.widget.TextView)?.text?.toString() == s }
        fun day() = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "day")).setup().get()
        for (s in listOf("포일동 가나센터 후문", "내손동", "수원시 영통구 망포동 다라아파트", "출발", "도착")) {
            val a = day(); press(a, text(s)); assertEquals(s, "CALL", a.screen())
            val shown = a.javaClass.getDeclaredField("viewCall").let { it.isAccessible = true; it.get(a) as CallInfo }
            assertEquals("포일동 가나센터 후문", shown.originRaw)
            a.onBackPressed(); assertEquals("DAY", a.screen())
        }
        val b = day(); press(b) { it.contentDescription == "지도 보기" }; assertEquals("CALL", b.screen())
        for (s in listOf("카카오대리", "37,600")) { val a = day(); press(a, text(s)); assertEquals(s, "EDIT", a.screen()) }
        // 주소가 없는 기록은 주소 칸을 눌러도 수정
        val c = day(); press(c) { (it as? android.widget.TextView)?.text?.toString() == "-" }; assertEquals("EDIT", c.screen())
        assertEquals(2, Store.trips(ctx).size)
    }

    /** 기사님(12/29): 자동운행기록 "여기서도 주소 누르면 지도 나오게" — 지도 버튼과 똑같이 열리고, 기록은 그대로 */
    @Test fun autoRecordAddressOpensMap() {
        val ctx = RuntimeEnvironment.getApplication()
        val c = CallInfo("로지", "탁송)수원시 고색동 가나월드", "경기 파주시 다라로231번가길 35", listOf("수원시 고색동 가나월드"), listOf("경기 파주시 다라로231번가길 35"), "50,000",
            accepted = true, pkg = "com.logi", via = "내손동")
        Store.setCurrent(ctx, c, takenAt = System.currentTimeMillis())
        val before = Store.trips(ctx).single(); assertTrue(!before.confirmed)
        fun all(v: android.view.View): List<android.view.View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
        fun press(a: MainActivity, find: (android.view.View) -> Boolean) {
            var v: android.view.View? = all(a.window.decorView).last(find)
            while (v != null && !v.hasOnClickListeners()) v = v.parent as? android.view.View
            v?.performClick(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        fun auto() = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java).putExtra("open", "auto")).setup().get()
        for (w in listOf("가나월드", "내손동", "다라로231번가길 35")) {
            val a = auto(); press(a) { v -> v is android.widget.TextView && w in v.text.toString().replace("\u2060", "") }
            assertEquals(w, "CALL", a.screen()); a.onBackPressed(); assertEquals("AUTO", a.screen())
        }
        for (w in listOf("탁송", "50,000")) { val a = auto(); press(a) { v -> (v as? android.widget.TextView)?.text?.toString() == w }; assertEquals(w, "AUTO", a.screen()) }
        val b = auto(); press(b) { v -> (v as? android.widget.TextView)?.text?.toString() == "일지에 추가" }; assertEquals("EDIT", b.screen())
        assertEquals(before, Store.trips(ctx).single())
    }
}
