package ca.cgagnier.wlednativeandroid.ui.homeScreen.presets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.cgagnier.wlednativeandroid.model.Device
import ca.cgagnier.wlednativeandroid.service.presets.PackSetupResult
import ca.cgagnier.wlednativeandroid.service.presets.PresetPackInstaller
import ca.cgagnier.wlednativeandroid.service.presets.RepairResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PresetPackViewModel @Inject constructor(private val installer: PresetPackInstaller) : ViewModel() {
    /** Null while the playlists are being checked (and added if missing). */
    var setup by mutableStateOf<PackSetupResult?>(null)
        private set

    /** Id of the playlist being started, if any. */
    var starting by mutableStateOf<Int?>(null)
        private set
    var playFailed by mutableStateOf(false)
        private set

    /**
     * The chosen playlist: it plays at power-up and when a "Turn on" schedule fires, and stays marked while
     * the lantern is off or playing something else. 0 for none.
     */
    var chosenId by mutableStateOf(0)
        private set

    var repairing by mutableStateOf(false)
        private set

    /** Outcome of the last repair, when it did not work. */
    var repairProblem by mutableStateOf<RepairResult?>(null)
        private set

    private var preparedFor: String? = null
    private var prepareJob: Job? = null

    /** Rebuilds a damaged presets.json from its intact entries, then checks the playlists again. */
    fun repair(device: Device) {
        if (repairing) return
        repairing = true
        repairProblem = null
        viewModelScope.launch {
            val result = installer.repairPresets(device)
            repairing = false
            if (result == RepairResult.Repaired || result == RepairResult.NotNeeded) {
                retry(device)
            } else {
                repairProblem = result
            }
        }
    }

    /** Adds any missing playlists without asking; done once per device unless it failed. */
    fun prepare(device: Device) {
        if (preparedFor == device.macAddress && setup is PackSetupResult.Ready) return
        preparedFor = device.macAddress
        setup = null
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            val result = installer.ensureAll(device)
            val chosen = installer.chosenId(device)
            // A late answer for a lantern no longer shown is dropped.
            if (preparedFor == device.macAddress) {
                setup = result
                chosenId = chosen ?: 0
            }
        }
    }

    fun retry(device: Device) {
        preparedFor = null
        prepare(device)
    }

    /** Checks again, e.g. after the editor changed something (cheap when nothing changed). */
    fun refresh(device: Device) {
        viewModelScope.launch { installer.ensureAll(device).let { if (it is PackSetupResult.Ready) setup = it } }
    }

    fun play(device: Device, id: Int) {
        if (starting != null) return
        starting = id
        playFailed = false
        viewModelScope.launch {
            val played = installer.play(device, id)
            // Also chosen, so it comes back after a power cut and when a "Turn on" schedule fires. Best
            // effort: with a settings PIN on the lantern it still plays, it just isn't kept.
            if (played && installer.choose(device, id)) chosenId = id
            playFailed = !played
            starting = null
        }
    }
}
