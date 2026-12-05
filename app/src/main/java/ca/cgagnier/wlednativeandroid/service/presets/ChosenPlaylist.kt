package ca.cgagnier.wlednativeandroid.service.presets

import ca.cgagnier.wlednativeandroid.service.schedule.SchedulePresets
import com.squareup.moshi.Moshi

/**
 * The playlist picked in "Presets & playlists". It plays when power comes back (WLED's boot preset,
 * `def.ps`) and when a "Turn on" schedule fires.
 *
 * WLED 0.15 stops a running playlist whenever a preset is applied, schedules included. A "Turn on" schedule
 * that only switched the lights on ("Schedule: On") therefore left the lantern on the last effect of the
 * night before. "Turn on" schedules now start the chosen playlist itself.
 */
object ChosenPlaylist {
    private val moshi: Moshi = Moshi.Builder().build()

    /**
     * Presets that mean "Turn on" in a schedule: the lights-on-only "Schedule: On" preset and the current
     * power-on playlist. A schedule set to any other preset is the user's choice and is left alone.
     */
    fun turnOnPresetIds(cfg: Map<*, *>, presets: Map<*, *>): Set<Int> {
        val scheduleOn = presets.entries.firstNotNullOfOrNull { (id, entry) ->
            id.toString().toIntOrNull()?.takeIf { (entry as? Map<*, *>)?.get("n") == SchedulePresets.ON_NAME }
        }
        val powerOn = PowerOn.bootPreset(cfg).takeIf { it in PowerOn.playlistIds(presets) }
        return setOfNotNull(scheduleOn, powerOn)
    }

    /** `timers.ins` with every "Turn on" schedule starting [playlistId]; null when none needs changing. */
    fun retargetedTimers(cfg: Map<*, *>, presets: Map<*, *>, playlistId: Int): List<Any?>? {
        val ins = ((cfg["timers"] as? Map<*, *>)?.get("ins") as? List<*>) ?: return null
        val turnOn = turnOnPresetIds(cfg, presets) - playlistId
        var changed = false
        val updated = ins.map { timer ->
            val macro = ((timer as? Map<*, *>)?.get("macro") as? Number)?.toInt()
            if (macro != null && macro in turnOn) {
                changed = true
                timer.toMutableMap().apply { put("macro", playlistId) }
            } else {
                timer
            }
        }
        return updated.takeIf { changed }
    }

    /**
     * Body for `POST /json/cfg`: [playlistId] plays at power-up with the lights on (at [brightness] if
     * given, unchanged otherwise), and "Turn on" schedules start it. Every other schedule is sent back as
     * it was, so the device keeps the full list.
     */
    fun configJson(cfg: Map<*, *>, presets: Map<*, *>, playlistId: Int, brightness: Int? = null): String {
        val def = mutableMapOf<String, Any>("ps" to playlistId, "on" to true)
        if (brightness != null) def["bri"] = brightness
        val payload = mutableMapOf<String, Any>("def" to def)
        retargetedTimers(cfg, presets, playlistId)?.let { payload["timers"] = mapOf("ins" to wholeNumbers(it)) }
        return moshi.adapter(Any::class.java).toJson(payload)
    }

    /** JSON numbers are read back as doubles; send whole ones as integers, as WLED wrote them. */
    private fun wholeNumbers(value: Any?): Any? = when (value) {
        is Double -> if (value % 1.0 == 0.0) value.toLong() else value
        is Map<*, *> -> value.mapValues { wholeNumbers(it.value) }
        is List<*> -> value.map { wholeNumbers(it) }
        else -> value
    }
}
