package com.example.localmic.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.localmic.AudioSettings

@Composable
fun NoiseGate(
    settings: AudioSettings,
    onUpdateSettings: (AudioSettings) -> Unit
) {
    Text(
        text = "Noise Gate",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary
    )

    Spacer(modifier = Modifier.height(16.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Enable Noise Gate", style = MaterialTheme.typography.labelLarge)
        Switch(
            checked = settings.gateEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(gateEnabled = it)) }
        )
    }

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = "Gate Threshold: ${"%.2f".format(settings.gateThreshold)}",
        style = MaterialTheme.typography.labelLarge,
        color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    )
    Slider(
        value = settings.gateThreshold,
        onValueChange = { onUpdateSettings(settings.copy(gateThreshold = it)) },
        valueRange = 0.0f..0.2f,
        enabled = settings.gateEnabled
    )
    Text(
        text = "Mutes the mic when room volume is below this level.",
        style = MaterialTheme.typography.bodySmall,
        color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    )

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = "Gate Hang Time: ${settings.gateHangTimeMs}ms",
        style = MaterialTheme.typography.labelLarge,
        color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    )
    Slider(
        value = settings.gateHangTimeMs.toFloat(),
        onValueChange = { onUpdateSettings(settings.copy(gateHangTimeMs = it.toLong())) },
        valueRange = 0f..2000f,
        steps = 20,
        enabled = settings.gateEnabled
    )
    Text(
        text = "How long to stay open after you stop talking.",
        style = MaterialTheme.typography.bodySmall,
        color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    )
}
