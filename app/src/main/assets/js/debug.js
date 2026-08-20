import { state, dom } from './state.js';
import { timeStamp, debugText } from './utils.js';

function renderDebugLog() {
  if (!dom.debugLog) return;
  dom.debugLog.innerHTML = state.debugLines.join('');
  dom.debugLog.scrollTop = dom.debugLog.scrollHeight;
}

export function syncDebugState() {
  if (dom.debugVisibility) dom.debugVisibility.textContent = document.visibilityState || 'unknown';
  if (dom.debugPageState) dom.debugPageState.textContent = document.hasFocus() ? 'focused' : 'blurred';
  if (dom.debugMediaState) {
    if (state.mediaElement) {
      const kind = state.mediaElement.tagName.toLowerCase();
      const mode = state.mediaElement.paused ? 'paused' : 'playing';
      const ready = state.mediaElement.readyState;
      dom.debugMediaState.textContent = `${kind} ${mode} ready=${ready}`;
    } else {
      dom.debugMediaState.textContent = 'none';
    }
  }
  if (dom.debugPcState) dom.debugPcState.textContent = state.pc ? debugText(state.pc.connectionState) : 'none';
  if (dom.debugIceState) dom.debugIceState.textContent = state.pc ? debugText(state.pc.iceConnectionState) : 'none';
  if (dom.debugWsState) dom.debugWsState.textContent = state.ws ? `open=${state.ws.readyState}` : 'none';
}

export function logDebug(event, detail = '') {
  const safeDetail = detail ? ` ${String(detail)}` : '';
  state.debugLines.push(
    `<div class="debug-line"><span class="debug-time">[${timeStamp()}]</span> ` +
    `<span class="debug-event">${event}</span>` +
    `<span class="debug-detail">${safeDetail}</span></div>`
  );
  if (state.debugLines.length > 120) {
    state.debugLines.splice(0, state.debugLines.length - 120);
  }
  renderDebugLog();
  syncDebugState();
}

export function setStatus(stateLabel) {
  dom.statusDot.className = 'pulse ' + stateLabel;
  const labels = { waiting: 'Waiting', connecting: 'Connecting', connected: 'Connected', error: 'Error' };
  dom.statusText.textContent = labels[stateLabel] || stateLabel;
  syncDebugState();
}

export function initDebug() {
  if (dom.clearDebugBtn) {
    dom.clearDebugBtn.addEventListener('click', () => {
      state.debugLines.length = 0;
      renderDebugLog();
      logDebug('debug', 'cleared');
    });
  }
}
