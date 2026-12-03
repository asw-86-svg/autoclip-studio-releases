package com.daeri.navi

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.daeri.navi.Store.autoOffWithApps
import com.daeri.navi.Store.autoPaused
import com.daeri.navi.Store.detectPaused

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

/**
 * 대리 어플이 켜져 있는 동안 상단에 떠 있는 알림을 본다 (알림 접근 권한 필요).
 * 대리 어플 알림이 있다가 전부 사라지면 → 1분 뒤에도 없으면 자동 퇴근 (말풍선·0.5초 확인 끔).
 * 자동 퇴근한 뒤 대리 어플 알림이 다시 뜨면 → 자동으로 다시 켠다. 직접 누른 퇴근은 건드리지 않는다.
 */
class AppWatchService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    /** 켜진 뒤 대리 어플 알림을 한 번이라도 봤는가 (알림을 안 띄우는 어플만 쓰면 자동 퇴근하지 않게) */
    private var sawAny = false
    private val offTask = Runnable { check(final = true) }

    override fun onListenerConnected() { check(final = false) }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { check(final = false) }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { check(final = false) }
    override fun onListenerDisconnected() { handler.removeCallbacks(offTask) }

    private fun check(final: Boolean) {
        if (!autoOffWithApps) { handler.removeCallbacks(offTask); return }
        val any = runCatching { activeNotifications.any { it.packageName != packageName && CallApps.isCallApp(this, it.packageName) } }.getOrDefault(true)
        when (decide(any, detectPaused, autoPaused, sawAny, final)) {
            Act.RESUME -> {
                handler.removeCallbacks(offTask)
                detectPaused = false; autoPaused = false
                CallReaderService.instance?.applyBubbleMode()
                Store.setStatus(this, "🟢 대리 어플이 켜져서 자동으로 다시 켰어요")
            }
            Act.WAIT -> { handler.removeCallbacks(offTask); handler.postDelayed(offTask, OFF_DELAY_MS) }
            Act.PAUSE -> {
                detectPaused = true; autoPaused = true
                CallReaderService.instance?.hideBubble()
                Store.setStatus(this, "⚪ 대리 어플이 모두 꺼져서 자동 퇴근했어요")
            }
            Act.CANCEL -> handler.removeCallbacks(offTask)
            Act.NONE -> {}
        }
        if (any) sawAny = true
    }

    enum class Act { NONE, CANCEL, WAIT, PAUSE, RESUME }

    companion object {
        const val OFF_DELAY_MS = 60_000L

        /**
         * any = 지금 대리 어플 알림이 하나라도 있는가, final = 1분 기다린 뒤의 확인인가.
         * 알림이 있으면: 자동 퇴근 상태였으면 다시 켬, 아니면 대기 중이던 끄기를 취소.
         * 알림이 없으면: 출근 중이고 전에 알림을 본 적이 있을 때만 → 1분 기다렸다가(WAIT) 그래도 없으면 퇴근(PAUSE).
         */
        fun decide(any: Boolean, paused: Boolean, autoPaused: Boolean, sawAny: Boolean, final: Boolean): Act = when {
            any && paused && autoPaused -> Act.RESUME
            any -> Act.CANCEL
            paused || !sawAny -> Act.NONE
            final -> Act.PAUSE
            else -> Act.WAIT
        }

        /** 폰 설정에서 콜단지에 '알림 접근'이 허용되어 있는가 */
        fun granted(ctx: Context): Boolean =
            Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty().contains(ctx.packageName)
    }
}
