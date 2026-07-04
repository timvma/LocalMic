package com.example.localmic.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localmic.LocalMicService

@Composable
fun SettingsScreen() {
    val serviceState by LocalMicService.state.collectAsStateWithLifecycle()
    val settings = serviceState.audioSettings

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp)
    ) {
        Text(
            text = "Audio Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(32.dp))

        AudioModeSettings(
            settings = settings,
            onUpdateSettings = { LocalMicService.updateAudioSettings(it) }
        )

        Spacer(modifier = Modifier.height(24.dp))

        NoiseGate(
            settings = settings,
            onUpdateSettings = { LocalMicService.updateAudioSettings(it) }
        )

        Spacer(modifier = Modifier.height(24.dp))

        MicrophoneSettings(
            settings = settings,
            onUpdateSettings = { LocalMicService.updateAudioSettings(it) }
        )

        Spacer(modifier = Modifier.height(16.dp))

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

        Spacer(modifier = Modifier.height(16.dp))
    }
}


