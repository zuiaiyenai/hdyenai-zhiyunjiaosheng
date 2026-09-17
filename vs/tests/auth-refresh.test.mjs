import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createServer } from 'vite'

let server
let api

function jsonResponse(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json' }
  })
}

before(async () => {
  server = await createServer({
    root: process.cwd(),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true }
  })
  api = await server.ssrLoadModule('/src/services/api.js')
  api.connection.baseUrl = 'http://auth.test'
})

after(async () => {
  await server.close()
})

test('three expired requests share one refresh and retry once', async () => {
  api.saveConnection({ accessToken: 'old-access', userId: 1, username: 'alice', role: 'USER' })
  let refreshCalls = 0
  let resourceCalls = 0

  globalThis.fetch = async (url, options = {}) => {
    if (url.endsWith('/auth/refresh')) {
      refreshCalls++
      await new Promise(resolve => setTimeout(resolve, 20))
      return jsonResponse(200, {
        accessToken: 'new-access', userId: 1, username: 'alice', role: 'USER'
      })
    }
    resourceCalls++
    if (options.headers.Authorization === 'Bearer old-access') {
      return jsonResponse(401, { errorCode: 'TOKEN_EXPIRED', message: 'expired' })
    }
    assert.equal(options.headers.Authorization, 'Bearer new-access')
    return jsonResponse(200, { ok: true })
  }

  const results = await Promise.all([
    api.request('/probe/a'), api.request('/probe/b'), api.request('/probe/c')
  ])

  assert.equal(refreshCalls, 1)
  assert.equal(resourceCalls, 6)
  assert.deepEqual(results, [{ ok: true }, { ok: true }, { ok: true }])
})

test('refresh failure clears state once for concurrent requests', async () => {
  api.saveConnection({ accessToken: 'expired-access', userId: 1, username: 'alice', role: 'USER' })
  let refreshCalls = 0

  globalThis.fetch = async url => {
    if (url.endsWith('/auth/refresh')) {
      refreshCalls++
      await new Promise(resolve => setTimeout(resolve, 20))
      return jsonResponse(401, { errorCode: 'REFRESH_TOKEN_INVALID', message: 'invalid' })
    }
    return jsonResponse(401, { errorCode: 'TOKEN_EXPIRED', message: 'expired' })
  }

  const results = await Promise.allSettled([
    api.request('/probe/a'), api.request('/probe/b'), api.request('/probe/c')
  ])

  assert.equal(refreshCalls, 1)
  assert.ok(results.every(result => result.status === 'rejected'))
  assert.equal(api.connection.token, '')
  assert.equal(api.connection.authRequired, true)
})

test('a retried request cannot enter a second refresh loop', async () => {
  api.saveConnection({ accessToken: 'old-access', userId: 1, username: 'alice', role: 'USER' })
  let refreshCalls = 0
  let resourceCalls = 0

  globalThis.fetch = async url => {
    if (url.endsWith('/auth/refresh')) {
      refreshCalls++
      return jsonResponse(200, {
        accessToken: 'new-access', userId: 1, username: 'alice', role: 'USER'
      })
    }
    resourceCalls++
    return jsonResponse(401, { errorCode: 'TOKEN_EXPIRED', message: 'still expired' })
  }

  await assert.rejects(api.request('/probe'))
  assert.equal(refreshCalls, 1)
  assert.equal(resourceCalls, 2)
})
