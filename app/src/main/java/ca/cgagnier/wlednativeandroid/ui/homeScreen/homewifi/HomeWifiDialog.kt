package ca.cgagnier.wlednativeandroid.ui.homeScreen.homewifi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import ca.cgagnier.wlednativeandroid.R
import ca.cgagnier.wlednativeandroid.service.websocket.DeviceWithState

private const val PIN_LENGTH = 4

/** "Home WiFi" in the lantern's settings; see [HomeWifiViewModel]. */
@Composable
fun HomeWifiDialog(device: DeviceWithState, onDismiss: () -> Unit, viewModel: HomeWifiViewModel = hiltViewModel()) {
    val version = device.stateInfo.value?.info?.version
    LaunchedEffect(device.device.macAddress) { viewModel.load(device.device, version) }
    val state = viewModel.state
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.home_wifi_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                when {
                    state.loading -> CircularProgressIndicator(modifier = Modifier.padding(16.dp))

                    state.savedSsid != null -> {
                        val message = if (state.restarted) R.string.home_wifi_restarting else R.string.home_wifi_saved
                        Text(stringResource(message, state.savedSsid), style = MaterialTheme.typography.bodyMedium)
                    }

                    else -> HomeWifiForm(state, viewModel)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
                    if (state.readable && state.savedSsid == null) {
                        Button(
                            onClick = { viewModel.save(device.device, device.isDirect) },
                            enabled = !state.saving && state.ssid.isNotBlank(),
                        ) {
                            Text(stringResource(R.string.home_wifi_save))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeWifiForm(state: HomeWifiUiState, viewModel: HomeWifiViewModel) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(if (state.several) R.string.home_wifi_several else R.string.home_wifi_single),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            if (state.saved.isEmpty()) {
                stringResource(R.string.home_wifi_none)
            } else {
                stringResource(R.string.home_wifi_remembers, state.saved.joinToString(", "))
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
        )
        OutlinedTextField(
            value = state.ssid,
            onValueChange = viewModel::setSsid,
            label = { Text(stringResource(R.string.provision_home_wifi_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = viewModel::setPassword,
            label = { Text(stringResource(R.string.provision_home_wifi_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.mustReplace) ReplaceChoice(state.saved, state.replaceIndex, viewModel::setReplaceIndex)
        if (state.needsPin) {
            OutlinedTextField(
                value = state.pin,
                onValueChange = { if (it.length <= PIN_LENGTH) viewModel.setPin(it) },
                label = { Text(stringResource(R.string.timezone_pin)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.saving) CircularProgressIndicator(modifier = Modifier.padding(top = 8.dp))
        state.error?.let {
            Text(
                stringResource(it),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** All places hold other WiFis: the user picks the one the new WiFi replaces. */
@Composable
private fun ReplaceChoice(saved: List<String>, selected: Int?, onSelect: (Int) -> Unit) {
    Text(
        stringResource(R.string.home_wifi_replace),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
    saved.forEachIndexed { index, ssid ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = selected == index, onClick = { onSelect(index) }, role = Role.RadioButton),
        ) {
            RadioButton(selected = selected == index, onClick = null)
            Text(ssid, modifier = Modifier.padding(start = 8.dp))
        }
    }
}
