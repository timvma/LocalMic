import { state, dom } from './state.js';
import { getSelectedMediaMode, getSelectedPreloadMode, safeMediaSession } from './utils.js';
import { logDebug } from './debug.js';

export function createMediaElement() {
  const tagName = getSelectedMediaMode();

  if (tagName === 'audio') {
    const audioEl = document.getElementById('audioElement');
    if (audioEl) {
      if (state.mediaElement && state.mediaElement !== audioEl && state.mediaElement.parentNode) {
        state.mediaElement.parentNode.removeChild(state.mediaElement);
      }
      state.mediaElement = audioEl;
      state.mediaElement.controls = true;
      state.mediaElement.autoplay = false;
      state.mediaElement.preload = getSelectedPreloadMode();
      state.mediaElement.muted = state.clientMuted;
      return state.mediaElement;
    }
  }

  if (state.mediaElement && state.mediaElement.parentNode) {
    state.mediaElement.parentNode.removeChild(state.mediaElement);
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
  el.muted = state.clientMuted;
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
      } else if (name === 'ended' && state.audioConnected) {
        if (state.onMediaEnded) state.onMediaEnded();
      }
    });
  });

  if (tagName === 'video') {
    el.style.minHeight = '120px';
  }

  dom.mediaMount.appendChild(el);
  state.mediaElement = el;
  return el;
}

export function setMediaSession(stateLabel) {
  if (!('mediaSession' in navigator)) return;
  safeMediaSession('setActionHandler', 'play', null);
  safeMediaSession('setActionHandler', 'pause', null);
  safeMediaSession('setActionHandler', 'stop', null);

  if (stateLabel === 'connected') {
    safeMediaSession('metadata', new MediaMetadata({
      title: 'LocalMic',
      artist: 'Android',
      album: 'Microphone'
    }));
    safeMediaSession('setActionHandler', 'play', () => { resumeAudio(); });
    safeMediaSession('setActionHandler', 'pause', () => { pauseAudio(); });
    try {
      navigator.mediaSession.setActionHandler('togglemicrophone', () => { toggleMuted(); });
    } catch (_) {}
    safeMediaSession('setActionHandler', 'stop', () => {
      pauseAudio();
      safeMediaSession('playbackState', 'none');
    });
  } else {
    try { navigator.mediaSession.setActionHandler('togglemicrophone', null); } catch (_) {}
    safeMediaSession('playbackState', 'none');
  }
}

export function resumeAudio() {
  if (!state.mediaElement || !state.mediaElement.srcObject) return;
  state.clientMuted = false;
  state.mediaElement.muted = false;
  safeMediaSession('playbackState', 'playing');
  logDebug('media:unmute');
}

export function pauseAudio() {
  if (!state.mediaElement || !state.mediaElement.srcObject) return;
  state.clientMuted = true;
  state.mediaElement.muted = true;
  safeMediaSession('playbackState', 'paused');
  logDebug('media:mute');
}

export function toggleMuted() {
  state.clientMuted = !state.clientMuted;
  if (state.mediaElement) {
    state.mediaElement.muted = state.clientMuted;
  }
  safeMediaSession('playbackState', state.clientMuted ? 'paused' : 'playing');
  logDebug('media:togglemicrophone', state.clientMuted ? 'muted' : 'unmuted');
}
