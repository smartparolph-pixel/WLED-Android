package ca.cgagnier.wlednativeandroid.ui.homeScreen.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ca.cgagnier.wlednativeandroid.R

/**
 * "Can't see your Parol?": a link that opens [CantSeeParolDialog]. Shown on the empty list and at the end of
 * the lantern list, for a Parol that was set up on another phone (Android or iPhone) and doesn't show here.
 */
@Composable
fun CantSeeParolButton(modifier: Modifier = Modifier) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { isOpen = true }, modifier = modifier) {
        Text(stringResource(R.string.cant_see_parol_title))
    }
    if (isOpen) {
        CantSeeParolDialog(onDismiss = { isOpen = false })
    }
}

/**
 * Explains that a Parol is not tied to one phone, and lists what stops this phone from finding it: a
 * different WiFi, another phone's hotspot, a router that keeps devices apart. Ends with the Share Parol QR
 * code, which adds the Parol by its address.
 */
@Composable
fun CantSeeParolDialog(onDismiss: () -> Unit) {
    val steps = listOf(
        R.string.cant_see_parol_same_wifi,
        R.string.cant_see_parol_hotspot,
        R.string.cant_see_parol_isolation,
        R.string.cant_see_parol_share,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cant_see_parol_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(stringResource(R.string.cant_see_parol_intro), style = MaterialTheme.typography.bodyMedium)
                steps.forEach { step ->
                    Text(
                        stringResource(R.string.cant_see_parol_bullet, stringResource(step)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}
