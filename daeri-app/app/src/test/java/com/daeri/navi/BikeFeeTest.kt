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
