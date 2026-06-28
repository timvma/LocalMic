package com.example.localmic.ui

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.localmic.AudioSettings

@Composable
fun MicrophoneSettings(
    settings: AudioSettings,
    onUpdateSettings: (AudioSettings) -> Unit
) {
    val context = LocalContext.current
    val audioManager = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    var micDevices by remember { mutableStateOf(emptyList<AudioDeviceInfo>()) }

    fun refreshDevices() {
        micDevices = audioManager
            ?.getDevices(AudioManager.GET_DEVICES_INPUTS)
            ?.filter { it.isSource && isMicDeviceType(it.type) }
            ?.distinctBy { it.address }
            ?: emptyList()
    }

    val currentSettings by rememberUpdatedState(settings)
    val currentOnUpdateSettings by rememberUpdatedState(onUpdateSettings)

    DisposableEffect(context) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
                refreshDevices()
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) {
                refreshDevices()
                val selectedId = currentSettings.selectedMicDeviceId
                if (selectedId != null && removedDevices.any { it.id == selectedId }) {
                    currentOnUpdateSettings(currentSettings.copy(selectedMicDeviceId = null))
                }
            }
        }
        audioManager?.registerAudioDeviceCallback(callback, null)
        refreshDevices()
        onDispose { audioManager?.unregisterAudioDeviceCallback(callback) }
    }

    Column {
        Text(
            text = "Microphone",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Microphone Source",
            style = MaterialTheme.typography.labelLarge
        )

        Spacer(modifier = Modifier.height(4.dp))

        MicDeviceOption(
            name = "System default",
            isSelected = settings.selectedMicDeviceId == null,
            onClick = { onUpdateSettings(settings.copy(selectedMicDeviceId = null)) }
        )

        micDevices.forEach { device ->
            MicDeviceOption(
                name = device.productName?.toString()
                    ?: deviceTypeLabel(device.type),
                isSelected = settings.selectedMicDeviceId == device.id,
                onClick = { onUpdateSettings(settings.copy(selectedMicDeviceId = device.id)) }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Digital Gain: ${"%.1f".format(settings.gain)}x",
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            value = settings.gain,
            onValueChange = { onUpdateSettings(settings.copy(gain = it)) },
            valueRange = 1.0f..4.0f
        )
        Text(
            text = "Amplifies the signal for the level meter and gate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MicDeviceOption(
    name: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
        )
        if (isSelected) {
            Text(
                text = "\u2713",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun isMicDeviceType(type: Int): Boolean = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_MIC,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_ACCESSORY,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_LINE_ANALOG,
    AudioDeviceInfo.TYPE_AUX_LINE,
    AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_DOCK -> true
    else -> false
}

private fun deviceTypeLabel(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in microphone"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB device"
    AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB accessory"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth headset"
    AudioDeviceInfo.TYPE_LINE_ANALOG -> "Line in"
    AudioDeviceInfo.TYPE_AUX_LINE -> "Aux line in"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    AudioDeviceInfo.TYPE_DOCK -> "Docking station"
    else -> "Unknown ($type)"
}
