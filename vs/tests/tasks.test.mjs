import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createServer } from 'vite'

let server
let api
let tasks

function jsonResponse(status, body) {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })
}

before(async () => {
  server = await createServer({ root: process.cwd(), appType: 'custom', logLevel: 'silent', server: { middlewareMode: true } })
  api = await server.ssrLoadModule('/src/services/api.js')
  tasks = await server.ssrLoadModule('/src/services/tasks.js')
  api.connection.baseUrl = 'http://tasks.test'
  api.saveConnection({ accessToken: 'token', userId: 1, username: 'alice', role: 'USER' })
})

after(async () => server.close())

test('normalizes only backend task statuses', () => {
  assert.equal(tasks.normalizeTask({ id: '1', status: 'success', progress: '100' }).status, 'SUCCESS')
  assert.throws(() => tasks.normalizeTask({ id: '1', status: 'SUCCEEDED' }), /未知任务状态/)
})

test('polling stops at a terminal task', async () => {
  const statuses = ['PENDING', 'RUNNING', 'SUCCESS']
  let calls = 0
  const result = await tasks.pollTask('task-1', {
    intervalMs: 0,
    timeoutMs: 1000,
    loadTask: async () => ({ id: 'task-1', status: statuses[calls++], progress: calls * 40 }),
    wait: async () => {}
  })
  assert.equal(result.status, 'SUCCESS')
  assert.equal(calls, 3)
})

test('temporary network failures are retried', async () => {
  let calls = 0
  const result = await tasks.pollTask('task-2', {
    intervalMs: 0,
    timeoutMs: 1000,
    maxConsecutiveErrors: 2,
    loadTask: async () => {
      calls++
      if (calls < 3) throw new Error('temporary')
      return { id: 'task-2', status: 'SUCCESS', progress: 100 }
    },
    wait: async () => {}
  })
  assert.equal(result.status, 'SUCCESS')
  assert.equal(calls, 3)
})

test('cancel uses the real POST endpoint', async () => {
  let captured
  globalThis.fetch = async (url, options) => {
    captured = { url, options }
    return jsonResponse(200, { id: 'cancel-me', status: 'CANCELLED', progress: 10 })
  }
  const result = await tasks.cancelTask('cancel-me')
  assert.equal(captured.url, 'http://tasks.test/api/tasks/cancel-me/cancel')
  assert.equal(captured.options.method, 'POST')
  assert.equal(result.status, 'CANCELLED')
})

test('task results are classified from response content type', async () => {
  globalThis.fetch = async url => {
    if (url.endsWith('/json/result')) return jsonResponse(200, { text: '识别完成' })
    return new Response(new Uint8Array([1, 2, 3]), { status: 200, headers: { 'content-type': 'audio/wav' } })
  }
  const json = await tasks.getTaskResult('json')
  const audio = await tasks.getTaskResult('audio')
  assert.equal(json.kind, 'json')
  assert.equal(json.value.text, '识别完成')
  assert.equal(audio.kind, 'audio')
  assert.equal(audio.contentType, 'audio/wav')
})
