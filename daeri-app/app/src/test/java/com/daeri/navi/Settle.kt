package com.daeri.navi

import org.robolectric.Shadows.shadowOf

/**
 * 시험 하나가 끝날 때 앱이 뒤에서 하던 일(주소 찾기·저장)이 다 끝나기를 기다린다.
 * 안 기다리면 다음 시험이 시작되며 시험용 저장소가 새로 바뀌어, 뒤에 남은 저장이 영영 안 끝나고 자물쇠를 쥔 채 멈춘다
 * (시험 도구 Robolectric 의 SharedPreferences.apply() 만 끝날 때까지 기다림 — 폰은 기다리지 않아 생기지 않는 일)
 */
internal fun settle(sec: Int = 8) {
    val end = System.nanoTime() + sec * 1_000_000_000L
    fun busy() = Thread.getAllStackTraces().filter { (t, st) -> t !== Thread.currentThread() && st.any { it.className.startsWith("com.daeri.navi.") } }.keys
    var calm = 0
    while (System.nanoTime() < end && calm < 2) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        if (busy().isEmpty()) calm++ else calm = 0
        Thread.sleep(3)
    }
    Store.flush()
}
