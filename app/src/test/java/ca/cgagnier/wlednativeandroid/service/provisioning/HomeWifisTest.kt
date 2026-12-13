package ca.cgagnier.wlednativeandroid.service.provisioning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeWifisTest {
    private fun entry(ssid: String, ip: List<Double> = listOf(0.0, 0.0, 0.0, 0.0)) = mapOf(
        "ssid" to ssid,
        "pskl" to 8.0,
        "ip" to ip,
        "gw" to listOf(0.0, 0.0, 0.0, 0.0),
        "sn" to listOf(255.0, 255.0, 255.0, 0.0),
    )

    private fun cfg(vararg entries: Map<String, Any>) = mapOf("nw" to mapOf("ins" to entries.toList()))

    @Test
    fun savedSkipsWledsPlaceholder() {
        assertEquals(emptyList<String>(), HomeWifis.saved(cfg(entry("Your_Network"))))
        assertEquals(listOf("Home", "Beach"), HomeWifis.saved(cfg(entry("Home"), entry("Beach"))))
    }

    @Test
    fun aNewLanternGetsItsFirstWifiInTheFirstPlace() {
        assertEquals(HomeWifiSlot.Add(0), HomeWifis.slotFor(cfg(entry("Your_Network")), "Home"))
        assertEquals(HomeWifiSlot.Add(0), HomeWifis.slotFor(emptyMap<String, Any>(), "Home"))
    }

    @Test
    fun aKnownWifiKeepsItsPlaceAndANewOneIsAdded() {
        val two = cfg(entry("Home"), entry("Beach"))
        assertEquals(HomeWifiSlot.Update(1), HomeWifis.slotFor(two, "Beach"))
        assertEquals(HomeWifiSlot.Add(2), HomeWifis.slotFor(two, "Office"))
        assertNull(HomeWifis.slotFor(cfg(entry("A"), entry("B"), entry("C")), "D"))
    }

    @Test
    fun olderFirmwareAlwaysUsesTheFirstPlace() {
        assertEquals(HomeWifiSlot.Add(0), HomeWifis.slotFor(cfg(entry("Home")), "Beach", several = false))
        val ins = HomeWifis.ins(cfg(entry("Home")), 0, "Beach", "pw123456", several = false)
        assertEquals(listOf(mapOf("ssid" to "Beach", "psk" to "pw123456")), ins)
    }

    @Test
    fun addingSendsTheOthersBackWithoutPasswordsAndWithTheirAddresses() {
        val ins = HomeWifis.ins(cfg(entry("Home", ip = listOf(192.0, 168.0, 1.0, 50.0))), 1, "Beach", "pw123456")
        assertEquals(2, ins.size)
        assertEquals("Home", ins[0]["ssid"])
        assertFalse(ins[0].containsKey("psk"))
        assertEquals(listOf(192L, 168L, 1L, 50L), ins[0]["ip"])
        assertEquals(mapOf("ssid" to "Beach", "psk" to "pw123456"), ins[1])
    }

    @Test
    fun replacingAPlaceDropsTheOldStaticAddressButUpdatingKeepsIt() {
        val config = cfg(entry("A"), entry("B", ip = listOf(10.0, 0.0, 0.0, 9.0)), entry("C"))
        assertFalse(HomeWifis.ins(config, 1, "D", "pw123456")[1].containsKey("ip"))
        assertEquals(listOf(10L, 0L, 0L, 9L), HomeWifis.ins(config, 1, "B", "new12345")[1]["ip"])
    }

    @Test
    fun severalWifisStartWithFirmware015() {
        assertTrue(HomeWifis.supportsSeveral("0.15.3"))
        assertTrue(HomeWifis.supportsSeveral("0.16.0-b1"))
        assertTrue(HomeWifis.supportsSeveral("16.0.1"))
        assertFalse(HomeWifis.supportsSeveral("0.14.4"))
        assertFalse(HomeWifis.supportsSeveral(null))
    }
}
