package com.example.localmic.ui

import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localmic.LocalMicService

@Composable
fun FocusScreen() {
    val serviceState by LocalMicService.state.collectAsStateWithLifecycle()
    val isRunning = serviceState.isRunning
    val serverUrl = serviceState.url
    
    val qrCodeBitmap = remember(serverUrl) {
        if (serverUrl.isNotEmpty()) generateQrCode(serverUrl, 512) else null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
            if (isRunning) {
                Text(
                    text = if (serviceState.connectedClients > 0)
                        "${serviceState.connectedClients} clients connected"
                    else "Waiting for clients...",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.secondary
                )



                Spacer(modifier = Modifier.height(32.dp))

                Text(
                    text = "Microphone Activity",
                    style = MaterialTheme.typography.labelLarge
                )
                
                // You can add WaveVisualizer(isRunning) here later if needed

            } else {
                Text(
                    text = "Start the server on the first screen to see activity",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(64.dp))
            Text(
                text = "← Home | Settings →",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
}
