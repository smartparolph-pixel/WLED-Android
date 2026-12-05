package ca.cgagnier.wlednativeandroid.service.provisioning

import ca.cgagnier.wlednativeandroid.model.Device
import ca.cgagnier.wlednativeandroid.service.lanternwifi.LanternWifiCredentials
import ca.cgagnier.wlednativeandroid.service.timezone.TimezonePayloads
import ca.cgagnier.wlednativeandroid.service.timezone.WledTimezoneSetting
import com.squareup.moshi.Moshi

/**
 * Defaults for first-time setup of a WLED device over its own access point.
 *
 * Factory-flashed products (e.g. lanterns shipping with a custom AP name/password) can override
 * these through [ProvisioningRequest.apSsidPrefix] / [ProvisioningRequest.apPassword].
 */
object ProvisioningDefaults {
    /** Stock WLED AP SSID. */
    const val AP_SSID_PREFIX = "WLED-AP"

    /** Stock WLED AP WPA2 passphrase. */
    const val AP_PASSWORD = "wled1234"

    /** Stock WLED AP address (also the captive portal address). */
    const val AP_HOST = "4.3.2.1"

    const val HTTP_TIMEOUT_SECONDS = 10L
    const val AP_JOIN_TIMEOUT_MS = 60_000
    const val DEVICE_REAPPEAR_TIMEOUT_MS = 90_000L

    /** Time given to WLED to persist cfg.json before we ask it to reboot. */
    const val CONFIG_WRITE_GRACE_MS = 2_000L

    /**
     * Brightness limiter for the lanterns' 5 V 3 A (15 W) power supply, set during setup: 2000 mA leaves
     * headroom below the supply's rating. WLED dims all LEDs to stay under it.
     */
    const val POWER_LIMIT_MA = 2000

    /**
     * LEDs in a lantern, set during setup on its LED output (WLED's factory default is 30, so only part of
     * the lantern lit up). Lanterns with several outputs keep their own lengths.
     */
    const val LED_COUNT = 165

    /** Suggested name for a new lantern; the user can change it before setup starts. */
    const val DEVICE_NAME = "Living Room Parol"

    /** The name WLED gives a lantern that was never named. */
    const val WLED_DEFAULT_NAME = "WLED"

    /** WLED keeps 32 bytes of the device name (`id.name`). */
    const val DEVICE_NAME_MAX_BYTES = 32
}

data class ProvisioningRequest(
    /** SSID of the user's home router. */
    val homeSsid: String,
    /** Password of the user's home router. Empty for an open network. */
    val homePassword: String,
    val apSsidPrefix: String = ProvisioningDefaults.AP_SSID_PREFIX,
    /** Null means the setup AP is open (no passphrase). */
    val apPassword: String? = ProvisioningDefaults.AP_PASSWORD,
    /** Sent along with the credentials so the device shows local time right away. Null leaves it unchanged. */
    val timezone: WledTimezoneSetting? = null,
    /** Saved on the device (`id.name`), so every phone shows the same name. Null leaves it unchanged. */
    val deviceName: String? = null,
    /** Give the lantern its own WiFi name and random password (see LanternWifi) instead of WLED-AP / wled1234. */
    val secureLanternWifi: Boolean = true,
    /**
     * [deviceName] is only the suggested name: a lantern that already has a name of its own (set up before)
     * keeps it.
     */
    val keepExistingName: Boolean = false,
)

/** Steps surfaced to the UI. */
sealed interface ProvisioningProgress {
    /** System dialog asking the user to pick/confirm the device's setup network. */
    data object JoiningSetupNetwork : ProvisioningProgress
    data object SendingCredentials : ProvisioningProgress
    data object RebootingDevice : ProvisioningProgress
    data object WaitingForDevice : ProvisioningProgress

    /** [lanternWifi]: the lantern's own WiFi as set during setup, null if it was left as it was. */
    data class Done(val device: Device, val lanternWifi: LanternWifiCredentials? = null) : ProvisioningProgress
}

sealed class ProvisioningException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** Android < 10: the user must join the setup network in Settings first. */
    class ManualJoinRequired : ProvisioningException("Manual join required")
    class SetupNetworkUnavailable : ProvisioningException("Setup network not found or declined")
    class NotAWledDevice(cause: Throwable? = null) : ProvisioningException("Not a WLED device", cause)
    class CredentialsRejected(val httpCode: Int) : ProvisioningException("Device rejected credentials ($httpCode)")
    class DeviceDidNotReappear : ProvisioningException("Device did not appear on the home network")
}

/** Pure helpers, kept free of Android types so they can be unit-tested on the JVM. */
object ProvisioningPayloads {
    private val moshi: Moshi = Moshi.Builder().build()

