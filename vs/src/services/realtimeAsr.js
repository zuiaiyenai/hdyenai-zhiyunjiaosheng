export const TARGET_SAMPLE_RATE = 16000

export function resampleAudio(samples, sourceRate, targetRate = TARGET_SAMPLE_RATE) {
  if (!(samples instanceof Float32Array)) throw new Error('音频采样必须是 Float32Array')
  if (!sourceRate || !targetRate || sourceRate < targetRate) throw new Error('不支持的音频采样率')
  if (sourceRate === targetRate) return samples
  const ratio = sourceRate / targetRate
  const length = Math.max(1, Math.floor(samples.length / ratio))
  const output = new Float32Array(length)
  for (let index = 0; index < length; index += 1) {
    const start = Math.floor(index * ratio)
    const end = Math.min(samples.length, Math.floor((index + 1) * ratio))
    let sum = 0
    for (let cursor = start; cursor < end; cursor += 1) sum += samples[cursor]
    output[index] = sum / Math.max(1, end - start)
  }
  return output
}

export function encodePcm16(samples) {
  const buffer = new ArrayBuffer(samples.length * 2)
  const view = new DataView(buffer)
  samples.forEach((sample, index) => {
    const clamped = Math.max(-1, Math.min(1, sample))
    view.setInt16(index * 2, clamped < 0 ? clamped * 0x8000 : clamped * 0x7fff, true)
  })
  return buffer
}

export function createStartMessage(token) {
  if (!token) throw new Error('请先登录后再使用实时识别')
  return JSON.stringify({ type: 'start', token, language: 'zh', sampleRate: TARGET_SAMPLE_RATE })
}
