package ca.cgagnier.wlednativeandroid.ui.demo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.cgagnier.wlednativeandroid.service.demo.DemoMode
import ca.cgagnier.wlednativeandroid.service.demo.DemoPreview
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DemoModeViewModel @Inject constructor(private val demoMode: DemoMode) : ViewModel() {
    val isOn: StateFlow<Boolean> = demoMode.isOn
    val preview: StateFlow<DemoPreview> get() = demoMode.preview

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _failed = MutableStateFlow(false)

    /** True after the demo lantern couldn't start; reset by [clearFailure]. */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    fun turnOn(onStarted: () -> Unit = {}) = launchOnce {
        val ok = demoMode.turnOn() != null
        _failed.value = !ok
        if (ok) onStarted()
    }

    fun turnOff() = launchOnce { demoMode.turnOff() }

    fun clearFailure() {
        _failed.value = false
    }

    private fun launchOnce(block: suspend () -> Unit) {
        if (_isBusy.value) return
        _isBusy.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                _isBusy.value = false
            }
        }
    }
}
