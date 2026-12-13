package ca.cgagnier.wlednativeandroid.ui.homeScreen

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewModelScope
import ca.cgagnier.wlednativeandroid.repository.DeviceRepository
import ca.cgagnier.wlednativeandroid.repository.UserPreferencesRepository
import ca.cgagnier.wlednativeandroid.service.DeviceDiscovery
import ca.cgagnier.wlednativeandroid.service.DeviceFirstContactService
import ca.cgagnier.wlednativeandroid.service.NetworkConnectivityManager
import ca.cgagnier.wlednativeandroid.service.direct.DirectConnectionManager
import ca.cgagnier.wlednativeandroid.service.lanternwifi.DirectChoices
import ca.cgagnier.wlednativeandroid.service.lanternwifi.LanternWifiCredentials
import ca.cgagnier.wlednativeandroid.service.lanternwifi.LanternWifiStore
import ca.cgagnier.wlednativeandroid.ui.homeScreen.lanternwifi.canSaveWifiToPhone
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "DeviceListDetailViewModel"

@Suppress("LongParameterList") // Injected by Hilt.
@HiltViewModel
class DeviceListDetailViewModel @Inject constructor(
    application: Application,
    private val preferencesRepository: UserPreferencesRepository,
    networkManager: NetworkConnectivityManager,
    private val deviceFirstContactService: DeviceFirstContactService,
    private val directConnection: DirectConnectionManager,
    private val lanternWifiStore: LanternWifiStore,
    deviceRepository: DeviceRepository,
) : AndroidViewModel(application),
    DefaultLifecycleObserver {
    val isWLEDCaptivePortal = networkManager.isWLEDCaptivePortal

    /** "Connect directly": joining the lantern's own WiFi from the app. */
    val directJoin = directConnection.join
    val canConnectDirectly = directConnection.canJoin

    /** Lanterns' own WiFis saved on this phone, to choose from in "Connect directly". */
    val lanternWifis = lanternWifiStore.all

    /** The same, each with its lantern's name (shown first, the WiFi name under it), for the chooser. */
    val directChoices = combine(lanternWifiStore.all, deviceRepository.allDevices) { wifis, devices ->
        DirectChoices.of(wifis, devices.associate { it.macAddress to it.customName.trim().ifBlank { it.originalName } })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = emptyList())

    fun connectDirectly(wifi: LanternWifiCredentials? = null) = directConnection.connectDirectly(wifi)

    /**
     * After the first "Connect directly" to a Parol WiFi: offer once to save it to the phone, so joining it
     * from WiFi settings doesn't ask for the password.
     */
    fun takeSaveToPhoneOffer(): LanternWifiCredentials? {
        val wifi = directConnection.joiningWifi ?: return null
        return wifi.takeIf { canSaveWifiToPhone && lanternWifiStore.markSaveOffered(it.ssid) }
    }

    fun stopDirectConnection() = directConnection.stopDirect()

    /** "Try again" / "Reconnect": the same Parol WiFi as last time. */
    fun retryDirectConnection() = directConnection.retry()

    fun acknowledgeDirectJoin() = directConnection.acknowledge()

    val showHiddenDevices = preferencesRepository.showHiddenDevices
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            initialValue = false,
        )

    private val discoveryService = DeviceDiscovery(
        context = getApplication<Application>().applicationContext,
        onDeviceDiscovered = { address, macAddress ->
            deviceDiscovered(address, macAddress)
        },
    )

    private val _isAddDeviceDialogVisible = MutableStateFlow(false)
    val isAddDeviceDialogVisible: StateFlow<Boolean> = _isAddDeviceDialogVisible

    private val _isProvisionDialogVisible = MutableStateFlow(false)
    val isProvisionDialogVisible: StateFlow<Boolean> = _isProvisionDialogVisible

    init {
        // This ensures onResume/onPause are called only when the APP goes background/foreground,
        // not when the screen rotates.
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onResume(owner: LifecycleOwner) {
        super.onResume(owner)
        Log.i(TAG, "App in foreground, starting discovery")
        startDiscoveryServiceTimed()
    }

    override fun onPause(owner: LifecycleOwner) {
        super.onPause(owner)
        Log.i(TAG, "App in background, stopping discovery")
        stopDiscoveryService()
    }

    override fun onCleared() {
        super.onCleared()
        ProcessLifecycleOwner.get().lifecycle.removeObserver(this)
        stopDiscoveryService()
    }

    private fun startDiscoveryService() {
        Log.i(TAG, "Start device discovery")
        discoveryService.start()
    }

    fun startDiscoveryServiceTimed(timeMillis: Long = 10000) = viewModelScope.launch(Dispatchers.IO) {
        Log.i(TAG, "Starting timed device discovery")
        startDiscoveryService()
        delay(timeMillis)
        stopDiscoveryService()
    }

    fun stopDiscoveryService() {
        Log.i(TAG, "Stop device discovery")
        discoveryService.stop()
    }

    private fun deviceDiscovered(address: String, macAddress: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Try the fast path (database only) first
                if (!deviceFirstContactService.tryUpdateAddress(macAddress, address)) {
                    // Fallback: Fetch info from the device (network call)
                    deviceFirstContactService.fetchAndUpsertDevice(address)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to fetch/upsert device at $address", e)
            }
        }
    }

    fun toggleShowHiddenDevices() = viewModelScope.launch(Dispatchers.IO) {
        preferencesRepository.updateShowHiddenDevices(!showHiddenDevices.value)
    }

    fun showAddDeviceDialog() {
        _isAddDeviceDialogVisible.update {
            true
        }
    }

    fun hideAddDeviceDialog() {
        _isAddDeviceDialogVisible.update {
            false
        }
    }

    fun showProvisionDialog() {
        _isProvisionDialogVisible.update { true }
    }

    fun hideProvisionDialog() {
        _isProvisionDialogVisible.update { false }
    }
}
