import { state } from './state.js';
import { getBufferConfig, getSelectedMediaMode, getSelectedPreloadMode, safeMediaSession } from './utils.js';
import { logDebug, setStatus, syncDebugState } from './debug.js';
import { createMediaElement, setMediaSession } from './media.js';
import { initAudioContext, pushPcmData } from './audio.js';

function clearReconnectTimer() {
  if (state.reconnectTimer) {
    clearTimeout(state.reconnectTimer);
    state.reconnectTimer = null;
  }
}

function stopPing() {
  if (state.pingInterval) {
    clearInterval(state.pingInterval);
    state.pingInterval = null;
  }
}

export function isPeerHealthy() {
  return state.pc && (state.pc.connectionState === 'connected' || state.pc.connectionState === 'connecting');
}

export function ensureConnected(reason) {
  if (isPeerHealthy()) {
    logDebug('ensure', `${reason}: peer healthy`);
    return;
  }
  logDebug('ensure', `${reason}: reconnecting`);
  connect();
}

export function scheduleReconnect(reason) {
  if (state.reconnectTimer) return;
  if (!state.ws && !state.pc) return;

  const delay = Math.min(1000 * Math.pow(2, state.reconnectAttempts), 15000);
  state.reconnectAttempts = Math.min(state.reconnectAttempts + 1, 4);
  console.warn('scheduling reconnect', reason, delay);
  logDebug('reconnect', `${reason} in ${delay}ms`);

  state.reconnectTimer = setTimeout(() => {
    state.reconnectTimer = null;
    connect();
  }, delay);
}

export function cleanup() {
  clearReconnectTimer();
  stopPing();
  state.audioConnected = false;
  setMediaSession('idle');
  state.audioDc = null;
  state.audioRingBuffer.length = 0;
  state.onMediaEnded = null;

  if (state.workletNode) {
    state.workletNode.disconnect();
    state.workletNode = null;
  }
  if (state.scriptNode) {
    state.scriptNode.disconnect();
    state.scriptNode = null;
  }
  if (state.audioCtx) {
    state.audioCtx.close().catch(() => {});
    state.audioCtx = null;
  }
  if (state.mediaElement) {
    state.mediaElement.srcObject = null;
    state.mediaElement.pause();
    const isStatic = state.mediaElement.id === 'audioElement';
    if (!isStatic && state.mediaElement.parentNode) {
      state.mediaElement.parentNode.removeChild(state.mediaElement);
    }
    state.mediaElement = null;
  }
  if (state.pc) {
    logDebug('pc:close', state.pc.connectionState || 'closing');
    state.pc.close();
    state.pc = null;
  }
  if (state.ws) {
    state.ws.onclose = null;
    state.ws.onerror = null;
    state.ws.close();
    state.ws = null;
  }
  syncDebugState();
}

export function connect() {
  const slider = document.getElementById('latencySlider');
  const val = slider ? parseInt(slider.value) : 0;
  state.bufferConfig = getBufferConfig(val);
  logDebug('connect', `media=${getSelectedMediaMode()} preload=${getSelectedPreloadMode()} latency=${val}`);

  cleanup();
  state.reconnectAttempts = 0;
  state.onMediaEnded = () => scheduleReconnect('media ended');
  createMediaElement();

  const protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
  const url = protocol + '//' + location.host + '/signaling';
  state.ws = new WebSocket(url);

  state.ws.onopen = () => {
    setStatus('connecting');
    logDebug('ws:open', url);
    state.ws.send(JSON.stringify({ type: 'join' }));
    state.pingInterval = setInterval(() => {
      if (state.ws.readyState === WebSocket.OPEN) {
        state.ws.send(JSON.stringify({ type: 'ping' }));
        logDebug('ws:ping');
      }
    }, 3000);
  };

  state.ws.onmessage = async (event) => {
    const msg = JSON.parse(event.data);
    logDebug('ws:message', msg.type);
    switch (msg.type) {
      case 'offer':
        await handleOffer(msg);
        break;
      case 'ice-candidate':
        if (state.pc && msg.candidate) {
          try {
            await state.pc.addIceCandidate(new RTCIceCandidate({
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

  state.ws.onclose = () => {
    stopPing();
    logDebug('ws:close', 'closed');
    if (state.audioConnected && !document.hidden && !isPeerHealthy()) {
      scheduleReconnect('websocket closed');
    }
  };

  state.ws.onerror = () => {
    setStatus('error');
    logDebug('ws:error');
  };
  syncDebugState();
}

async function handleOffer(msg) {
  if (state.pc) {
    state.pc.close();
  }

  state.pc = new RTCPeerConnection({
    iceServers: [{ urls: 'stun:stun.l.google.com:19302' }]
  });
  logDebug('pc:create');

  state.pc.ontrack = (event) => {
    logDebug('pc:track', `streams=${event.streams.length}`);
    if (!state.mediaElement) {
      createMediaElement();
    }
    const stream = event.streams[0] || new MediaStream([event.track]);
    state.mediaElement.srcObject = stream;
    state.mediaElement.muted = state.clientMuted;
    state.mediaElement.play().catch(() => {});
    setMediaSession('connected');
    state.audioConnected = true;
    setStatus('connected');
  };

  state.pc.ondatachannel = (event) => {
    logDebug('pc:datachannel', event.channel.label);
    state.audioDc = event.channel;
    state.audioDc.binaryType = 'arraybuffer';
    state.audioDc.onopen = async () => {
      logDebug('dc:open', state.audioDc.label);
      await initAudioContext();
      if (state.mediaElement) {
        state.mediaElement.muted = state.clientMuted;
        state.mediaElement.play().catch(() => {});
      }
      setMediaSession('connected');
      state.audioConnected = true;
      setStatus('connected');
    };
    state.audioDc.onclose = () => {
      logDebug('dc:close', state.audioDc.label);
      state.audioDc = null;
    };
    state.audioDc.onmessage = (msg) => {
      if (state.audioCtx && state.audioCtx.state === 'suspended') {
        state.audioCtx.resume();
      }
      pushPcmData(msg.data);
    };
  };

  state.pc.onicecandidate = (event) => {
    if (event.candidate && state.ws && state.ws.readyState === WebSocket.OPEN) {
      logDebug('pc:icecandidate');
      state.ws.send(JSON.stringify({
        type: 'ice-candidate',
        candidate: event.candidate.candidate,
        sdpMid: event.candidate.sdpMid,
        sdpMLineIndex: event.candidate.sdpMLineIndex
      }));
    }
  };

  state.pc.oniceconnectionstatechange = () => {
    logDebug('pc:iceconnectionstatechange', state.pc.iceConnectionState);
    if (state.pc.iceConnectionState === 'disconnected' || state.pc.iceConnectionState === 'failed') {
      setStatus('waiting');
      if (state.audioConnected && !document.hidden) {
        scheduleReconnect(`ice ${state.pc.iceConnectionState}`);
      }
    }
  };

  state.pc.onconnectionstatechange = () => {
    logDebug('pc:connectionstatechange', state.pc.connectionState);
    if (state.pc.connectionState === 'failed' || state.pc.connectionState === 'disconnected') {
      if (state.audioConnected && !document.hidden) {
        scheduleReconnect(`pc ${state.pc.connectionState}`);
      }
    }
  };

  await state.pc.setRemoteDescription({ type: 'offer', sdp: msg.sdp });
  const answer = await state.pc.createAnswer();
  await state.pc.setLocalDescription(answer);
  logDebug('pc:answer');
  state.ws.send(JSON.stringify({ type: 'answer', sdp: answer.sdp }));
  syncDebugState();
}
