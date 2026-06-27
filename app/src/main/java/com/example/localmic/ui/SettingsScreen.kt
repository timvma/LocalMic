package com.example.localmic.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localmic.AudioSettings
import com.example.localmic.LocalMicService

@Composable
fun SettingsScreen() {
    val serviceState by LocalMicService.state.collectAsStateWithLifecycle()
    val settings = serviceState.audioSettings

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
    ) {
        Text(
            text = "Audio Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Gate Enable Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text("Enable Noise Gate", style = MaterialTheme.typography.labelLarge)
            Switch(
                checked = settings.gateEnabled,
                onCheckedChange = { 
                    LocalMicService.updateAudioSettings(settings.copy(gateEnabled = it)) 
                }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Gate Threshold
        Text(
            text = "Gate Threshold: ${"%.2f".format(settings.gateThreshold)}",
            style = MaterialTheme.typography.labelLarge,
            color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
        Slider(
            value = settings.gateThreshold,
            onValueChange = { 
                LocalMicService.updateAudioSettings(settings.copy(gateThreshold = it)) 
            },
            valueRange = 0.0f..0.2f,
            enabled = settings.gateEnabled
        )
        Text(
            text = "Mutes the mic when room volume is below this level.",
            style = MaterialTheme.typography.bodySmall,
            color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Gain
        Text(
            text = "Digital Gain: ${"%.1f".format(settings.gain)}x",
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            value = settings.gain,
            onValueChange = { 
                LocalMicService.updateAudioSettings(settings.copy(gain = it)) 
            },
            valueRange = 1.0f..4.0f
        )
        Text(
            text = "Amplifies the signal for the level meter and gate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Gate Hang Time
        Text(
            text = "Gate Hang Time: ${settings.gateHangTimeMs}ms",
            style = MaterialTheme.typography.labelLarge,
            color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
        Slider(
            value = settings.gateHangTimeMs.toFloat(),
            onValueChange = { 
                LocalMicService.updateAudioSettings(settings.copy(gateHangTimeMs = it.toLong())) 
            },
            valueRange = 0f..2000f,
            steps = 20,
            enabled = settings.gateEnabled
        )
        Text(
            text = "How long to stay open after you stop talking.",
            style = MaterialTheme.typography.bodySmall,
            color = if (settings.gateEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        )

        Spacer(modifier = Modifier.weight(1f))
        
        if (serviceState.isGated) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.small
            ) {
                Text(
                    text = "MIC MUTED (GATED)",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Swipe right to return to focus",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}
