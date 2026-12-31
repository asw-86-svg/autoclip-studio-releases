package com.daeri.navi

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/** 지금 내 위치 (도착시간 계산용). 결과는 메인 스레드에서 콜백. */
object Loc {
    fun hasPerm(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun pt(l: Location) = Geo.Pt(l.latitude, l.longitude, "현재 위치", "")

    /** 기다리지 않고 바로 쓸 수 있는 최근 위치 (30분 이내) — 주소 찾을 때 근처 우선용 */
    @SuppressLint("MissingPermission")
    fun lastPt(ctx: Context, maxAgeMin: Int = 30): Geo.Pt? {
        if (!hasPerm(ctx)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val l = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: return null
        return if (System.currentTimeMillis() - l.time < maxAgeMin * 60_000L) pt(l) else null
    }

    @SuppressLint("MissingPermission")
    fun current(ctx: Context, cb: (Geo.Pt?) -> Unit) {
        if (!hasPerm(ctx)) { cb(null); return }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 2 * 60_000) { cb(pt(last)); return }
        if (Build.VERSION.SDK_INT < 30 || providers.isEmpty()) { cb(last?.let(::pt)); return }

        var done = false
        val main = Handler(Looper.getMainLooper())
        main.postDelayed({ if (!done) { done = true; cb(last?.let(::pt)) } }, 8000)
        val p = if (LocationManager.NETWORK_PROVIDER in providers) LocationManager.NETWORK_PROVIDER else providers.first()
        runCatching {
            lm.getCurrentLocation(p, null, ctx.mainExecutor) { loc ->
                if (!done) { done = true; cb((loc ?: last)?.let(::pt)) }
            }
        }.onFailure { if (!done) { done = true; cb(last?.let(::pt)) } }
    }

    /**
     * 실시간 위치: 화면을 보는 동안 GPS·네트워크 위치가 바뀔 때마다 cb (메인 스레드).
     * 돌려준 함수를 부르면 멈춘다. 권한이 없으면 아무것도 안 함.
     */
    @SuppressLint("MissingPermission")
    fun watch(ctx: Context, cb: (Geo.Pt) -> Unit): () -> Unit {
        if (!hasPerm(ctx)) return {}
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        // 기지국·와이파이 위치는 수십~수백 m 씩 어긋난다. GPS 가 잡혀 있으면 그쪽을 믿고, GPS 자리와 정말 멀어졌을 때만 (지하·건물 안) 쓴다 → 점이 왔다 갔다 하지 않음
        var gps: Location? = null; var gpsAt = 0L
        val l = android.location.LocationListener { loc ->
            val now = android.os.SystemClock.elapsedRealtime(); val g = gps
            if (loc.provider == LocationManager.GPS_PROVIDER) { gps = loc; gpsAt = now }
            else if (g != null && (now - gpsAt < 20_000 || g.distanceTo(loc) <= maxOf(loc.accuracy, 50f))) return@LocationListener
            cb(pt(loc))
        }
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        // 먼저 최근 위치로 바로 한 번
        providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
            ?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000L }?.let { cb(pt(it)) }
        for (pr in providers) runCatching { lm.requestLocationUpdates(pr, 5000L, 10f, l, Looper.getMainLooper()) }
        return { runCatching { lm.removeUpdates(l) } }
    }
}
