package com.elysium369.meet.ride.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class RideFareBidPolicyTest {
    @Test
    fun `CRC manual fares keep the exact amount and controls adjust by three hundred`() {
        assertEquals(2_500.0, RideFareBidPolicy.normalize(2_500.0, "CRC"), 0.0)
        assertEquals(2_700.0, RideFareBidPolicy.adjust(2_400.0, "CRC", 1), 0.0)
        assertEquals(2_100.0, RideFareBidPolicy.adjust(2_400.0, "CRC", -1), 0.0)
    }

    @Test
    fun `CRC floor is enforced and higher passenger amounts are not capped`() {
        assertEquals(900.0, RideFareBidPolicy.normalize(1.0, "CRC"), 0.0)
        assertEquals(90_000.0, RideFareBidPolicy.normalize(90_000.0, "CRC"), 0.0)
        assertEquals(Long.MAX_VALUE, RideFareBidPolicy.adjustMinor(Long.MAX_VALUE - 1, "CRC", 1))
    }

    @Test
    fun `USD minimum equals the existing converted CRC 900 floor`() {
        assertEquals(180L, RideFareBidPolicy.minimumMinor("USD"))
        assertEquals(180L, RideFareBidPolicy.convertCrcUsdMinor(900L, "CRC", "USD"))
        assertEquals(900L, RideFareBidPolicy.convertCrcUsdMinor(180L, "USD", "CRC"))
    }

    @Test
    fun `manual values above floor keep the exact amount`() {
        assertEquals(1_051L, RideFareBidPolicy.normalizeMinor(1_051L, "CRC"))
    }
}
