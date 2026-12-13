package ca.cgagnier.wlednativeandroid.service.demo

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** How the on-screen parol animates; a rough family of the effect playing on the demo lantern. */
enum class DemoAnimation {
    SOLID,
    BLINK,
    BREATHE,
    RAINBOW,
    CHASE,
    TWINKLE,
    FIRE,
    COLOR_CYCLE,
    ;

    companion object {
        private val KEYWORDS = listOf(
            BLINK to listOf("blink", "strobe", "lightning", "flash"),
            BREATHE to listOf("breath", "fade", "heartbeat", "candle"),
            RAINBOW to listOf("rainbow", "colorloop", "pride", "aurora"),
            TWINKLE to listOf("twinkle", "sparkle", "glitter", "starburst", "fireworks", "dissolve", "halloween"),
            FIRE to listOf("fire", "flame", "lava"),
            CHASE to listOf("chase", "wipe", "scan", "running", "theater", "comet", "sweep", "larson", "train"),
        )

        /** Picks the family from the effect's name, e.g. "Rainbow Runner" → [RAINBOW]. */
        fun forEffect(id: Int, name: String): DemoAnimation {
            if (id == 0) return SOLID
            val lower = name.lowercase()
            return KEYWORDS.firstOrNull { (_, words) -> words.any { it in lower } }?.first ?: COLOR_CYCLE
        }
    }
}

/**
 * What the demo lantern shows, for the parol drawn above its controls.
 *
 * @property brightness 0 (dark) to 1 (full).
 * @property colors The segment's three colors as 0xRRGGBB.
 * @property speed Effect speed, 0 to 1.
 */
data class DemoPreview(
    val on: Boolean,
    val brightness: Float,
    val colors: List<Int>,
    val effectName: String,
    val animation: DemoAnimation,
    val speed: Float,
    val presetId: Int,
) {
    companion object {
        private const val MAX_BYTE = 255f
        private const val DEFAULT_SPEED = 128
        private const val BITS_RED = 16
        private const val BITS_GREEN = 8
        private const val RGB = 3
        private const val BLUE = 2

        fun from(state: JsonObject, catalog: DemoLantern.Catalog): DemoPreview {
            val segment = (state["seg"] as? JsonArray)?.firstOrNull()?.jsonObject
            val effect = segment?.int("fx") ?: 0
            val name = catalog.effects.getOrNull(effect) ?: catalog.effects.first()
            val segmentOn = segment?.bool("on") ?: true
            val segmentBrightness = (segment?.int("bri") ?: MAX_BYTE.toInt()) / MAX_BYTE
            return DemoPreview(
                on = state.bool("on") == true && segmentOn,
                brightness = (state.int("bri") ?: 0) / MAX_BYTE * segmentBrightness,
                colors = segment?.get("col")?.jsonArray?.map(::rgbOf).orEmpty(),
                effectName = name,
                animation = DemoAnimation.forEffect(effect, name),
                speed = (segment?.int("sx") ?: DEFAULT_SPEED) / MAX_BYTE,
                presetId = state.int("ps") ?: -1,
            )
        }

        private fun rgbOf(color: JsonElement): Int {
            val parts = (color as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
            if (parts.size < RGB) return 0
            return (parts[0] shl BITS_RED) or (parts[1] shl BITS_GREEN) or parts[BLUE]
        }
    }
}
