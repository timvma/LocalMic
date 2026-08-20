import { state } from './state.js';
import { updateLatencyLabel, safeMediaSession, updateMediaSessionStatus } from './utils.js';
import { logDebug, syncDebugState, initDebug } from './debug.js';
import { ensureConnected, connect } from './webrtc.js';

window.connect = connect;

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

window.copyUrl = function () {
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
};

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

const latencySlider = document.getElementById('latencySlider');
if (latencySlider) {
  updateLatencyLabel(latencySlider.value);
  latencySlider.addEventListener('input', (e) => {
    updateLatencyLabel(e.target.value);
  });
}

initDebug();
logDebug('debug', 'ready');
syncDebugState();
updateMediaSessionStatus();

window.addEventListener('load', initQrCode);
