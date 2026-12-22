package com.sitright.app

import com.sitright.app.ui.dailyLimitMinus
import com.sitright.app.ui.dailyLimitPlus
import org.junit.Assert.assertEquals
import org.junit.Test

class DailyLimitStepTest {

    private fun m(minutes: Long) = minutes * 60_000L

    @Test
    fun `minus steps by 5 minutes down to 5 then by 1 minute down to 1`() {
        assertEquals(m(15), dailyLimitMinus(m(20)))
        assertEquals(m(5), dailyLimitMinus(m(10)))
        assertEquals(m(4), dailyLimitMinus(m(5)))
        assertEquals(m(3), dailyLimitMinus(m(4)))
        assertEquals(m(2), dailyLimitMinus(m(3)))
        assertEquals(m(1), dailyLimitMinus(m(2)))
        assertEquals(m(1), dailyLimitMinus(m(1))) // 不低于 1 分钟
    }

    @Test
    fun `plus steps by 1 minute below 5 and by 5 minutes from 5 up to 240`() {
        assertEquals(m(2), dailyLimitPlus(m(1)))
        assertEquals(m(5), dailyLimitPlus(m(4)))
        assertEquals(m(10), dailyLimitPlus(m(5)))
        assertEquals(m(20), dailyLimitPlus(m(15)))
        assertEquals(m(240), dailyLimitPlus(m(240))) // 不超过 240 分钟
    }
}
