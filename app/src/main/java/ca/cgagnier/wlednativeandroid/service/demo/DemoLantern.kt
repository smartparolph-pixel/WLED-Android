package ca.cgagnier.wlednativeandroid.service.demo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * A simulated Parol lantern for Demo Mode: answers like WLED 0.15.3 does, so every screen of the app (list,
 * control page, presets, playlists, schedules, time zone, WiFi, firmware info) works without hardware.
 *
 * Holds the lantern's state, configuration (cfg.json) and presets (presets.json) in memory. Pure Kotlin so it
 * can be unit tested; [DemoLanternServer] serves it over HTTP and WebSocket. Not thread safe: callers lock.
 */
class DemoLantern(private val catalog: Catalog, saved: String? = null) {
    /** Effect names, effect slider data and palette names, in id order (from effects.json). */
    data class Catalog(val effects: List<String>, val effectData: List<String>, val palettes: List<String>) {
        companion object {
            val EMPTY = Catalog(listOf("Solid"), listOf(""), listOf("Default"))

            fun parse(json: String): Catalog {
                val root = Json.parseToJsonElement(json).jsonObject
                fun list(key: String) = root[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                return Catalog(list("effects"), list("fxdata"), list("palettes"))
            }
        }
    }

    var state: JsonObject = defaultState()
        private set
    var config: JsonObject = defaultConfig()
        private set
    var presets: JsonObject = JsonObject(mapOf("0" to JsonObject(emptyMap())))
        private set

    private val startedAt = System.currentTimeMillis()
    private val _preview = MutableStateFlow(DemoPreview.from(state, catalog))

    /** What the lantern shows now, for the on-screen parol. */
    val preview: StateFlow<DemoPreview> = _preview.asStateFlow()

    init {
        saved?.let(::restore)
        publish()
    }

    val name: String
        get() = config.obj("id")?.string("name") ?: DEFAULT_NAME

    fun info(webSocketClients: Int = 0): JsonObject = buildJsonObject {
        put("ver", VERSION)
        put("vid", BUILD_ID)
        put("cn", "Kōsen")
        put("release", "ESP32")
        put("repo", "wled/WLED")
        put("leds", leds())
        put("str", false)
        put("name", name)
        put("udpport", UDP_PORT)
        put("simplifiedui", false)
        put("live", false)
        put("liveseg", -1)
        put("lm", "")
        put("lip", "")
        put("ws", webSocketClients)
        put("fxcount", catalog.effects.size)
        put("palcount", catalog.palettes.size)
        put("cpalcount", 0)
        put("maps", buildJsonArray { add(buildJsonObject { put("id", 0) }) })
        put("wifi", wifi())
        put("fs", fileSystem())
        put("ndc", 0)
        put("arch", "esp32")
        put("core", "v3.3.6-16-gcc5440f6a2")
        put("clock", CPU_MHZ)
        put("flash", FLASH_MB)
        put("lwip", 0)
        put("freeheap", FREE_HEAP)
        put("uptime", (System.currentTimeMillis() - startedAt) / MILLIS_PER_SECOND)
        put("opt", OPTIONS)
        put("brand", "WLED")
        put("product", "FOSS")
        put("mac", MAC)
        put("ip", "127.0.0.1")
        put("deviceId", "demo-parol")
    }

    private fun leds() = buildJsonObject {
        put("count", LED_COUNT)
        put("pwr", estimatedMilliamps())
        put("fps", FPS)
        put("maxpwr", MAX_MILLIAMPS)
        put("maxseg", MAX_SEGMENTS)
        put("bootps", 0)
        put("seglc", buildJsonArray { add(JsonPrimitive(1)) })
        put("lc", 1)
        put("rgbw", false)
        put("wv", 0)
        put("cct", 0)
    }

    private fun wifi() = buildJsonObject {
        put("bssid", "DE:00:DE:00:CA:7E")
        put("rssi", WIFI_RSSI)
        put("signal", WIFI_SIGNAL)
        put("channel", WIFI_CHANNEL)
        put("ap", false)
    }

    private fun fileSystem() = buildJsonObject {
        put("u", FS_USED_KB)
        put("t", FS_TOTAL_KB)
        put("pmt", 0)
    }

