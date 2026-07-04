let pc = null;
let ws = null;
let pingInterval = null;
let reconnectTimer = null;
let reconnectAttempts = 0;
let audioConnected = false;
let mediaElement = null;
let audioCtx = null;
let scriptNode = null;
let audioRingBuffer = [];
const RING_BUFFER_MAX = 8192;
let audioDc = null;
const statusDot = document.getElementById('statusDot');
const statusText = document.getElementById('statusText');
const mediaMount = document.getElementById('mediaMount');
const mediaModeSelect = document.getElementById('mediaMode');
const preloadModeSelect = document.getElementById('preloadMode');
const debugLog = document.getElementById('debugLog');
const debugVisibility = document.getElementById('debugVisibility');
const debugPageState = document.getElementById('debugPageState');
const debugMediaState = document.getElementById('debugMediaState');
const debugPcState = document.getElementById('debugPcState');
const debugIceState = document.getElementById('debugIceState');
const debugWsState = document.getElementById('debugWsState');
const clearDebugBtn = document.getElementById('clearDebugBtn');
const mediaSessionStatus = document.getElementById('mediaSessionStatus');
const debugLines = [];

function updateMediaSessionStatus() {
    if (!mediaSessionStatus) return;
    const supported = 'mediaSession' in navigator;
    mediaSessionStatus.textContent = supported ? 'Media Session: supported' : 'Media Session: not supported';
    mediaSessionStatus.style.color = supported ? 'var(--success)' : 'var(--error)';
}

function timeStamp() {
    return new Date().toLocaleTimeString();
}

function debugText(value) {
    return value === null || value === undefined || value === '' ? 'none' : String(value);
}

function syncDebugState() {
    if (debugVisibility) debugVisibility.textContent = document.visibilityState || 'unknown';
    if (debugPageState) debugPageState.textContent = document.hasFocus() ? 'focused' : 'blurred';
    if (debugMediaState) {
        if (mediaElement) {
            const kind = mediaElement.tagName.toLowerCase();
            const mode = mediaElement.paused ? 'paused' : 'playing';
            const ready = mediaElement.readyState;
            debugMediaState.textContent = `${kind} ${mode} ready=${ready}`;
        } else {
            debugMediaState.textContent = 'none';
        }
    }
    if (debugPcState) debugPcState.textContent = pc ? debugText(pc.connectionState) : 'none';
    if (debugIceState) debugIceState.textContent = pc ? debugText(pc.iceConnectionState) : 'none';
    if (debugWsState) debugWsState.textContent = ws ? `open=${ws.readyState}` : 'none';
}

function renderDebugLog() {
    if (!debugLog) return;
    debugLog.innerHTML = debugLines.join('');
    debugLog.scrollTop = debugLog.scrollHeight;
}

function logDebug(event, detail = '') {
    const safeDetail = detail ? ` ${String(detail)}` : '';
    debugLines.push(
        `<div class="debug-line"><span class="debug-time">[${timeStamp()}]</span> ` +
        `<span class="debug-event">${event}</span>` +
        `<span class="debug-detail">${safeDetail}</span></div>`
    );
    if (debugLines.length > 120) {
        debugLines.splice(0, debugLines.length - 120);
    }
    renderDebugLog();
    syncDebugState();
}

if (clearDebugBtn) {
    clearDebugBtn.addEventListener('click', () => {
        debugLines.length = 0;
        renderDebugLog();
        logDebug('debug', 'cleared');
    });
}

function getSelectedMediaMode() {
    return mediaModeSelect?.value === 'video' ? 'video' : 'audio';
}

function getSelectedPreloadMode() {
    return preloadModeSelect?.value === 'none' ? 'none' : 'auto';
}

