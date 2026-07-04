# CLAUDE.md

This file provides guidance when working with code in this repository.

## Project Overview

**localmic** — Android app that turns the phone into a network-accessible microphone. Streams real-time audio over the local network via WebRTC, with a NanoHTTPD-based signaling/HTTP server serving a browser client.

- **Package**: `com.example.localmic`
- **Min SDK**: 24, **Target/Compile SDK**: 37
- **License**: MIT

## Architecture

**Service + Activity** architecture:

1. **`MainActivity`** — Compose UI with 3-page `HorizontalPager` (Home/Focus/Settings). Handles `RECORD_AUDIO` and `POST_NOTIFICATIONS` permission requests. Starts/stops the foreground service.

2. **`LocalMicService`** — Foreground service (microphone type). Core orchestrator: acquires wake+wifi locks, creates the audio stack, monitors audio levels, gates audio. Exposes `ServiceState` via `StateFlow`.

3. **`AudioServer`** — `NanoWSD` (NanoHTTPD WebSocket) on port 8080. Serves web UI from assets (`index.html`, `styles.css`, `script.js`). Routes `/signaling` WebSocket connections to `SignalingServer`.

4. **`SignalingServer`** — WebRTC signaling: handles `join`, `answer`, `ice-candidate`, `ping` messages. Creates PeerConnections, manages SDP offers/answers, tracks client sessions.

5. **`WebRTCManager`** — Wraps Google WebRTC (`PeerConnectionFactory`). Manages `AudioSource`/`AudioTrack`, PeerConnections, DataChannels. All operations on dedicated `HandlerThread`. Uses STUN server `stun:stun.l.google.com:19302`.

6. **`AudioRecordCapture`** — Low-level `AudioRecord` PCM capture for MANUAL mode. Applies digital gain, reports audio level.

### Two Audio Streaming Modes
- **STANDARD**: WebRTC captures audio internally via its `AudioSource`. Service monitors levels and gates the track (enables/disables audio).
- **MANUAL**: `AudioRecordCapture` reads raw PCM, applies gain, sends over WebRTC DataChannels via `broadcastAudio()`.

### Noise Gate
Audio level monitored continuously. If below threshold for longer than hang time, the WebRTC audio track is disabled (muted). Visual indicator shown in UI + waveform.

## Source File Map

```
app/src/main/java/com/example/localmic/
├── MainActivity.kt           # Entry point, Compose host, permissions
├── LocalMicService.kt        # Foreground service, streaming orchestration
├── AudioServer.kt            # NanoHTTPD HTTP+WebSocket server (port 8080)
├── SignalingServer.kt        # WebRTC signaling logic
├── WebRTCManager.kt          # WebRTC peer/factory management
├── AudioRecordCapture.kt     # Low-level AudioRecord PCM capture
└── ui/
    ├── HomeScreen.kt         # Start/stop, QR code, URL display
    ├── FocusScreen.kt        # Connected clients, activity indicator
    ├── SettingsScreen.kt     # Settings container
    ├── AudioModeSettings.kt  # STANDARD vs MANUAL mode selection
    ├── MicrophoneSettings.kt # Mic device selection, audio processing toggles, gain
    ├── NoiseGate.kt          # Gate config (threshold, hang time)
    ├── WaveVisualizer.kt     # Animated waveform canvas composable
    └── theme/
        ├── Color.kt, Theme.kt, Type.kt

app/src/main/assets/
├── index.html                # WebRTC browser client (two-page: receiver + QR)
├── styles.css                # Neumorphic dark theme design system
└── script.js                 # WebRTC client JS (track + datachannel modes, auto-reconnect)

app/src/main/res/             # Standard Android resources
```

## Dependencies

| Library | Version | Purpose |
|---------|---------|---------|
| `androidx.compose:compose-bom` | 2026.02.01 | Compose UI (Material3, tooling) |
| `org.nanohttpd:nanohttpd-websocket` | 2.3.1 | HTTP server + WebSocket |
| `com.google.zxing:core` | 3.5.3 | QR code generation on HomeScreen |
| `org.jitsi:webrtc` | 124.0.0 | Google WebRTC (via Jitsi fork) |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.10.0 | StateFlow collection in Compose |

## Build System

- **Gradle 9.4.1** with Kotlin DSL
- **Version catalogs** in `gradle/libs.versions.toml`
- AGP 9.2.1, Kotlin 2.2.10
- compileSdk 37, minSdk 24, targetSdk 37

### Commands
```bash
./gradlew assembleDebug              # Build debug APK
./gradlew installDebug               # Install on device
./gradlew testDebugUnitTest          # Unit tests
./gradlew connectedDebugAndroidTest  # Instrumentation tests
./gradlew lintDebug                  # Lint check
```

## Key Design Decisions

- **Foreground service** with `foregroundServiceType="microphone"` keeps mic alive with screen off
- **Partial wake lock** + `WIFI_MODE_FULL_HIGH_PERF` lock prevents sleep
- **WebSocket disconnect ≠ audio drop** — PeerConnection kept alive even if browser throttles WS (handles `pageshow`/`focus` reconnect on client side)
- **WebRTC runs on dedicated thread** — `WebRTCThread` `HandlerThread` for all PeerConnection ops
- **Cleartext traffic** enabled in manifest (HTTP, not HTTPS — local network only)

## Tests

- `ExampleUnitTest` — trivial (2+2=4)
- `ExampleInstrumentedTest` — checks app context package name
