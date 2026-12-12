package com.daeri.navi

import android.content.Context
import android.content.Intent
import android.net.Uri

/** 공유 자전거·킥보드 앱 (카카오T 바이크, 일레클, 지쿠, 스윙) — 깔린 앱을 찾아 바로 연다 */
object BikeApps {
    /** pkgWords: 패키지 이름에 들어 있는 낱말 (앱 이름이 달라도 찾게) */
    data class Bike(val name: String, val pkgs: List<String>, val labels: List<String>, val store: String, val pkgWords: List<String> = emptyList())

    val all = listOf(
        Bike("카카오T", listOf("com.kakao.taxi"), listOf("카카오t", "kakaot"), "카카오 T", listOf("kakao.taxi")),
        Bike("일레클", emptyList(), listOf("일레클", "elecle"), "일레클", listOf("elecle")),
        Bike("지쿠", listOf("io.gbike.gcooter"), listOf("지쿠", "gcoo"), "지쿠", listOf("gbike", "gcoo")),
        Bike("스윙", emptyList(), listOf("스윙", "swing"), "스윙 킥보드", listOf("swing")),
    )

    private val found = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** 휴대폰에 깔린 그 앱의 패키지 (못 찾으면 null) */
    fun pkg(ctx: Context, b: Bike): String? = chosen(ctx, b) ?: found[b.name] ?: find(ctx, b)?.also { found[b.name] = it }

    // 기사님이 버튼을 길게 눌러 직접 고른 앱 (자동으로 못 찾을 때)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("bikeApps", Context.MODE_PRIVATE)
    private fun chosen(ctx: Context, b: Bike): String? = prefs(ctx).getString(b.name, null)
        ?.takeIf { runCatching { ctx.packageManager.getLaunchIntentForPackage(it) != null }.getOrDefault(false) }
    fun choose(ctx: Context, b: Bike, pkg: String) = prefs(ctx).edit().putString(b.name, pkg).apply()

    /** 휴대폰에 깔린 앱 목록 (이름, 패키지) — 직접 고르기용 */
    fun launchable(ctx: Context): List<Pair<String, String>> = runCatching {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { it.second != ctx.packageName }.distinctBy { it.second }.sortedBy { it.first }
    }.getOrDefault(emptyList())

    private fun find(ctx: Context, b: Bike): String? = run {
        val pm = ctx.packageManager
        b.pkgs.firstOrNull { p -> runCatching { pm.getLaunchIntentForPackage(p) != null }.getOrDefault(false) }
            ?: runCatching {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .firstOrNull { ri -> matches(b, ri.loadLabel(pm).toString(), ri.activityInfo.packageName) }
                    ?.activityInfo?.packageName
            }.getOrNull()
    }

    /** 앱 이름("일레클", "ELECLE 일레클", "elecle - 전기자전거") 어디에든 들어 있거나 패키지 이름에 낱말이 있으면 그 앱 */
    internal fun matches(b: Bike, label: String, pkg: String): Boolean {
        val l = label.lowercase().replace(" ", "")
        val p = pkg.lowercase()
        // "스윙"·"swing" 은 다른 앱 이름에도 흔해서 이름이 그걸로 시작할 때만
        // 카카오T 대리 기사용 앱은 자전거 앱이 아님
        if (b.name == "카카오T" && listOf("대리", "기사", "driver").any { it in l || it in p }) return false
        val labelHit = b.labels.any { w -> if (b.name == "스윙") l.startsWith(w) else w in l }
        return labelHit || b.pkgWords.any { it in p }
    }

    /** 앱 열기. 안 깔려 있으면 플레이스토어에서 찾기 */
    fun open(ctx: Context, b: Bike): Boolean {
        val p = pkg(ctx, b)
        val i = p?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(b.store)))
        return runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }
}