function createMediaElement() {
    const tagName = getSelectedMediaMode();

    if (tagName === 'audio') {
        const audioEl = document.getElementById('audioElement');
        if (audioEl) {
            if (mediaElement && mediaElement !== audioEl && mediaElement.parentNode) {
                mediaElement.parentNode.removeChild(mediaElement);
            }
            mediaElement = audioEl;
            mediaElement.controls = true;
            mediaElement.autoplay = false;
            mediaElement.preload = getSelectedPreloadMode();
            mediaElement.muted = false;
            syncDebugState();
            return mediaElement;
        }
    }

    if (mediaElement && mediaElement.parentNode) {
        mediaElement.parentNode.removeChild(mediaElement);
    }

    const el = document.createElement(tagName);
    el.className = 'media-output';
    el.controls = true;
    el.autoplay = false;
    el.preload = getSelectedPreloadMode();
    el.playsInline = true;
    el.setAttribute('playsinline', '');
    el.setAttribute('webkit-playsinline', '');
    el.disableRemotePlayback = true;
    el.muted = false;
    [
        'loadedmetadata', 'canplay', 'playing', 'pause', 'waiting', 'stalled',
        'ended', 'error', 'emptied', 'durationchange', 'volumechange'
    ].forEach((name) => {
        el.addEventListener(name, () => {
            const extra = name === 'error' && el.error ? `code=${el.error.code}` : '';
            logDebug(`media:${name}`, extra);
            if (name === 'playing') {
                safeMediaSession('playbackState', 'playing');
            } else if (name === 'pause') {
                safeMediaSession('playbackState', 'paused');
            } else if (name === 'ended' && audioConnected) {
                scheduleReconnect('media ended');
            }
        });
    });

    if (tagName === 'video') {
        el.style.minHeight = '120px';
    }

    mediaMount.appendChild(el);
    mediaElement = el;
    return el;
}

function setStatus(state) {
    statusDot.className = 'pulse ' + state;
    const labels = { waiting: 'Waiting', connecting: 'Connecting', connected: 'Connected', error: 'Error' };
    statusText.textContent = labels[state] || state;
    syncDebugState();
}

function safeMediaSession(action, ...args) {
    if (!('mediaSession' in navigator)) return;
    try {
        if (action === 'playbackState') {
            navigator.mediaSession.playbackState = args[0];
        } else if (action === 'metadata') {
            navigator.mediaSession.metadata = args[0];
        } else if (action === 'setActionHandler') {
            navigator.mediaSession.setActionHandler(args[0], args[1] || null);
        }
    } catch (e) {
        logDebug('mediaSession:error', `${action} ${e.message}`);
    }
}

function setMediaSession(state) {
    if (!('mediaSession' in navigator)) return;
    safeMediaSession('setActionHandler', 'play', null);
    safeMediaSession('setActionHandler', 'pause', null);
    safeMediaSession('setActionHandler', 'stop', null);

    if (state === 'connected') {
        safeMediaSession('metadata', new MediaMetadata({
            title: 'LocalMic',
            artist: 'Android',
            album: 'Microphone'
        }));
        safeMediaSession('setActionHandler', 'play', () => {
            resumeAudio();
        });
        safeMediaSession('setActionHandler', 'pause', () => {
            pauseAudio();
        });
        safeMediaSession('setActionHandler', 'stop', () => {
            pauseAudio();
            safeMediaSession('playbackState', 'none');
        });
    } else {
        safeMediaSession('playbackState', 'none');
    }
}

function resumeAudio() {
    if (!mediaElement || !mediaElement.srcObject) return;
    mediaElement.muted = false;
    mediaElement.play().catch(e => console.error('resume error', e));
    safeMediaSession('playbackState', 'playing');
    logDebug('media:play()', document.hidden ? 'while hidden' : 'visible');
}

function pauseAudio() {
    if (!mediaElement || !mediaElement.srcObject) return;
    mediaElement.pause();
    safeMediaSession('playbackState', 'paused');
    logDebug('media:pause()');
}

function isPeerHealthy() {
    return pc && (pc.connectionState === 'connected' || pc.connectionState === 'connecting');
}

function ensureConnected(reason) {
    if (isPeerHealthy()) {
        logDebug('ensure', `${reason}: peer healthy`);
        return;
    }
    logDebug('ensure', `${reason}: reconnecting`);
    connect();
}

function clearReconnectTimer() {
    if (reconnectTimer) {
        clearTimeout(reconnectTimer);
        reconnectTimer = null;
    }
}

function scheduleReconnect(reason) {
    if (reconnectTimer) return;
    if (!ws && !pc) return;

    const delay = Math.min(1000 * Math.pow(2, reconnectAttempts), 15000);
    reconnectAttempts = Math.min(reconnectAttempts + 1, 4);
    console.warn('scheduling reconnect', reason, delay);
    logDebug('reconnect', `${reason} in ${delay}ms`);

    reconnectTimer = setTimeout(() => {
        reconnectTimer = null;
        connect();
    }, delay);
}

function initAudioContext() {
    if (audioCtx) return;
    try {
        audioCtx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 16000 });
        scriptNode = audioCtx.createScriptProcessor(4096, 0, 1);
        scriptNode.onaudioprocess = (event) => {
            const output = event.outputBuffer.getChannelData(0);
            for (let i = 0; i < output.length; i++) {
                if (audioRingBuffer.length > 0) {
                    output[i] = audioRingBuffer.shift();
                } else {
                    output[i] = 0;
                }
            }
        };
        const dest = audioCtx.createMediaStreamDestination();
        scriptNode.connect(dest);
        if (mediaElement) {
            mediaElement.srcObject = dest.stream;
        }
        logDebug('audioctx', 'created at ' + audioCtx.sampleRate + 'Hz');
    } catch (e) {
        logDebug('audioctx', 'error: ' + e.message);
    }
}

