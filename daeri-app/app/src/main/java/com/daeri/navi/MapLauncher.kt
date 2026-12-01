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

    const val KAKAONAVI = "com.locnall.KimGiSa"
    const val TMAP = "com.skt.tmap.ku"

    /** nav = 자동차 내비 전용 (도보·대중교통·출발지 지정 없음: 지금 위치 → 목적지) */
    enum class App(val pkg: String, val label: String, val short: String, val nav: Boolean) {
        KAKAO(MapLauncher.KAKAO, "카카오맵", "카카오", false), NAVER(MapLauncher.NAVER, "네이버지도", "네이버", false),
        KAKAONAVI(MapLauncher.KAKAONAVI, "카카오내비", "카내비", true), TMAP(MapLauncher.TMAP, "티맵", "티맵", true),
    }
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
            App.KAKAONAVI, App.TMAP -> naviUri(app, to)
            App.NAVER -> buildString {
                append("nmap://route/").append(when (mode) { Mode.CAR -> "car"; Mode.WALK -> "walk"; Mode.TRANSIT -> "public" }).append("?")
                from?.let { append("slat=${it.lat}&slng=${it.lng}&sname=${enc(it.label)}&") }
                append("dlat=${to.lat}&dlng=${to.lng}&dname=${enc(to.label)}&appname=${ctx.packageName}")
            }
        }
        open(ctx, app, uri)
    }

    /**
     * 내비 앱: 지금 위치 → 목적지 자동차 길안내.
     * 카카오내비는 카카오 개발자 키가 든 주소(kakaonavi-sdk)로 열어야 목적지가 들어간다 — 경유지(3곳까지)도 넣을 수 있다.
     */
    private fun naviUri(app: App, to: Geo.Pt, vias: List<Geo.Pt> = emptyList()): String {
        fun nm(p: Geo.Pt, d: String) = p.label.replace(",", " ").ifBlank { d }
        if (app == App.TMAP) {
            // 경유지가 없으면 확인된 주소 그대로. 있으면 티맵 연동 형식(rGo…, rV1…)으로 경유지 2곳까지 넣어 본다
            if (vias.isEmpty()) return "tmap://route?goalname=${enc(nm(to, "도착"))}&goalx=${to.lng}&goaly=${to.lat}"
            return buildString {
                append("tmap://?rGoName=${enc(nm(to, "도착"))}&rGoX=${to.lng}&rGoY=${to.lat}")
                vias.take(2).forEachIndexed { i, v -> append("&rV${i + 1}Name=${enc(nm(v, "경유"))}&rV${i + 1}X=${v.lng}&rV${i + 1}Y=${v.lat}") }
            }
        }
        fun pt(p: Geo.Pt, d: String) = org.json.JSONObject().put("name", nm(p, d)).put("x", p.lng).put("y", p.lat)
        val param = org.json.JSONObject().put("destination", pt(to, "도착")).put("option", org.json.JSONObject().put("coord_type", "wgs84").put("route_info", true))  // route_info: 바로 안내하지 않고 전체 경로 화면부터
        if (vias.isNotEmpty()) param.put("via_list", org.json.JSONArray(vias.take(3).map { pt(it, "경유") }))
        val extras = org.json.JSONObject().put("KA", "sdk/1.43.5 os/javascript sdk_type/javascript lang/ko-KR device/Linux_armv8l origin/" + enc(JS_ORIGIN))
        return "kakaonavi-sdk://navigate?param=${enc(param.toString())}&apiver=1.0&appkey=${BuiltIn.js}&extras=${enc(extras.toString())}"
    }
    private const val JS_ORIGIN = "https://appassets.androidplatform.net"

    /**
     * 경유지를 거치는 자동차 길안내: 출발 → 경유(최대 3곳) → 도착.
     * 네이버지도: v1lat·v1lng·v1name … (공식) / 카카오맵: 앱 주소에 vp= 를 넣어 봄 (공식 칸 아님)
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
            // 카카오맵 앱은 반드시 앱으로 연다 (인터넷 주소로 열면 크롬이 뜸).
            // vp(경유) 를 넣으면 카카오맵 앱 길찾기에 경유지가 들어간다 (기사님 휴대폰에서 확인됨)
            App.KAKAO -> open(ctx, app, buildString {
                append("kakaomap://route?sp=${from.lat},${from.lng}&")
                vias.take(1).forEach { v -> append("vp=${v.lat},${v.lng}&") }
                append("ep=${to.lat},${to.lng}&by=CAR")
            })
            // 카카오내비·티맵 모두 경유지까지 넣어서 연다
            App.KAKAONAVI, App.TMAP -> open(ctx, app, naviUri(app, to, vias))
        }
    }

    /** 좌표를 못 찾았을 때: 지도 앱 검색창에 주소를 넣어서 연다. */
    fun search(ctx: Context, app: App, query: String) {
        val uri = when (app) {
            App.KAKAO -> "kakaomap://search?q=${enc(query)}"
            App.NAVER -> "nmap://search?query=${enc(query)}&appname=${ctx.packageName}"
            App.TMAP -> "tmap://search?name=${enc(query)}"
            App.KAKAONAVI -> "kakaomap://search?q=${enc(query)}"
        }
        open(ctx, app, uri)
    }

    private fun open(ctx: Context, app: App, uri: String) {
        val pkg = app.pkg
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "${app.label} 앱을 열 수 없어 설치 화면으로 이동합니다", Toast.LENGTH_SHORT).show()
            runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
