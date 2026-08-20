class PcmProcessor extends AudioWorkletProcessor {
  constructor() {
    super();
    this.buffer = [];
    this.ringBufferMax = 9216;
    this.port.onmessage = (event) => {
      const data = event.data;
      if (data.type === 'pcm') {
        this.ringBufferMax = data.ringBufferMax || this.ringBufferMax;
        const samples = data.samples;
        for (let i = 0; i < samples.length; i++) {
          this.buffer.push(samples[i]);
        }
        if (this.buffer.length > this.ringBufferMax) {
          this.buffer.splice(0, this.buffer.length - this.ringBufferMax);
        }
      } else if (data.type === 'config') {
        if (data.ringBufferMax) this.ringBufferMax = data.ringBufferMax;
      }
    };
  }

  process(inputs, outputs, parameters) {
    const output = outputs[0];
    if (!output || !output[0]) return true;
    const channel = output[0];
    for (let i = 0; i < channel.length; i++) {
      channel[i] = this.buffer.length > 0 ? this.buffer.shift() : 0;
    }
    return true;
  }
}

registerProcessor('pcm-processor', PcmProcessor);