function pushPcmData(arrayBuffer) {
    const int16 = new Int16Array(arrayBuffer);
    for (let i = 0; i < int16.length; i++) {
        audioRingBuffer.push(int16[i] / 32768);
    }
    if (audioRingBuffer.length > RING_BUFFER_MAX) {
        audioRingBuffer.splice(0, audioRingBuffer.length - RING_BUFFER_MAX);
    }
}

function connect() {
    logDebug('connect', `media=${getSelectedMediaMode()} preload=${getSelectedPreloadMode()}`);
    cleanup();
    reconnectAttempts = 0;
    createMediaElement();

    const protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const url = protocol + '//' + location.host + '/signaling';
    ws = new WebSocket(url);

    ws.onopen = () => {
        setStatus('connecting');
        logDebug('ws:open', url);
        ws.send(JSON.stringify({ type: 'join' }));
        pingInterval = setInterval(() => {
            if (ws.readyState === WebSocket.OPEN) {
                ws.send(JSON.stringify({ type: 'ping' }));
                logDebug('ws:ping');
            }
        }, 3000);
    };

    ws.onmessage = async (event) => {
        const msg = JSON.parse(event.data);
        logDebug('ws:message', msg.type);
        switch (msg.type) {
            case 'offer':
                await handleOffer(msg);
                break;
            case 'ice-candidate':
                if (pc && msg.candidate) {
                    try {
                        await pc.addIceCandidate(new RTCIceCandidate({
                            candidate: msg.candidate,
                            sdpMid: msg.sdpMid,
                            sdpMLineIndex: msg.sdpMLineIndex
                        }));
                    } catch (e) {
                        console.error('addIceCandidate error', e);
                    }
                }
                break;
        }
    };

    ws.onclose = () => {
        stopPing();
        logDebug('ws:close', 'closed');
        if (audioConnected && !document.hidden && !isPeerHealthy()) {
            scheduleReconnect('websocket closed');
        }
    };

    ws.onerror = () => {
        setStatus('error');
        logDebug('ws:error');
    };
    syncDebugState();
}

document.addEventListener('visibilitychange', () => {
    logDebug('page:visibilitychange', document.visibilityState);
    if (!document.hidden) {
        ensureConnected('visibilitychange');
    }
});

window.addEventListener('focus', () => {
    logDebug('page:focus');
    ensureConnected('focus');
});
window.addEventListener('blur', () => {
    logDebug('page:blur');
});
window.addEventListener('pageshow', () => {
    logDebug('page:pageshow');
    ensureConnected('pageshow');
});
window.addEventListener('pagehide', () => {
    logDebug('page:pagehide');
});
window.addEventListener('beforeunload', () => {
    logDebug('page:beforeunload');
});

function stopPing() {
    if (pingInterval) {
        clearInterval(pingInterval);
        pingInterval = null;
    }
}

function cleanup() {
    clearReconnectTimer();
    stopPing();
    audioConnected = false;
    setMediaSession('idle');
    audioDc = null;
    audioRingBuffer.length = 0;
    if (scriptNode) {
        scriptNode.disconnect();
        scriptNode = null;
    }
    if (audioCtx) {
        audioCtx.close().catch(() => {});
        audioCtx = null;
    }
    if (mediaElement) {
        mediaElement.srcObject = null;
        mediaElement.pause();
        const isStatic = mediaElement.id === 'audioElement';
        if (!isStatic && mediaElement.parentNode) {
            mediaElement.parentNode.removeChild(mediaElement);
        }
        mediaElement = null;
    }
    if (pc) {
        logDebug('pc:close', pc.connectionState || 'closing');
        pc.close();
        pc = null;
    }
    if (ws) {
        ws.onclose = null;
        ws.onerror = null;
        ws.close();
        ws = null;
    }
    syncDebugState();
}

