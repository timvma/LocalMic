package com.example.localmic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.localmic.AudioMode
import com.example.localmic.AudioSettings

@Composable
fun AudioModeSettings(
    settings: AudioSettings,
    onUpdateSettings: (AudioSettings) -> Unit
) {
    Text(
        text = "Audio Mode",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary
    )

    Spacer(modifier = Modifier.height(16.dp))

    ModeOption(
        name = "Standard (WebRTC)",
        description = "Built-in WebRTC audio capture with automatic processing.",
        isSelected = settings.audioMode == AudioMode.STANDARD,
        onClick = { onUpdateSettings(settings.copy(audioMode = AudioMode.STANDARD)) }
    )

    ModeOption(
        name = "Manual (AudioRecord)",
        description = "Direct AudioRecord capture with full control over format.",
        isSelected = settings.audioMode == AudioMode.MANUAL,
        onClick = { onUpdateSettings(settings.copy(audioMode = AudioMode.MANUAL)) }
    )


}

@Composable
private fun ModeOption(
    name: String,
    description: String,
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
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isSelected) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "\u2713",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
