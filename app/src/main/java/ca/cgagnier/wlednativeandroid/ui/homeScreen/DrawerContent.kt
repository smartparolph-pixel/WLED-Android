package ca.cgagnier.wlednativeandroid.ui.homeScreen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ca.cgagnier.wlednativeandroid.R
import ca.cgagnier.wlednativeandroid.service.direct.DirectJoin
import ca.cgagnier.wlednativeandroid.service.direct.inProgress
import ca.cgagnier.wlednativeandroid.service.direct.ssid
import ca.cgagnier.wlednativeandroid.ui.demo.DemoModeDrawerItem
import ca.cgagnier.wlednativeandroid.ui.homeScreen.share.ScanShareCodeDialog
import ca.cgagnier.wlednativeandroid.util.openUriSafely

@Suppress("LongParameterList") // One callback per drawer item.
@Composable
internal fun DrawerContent(
    showHiddenDevices: Boolean,
    addDevice: () -> Unit,
    provisionDevice: () -> Unit,
    toggleShowHiddenDevices: () -> Unit,
    openSettings: () -> Unit,
    directConnection: DirectDrawerAction? = null,
) {
    val uriHandler = LocalUriHandler.current
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier.verticalScroll(scrollState),
    ) {
        DrawerHeader()
        DrawerMainActions(addDevice, provisionDevice, showHiddenDevices, toggleShowHiddenDevices, openSettings)
        directConnection?.let { DirectConnectionItem(it) }
        DemoModeDrawerItem()
        HorizontalDivider(modifier = Modifier.padding(12.dp))
        DrawerExternalLinks(uriHandler)
        Spacer(Modifier.height(24.dp))
    }
}

/** "Connect directly" to a lantern's own WiFi; while connecting, cancels it, and once connected, leaves it. */
data class DirectDrawerAction(val state: DirectJoin, val onClick: () -> Unit)

@Composable
private fun DirectConnectionItem(action: DirectDrawerAction) {
    val state = action.state
    val ssid = state.ssid.orEmpty()
    val (label, badge) = when {
        state.inProgress -> stringResource(R.string.direct_connection_connecting_to, ssid) to R.string.cancel

        state is DirectJoin.Connected -> stringResource(R.string.direct_status_connected_title, ssid) to
            R.string.direct_status_leave

        else -> stringResource(R.string.direct_connection_connect) to null
    }
    NavigationDrawerItem(
        label = { Text(text = label) },
        icon = {
            if (state.inProgress) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Icon(painter = painterResource(R.drawable.ic_baseline_router_24), contentDescription = null)
            }
        },
        badge = badge?.let { { Text(stringResource(it), style = MaterialTheme.typography.labelLarge) } },
        // Highlighted while connecting or connected, so it's clear which state the phone is in.
        selected = state.inProgress || state is DirectJoin.Connected,
        onClick = action.onClick,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}

@Composable
private fun DrawerHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.sinag_app_icon),
            contentDescription = stringResource(R.string.sinag_logo),
            modifier = Modifier.size(72.dp),
        )
    }
}

@Composable
private fun DrawerMainActions(
    addDevice: () -> Unit,
    provisionDevice: () -> Unit,
    showHiddenDevices: Boolean,
    toggleShowHiddenDevices: () -> Unit,
    openSettings: () -> Unit,
) {
    NavigationDrawerItem(
        label = { Text(text = stringResource(R.string.add_a_device)) },
        icon = {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.add_a_device),
            )
        },
        selected = false,
        onClick = addDevice,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
    NavigationDrawerItem(
        label = { Text(text = stringResource(R.string.provision_menu_item)) },
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_baseline_router_24),
                contentDescription = stringResource(R.string.provision_menu_item),
            )
        },
        selected = false,
        onClick = provisionDevice,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
    var scanning by rememberSaveable { mutableStateOf(false) }
    if (scanning) ScanShareCodeDialog(onDismiss = { scanning = false })
    NavigationDrawerItem(
        label = { Text(text = stringResource(R.string.share_scan_menu_item)) },
        icon = {
            Icon(
                painter = painterResource(R.drawable.baseline_qr_code_24),
                contentDescription = stringResource(R.string.share_scan_menu_item),
            )
        },
        selected = false,
        onClick = { scanning = true },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
    ToggleHiddenDeviceButton(showHiddenDevices, toggleShowHiddenDevices)
    NavigationDrawerItem(
        label = { Text(text = stringResource(R.string.settings)) },
        icon = {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = stringResource(R.string.settings),
            )
        },
        selected = false,
        onClick = openSettings,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}

@Composable
private fun DrawerExternalLinks(uriHandler: UriHandler) {
    NavigationDrawerItem(
        label = { Text(text = stringResource(R.string.help)) },
        icon = {
            Icon(
                painter = painterResource(id = R.drawable.baseline_help_24),
                contentDescription = stringResource(R.string.help),
            )
        },
        selected = false,
        onClick = { uriHandler.openUriSafely(SUPPORT_URL) },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
    NavigationDrawerItem(
        label = { Text(text = stringResource(R.string.privacy_policy)) },
        icon = {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
            )
        },
        selected = false,
        onClick = { uriHandler.openUriSafely(PRIVACY_POLICY_URL) },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}

/** Sinag help and support, the same page as the store listing's support URL. */
const val SUPPORT_URL = "https://sinagtechlabs.com/support.html"

/** Required by Google Play's User Data policy: the policy must be reachable from inside the app. */
const val PRIVACY_POLICY_URL = "https://sinagtechlabs.com/privacy.html"

@Composable
private fun ToggleHiddenDeviceButton(showHiddenDevices: Boolean, toggleShowHiddenDevices: () -> Unit) {
    val hiddenDeviceText = stringResource(
        if (showHiddenDevices) {
            R.string.hide_hidden_devices
        } else {
            R.string.show_hidden_devices
        },
    )
    val hiddenDeviceIcon = painterResource(
        if (showHiddenDevices) {
            R.drawable.ic_baseline_visibility_off_24
        } else {
            R.drawable.baseline_visibility_24
        },
    )
    NavigationDrawerItem(
        label = { Text(text = hiddenDeviceText) },
        icon = {
            Icon(
                painter = hiddenDeviceIcon,
                contentDescription = stringResource(R.string.show_hidden_devices),
            )
        },
        selected = false,
        onClick = toggleShowHiddenDevices,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}