    /** Handles a `POST /json/state` (or WebSocket) body the way WLED does. Returns true if anything changed. */
    fun applyState(body: JsonObject): Boolean {
        val before = Triple(state, presets, config)
        body.int("pdel")?.let { id -> presets = JsonObject(presets - id.toString()) }
        val saveId = body.int("psave")
        when {
            saveId != null -> savePreset(saveId, body)

            body.int("ps")?.let {
                it > 0 && presets.containsKey(it.toString())
            } == true -> applyPreset(body.int("ps")!!)

            else -> applyFields(body, manual = true)
        }
        publish()
        return before != Triple(state, presets, config)
    }

    /** Handles a `POST /json/cfg` body: fields present replace the ones saved, the others are kept. */
    fun mergeConfig(body: JsonObject) {
        config = deepMerge(config, body)
        publish()
    }

    /** `POST /upload`: WLED's backup restore, used to install preset packs. */
    fun upload(fileName: String, content: String): Boolean {
        val parsed = runCatching { Json.parseToJsonElement(content).jsonObject }.getOrNull()
        val target = fileName.removePrefix("/")
        if (parsed == null || target !in UPLOADABLE) return false
        if (target == "presets.json") presets = parsed else config = parsed
        publish()
        return true
    }

    /** Everything worth keeping between app launches. */
    fun save(): String = buildJsonObject {
        put("state", state)
        put("cfg", config)
        put("presets", presets)
    }.toString()

    private fun restore(saved: String) {
        val root = runCatching { Json.parseToJsonElement(saved).jsonObject }.getOrNull() ?: return
        root.obj("state")?.let { state = it }
        root.obj("cfg")?.let { config = it }
        root.obj("presets")?.let { presets = it }
    }

    private fun savePreset(id: Int, body: JsonObject) {
        val content = if (body.bool("o") == true) {
            JsonObject(body - SAVE_ONLY_KEYS)
        } else {
            buildJsonObject {
                body.string("n")?.let { put("n", it) }
                body.string("ql")?.let { put("ql", it) }
                put("on", state.bool("on") ?: true)
                put("bri", state.int("bri") ?: DEFAULT_BRIGHTNESS)
                put("transition", state.int("transition") ?: DEFAULT_TRANSITION)
                put("mainseg", 0)
                put("seg", state["seg"] ?: JsonArray(emptyList()))
            }
        }
        presets = JsonObject(presets + (id.toString() to content))
        state = state.with("ps", JsonPrimitive(id))
    }

    private fun applyPreset(id: Int) {
        val preset = presets.obj(id.toString()) ?: return
        val playlist = preset.obj("playlist")
        val first = playlist?.get("ps")?.let { it as? JsonArray }?.firstOrNull()?.jsonPrimitive?.intOrNull
        if (first != null && first != id) {
            presets.obj(first.toString())?.let { applyFields(it, manual = false) }
            state = state.with("pl", JsonPrimitive(id))
        } else {
            applyFields(preset, manual = false)
            state = state.with("pl", JsonPrimitive(-1))
        }
        state = state.with("ps", JsonPrimitive(id))
    }

    private fun applyFields(body: JsonObject, manual: Boolean) {
        var next = state
        when (val on = body["on"]) {
            is JsonPrimitive -> next = next.with(
                "on",
                JsonPrimitive(if (on.content == "t") next.bool("on") != true else on.booleanOrNull ?: true),
            )

            else -> Unit
        }
        body.int("bri")?.let { next = next.with("bri", JsonPrimitive(it.coerceIn(0, MAX_BYTE))) }
        body.int("transition")?.let { next = next.with("transition", JsonPrimitive(it)) }
        body.obj("nl")?.let { next = next.with("nl", deepMerge(next.obj("nl") ?: JsonObject(emptyMap()), it)) }
        body["seg"]?.let { next = next.with("seg", mergeSegments(next, it)) }
        val changesLight = body.keys.any { it in LIGHT_KEYS }
        if (manual && changesLight) next = next.with("ps", JsonPrimitive(-1)).with("pl", JsonPrimitive(-1))
        state = next
    }

    private fun mergeSegments(current: JsonObject, incoming: JsonElement): JsonArray {
        val segment = current["seg"]?.let { it as? JsonArray }?.firstOrNull()?.jsonObject ?: defaultSegment()
        val changes = when (incoming) {
            is JsonObject -> listOf(incoming)
            is JsonArray -> incoming.mapNotNull { it as? JsonObject }.filter { (it.int("id") ?: 0) == 0 }
            else -> emptyList()
        }
        val merged = changes.flatMap { it.entries }.fold(segment) { current, (key, value) ->
            mergeSegmentField(current, key, value)
        }
        return JsonArray(listOf(merged))
    }

