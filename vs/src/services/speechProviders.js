import { request, streamRequest } from './api'

export function getDialectVoices() {
  return request('/dialect/voices')
}

export function synthesizeDialect(text, voice) {
  return request('/dialect/synthesize', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ text, voice })
  })
}

export async function streamDialect(text, voice, onProgress) {
  const response = await streamRequest('/dialect/stream', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ text, voice })
  })
  if (!response.body) return response.blob()
  const reader = response.body.getReader()
  const chunks = []
  let size = 0
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    chunks.push(value)
    size += value.length
    onProgress?.(size)
  }
  return new Blob(chunks, { type: response.headers.get('content-type') || 'audio/mpeg' })
}

export function getSoundCloneCapabilities() {
  return request('/sound_clone/capabilities')
}

export function createAliyunClone(audioUrl, voicePrefix) {
  return request('/sound_clone/aliyun/clone', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ audioUrl, voicePrefix })
  })
}

export function synthesizeAliyunClone(text, voiceName) {
  return request('/sound_clone/aliyun/synthesize', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ text, voiceName })
  })
}
