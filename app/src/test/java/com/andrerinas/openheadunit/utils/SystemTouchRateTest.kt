package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class SystemTouchRateTest {

    @Test fun theConfirmedFastRateGivesTheFasterSendRate() {
        assertEquals(240, SystemTouchRate.sendRateFor("1"))
        assertEquals(240, SystemTouchRate.sendRateFor(" 1\n"))
    }

    @Test fun factoryAbsentOrUnknownGivesTheStockSendRate() {
        assertEquals(120, SystemTouchRate.sendRateFor("0"))
        assertEquals(120, SystemTouchRate.sendRateFor(""))
        assertEquals(120, SystemTouchRate.sendRateFor(null))
        assertEquals(120, SystemTouchRate.sendRateFor("2"))
    }
}
