package com.elysium369.meet.ride.map

import com.elysium369.meet.ui.screens.ride.RidePlaceVisualHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RidePlaceVisualHelperTest {

    @Test
    fun `isValidCoordinate rejects origin, NaN, infinity, and out-of-range values`() {
        assertFalse(RidePlaceVisualHelper.isValidCoordinate(0.0, 0.0))
        assertFalse(RidePlaceVisualHelper.isValidCoordinate(Double.NaN, -84.0))
        assertFalse(RidePlaceVisualHelper.isValidCoordinate(9.9, Double.POSITIVE_INFINITY))
        assertFalse(RidePlaceVisualHelper.isValidCoordinate(91.0, -84.0))
        assertFalse(RidePlaceVisualHelper.isValidCoordinate(9.9, -181.0))
        assertTrue(RidePlaceVisualHelper.isValidCoordinate(9.9281, -84.0907))
    }

    @Test
    fun `latLngToTileXY computes valid San Jose tile at zoom 18`() {
        val (x, y) = RidePlaceVisualHelper.latLngToTileXY(9.9281, -84.0907, 18)
        assertTrue("Expected x in 69000..71000, got $x", x in 69000..71000)
        assertTrue("Expected y in 123000..125000, got $y", y in 123000..125000)
        val url = RidePlaceVisualHelper.worldImageryTileUrl(9.9281, -84.0907, 18)
        assertNotNull(url)
        assertTrue(url!!.contains("/tile/18/$y/$x"))
        assertNull(RidePlaceVisualHelper.worldImageryTileUrl(0.0, 0.0))
    }

    @Test
    fun `street view and mapillary URLs format exact coordinates`() {
        val svApp = RidePlaceVisualHelper.streetViewAppUriString(9.9281, -84.0907)
        val svWeb = RidePlaceVisualHelper.streetViewWebUrl(9.9281, -84.0907)
        val mp = RidePlaceVisualHelper.mapillaryWebUrl(9.9281, -84.0907)
        assertEquals("google.streetview:cbll=9.928100,-84.090700", svApp)
        assertTrue(svWeb.contains("map_action=pano"))
        assertTrue(svWeb.contains("viewpoint=9.928100,-84.090700"))
        assertTrue(mp.contains("mapillary.com/app/?lat=9.928100&lon=-84.090700"))
    }

    @Test
    fun `formatFarePerKm returns honest rate or null for tiny distances`() {
        assertEquals("CRC 500/km", RidePlaceVisualHelper.formatFarePerKm(2500.0, 5.0, "CRC"))
        assertNull(RidePlaceVisualHelper.formatFarePerKm(2500.0, 0.0, "CRC"))
        assertNull(RidePlaceVisualHelper.formatFarePerKm(0.0, 5.0, "CRC"))
        assertNull(RidePlaceVisualHelper.formatFarePerKm(2500.0, 0.05, "CRC"))
    }
}
