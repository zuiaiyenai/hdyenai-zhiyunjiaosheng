import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createServer } from 'vite'

let server
let api
let dialogue
let realtime

before(async () => {
  server = await createServer({ root: process.cwd(), appType: 'custom', logLevel: 'silent', server: { middlewareMode: true } })
  api = await server.ssrLoadModule('/src/services/api.js')
  dialogue = await server.ssrLoadModule('/src/services/dialogue.js')
  realtime = await server.ssrLoadModule('/src/services/realtimeAsr.js')
  api.connection.baseUrl = 'http://interactive.test'
  api.saveConnection({ accessToken: 'token', userId: 1, username: 'alice', role: 'USER' })
})

after(async () => server.close())

test('continues dialogue with backend session id only', async () => {
  let captured
  globalThis.fetch = async (url, options) => {
    captured = { url, options }
    return new Response(JSON.stringify({ session_id: 's1', current_turn: 1, ai_message: '下一句' }), {
      status: 200, headers: { 'content-type': 'application/json' }
    })
  }
  await dialogue.continueDialogueSession('s1')
  assert.equal(captured.url, 'http://interactive.test/speaking_practice/dialogue/continue')
  assert.deepEqual(JSON.parse(captured.options.body), { sessionId: 's1' })
})

test('creates exact realtime ASR start message', () => {
  assert.deepEqual(JSON.parse(realtime.createStartMessage('access-token')), {
    type: 'start', token: 'access-token', language: 'zh', sampleRate: 16000
  })
})

test('resamples and encodes little-endian PCM16', () => {
  const source = new Float32Array([1, 1, 0, 0, -1, -1])
  const sampled = realtime.resampleAudio(source, 48000, 16000)
  assert.ok(Math.abs(sampled[0] - 2 / 3) < 1e-6)
  assert.ok(Math.abs(sampled[1] + 2 / 3) < 1e-6)
  const encoded = new DataView(realtime.encodePcm16(new Float32Array([1, -1, 0])))
  assert.equal(encoded.getInt16(0, true), 32767)
  assert.equal(encoded.getInt16(2, true), -32768)
  assert.equal(encoded.getInt16(4, true), 0)
})
