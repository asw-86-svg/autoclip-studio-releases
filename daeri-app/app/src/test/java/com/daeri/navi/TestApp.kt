package com.daeri.navi

/** 시험에서는 공휴일 목록을 인터넷에서 받지 않는다 (시험마다 새로 만들어져서 늘 같은 상태로 시작). 받아 오는 시험은 HolidayTest 가 직접 바꿔 끼운다 */
class TestApp : android.app.Application() {
    override fun onCreate() { super.onCreate(); Holidays.fake = { throw java.io.IOException("시험에서는 인터넷을 안 쓴다") } }
}
