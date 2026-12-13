package ca.cgagnier.wlednativeandroid.service.demo

import android.content.Context
import android.util.Log
import ca.cgagnier.wlednativeandroid.model.Device
import ca.cgagnier.wlednativeandroid.repository.DeviceRepository
import ca.cgagnier.wlednativeandroid.service.DeviceFirstContactService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "DemoMode"

/**
 * Demo Mode: a simulated Parol lantern inside the app, for app store reviewers and anyone without a lantern
 * yet. Turning it on starts the [DemoLanternServer] on this phone and adds "Demo Parol" to the lantern list;
 * every screen then works with it as with a real lantern. Turning it off removes it.
 *
 * The demo lantern's settings, presets and schedules are kept between launches in the app's own files.
 */
@Singleton
class DemoMode @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: DeviceRepository,
    private val firstContactService: DeviceFirstContactService,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val saveFile get() = File(context.filesDir, SAVE_FILE)

    private val lantern: DemoLantern by lazy {
        DemoLantern(catalog, runCatching { saveFile.readText() }.getOrNull())
    }
    private val catalog: DemoLantern.Catalog by lazy {
        asset("effects.json")?.let { DemoLantern.Catalog.parse(it.decodeToString()) } ?: DemoLantern.Catalog.EMPTY
    }
    private val server: DemoLanternServer by lazy {
        DemoLanternServer(DemoLanternApi(lantern, ::asset)) { scope.launch { save() } }
    }

    private val _isOn = MutableStateFlow(false)

    /** True while the demo lantern is running and in the list. */
    val isOn: StateFlow<Boolean> = _isOn.asStateFlow()

    /** What the demo lantern shows, for the parol drawn on its screen. */
    val preview: StateFlow<DemoPreview> get() = lantern.preview

    /** At app start: keeps the demo lantern answering if it was left on. */
    fun resumeIfOn() {
        scope.launch {
            mutex.withLock {
                if (repository.findDeviceByMacAddress(DemoLantern.MAC) != null) _isOn.value = server.start(PORT)
            }
        }
    }

    /** Starts the demo lantern and adds it to the list. @return The demo lantern, or null if it can't start. */
    suspend fun turnOn(): Device? = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!server.start(PORT)) return@withContext null
            _isOn.value = true
            runCatching { firstContactService.fetchAndUpsertDevice(ADDRESS) }
                .onFailure { Log.e(TAG, "Demo lantern didn't answer", it) }
                .getOrNull()
        }
    }

    /** Removes the demo lantern from the list and stops it. Its settings stay saved for next time. */
    suspend fun turnOff() = mutex.withLock {
        withContext(Dispatchers.IO) {
            repository.findDeviceByMacAddress(DemoLantern.MAC)?.let { repository.delete(it) }
            server.stop()
            save()
            _isOn.value = false
        }
    }

    private fun save() {
        val text = synchronized(lantern) { lantern.save() }
        runCatching { saveFile.writeText(text) }.onFailure { Log.w(TAG, "Couldn't save the demo lantern", it) }
    }

    private fun asset(name: String): ByteArray? = try {
        context.assets.open("$ASSET_FOLDER/$name").use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

    companion object {
        /** A fixed port, so the saved address stays valid between launches. */
        const val PORT = 47_823
        const val ADDRESS = "${DemoLanternServer.LOOPBACK}:$PORT"
        private const val ASSET_FOLDER = "demo-lantern"
        private const val SAVE_FILE = "demo-lantern.json"

        fun isDemo(device: Device): Boolean = device.macAddress == DemoLantern.MAC
    }
}
