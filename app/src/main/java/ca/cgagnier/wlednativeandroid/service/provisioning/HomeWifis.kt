package ca.cgagnier.wlednativeandroid.service.provisioning

/** Where a home WiFi goes in the lantern's list. */
sealed interface HomeWifiSlot {
    val index: Int

    /** The lantern already knows this WiFi; only its password is replaced. */
    data class Update(override val index: Int) : HomeWifiSlot

    /** A free place in the list. */
    data class Add(override val index: Int) : HomeWifiSlot
}

/**
 * The home WiFis a lantern remembers (WLED's `nw.ins`).
 *
 * WLED 0.15 keeps up to [MAX] and, after a power-up or a lost connection, joins the one in range with the
 * strongest signal, so a lantern moved between places it knows reconnects by itself. Writing the list
 * (`POST /json/cfg`) changes only the places that are sent: a place sent without a password keeps its
 * password, and nothing can be removed. A place sent without its static address loses it, so every place is
 * sent back with its own. The first place must always hold a WiFi: WLED treats a lantern whose first place is
 * empty as not set up. Older firmware keeps only one WiFi.
 */
object HomeWifis {
    const val MAX = 3

    /** WLED's placeholder for "no WiFi set". */
    private const val UNSET_SSID = "Your_Network"
    private const val MULTI_WIFI_MAJOR = 0
    private const val MULTI_WIFI_MINOR = 15

    /** The places in the list as the lantern reports them (`/json/cfg`). */
    private fun entries(cfg: Map<*, *>): List<Map<*, *>> =
        ((cfg["nw"] as? Map<*, *>)?.get("ins") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

    private fun ssidOf(entry: Map<*, *>): String? =
        (entry["ssid"] as? String)?.takeIf { it.isNotBlank() && it != UNSET_SSID }

    /** The WiFi names the lantern remembers, in its order. */
    fun saved(cfg: Map<*, *>): List<String> = entries(cfg).mapNotNull(::ssidOf)

    /** Whether firmware [version] (e.g. "0.15.3") keeps several home WiFis. */
    fun supportsSeveral(version: String?): Boolean {
        val parts = version.orEmpty().split('.', '-').mapNotNull { it.toIntOrNull() }
        val major = parts.getOrNull(0) ?: return false
        val minor = parts.getOrNull(1) ?: 0
        return major > MULTI_WIFI_MAJOR || minor >= MULTI_WIFI_MINOR
    }

    /**
     * Where [ssid] goes: its own place if the lantern knows it, else the first free one (the first place when
     * it holds no WiFi). Null when all [MAX] places hold other WiFis: the user picks one to replace.
     * With [several] false (older firmware) it is always the first place.
     */
    fun slotFor(cfg: Map<*, *>, ssid: String, several: Boolean = true): HomeWifiSlot? {
        val entries = if (several) entries(cfg) else entries(cfg).take(1)
        val known = entries.indexOfFirst { ssidOf(it) == ssid }
        val free = entries.indexOfFirst { ssidOf(it) == null }
        return when {
            known >= 0 -> HomeWifiSlot.Update(known)
            !several -> HomeWifiSlot.Add(0)
            free >= 0 -> HomeWifiSlot.Add(free)
            entries.size < MAX -> HomeWifiSlot.Add(entries.size)
            else -> null
        }
    }

    /**
     * `nw.ins` for `POST /json/cfg` with [ssid] and [password] at [index]; every other place is sent back as
     * it is (no password, so it keeps its own). A WiFi moved into a place another one held uses an automatic
     * address. Numbers are kept whole.
     */
    fun ins(
        cfg: Map<*, *>,
        index: Int,
        ssid: String,
        password: String,
        several: Boolean = true,
    ): List<Map<String, Any>> {
        val entries = if (several) entries(cfg) else entries(cfg).take(1)
        val size = maxOf(entries.size, index + 1)
        return (0 until size).map { i ->
            val entry = entries.getOrNull(i)
            val keepAddress = entry != null && (i != index || ssidOf(entry) == ssid)
            buildMap {
                if (i == index) {
                    put("ssid", ssid)
                    put("psk", password)
                } else {
                    put("ssid", entry?.let(::ssidOf).orEmpty())
                }
                if (keepAddress) {
                    for (key in listOf("ip", "gw", "sn")) {
                        (entry[key] as? List<*>)?.let { put(key, it.map(::whole)) }
                    }
                }
            }
        }
    }

    private fun whole(value: Any?): Any? = if (value is Double && value % 1.0 == 0.0) value.toLong() else value
}
