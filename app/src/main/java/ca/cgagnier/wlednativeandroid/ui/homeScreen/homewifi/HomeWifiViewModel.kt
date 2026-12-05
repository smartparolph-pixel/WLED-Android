package ca.cgagnier.wlednativeandroid.ui.homeScreen.homewifi

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.cgagnier.wlednativeandroid.R
import ca.cgagnier.wlednativeandroid.model.Device
import ca.cgagnier.wlednativeandroid.service.api.DeviceApiFactory
import ca.cgagnier.wlednativeandroid.service.provisioning.HomeWifis
import ca.cgagnier.wlednativeandroid.service.provisioning.ProvisioningDefaults
import ca.cgagnier.wlednativeandroid.service.provisioning.ProvisioningPayloads
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject

private const val TAG = "HomeWifiViewModel"
private const val HTTP_UNAUTHORIZED = 401
private val JSON = "application/json".toMediaType()

data class HomeWifiUiState(
    val loading: Boolean = true,
    /** The lantern's settings were read, so a WiFi can be saved. */
    val readable: Boolean = false,
    /** The WiFis the lantern remembers, in its order. */
    val saved: List<String> = emptyList(),
    /** The lantern keeps several WiFis (WLED 0.15 and later). */
    val several: Boolean = true,
    val ssid: String = "",
    val password: String = "",
    /** The place to overwrite when all of them hold other WiFis. */
    val replaceIndex: Int? = null,
    val saving: Boolean = false,
    val needsPin: Boolean = false,
    val pin: String = "",
    val error: Int? = null,
    /** The WiFi just saved; the dialog then only shows what happens next. */
    val savedSsid: String? = null,
    /** The lantern was restarted to join [savedSsid] (it was on its own WiFi). */
    val restarted: Boolean = false,
) {
    /** All places hold other WiFis, so one must be picked to make room for [ssid]. */
    val mustReplace: Boolean
        get() = several && saved.size >= HomeWifis.MAX && ssid.trim().isNotEmpty() && ssid.trim() !in saved
}

/**
 * "Home WiFi" in the lantern's settings: the WiFis it joins by itself, and adding one (e.g. before or after
 * moving it). See [HomeWifis].
 */
@HiltViewModel
class HomeWifiViewModel @Inject constructor(private val deviceApiFactory: DeviceApiFactory, moshi: Moshi) :
    ViewModel() {
    private val mapAdapter = moshi.adapter(Map::class.java)
    private val jsonAdapter = moshi.adapter(Any::class.java)
    private var cfg: Map<*, *>? = null

    var state by mutableStateOf(HomeWifiUiState())
        private set

    fun load(device: Device, firmwareVersion: String?) {
        state = HomeWifiUiState(several = HomeWifis.supportsSeveral(firmwareVersion))
        viewModelScope.launch {
            cfg = try {
                val response = deviceApiFactory.create(device).getConfig()
                if (response.isSuccessful) response.body()?.string()?.let(mapAdapter::fromJson) else null
            } catch (e: IOException) {
                Log.w(TAG, "Could not read the lantern's WiFi settings", e)
                null
            } catch (e: JsonDataException) {
                Log.w(TAG, "Unexpected lantern settings", e)
                null
            }
            state = state.copy(
                loading = false,
                readable = cfg != null,
                saved = cfg?.let(HomeWifis::saved).orEmpty(),
                error = R.string.lantern_wifi_unreachable.takeIf { cfg == null },
            )
        }
    }

    fun setSsid(value: String) {
        state = state.copy(ssid = value, error = null)
    }

    fun setPassword(value: String) {
        state = state.copy(password = value)
    }

    fun setReplaceIndex(index: Int) {
        state = state.copy(replaceIndex = index, error = null)
    }

    fun setPin(value: String) {
        state = state.copy(pin = value)
    }

    /**
     * Saves the WiFi. A lantern on its own WiFi ([direct]) is restarted so it joins it right away; one on a
     * home WiFi keeps it and uses the new one when it can't find its own.
     */
    fun save(device: Device, direct: Boolean) {
        val config = cfg
        val ssid = state.ssid.trim()
        if (config == null || state.saving || ssid.isEmpty()) return
        val index = HomeWifis.slotFor(config, ssid, state.several)?.index ?: state.replaceIndex
        if (index == null) {
            state = state.copy(error = R.string.home_wifi_error_replace)
        } else {
            send(device, direct, configJson(config, index, ssid))
        }
    }

    private fun configJson(config: Map<*, *>, index: Int, ssid: String): String {
        val payload = mutableMapOf<String, Any>(
            "nw" to mapOf("ins" to HomeWifis.ins(config, index, ssid, state.password, state.several)),
        )
        if (state.pin.isNotEmpty()) payload["pin"] = state.pin
        return jsonAdapter.toJson(payload)
    }

    private fun send(device: Device, direct: Boolean, body: String) {
        val ssid = state.ssid.trim()
        state = state.copy(saving = true, error = null)
        viewModelScope.launch {
            val error = try {
                val response = deviceApiFactory.create(device).postConfig(body.toRequestBody(JSON))
                when {
                    response.isSuccessful -> null

                    response.code() == HTTP_UNAUTHORIZED -> {
                        state = state.copy(needsPin = true)
                        R.string.lantern_wifi_error_pin
                    }

                    else -> R.string.lantern_wifi_error_generic
                }
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the home WiFi", e)
                R.string.lantern_wifi_unreachable
            }
            if (error != null) {
                state = state.copy(saving = false, error = error)
                return@launch
            }
            if (direct) restart(device)
            state = state.copy(saving = false, savedSsid = ssid, restarted = direct, needsPin = false)
        }
    }

    /** The lantern often resets before it finishes answering, so no answer is fine. */
    private suspend fun restart(device: Device) {
        delay(ProvisioningDefaults.CONFIG_WRITE_GRACE_MS)
        try {
            deviceApiFactory.create(device).postState(ProvisioningPayloads.REBOOT_JSON.toRequestBody(JSON))
        } catch (e: IOException) {
            Log.d(TAG, "No answer to the restart request (expected)", e)
        }
    }
}
