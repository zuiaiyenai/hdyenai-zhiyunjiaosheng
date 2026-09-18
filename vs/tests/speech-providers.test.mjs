import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createServer } from 'vite'

let server
let api
let providers

before(async () => {
  server = await createServer({ root: process.cwd(), appType: 'custom', logLevel: 'silent', server: { middlewareMode: true } })
  api = await server.ssrLoadModule('/src/services/api.js')
  providers = await server.ssrLoadModule('/src/services/speechProviders.js')
  api.connection.baseUrl = 'http://providers.test'
  api.saveConnection({ accessToken: 'token', userId: 1, username: 'alice', role: 'USER' })
})

after(async () => server.close())

test('loads the real dialect catalog endpoint', async () => {
  let url
  globalThis.fetch = async requested => {
    url = requested
    return new Response(JSON.stringify({ dialects: { 粤语: [{ id: 'jiajia' }] }, total: 1 }), {
      status: 200, headers: { 'content-type': 'application/json' }
    })
  }
  const data = await providers.getDialectVoices()
  assert.equal(url, 'http://providers.test/dialect/voices')
  assert.equal(data.dialects.粤语[0].id, 'jiajia')
})

test('streams dialect bytes and reports progress', async () => {
  let requestOptions
  globalThis.fetch = async (_url, options) => {
    requestOptions = options
    return new Response(new Uint8Array([1, 2, 3, 4]), {
      status: 200, headers: { 'content-type': 'audio/mpeg' }
    })
  }
  const progress = []
  const blob = await providers.streamDialect('你好', 'cuijie', bytes => progress.push(bytes))
  assert.deepEqual(JSON.parse(requestOptions.body), { text: '你好', voice: 'cuijie' })
  assert.equal(blob.type, 'audio/mpeg')
  assert.equal(progress.at(-1), 4)
})

test('uses current Aliyun clone contract', async () => {
  let captured
  globalThis.fetch = async (url, options) => {
    captured = { url, options }
    return new Response(JSON.stringify({ provider: 'aliyun-nls-2.0', voiceName: 'teacher01abc' }), {
      status: 200, headers: { 'content-type': 'application/json' }
    })
  }
  const data = await providers.createAliyunClone('https://example.com/voice.wav', 'teacher01')
  assert.equal(captured.url, 'http://providers.test/sound_clone/aliyun/clone')
  assert.equal(data.voiceName, 'teacher01abc')
})
