package com.daeri.navi

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** 카카오맵 / 네이버지도 앱을 길안내 화면으로 바로 연다. */
object MapLauncher {
    const val KAKAO = "net.daum.android.map"
    const val NAVER = "com.nhn.android.nmap"

    enum class App { KAKAO, NAVER }
    enum class Mode { CAR, TRANSIT, WALK }

    private fun enc(s: String) = Uri.encode(s)

    /** from == null 이면 현재 위치에서 출발. */
    fun route(ctx: Context, app: App, from: Geo.Pt?, to: Geo.Pt, mode: Mode = Mode.CAR) {
        val uri = when (app) {
            App.KAKAO -> buildString {
                append("kakaomap://route?")
                from?.let { append("sp=${it.lat},${it.lng}&") }
                append("ep=${to.lat},${to.lng}&by=")
                append(when (mode) { Mode.CAR -> "CAR"; Mode.WALK -> "FOOT"; Mode.TRANSIT -> "PUBLICTRANSIT" })
            }
            App.NAVER -> buildString {
                append("nmap://route/").append(when (mode) { Mode.CAR -> "car"; Mode.WALK -> "walk"; Mode.TRANSIT -> "public" }).append("?")
                from?.let { append("slat=${it.lat}&slng=${it.lng}&sname=${enc(it.label)}&") }
                append("dlat=${to.lat}&dlng=${to.lng}&dname=${enc(to.label)}&appname=${ctx.packageName}")
            }
        }
        open(ctx, app, uri)
    }

    /**
     * 경유지를 거치는 자동차 길안내: 출발 → 경유(최대 3곳) → 도착.
     * 네이버지도: v1lat·v1lng·v1name … / 카카오맵: map.kakao.com/link/by/car/출발/경유/도착 (카카오맵 앱으로 열림)
     */
    fun routeVia(ctx: Context, app: App, from: Geo.Pt, vias: List<Geo.Pt>, to: Geo.Pt) {
        if (vias.isEmpty()) { route(ctx, app, from, to); return }
        fun name(p: Geo.Pt, d: String) = p.label.replace(",", " ").replace("/", " ").ifBlank { d }
        when (app) {
            App.NAVER -> open(ctx, app, buildString {
                append("nmap://route/car?slat=${from.lat}&slng=${from.lng}&sname=${enc(name(from, "출발"))}&")
                vias.take(3).forEachIndexed { i, v -> append("v${i + 1}lat=${v.lat}&v${i + 1}lng=${v.lng}&v${i + 1}name=${enc(name(v, "경유"))}&") }
                append("dlat=${to.lat}&dlng=${to.lng}&dname=${enc(name(to, "도착"))}&appname=${ctx.packageName}")
            })
            App.KAKAO -> {
                val pts = listOf(from to "출발") + vias.take(3).map { it to "경유" } + (to to "도착")
                val url = "https://map.kakao.com/link/by/car/" + pts.joinToString("/") { (p, d) -> "${enc(name(p, d))},${p.lat},${p.lng}" }
                // 카카오맵 앱으로 바로 (앱이 없으면 인터넷 창으로)
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { ctx.startActivity(Intent(i).setPackage(KAKAO)) }
                    .recoverCatching { ctx.startActivity(i) }
                    .onFailure { route(ctx, app, from, to) }
            }
        }
    }

    /** 좌표를 못 찾았을 때: 지도 앱 검색창에 주소를 넣어서 연다. */
    fun search(ctx: Context, app: App, query: String) {
        val uri = when (app) {
            App.KAKAO -> "kakaomap://search?q=${enc(query)}"
            App.NAVER -> "nmap://search?query=${enc(query)}&appname=${ctx.packageName}"
        }
        open(ctx, app, uri)
    }

    private fun open(ctx: Context, app: App, uri: String) {
        val pkg = if (app == App.KAKAO) KAKAO else NAVER
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "지도 앱이 설치되어 있지 않아 설치 화면으로 이동합니다", Toast.LENGTH_SHORT).show()
            runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
