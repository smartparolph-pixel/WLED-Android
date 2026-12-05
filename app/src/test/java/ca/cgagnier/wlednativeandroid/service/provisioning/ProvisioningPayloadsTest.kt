package ca.cgagnier.wlednativeandroid.service.provisioning

import ca.cgagnier.wlednativeandroid.service.timezone.WledTimezoneSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvisioningPayloadsTest {

    @Test
    fun wifiConfigJson_onlyTouchesFirstNetworkEntry() {
        val json = ProvisioningPayloads.wifiConfigJson("Home WiFi", "p@ss\"word")
        assertEquals("""{"nw":{"ins":[{"ssid":"Home WiFi","psk":"p@ss\"word"}]}}""", json)
    }

    @Test
    fun wifiConfigJson_sendsTheWholeListWhenGiven() {
        val ins = listOf(mapOf("ssid" to "Home"), mapOf("ssid" to "Beach", "psk" to "pw123456"))
        val json = ProvisioningPayloads.wifiConfigJson("Beach", "pw123456", ins = ins)
        assertEquals("""{"nw":{"ins":[{"ssid":"Home"},{"ssid":"Beach","psk":"pw123456"}]}}""", json)
    }

    @Test
    fun wifiConfigJson_addsTimezoneWhenGiven() {
        val json = ProvisioningPayloads.wifiConfigJson("Home", "secret123", WledTimezoneSetting(9, 0, exact = true))
        assertEquals(
            """{"nw":{"ins":[{"ssid":"Home","psk":"secret123"}]},"if":{"ntp":{"en":true,"tz":9,"offset":0}}}""",
            json,
        )
    }

    @Test
    fun sameMac_ignoresCaseAndSeparators() {
        assertTrue(ProvisioningPayloads.sameMac("AA:BB:CC:DD:EE:FF", "aabbccddeeff"))
        assertTrue(ProvisioningPayloads.sameMac("aa-bb-cc-dd-ee-ff", "AABBCCDDEEFF"))
    }

    @Test
    fun sameMac_rejectsMissingOrDifferent() {
        assertFalse(ProvisioningPayloads.sameMac(null, "aabbccddeeff"))
        assertFalse(ProvisioningPayloads.sameMac("", ""))
        assertFalse(ProvisioningPayloads.sameMac("aabbccddeeff", "aabbccddee00"))
    }

    private val moshi = com.squareup.moshi.Moshi.Builder().build()

    private fun parse(json: String): Map<*, *> = moshi.adapter(Map::class.java).fromJson(json)!!

    @Test
    fun powerLimit_setsTheTotal165LedsAndEachOutputWithEverythingElseKept() {
        // hw.led as WLED 0.15.3 writes it for a lantern: one output of 160 LEDs, limited to 850 mA.
        val cfg = parse(
            """{"hw":{"led":{"total":160,"maxpwr":850,"ledma":0,"ins":[{"start":0,"len":160,"pin":[2],""" +
                """"order":0,"rev":false,"skip":0,"type":22,"ref":false,"rgbwm":0,"freq":0,""" +
                """"maxpwr":850,"ledma":55}]}}}""",
        )
        val led = ProvisioningPayloads.powerLimitConfig(cfg)!!
        val json = ProvisioningPayloads.wifiConfigJson("Home", "secret123", led = led)
        assertEquals(
            """{"nw":{"ins":[{"ssid":"Home","psk":"secret123"}]},"hw":{"led":{"maxpwr":2000,"ins":[{"start":0,""" +
                """"len":165,"pin":[2],"order":0,"rev":false,"skip":0,"type":22,"ref":false,"rgbwm":0,"freq":0,""" +
                """"maxpwr":2000,"ledma":55}]}}}""",
            json,
        )
    }

    @Test
    fun powerLimit_isSplitAcrossOutputsByLedCount() {
        val cfg = parse("""{"hw":{"led":{"ins":[{"len":100,"pin":[2]},{"len":60,"pin":[4]},{"len":40,"pin":[5]}]}}}""")
        val ins = ProvisioningPayloads.powerLimitConfig(cfg)!!["ins"] as List<*>
        assertEquals(listOf(1000, 600, 400), ins.map { (it as Map<*, *>)["maxpwr"] })
    }

    @Test
    fun ledCount_is165OnAFactoryLanternAndCanBeLeftAlone() {
        // WLED's factory default: one output of 30 LEDs.
        val cfg = parse("""{"hw":{"led":{"ins":[{"start":0,"len":30,"pin":[2]}]}}}""")
        assertEquals(165, ((ProvisioningPayloads.powerLimitConfig(cfg)!!["ins"] as List<*>)[0] as Map<*, *>)["len"])
        val kept = ProvisioningPayloads.powerLimitConfig(cfg, ledCount = null)!!["ins"] as List<*>
        assertEquals(30L, (kept[0] as Map<*, *>)["len"])
    }

    @Test
    fun powerLimit_changesNothingWithoutOutputs() {
        assertEquals(null, ProvisioningPayloads.powerLimitConfig(parse("""{"hw":{"led":{}}}""")))
        assertEquals(null, ProvisioningPayloads.powerLimitConfig(parse("""{}""")))
    }

    @Test
    fun deviceNameIsSavedOnTheDevice() {
        val json = ProvisioningPayloads.wifiConfigJson("Home", "secret123", name = "Living Room Parol")
        assertEquals("""{"nw":{"ins":[{"ssid":"Home","psk":"secret123"}]},"id":{"name":"Living Room Parol"}}""", json)
        assertFalse(ProvisioningPayloads.wifiConfigJson("Home", "secret123", name = " ").contains("\"id\""))
    }

    @Test
    fun lanternWifiIsSentWithTheCredentials() {
        val ap = mapOf("ssid" to "Parol-E4F5", "psk" to "k7m2q9xd")
        val cfg = parse(ProvisioningPayloads.wifiConfigJson("Home", "secret123", ap = ap))
        assertEquals(ap, cfg["ap"])
        assertFalse(ProvisioningPayloads.wifiConfigJson("Home", "secret123").contains("\"ap\""))
    }

    @Test
    fun renameSetsOnlyTheLanternName() {
        assertEquals(
            """{"id":{"name":"Living Room Parol"}}""",
            ProvisioningPayloads.nameConfigJson("Living Room Parol"),
        )
        assertEquals("1234", parse(ProvisioningPayloads.nameConfigJson("Parol", "1234"))["pin"])
    }
}
