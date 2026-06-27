package com.example.localmic

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localmic.ui.FocusScreen
import com.example.localmic.ui.HomeScreen
import com.example.localmic.ui.SettingsScreen
import com.example.localmic.ui.WaveVisualizer
import com.example.localmic.ui.theme.LocalmicTheme

class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            // Microphone is mandatory for this app.
            finish()
        }
    }

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* The foreground service still runs if denied; denial only hides the notification (API 33+). */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        enableEdgeToEdge()
        setContent {
            LocalmicTheme {
                MainContainer(
                    onStartServer = { startStreaming() },
                    onStopServer = { stopStreaming() }
                )
            }
        }
    }

    private fun startStreaming() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val intent = Intent(this, LocalMicService::class.java).setAction(LocalMicService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopStreaming() {
        val intent = Intent(this, LocalMicService::class.java).setAction(LocalMicService.ACTION_STOP)
        startService(intent)
    }
}

@Composable
fun MainContainer(
    onStartServer: () -> Unit,
    onStopServer: () -> Unit
) {
    val serviceState by LocalMicService.state.collectAsStateWithLifecycle()
    val isRunning = serviceState.isRunning

    val pagerState = rememberPagerState(pageCount = { 3 })
    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            WaveVisualizer(modifier = Modifier.fillMaxSize())

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = isRunning || pagerState.currentPage != 0,
                beyondViewportPageCount = 1,
                flingBehavior = PagerDefaults.flingBehavior(state = pagerState)
            ) { page ->
                when (page) {
                    0 -> HomeScreen(
                        onStartServer = onStartServer,
                        onStopServer = onStopServer,
                    )

                    1 -> FocusScreen()
                    
                    2 -> SettingsScreen()
                }
            }
        }
    }
}
