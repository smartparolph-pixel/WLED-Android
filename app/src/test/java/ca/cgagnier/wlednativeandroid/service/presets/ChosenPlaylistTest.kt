package ca.cgagnier.wlednativeandroid.service.presets

import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChosenPlaylistTest {
    private val moshi = Moshi.Builder().build()

    private fun parse(json: String): Map<*, *> = moshi.adapter(Map::class.java).fromJson(json)!!

    // 7 = Sky Full of Sparks, 12 = Chill Mode (playlists), 3 = a single effect, 249/250 = schedule presets.
    private val presets = parse(
        """
        {"3":{"n":"Fireworks","seg":{"fx":42}},
         "7":{"n":"Sky","playlist":{"ps":[1,2]}},
         "12":{"n":"Chill","playlist":{"ps":[3]}},
         "249":{"n":"Schedule: Off","on":false},
         "250":{"n":"Schedule: On","on":true}}
        """.trimIndent(),
    )

    private val cfg = parse(
        """
        {"def":{"ps":7,"on":true,"bri":255},
         "timers":{"ins":[
           {"en":1,"hour":18,"min":0,"macro":250,"dow":127,"start":{"mon":1,"day":1},"end":{"mon":12,"day":31}},
           {"en":1,"hour":23,"min":30,"macro":249,"dow":127},
           {"en":1,"hour":20,"min":0,"macro":7,"dow":64},
           {"en":1,"hour":21,"min":0,"macro":3,"dow":127}]}}
        """.trimIndent(),
    )

    @Test
    fun turnOnMeansScheduleOnOrThePowerOnPlaylist() {
        assertEquals(setOf(250, 7), ChosenPlaylist.turnOnPresetIds(cfg, presets))
    }

    @Test
    fun turnOnSchedulesStartTheChosenPlaylistAndTheOthersStay() {
        val timers = ChosenPlaylist.retargetedTimers(cfg, presets, playlistId = 12)!!
        val macros = timers.map { ((it as Map<*, *>)["macro"] as Number).toInt() }
        assertEquals(listOf(12, 249, 12, 3), macros)
        // Everything else in a timer is kept.
        assertEquals(18.0, (timers[0] as Map<*, *>)["hour"])
    }

    @Test
    fun nothingToChangeWhenNoScheduleTurnsOn() {
        val noTurnOn = parse("""{"def":{"ps":7},"timers":{"ins":[{"hour":23,"min":0,"macro":249}]}}""")
        assertNull(ChosenPlaylist.retargetedTimers(noTurnOn, presets, 12))
        assertNull(ChosenPlaylist.retargetedTimers(parse("{}"), presets, 12))
    }

    @Test
    fun configSetsPowerOnAndSendsWholeNumbersBack() {
        val body = ChosenPlaylist.configJson(cfg, presets, playlistId = 12)
        assertEquals(true, body.startsWith("""{"def":{"ps":12,"on":true},"timers":{"ins":[{"en":1,"hour":18,"""))
        assertEquals(false, body.contains(".0"))
        val noTimers = ChosenPlaylist.configJson(parse("{}"), presets, playlistId = 12, brightness = 255)
        assertEquals("""{"def":{"ps":12,"on":true,"bri":255}}""", noTimers)
    }

    @Test
    fun aSingleEffectAtPowerOnIsNotTreatedAsTurnOn() {
        val effectAtBoot = parse("""{"def":{"ps":3},"timers":{"ins":[{"hour":21,"min":0,"macro":3}]}}""")
        assertNull(ChosenPlaylist.retargetedTimers(effectAtBoot, presets, 12))
    }
}
