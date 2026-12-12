package com.daeri.navi

import com.daeri.navi.Store.bikeMonthly
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BikeFeeTest {
    @Test fun eachFeeSummed() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(0, app.bikeMonthly)
        Store.setBikeFee(app, "카카오T", 9900)
        Store.setBikeFee(app, "일레클", 12000)
        Store.setBikeFee(app, "스윙", -5)
        assertEquals(9900, Store.bikeFee(app, "카카오T"))
        assertEquals(0, Store.bikeFee(app, "스윙"))
        assertEquals(21900, app.bikeMonthly)
    }
}

class BikeMatchTest {
    private fun b(n: String) = BikeApps.all.first { it.name == n }
    @Test fun labels() {
        org.junit.Assert.assertTrue(BikeApps.matches(b("일레클"), "ELECLE 일레클", "x.y"))
        org.junit.Assert.assertTrue(BikeApps.matches(b("일레클"), "쏘카일레클", "kr.co.socar.x"))
        org.junit.Assert.assertFalse(BikeApps.matches(b("일레클"), "쏘카", "kr.co.socar.socar"))
        org.junit.Assert.assertTrue(BikeApps.matches(b("스윙"), "SWING", "x.y"))
        org.junit.Assert.assertTrue(BikeApps.matches(b("지쿠"), "지쿠", "x.y"))
        org.junit.Assert.assertTrue(BikeApps.matches(b("일레클"), "Elecle", "x.y"))
        org.junit.Assert.assertTrue(BikeApps.matches(b("일레클"), "전기자전거", "com.nine.elecle.app"))
        org.junit.Assert.assertTrue(BikeApps.matches(b("카카오T"), "카카오 T", "com.kakao.taxi"))
        org.junit.Assert.assertFalse(BikeApps.matches(b("카카오T"), "카카오T 대리기사", "com.kakaomobility.driver"))
        org.junit.Assert.assertTrue(BikeApps.matches(b("지쿠"), "GCOO", "io.gbike.gcooter"))
        org.junit.Assert.assertFalse(BikeApps.matches(b("스윙"), "골프스윙분석", "com.golf.app"))
    }
}