    private fun mergeSegmentField(segment: JsonObject, key: String, value: JsonElement): JsonObject = when (key) {
        "col" -> segment.with("col", normalizeColors(value, segment["col"]))
        "fx" -> value.jsonPrimitive.intOrNull?.let { segment.with("fx", JsonPrimitive(effectId(it))) } ?: segment
        in SEGMENT_FIXED_KEYS -> segment
        else -> if (segment.containsKey(key) && value !is JsonNull) segment.with(key, value) else segment
    }

    private fun effectId(id: Int): Int = if (id in catalog.effects.indices) id else 0

    private fun normalizeColors(value: JsonElement, current: JsonElement?): JsonArray {
        val old = (current as? JsonArray).orEmpty()
        val new = (value as? JsonArray).orEmpty()
        return JsonArray(
            (0 until COLOR_SLOTS).map { slot ->
                new.getOrNull(slot)?.let(::toRgb) ?: old.getOrNull(slot) ?: rgb(0, 0, 0)
            },
        )
    }

    /** `[r, g, b]`, `[r, g, b, w]` or `"RRGGBB"` → `[r, g, b]`; an empty array keeps the color. */
    private fun toRgb(color: JsonElement): JsonArray? = when (color) {
        is JsonArray -> color.mapNotNull { it.jsonPrimitive.intOrNull }.takeIf { it.size >= RGB }
            ?.let { rgb(it[0], it[1], it[2]) }

        is JsonPrimitive -> color.contentOrNull?.takeIf { it.length == HEX_RGB_LENGTH }?.toIntOrNull(HEX)?.let {
            rgb(it shr BITS_RED and MAX_BYTE, it shr BITS_GREEN and MAX_BYTE, it and MAX_BYTE)
        }

        else -> null
    }

    private fun estimatedMilliamps(): Int {
        if (state.bool("on") != true) return IDLE_MILLIAMPS
        return IDLE_MILLIAMPS + (state.int("bri") ?: 0) * (MAX_MILLIAMPS - IDLE_MILLIAMPS) / MAX_BYTE
    }

    private fun publish() {
        _preview.value = DemoPreview.from(state, catalog)
    }

    private fun defaultState(): JsonObject = buildJsonObject {
        put("on", true)
        put("bri", DEFAULT_BRIGHTNESS)
        put("transition", DEFAULT_TRANSITION)
        put("ps", -1)
        put("pl", -1)
        put("ledmap", 0)
        put(
            "nl",
            buildJsonObject {
                put("on", false)
                put("dur", NIGHTLIGHT_MINUTES)
                put("mode", 1)
                put("tbri", 0)
                put("rem", -1)
            },
        )
        put(
            "udpn",
            buildJsonObject {
                put("send", false)
                put("recv", true)
                put("sgrp", 1)
                put("rgrp", 1)
            },
        )
        put("lor", 0)
        put("mainseg", 0)
        put("seg", JsonArray(listOf(defaultSegment())))
    }

    private fun defaultSegment(): JsonObject = buildJsonObject {
        put("id", 0)
        put("start", 0)
        put("stop", LED_COUNT)
        put("len", LED_COUNT)
        put("grp", 1)
        put("spc", 0)
        put("of", 0)
        put("on", true)
        put("frz", false)
        put("bri", MAX_BYTE)
        put("cct", MID_BYTE)
        put("set", 0)
        put("n", "")
        put("col", JsonArray(listOf(rgb(MAX_BYTE, PAROL_GOLD_GREEN, 0), rgb(0, 0, 0), rgb(0, 0, 0))))
        put("fx", 0)
        put("sx", MID_BYTE)
        put("ix", MID_BYTE)
        put("pal", 0)
        put("c1", MID_BYTE)
        put("c2", MID_BYTE)
        put("c3", DEFAULT_C3)
        put("sel", true)
        put("rev", false)
        put("mi", false)
        put("o1", false)
        put("o2", false)
        put("o3", false)
        put("si", 0)
        put("m12", 0)
    }

