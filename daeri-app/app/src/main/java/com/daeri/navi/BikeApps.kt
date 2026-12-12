package com.daeri.navi

import android.content.Context
import android.content.Intent
import android.net.Uri

/** 공유 자전거·킥보드 앱 (카카오T 바이크, 일레클, 지쿠, 스윙) — 깔린 앱을 찾아 바로 연다 */
object BikeApps {
    data class Bike(val name: String, val pkgs: List<String>, val labels: List<String>, val store: String)

    val all = listOf(
        Bike("카카오T", listOf("com.kakao.taxi"), listOf("카카오 t", "카카오t", "kakao t", "kakaot"), "카카오 T"),
        Bike("일레클", emptyList(), listOf("일레클", "elecle"), "일레클"),
        Bike("지쿠", listOf("io.gbike.gcooter"), listOf("지쿠", "gcoo"), "지쿠"),
        Bike("스윙", emptyList(), listOf("스윙", "swing"), "스윙 킥보드"),
    )

    private val found = HashMap<String, String?>()

    /** 휴대폰에 깔린 그 앱의 패키지 (못 찾으면 null) */
    fun pkg(ctx: Context, b: Bike): String? = found.getOrPut(b.name) {
        val pm = ctx.packageManager
        b.pkgs.firstOrNull { p -> runCatching { pm.getLaunchIntentForPackage(p) != null }.getOrDefault(false) }
            ?: runCatching {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .firstOrNull { ri ->
                        val l = ri.loadLabel(pm).toString().lowercase().replace(" ", "")
                        b.labels.any { l.startsWith(it.replace(" ", "")) }
                    }?.activityInfo?.packageName
            }.getOrNull()
    }

    /** 앱 열기. 안 깔려 있으면 플레이스토어에서 찾기 */
    fun open(ctx: Context, b: Bike): Boolean {
        val p = pkg(ctx, b)
        val i = p?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(b.store)))
        return runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }
}
