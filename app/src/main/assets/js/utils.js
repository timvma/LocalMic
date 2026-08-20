export function getBufferConfig(value) {
  const t = value / 100;
  const ringBufferMax = Math.round(2048 + t * (16384 - 2048));
  const exp = Math.round(9 + t * 3);
  const scriptProcessor = Math.min(4096, Math.max(512, Math.pow(2, exp)));
  return { ringBufferMax, scriptProcessor };
}

export function updateLatencyLabel(value) {
  const label = document.getElementById('latencyLabel');
  if (!label) return;
  const estMs = Math.round(200 + (value / 100) * 1400);
  label.textContent = estMs + 'ms';
}

export function timeStamp() {
  return new Date().toLocaleTimeString();
}

export function debugText(value) {
  return value === null || value === undefined || value === '' ? 'none' : String(value);
}

export function getSelectedMediaMode() {
  const el = document.getElementById('mediaMode');
  return el?.value === 'video' ? 'video' : 'audio';
}

export function getSelectedPreloadMode() {
  const el = document.getElementById('preloadMode');
  return el?.value === 'none' ? 'none' : 'auto';
}

export function safeMediaSession(action, ...args) {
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
    console.error('mediaSession:error', `${action} ${e.message}`);
  }
}

export function updateMediaSessionStatus() {
  const el = document.getElementById('mediaSessionStatus');
  if (!el) return;
  const supported = 'mediaSession' in navigator;
  el.textContent = supported ? 'Media Session: supported' : 'Media Session: not supported';
  el.style.color = supported ? 'var(--success)' : 'var(--error)';
}
