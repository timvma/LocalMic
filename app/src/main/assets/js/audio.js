import { state } from './state.js';
import { logDebug } from './debug.js';

export async function initAudioContext() {
  if (state.audioCtx) return;
  try {
    state.audioCtx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 16000 });
    const dest = state.audioCtx.createMediaStreamDestination();

    try {
      await state.audioCtx.audioWorklet.addModule('audio-processor.js');
      const node = new AudioWorkletNode(state.audioCtx, 'pcm-processor');
      node.connect(dest);
      state.workletNode = node;
      logDebug('audioworklet', 'ok');
    } catch (e) {
      logDebug('audioworklet', 'fallback ScriptProcessor: ' + e.message);
      const node = state.audioCtx.createScriptProcessor(state.bufferConfig.scriptProcessor, 0, 1);
      node.onaudioprocess = (event) => {
        const output = event.outputBuffer.getChannelData(0);
        for (let i = 0; i < output.length; i++) {
          output[i] = state.audioRingBuffer.length > 0 ? state.audioRingBuffer.shift() : 0;
        }
      };
      node.connect(dest);
      state.scriptNode = node;
    }

    if (state.mediaElement) {
      state.mediaElement.srcObject = dest.stream;
    }
    logDebug('audioctx', 'created at ' + state.audioCtx.sampleRate + 'Hz');
  } catch (e) {
    logDebug('audioctx', 'error: ' + e.message);
  }
}

export function pushPcmData(arrayBuffer) {
  const int16 = new Int16Array(arrayBuffer);
  const float32 = new Float32Array(int16.length);
  for (let i = 0; i < int16.length; i++) {
    float32[i] = int16[i] / 32768;
  }
  if (state.workletNode) {
    state.workletNode.port.postMessage({ type: 'pcm', samples: float32, ringBufferMax: state.bufferConfig.ringBufferMax });
  } else {
    for (let i = 0; i < float32.length; i++) {
      state.audioRingBuffer.push(float32[i]);
    }
    if (state.audioRingBuffer.length > state.bufferConfig.ringBufferMax) {
      state.audioRingBuffer.splice(0, state.audioRingBuffer.length - state.bufferConfig.ringBufferMax);
    }
  }
}
