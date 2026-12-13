package ca.cgagnier.wlednativeandroid.service.demo

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Colors of the lights drawn around the demo parol, so the preview moves like the effect playing.
 * A loose imitation per effect family ([DemoAnimation]), not WLED's exact effect.
 */
object ParolColors {
    private const val BITS_RED = 16
    private const val BITS_GREEN = 8
    private const val BYTE = 0xFF
    private const val MIN_RATE = 0.3f
    private const val RATE_RANGE = 2.5f
    private const val DIM = 0.22f
    private const val BREATHE_FLOOR = 0.3f
    private const val CHASE_DOTS_PER_SECOND = 8f
    private const val CHASE_BAND = 0.25f
    private const val TWINKLE_STEPS_PER_SECOND = 4f
    private const val TWINKLE_CHANCE = 0.18f
    private const val RAINBOW_TURNS_PER_SECOND = 0.15f
    private const val CYCLE_TURNS_PER_SECOND = 0.12f
    private const val FIRE_RED = 0xFF2A00
    private const val FIRE_YELLOW = 0xFFC000
    private const val FIRE_SPEED = 6f
    private const val FIRE_SPREAD = 2.1f
    private const val GAMMA = 0.6
    private const val HASH_A = 374_761_393
    private const val HASH_B = 668_265_263
    private const val HASH_C = 1_274_126_177
    private const val HASH_RANGE = 1_000
    private const val HUE_SECTORS = 6
    private const val SECTOR_2 = 2
    private const val SECTOR_3 = 3
    private const val SECTOR_4 = 4
    private const val TWO_PI = (2 * PI).toFloat()

    /**
     * @param index Which light, 0 until [count], clockwise from the top point.
     * @param seconds Time since the preview appeared.
     * @return 0xRRGGBB, already scaled by brightness (black when the lantern is off).
     */
    fun dot(preview: DemoPreview, index: Int, count: Int, seconds: Float): Int {
        if (!preview.on || preview.brightness <= 0f) return 0
        return scale(effectColor(preview, index, count, seconds), preview.brightness.toDouble().pow(GAMMA).toFloat())
    }

    private fun effectColor(preview: DemoPreview, index: Int, count: Int, seconds: Float): Int {
        val primary = preview.colors.getOrElse(0) { 0 }
        val secondary = preview.colors.getOrElse(1) { 0 }.takeIf { it != 0 } ?: scale(primary, DIM)
        val rate = MIN_RATE + RATE_RANGE * preview.speed
        val position = index.toFloat() / count
        return when (preview.animation) {
            DemoAnimation.SOLID -> primary

            DemoAnimation.BLINK -> if (floor(seconds * rate * 2).toInt() % 2 == 0) primary else secondary

            DemoAnimation.BREATHE -> scale(primary, BREATHE_FLOOR + (1 - BREATHE_FLOOR) * sin(seconds * rate).pow(2))

            DemoAnimation.RAINBOW -> hue(fraction(position + seconds * rate * RAINBOW_TURNS_PER_SECOND))

            DemoAnimation.CHASE -> if (isChaseLit(position, count, seconds * rate)) primary else secondary

            DemoAnimation.TWINKLE -> if (isTwinkling(index, seconds * rate)) primary else scale(primary, DIM)

            DemoAnimation.FIRE -> mix(
                FIRE_RED,
                FIRE_YELLOW,
                abs(sin(seconds * rate * FIRE_SPEED + index * FIRE_SPREAD)),
            )

            DemoAnimation.COLOR_CYCLE -> cycle(
                preview.colors,
                fraction(position + seconds * rate * CYCLE_TURNS_PER_SECOND),
            )
        }
    }

    /** The parol's own glow: its main color, or black when off. */
    fun glow(preview: DemoPreview): Int = if (preview.on) {
        scale(preview.colors.getOrElse(0) { 0 }, preview.brightness.toDouble().pow(GAMMA).toFloat())
    } else {
        0
    }

    private fun isChaseLit(position: Float, count: Int, progress: Float): Boolean {
        val head = fraction(progress * CHASE_DOTS_PER_SECOND / count)
        return fraction(position - head + 1) < CHASE_BAND
    }

    private fun isTwinkling(index: Int, progress: Float): Boolean =
        random(index, floor(progress * TWINKLE_STEPS_PER_SECOND).toInt()) < TWINKLE_CHANCE

    private fun cycle(colors: List<Int>, at: Float): Int {
        val usable = colors.filter { it != 0 }.ifEmpty { listOf(BYTE shl BITS_RED) }
        if (usable.size == 1) return mix(usable[0], scale(usable[0], DIM), abs(sin(at * TWO_PI)))
        val scaled = at * usable.size
        val from = floor(scaled).toInt() % usable.size
        return mix(usable[from], usable[(from + 1) % usable.size], scaled - floor(scaled))
    }

    private fun fraction(value: Float) = value - floor(value)

    private fun random(index: Int, step: Int): Float {
        var hash = index * HASH_A + step * HASH_B
        hash = (hash xor (hash ushr BITS_GREEN)) * HASH_C
        return Math.floorMod(hash, HASH_RANGE) / HASH_RANGE.toFloat()
    }

    /** Fully saturated color at [at] (0..1) around the color wheel. */
    private fun hue(at: Float): Int {
        val scaled = at * HUE_SECTORS
        val rising = ((scaled - floor(scaled)) * BYTE).toInt()
        val falling = BYTE - rising
        return when (floor(scaled).toInt() % HUE_SECTORS) {
            0 -> rgb(BYTE, rising, 0)
            1 -> rgb(falling, BYTE, 0)
            SECTOR_2 -> rgb(0, BYTE, rising)
            SECTOR_3 -> rgb(0, falling, BYTE)
            SECTOR_4 -> rgb(rising, 0, BYTE)
            else -> rgb(BYTE, 0, falling)
        }
    }

    fun mix(a: Int, b: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val from = a shr shift and BYTE
            val to = b shr shift and BYTE
            return (from + (to - from) * t).toInt()
        }
        return rgb(channel(BITS_RED), channel(BITS_GREEN), channel(0))
    }

    fun scale(color: Int, factor: Float): Int = mix(0, color, factor)

    private fun rgb(red: Int, green: Int, blue: Int) = (red shl BITS_RED) or (green shl BITS_GREEN) or blue
}
