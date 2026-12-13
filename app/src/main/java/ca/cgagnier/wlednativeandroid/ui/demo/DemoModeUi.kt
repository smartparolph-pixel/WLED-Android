package ca.cgagnier.wlednativeandroid.ui.demo

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.cgagnier.wlednativeandroid.R

/** Shows a message when the demo lantern can't start (its port is taken by another app). */
@Composable
private fun DemoFailureToast(viewModel: DemoModeViewModel) {
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(failed) {
        if (failed) {
            Toast.makeText(context, R.string.demo_mode_failed, Toast.LENGTH_LONG).show()
            viewModel.clearFailure()
        }
    }
}

/** "Try Demo Mode": adds a simulated Parol to the list, for anyone without a lantern (and app reviewers). */
@Composable
fun TryDemoModeButton(
    modifier: Modifier = Modifier,
    onStarted: () -> Unit = {},
    viewModel: DemoModeViewModel = hiltViewModel(),
) {
    val isOn by viewModel.isOn.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    DemoFailureToast(viewModel)
    if (isOn) return
    OutlinedButton(
        modifier = modifier,
        enabled = !isBusy,
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        onClick = { viewModel.turnOn(onStarted) },
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(ButtonDefaults.IconSize), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        }
        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.demo_mode_try))
    }
}

/**
 * A hint and the [TryDemoModeButton], for the empty list, the end of the lantern list and the Add screen.
 * Hidden while Demo Mode is on: the Demo Parol is then in the list, and the drawer switch turns it off.
 */
@Composable
fun DemoModeOffer(
    modifier: Modifier = Modifier,
    @StringRes hint: Int = R.string.demo_mode_hint,
    onStarted: () -> Unit = {},
    viewModel: DemoModeViewModel = hiltViewModel(),
) {
    val isOn by viewModel.isOn.collectAsStateWithLifecycle()
    if (isOn) return
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(hint),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        TryDemoModeButton(modifier = Modifier.padding(top = 8.dp), onStarted = onStarted, viewModel = viewModel)
    }
}

/** Drawer item that turns Demo Mode on and off. */
@Composable
fun DemoModeDrawerItem(viewModel: DemoModeViewModel = hiltViewModel()) {
    val isOn by viewModel.isOn.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val onText = stringResource(R.string.demo_mode_on)
    val offText = stringResource(R.string.demo_mode_off)
    DemoFailureToast(viewModel)
    NavigationDrawerItem(
        label = { Text(stringResource(R.string.demo_mode)) },
        icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
        badge = { Switch(checked = isOn, onCheckedChange = null, enabled = !isBusy) },
        selected = false,
        onClick = { if (isOn) viewModel.turnOff() else viewModel.turnOn() },
        modifier = Modifier
            .padding(NavigationDrawerItemDefaults.ItemPadding)
            .semantics {
                role = Role.Switch
                stateDescription = if (isOn) onText else offText
            },
    )
}
