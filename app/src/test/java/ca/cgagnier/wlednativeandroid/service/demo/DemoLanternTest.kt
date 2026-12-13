package ca.cgagnier.wlednativeandroid.service.demo

import ca.cgagnier.wlednativeandroid.model.wledapi.DeviceStateInfo
import ca.cgagnier.wlednativeandroid.service.schedule.ScheduleCodec
import ca.cgagnier.wlednativeandroid.service.update.ApprovedFirmware
import com.squareup.moshi.Moshi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DemoLanternTest {
    private val assets = File("src/main/assets/demo-lantern")
    private val files: (String) -> ByteArray? = { name -> File(assets, name).takeIf { it.exists() }?.readBytes() }
    private val catalog = DemoLantern.Catalog.parse(File(assets, "effects.json").readText())
    private val lantern = DemoLantern(catalog)
    private val api = DemoLanternApi(lantern, files)

    private fun obj(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun get(path: String): DemoLanternApi.Response = api.handle("GET", path, ByteArray(0), null, 0).response

    private fun post(path: String, body: String): DemoLanternApi.Result =
        api.handle("POST", path, body.toByteArray(), "application/json", 0)

    private val segment get() = lantern.state["seg"]!!.jsonArray[0].jsonObject

    @Test
    fun catalogMatchesWled0153() {
        assertEquals(187, catalog.effects.size)
        assertEquals("Solid", catalog.effects[0])
        assertEquals("Breathe", catalog.effects[2])
        assertEquals(catalog.effects.size, catalog.effectData.size)
        assertEquals("Default", catalog.palettes[0])
    }

    @Test
    fun appParsesStateAndInfo() {
        val parsed = Moshi.Builder().build().adapter(DeviceStateInfo::class.java).fromJson(api.stateAndInfo(1))
        assertNotNull(parsed)
        assertEquals(DemoLantern.MAC, parsed!!.info.macAddress)
        assertEquals(DemoLantern.DEFAULT_NAME, parsed.info.name)
        assertEquals(true, parsed.state.isOn)
    }

    @Test
    fun firmwareIsTheApprovedOneSoNoUpdateIsOffered() {
        assertTrue(ApprovedFirmware.isApproved(DemoLantern.VERSION))
        assertNull(ApprovedFirmware.updateFor(DemoLantern.VERSION))
    }

    @Test
    fun changesColorBrightnessAndEffect() {
        val result =
            post("/json/state", """{"on":true,"bri":42,"seg":[{"id":0,"col":[[0,0,255],"FF0000"],"fx":2,"sx":200}]}""")
        assertTrue(result.changed)
        assertEquals(42, lantern.state.int("bri"))
        assertEquals("[0,0,255]", segment["col"]!!.jsonArray[0].toString())
        assertEquals("[255,0,0]", segment["col"]!!.jsonArray[1].toString())
        assertEquals(2, segment.int("fx"))
        val preview = lantern.preview.value
        assertEquals(DemoAnimation.BREATHE, preview.animation)
        assertEquals(0x0000FF, preview.colors[0])
    }

    @Test
    fun toggleAndUnknownEffect() {
        post("/json/state", """{"on":"t"}""")
        assertEquals(false, lantern.state.bool("on"))
        post("/json/state", """{"seg":{"fx":999}}""")
        assertEquals(0, segment.int("fx"))
        assertFalse(lantern.preview.value.on)
    }

    @Test
    fun verboseReturnsState() {
        val body = post("/json/state", """{"bri":10,"v":true}""").response.body.decodeToString()
        assertEquals(10, obj(body).int("bri"))
    }

    @Test
    fun savesAndAppliesPresets() {
        post("/json/state", """{"seg":[{"col":[[0,255,0]]}]}""")
        post("/json/state", """{"psave":3,"n":"Green"}""")
        val presets = obj(get("/presets.json").body.decodeToString())
        assertEquals("Green", presets["3"]!!.jsonObject.string("n"))
        post("/json/state", """{"seg":[{"col":[[9,9,9]]}]}""")
        assertEquals(-1, lantern.state.int("ps"))
        post("/json/state", """{"ps":3}""")
        assertEquals(3, lantern.state.int("ps"))
        assertEquals("[0,255,0]", segment["col"]!!.jsonArray[0].toString())
        post("/json/state", """{"pdel":3}""")
        assertNull(lantern.presets["3"])
    }

    @Test
    fun scheduleStylePresetSavesOnlyGivenFields() {
        post("/json/state", """{"psave":250,"n":"Lights off","on":false,"o":true}""")
        val preset = lantern.presets["250"]!!.jsonObject
        assertEquals(setOf("n", "on"), preset.keys)
        assertEquals(true, lantern.state.bool("on"))
    }

    @Test
    fun playlistStartsWithItsFirstPreset() {
        post("/json/state", """{"seg":[{"col":[[1,2,3]]}]}""")
        post("/json/state", """{"psave":1,"n":"One"}""")
        post("/json/state", """{"psave":5,"n":"List","o":true,"playlist":{"ps":[1],"dur":[100],"transition":[7]}}""")
        post("/json/state", """{"seg":[{"col":[[9,9,9]]}]}""")
        post("/json/state", """{"ps":5}""")
        assertEquals(5, lantern.state.int("pl"))
        assertEquals("[1,2,3]", segment["col"]!!.jsonArray[0].toString())
    }

    @Test
    fun configMergesSchedulesAndKeepsTheRest() {
        val timers = """[{"en":1,"hour":18,"min":0,"macro":250,"dow":127}]"""
        assertTrue(post("/json/cfg", """{"timers":{"ins":$timers},"if":{"ntp":{"tz":3}}}""").changed)
        val cfg = obj(get("/json/cfg").body.decodeToString())
        assertEquals(3, cfg.obj("if")!!.obj("ntp")!!.int("tz"))
        assertEquals("0.wled.pool.ntp.org", cfg.obj("if")!!.obj("ntp")!!.string("host"))
        val ins = cfg.obj("timers")!!["ins"] as JsonArray
        val moshiList = Moshi.Builder().build().adapter(List::class.java).fromJson(ins.toString())!!
        assertEquals(1, ScheduleCodec.decode(moshiList, currentFormat = false).size)
    }

    @Test
    fun renameShowsInInfo() {
        post("/json/cfg", """{"id":{"name":"Living room"}}""")
        assertEquals("Living room", lantern.info()["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun uploadReplacesPresets() {
        val body = "--b\r\nContent-Disposition: form-data; name=\"data\"; filename=\"/presets.json\"\r\n" +
            "Content-Type: application/json\r\n\r\n{\"0\":{},\"7\":{\"n\":\"Pack\"}}\r\n--b--\r\n"
        val result = api.handle("POST", "/upload", body.toByteArray(), "multipart/form-data; boundary=b", 0)
        assertTrue(result.changed)
        assertEquals("Pack", lantern.presets["7"]!!.jsonObject.string("n"))
    }

    @Test
    fun servesControlPageAndCatalogs() {
        assertEquals(200, get("/").status)
        assertTrue(get("/").body.decodeToString().contains("index.js"))
        assertEquals(200, get("/index.js").status)
        assertEquals(
            catalog.effects.size,
            Json.parseToJsonElement(get("/json/eff").body.decodeToString()).jsonArray.size,
        )
        assertEquals(404, get("/nothing").status)
    }

    @Test
    fun neverAsksToReportUpgrades() {
        val body = obj(get("/edit?edit=/version-info.json").body.decodeToString())
        assertEquals(true, body.bool("neverAsk"))
    }

    @Test
    fun socketMessagesChangeStateAndAnswerVerbose() {
        val (reply, changed) = api.handleSocketMessage("""{"bri":77}""", 1)
        assertTrue(changed)
        assertNull(reply)
        val (stateReply, _) = api.handleSocketMessage("""{"v":true}""", 1)
        assertEquals(77, obj(stateReply!!).obj("state")!!.int("bri"))
    }

    @Test
    fun survivesRestart() {
        post("/json/state", """{"psave":9,"n":"Kept"}""")
        val restored = DemoLantern(catalog, lantern.save())
        assertEquals("Kept", restored.presets["9"]!!.jsonObject.string("n"))
    }

    @Test
    fun previewColorsFollowBrightnessAndPower() {
        post("/json/state", """{"bri":255,"seg":[{"col":[[255,0,0]],"fx":0}]}""")
        assertEquals(0xFF0000, ParolColors.dot(lantern.preview.value, 0, 60, 0f))
        post("/json/state", """{"on":false}""")
        assertEquals(0, ParolColors.dot(lantern.preview.value, 0, 60, 0f))
    }

    @Test
    fun animationFamilies() {
        assertEquals(DemoAnimation.SOLID, DemoAnimation.forEffect(0, "Solid"))
        assertEquals(DemoAnimation.RAINBOW, DemoAnimation.forEffect(9, "Rainbow"))
        assertEquals(DemoAnimation.TWINKLE, DemoAnimation.forEffect(74, "Twinklefox"))
        assertEquals(DemoAnimation.COLOR_CYCLE, DemoAnimation.forEffect(7, "Dynamic"))
    }
}
