package com.daeri.navi

import android.content.Context

/** 어떤 앱이 대리·탁송 앱인지 (콜 읽기·알림 감시가 같이 씀) */
object CallApps {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private fun label(ctx: Context, pkg: String): String = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** 대리·탁송 앱만. 카톡·문자·브라우저·채팅앱 등은 아님 */
    fun isCallApp(ctx: Context, pkg: String): Boolean = cache.getOrPut(pkg) {
        // 최강대리기사 같은 기록·관리용 앱은 대리 앱이 아니다
        if ("choigang" in pkg.lowercase() || label(ctx, pkg).let { "최강" in it }) false
        else if (listOf("callmaner", "logi", "kakao.driver", "kakaomobility.driver", "daeri", "takson", "tmap.driver", "tmapdriver", "tmap.daeri", "idrive", "i-drive").any { it in pkg.lowercase() }) true
        else label(ctx, pkg).let { l ->
            // 아이드라이브(앱 이름에 '드라이브')도 대리 앱
            listOf("대리", "로지", "콜마너", "탁송", "기사", "드라이버", "드라이브", "커넥트").any { it in l } ||
                "driver" in l.lowercase() || "idrive" in l.lowercase().replace("-", "").replace(" ", "")
        }
    }
}