    private fun defaultConfig(): JsonObject = buildJsonObject {
        put(
            "id",
            buildJsonObject {
                put("mdns", "demo-parol")
                put("name", DEFAULT_NAME)
            },
        )
        put("nw", buildJsonObject { put("ins", JsonArray(listOf(homeWifi()))) })
        put(
            "ap",
            buildJsonObject {
                put("ssid", "WLED-AP")
                put("pskl", DEFAULT_AP_PASSWORD_LENGTH)
                put("chan", 1)
                put("hide", 0)
                put("behav", 0)
            },
        )
        put(
            "if",
            buildJsonObject {
                put("ntp", ntpConfig())
            },
        )
        put(
            "hw",
            buildJsonObject {
                put(
                    "led",
                    buildJsonObject {
                        put("total", LED_COUNT)
                        put("maxpwr", MAX_MILLIAMPS)
                    },
                )
            },
        )
        put("timers", buildJsonObject { put("ins", JsonArray(emptyList())) })
    }

    private fun ntpConfig() = buildJsonObject {
        put("en", true)
        put("host", "0.wled.pool.ntp.org")
        put("tz", MANILA_TIMEZONE)
        put("offset", 0)
        put("ampm", false)
        put("ln", 0)
        put("lt", 0)
    }

    private fun homeWifi() = buildJsonObject {
        put("ssid", "Demo Home WiFi")
        put("pskl", 0)
    }

    companion object {
        const val MAC = "de00de00ca7e"
        const val VERSION = "0.15.3"
        const val DEFAULT_NAME = "Demo Parol"
        private const val BUILD_ID = 2_508_020
        private const val LED_COUNT = 165
        private const val FPS = 42
        private const val MAX_MILLIAMPS = 850
        private const val IDLE_MILLIAMPS = 55
        private const val MAX_SEGMENTS = 32
        private const val UDP_PORT = 21_324
        private const val WIFI_RSSI = -52
        private const val WIFI_SIGNAL = 96
        private const val WIFI_CHANNEL = 6
        private const val FS_USED_KB = 12
        private const val FS_TOTAL_KB = 983
        private const val CPU_MHZ = 240
        private const val FLASH_MB = 4
        private const val FREE_HEAP = 180_000
        private const val OPTIONS = 79
        private const val MILLIS_PER_SECOND = 1000
        private const val DEFAULT_BRIGHTNESS = 160
        private const val DEFAULT_TRANSITION = 7
        private const val NIGHTLIGHT_MINUTES = 60
        private const val MAX_BYTE = 255
        private const val MID_BYTE = 128
        private const val PAROL_GOLD_GREEN = 170
        private const val DEFAULT_C3 = 16
        private const val DEFAULT_AP_PASSWORD_LENGTH = 8
        private const val MANILA_TIMEZONE = 19
        private const val COLOR_SLOTS = 3
        private const val RGB = 3
        private const val HEX_RGB_LENGTH = 6
        private const val HEX = 16
        private const val BITS_RED = 16
        private const val BITS_GREEN = 8

        private val UPLOADABLE = setOf("presets.json", "cfg.json")

        /** Keys of a "save" request that are instructions, not preset content. */
        private val SAVE_ONLY_KEYS = setOf("psave", "o", "v", "time", "ib", "sb")

        /** Keys that change what the light shows; a manual change ends the running preset. */
        private val LIGHT_KEYS = setOf("on", "bri", "seg")

        /** Segment geometry is fixed: the demo has one segment over the whole lantern. */
        private val SEGMENT_FIXED_KEYS = setOf("id", "start", "stop", "len", "i")

        fun rgb(red: Int, green: Int, blue: Int): JsonArray =
            JsonArray(listOf(JsonPrimitive(red), JsonPrimitive(green), JsonPrimitive(blue)))

        /** Replaces the fields present in [patch]; nested objects are merged, everything else replaced. */
        fun deepMerge(base: JsonObject, patch: JsonObject): JsonObject {
            val result = base.toMutableMap()
            for ((key, value) in patch) {
                val old = result[key]
                result[key] = if (old is JsonObject && value is JsonObject) deepMerge(old, value) else value
            }
            return JsonObject(result)
        }
    }
}

internal fun JsonObject.with(key: String, value: JsonElement): JsonObject = JsonObject(this + (key to value))

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let {
    it.intOrNull ?: it.booleanOrNull?.let { flag -> if (flag) 1 else 0 }
}

internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.let {
    it.booleanOrNull ?: it.intOrNull?.let { number -> number != 0 }
}

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