    /**
     * Body for `POST /json/cfg`.
     *
     * Only `nw.ins[0]` is sent, or [ins] when given (the lantern's whole list, see [HomeWifis]). WLED's
     * deserializeConfig leaves every field that is absent from the JSON untouched, so unlike posting the
     * whole /settings/wifi HTML form this cannot reset AP behaviour, static IP, mDNS name, etc. [timezone]
     * adds `if.ntp`, which is equally partial.
     */
    @Suppress("LongParameterList") // One optional section of the config each.
    fun wifiConfigJson(
        ssid: String,
        password: String,
        timezone: WledTimezoneSetting? = null,
        led: Map<String, Any>? = null,
        name: String? = null,
        ap: Map<String, Any>? = null,
        ins: List<Map<String, Any>>? = null,
    ): String {
        val payload = mutableMapOf<String, Any>(
            "nw" to mapOf("ins" to (ins ?: listOf(mapOf("ssid" to ssid, "psk" to password)))),
        )
        if (timezone != null) payload["if"] = mapOf("ntp" to TimezonePayloads.ntpConfig(timezone))
        if (led != null) payload["hw"] = mapOf("led" to led)
        if (!name.isNullOrBlank()) payload["id"] = mapOf("name" to name)
        if (ap != null) payload["ap"] = ap
        return moshi.adapter(Any::class.java).toJson(payload)
    }

    /**
     * `hw.led` for `POST /json/cfg` that sets the brightness limiter to [limitMa] and, on a lantern with one
     * LED output, its length to [ledCount] (null keeps it), built from the device's current `/json/cfg`.
     *
     * WLED 0.15 enforces the limit per LED output (`hw.led.ins[].maxpwr`); `hw.led.maxpwr` is only the
     * total shown on the settings page. Its settings page splits the total across outputs by LED count,
     * and so does this. Sending `ins` makes the firmware rebuild every output from the list, so each one
     * is sent back whole, with only `maxpwr` changed. Numbers are kept whole: WLED reads `160.0` as "not
     * an integer" and would fall back to its defaults (e.g. 1 LED).
     *
     * @return null if the config has no LED outputs, so nothing is changed.
     */
    fun powerLimitConfig(
        cfg: Map<*, *>,
        limitMa: Int = ProvisioningDefaults.POWER_LIMIT_MA,
        ledCount: Int? = ProvisioningDefaults.LED_COUNT,
    ): Map<String, Any>? {
        val led = (cfg["hw"] as? Map<*, *>)?.get("led") as? Map<*, *>
        val outputs = (led?.get("ins") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val newLength = ledCount?.takeIf { it > 0 && outputs.size == 1 }
        val setLength = newLength != null
        val lengths = if (newLength != null) listOf(newLength) else outputs.map { (it["len"] as? Number)?.toInt() ?: 0 }
        val total = lengths.sum()
        if (outputs.isEmpty() || total <= 0) return null
        var left = limitMa
        val ins = outputs.mapIndexed { index, output ->
            val share = if (index == outputs.lastIndex) left else (limitMa.toLong() * lengths[index] / total).toInt()
            left -= share
            val whole = wholeNumbers(output) as Map<*, *> + ("maxpwr" to share)
            if (setLength) whole + ("len" to lengths[index]) else whole
        }
        return mapOf("maxpwr" to limitMa, "ins" to ins)
    }

    /** Copies JSON as parsed by Moshi, turning whole-valued doubles back into integers. */
    private fun wholeNumbers(value: Any?): Any? = when (value) {
        is Double -> if (value % 1.0 == 0.0 && value in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
            value.toLong()
        } else {
            value
        }

        is Map<*, *> -> value.entries.associate { (key, item) -> key.toString() to wholeNumbers(item) }

        is List<*> -> value.map { wholeNumbers(it) }

        else -> value
    }

    /**
     * Body for `POST /json/cfg` that renames the lantern (`id.name`, WLED's "Server description"), so every
     * phone shows the same name. [pin] if the lantern has a settings PIN.
     */
    fun nameConfigJson(name: String, pin: String? = null): String {
        val payload = mutableMapOf<String, Any>("id" to mapOf("name" to name))
        if (!pin.isNullOrEmpty()) payload["pin"] = pin
        return moshi.adapter(Any::class.java).toJson(payload)
    }

    /** Body for `POST /json/state` that makes WLED reboot. */
    const val REBOOT_JSON = """{"rb":true}"""

    /** mDNS gives "aabbccddeeff", `/json/info` gives the same, but be lenient about case and colons. */
    fun normalizeMac(mac: String?): String = mac.orEmpty().replace(":", "").replace("-", "").lowercase()

    fun sameMac(a: String?, b: String?): Boolean {
        val na = normalizeMac(a)
        return na.isNotEmpty() && na == normalizeMac(b)
    }
}