async function handleOffer(msg) {
    if (pc) {
        pc.close();
    }

    pc = new RTCPeerConnection({
        iceServers: [{ urls: 'stun:stun.l.google.com:19302' }]
    });
    logDebug('pc:create');

    pc.ontrack = (event) => {
        logDebug('pc:track', `streams=${event.streams.length}`);
        if (!mediaElement) {
            createMediaElement();
        }
        const stream = event.streams[0] || new MediaStream([event.track]);
        mediaElement.srcObject = stream;
        setMediaSession('connected');
        audioConnected = true;
        setStatus('connected');
    };

    pc.ondatachannel = (event) => {
        logDebug('pc:datachannel', event.channel.label);
        audioDc = event.channel;
        audioDc.binaryType = 'arraybuffer';
        audioDc.onopen = () => {
            logDebug('dc:open', audioDc.label);
            initAudioContext();
            setMediaSession('connected');
            audioConnected = true;
            setStatus('connected');
        };
        audioDc.onclose = () => {
            logDebug('dc:close', audioDc.label);
            audioDc = null;
        };
        audioDc.onmessage = (msg) => {
            if (audioCtx && audioCtx.state === 'suspended') {
                audioCtx.resume();
            }
            pushPcmData(msg.data);
        };
    };

    pc.onicecandidate = (event) => {
        if (event.candidate && ws && ws.readyState === WebSocket.OPEN) {
            logDebug('pc:icecandidate');
            ws.send(JSON.stringify({
                type: 'ice-candidate',
                candidate: event.candidate.candidate,
                sdpMid: event.candidate.sdpMid,
                sdpMLineIndex: event.candidate.sdpMLineIndex
            }));
        }
    };

    pc.oniceconnectionstatechange = () => {
        logDebug('pc:iceconnectionstatechange', pc.iceConnectionState);
        if (pc.iceConnectionState === 'disconnected' || pc.iceConnectionState === 'failed') {
            setStatus('waiting');
            if (audioConnected && !document.hidden) {
                scheduleReconnect(`ice ${pc.iceConnectionState}`);
            }
        }
    };

    pc.onconnectionstatechange = () => {
        logDebug('pc:connectionstatechange', pc.connectionState);
        if (pc.connectionState === 'failed' || pc.connectionState === 'disconnected') {
            if (audioConnected && !document.hidden) {
                scheduleReconnect(`pc ${pc.connectionState}`);
            }
        }
    };

    await pc.setRemoteDescription({ type: 'offer', sdp: msg.sdp });
    const answer = await pc.createAnswer();
    await pc.setLocalDescription(answer);
    logDebug('pc:answer');
    ws.send(JSON.stringify({ type: 'answer', sdp: answer.sdp }));
    syncDebugState();
}

logDebug('debug', 'ready');
syncDebugState();
updateMediaSessionStatus();

// Sync static audio element play/pause with MediaSession
const staticAudio = document.getElementById('audioElement');
if (staticAudio) {
    staticAudio.addEventListener('play', () => {
        if (staticAudio.srcObject) {
            safeMediaSession('playbackState', 'playing');
        }
    });
    staticAudio.addEventListener('pause', () => {
        if (staticAudio.srcObject) {
            safeMediaSession('playbackState', 'paused');
        }
    });
}

// --- QR Code ---
function initQrCode() {
    const qrContainer = document.getElementById('qrcode');
    const urlDisplay = document.getElementById('pageUrl');
    const url = window.location.href;

    if (urlDisplay) urlDisplay.textContent = url;

    if (qrContainer && typeof QRCode !== 'undefined') {
        new QRCode(qrContainer, {
            text: url,
            width: 200,
            height: 200,
            colorDark: '#1a1a1a',
            colorLight: '#ffffff',
            correctLevel: QRCode.CorrectLevel.H
        });
    }
}

function copyUrl() {
    const url = window.location.href;
    const btn = document.getElementById('copyBtn');
    navigator.clipboard.writeText(url).then(() => {
        if (btn) {
            const html = btn.innerHTML;
            btn.textContent = 'Copied!';
            setTimeout(() => {
                btn.innerHTML = html;
            }, 2000);
        }
    }).catch(() => {
        prompt('Copy this URL:', url);
    });
}

const track = document.getElementById('swipeTrack');
if (track) {
    track.addEventListener('scroll', () => {
        const slideWidth = track.querySelector('.swipe-slide').offsetWidth;
        const index = Math.round(track.scrollLeft / slideWidth);
        document.querySelectorAll('.dot').forEach((dot, i) => {
            dot.classList.toggle('active', i === index);
        });
    });
}

document.querySelectorAll('.dot').forEach((dot, i) => {
    dot.addEventListener('click', () => {
        const slide = track?.querySelectorAll('.swipe-slide')[i];
        if (slide) {
            slide.scrollIntoView({ behavior: 'smooth' });
        }
    });
});

window.addEventListener('load', initQrCode);
