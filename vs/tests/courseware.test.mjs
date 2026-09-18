import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createServer } from 'vite'

let server
let api
let courseware

before(async () => {
  server = await createServer({ root: process.cwd(), appType: 'custom', logLevel: 'silent', server: { middlewareMode: true } })
  api = await server.ssrLoadModule('/src/services/api.js')
  courseware = await server.ssrLoadModule('/src/services/courseware.js')
  api.connection.baseUrl = 'http://courseware.test'
  api.saveConnection({ accessToken: 'token', userId: 1, username: 'alice', role: 'USER' })
})

after(async () => server.close())

test('lists projects with backend pagination', async () => {
  let requestedUrl
  globalThis.fetch = async url => {
    requestedUrl = url
    return new Response(JSON.stringify({ content: [{ id: 'p1' }], page: 2, size: 12, hasNext: true }), {
      status: 200, headers: { 'content-type': 'application/json' }
    })
  }
  const page = await courseware.listCoursewareProjects({ page: 2, size: 12 })
  assert.equal(requestedUrl, 'http://courseware.test/courseware/projects?page=2&size=12')
  assert.equal(page.content[0].id, 'p1')
  assert.equal(page.hasNext, true)
})

test('updates script without changing backend contract', async () => {
  let captured
  globalThis.fetch = async (url, options) => {
    captured = { url, options }
    return new Response(JSON.stringify({ id: 'p1', script: '新讲稿' }), {
      status: 200, headers: { 'content-type': 'application/json' }
    })
  }
  await courseware.updateCoursewareScript('p1', '新讲稿')
  assert.equal(captured.url, 'http://courseware.test/courseware/projects/p1/script')
  assert.equal(captured.options.method, 'PUT')
  assert.deepEqual(JSON.parse(captured.options.body), { script: '新讲稿' })
})

test('uses supported artifact download endpoint', async () => {
  let requestedUrl
  globalThis.fetch = async url => {
    requestedUrl = url
    return new Response(new Uint8Array([1]), { status: 200, headers: { 'content-type': 'video/mp4' } })
  }
  const result = await courseware.downloadCoursewareArtifact('p1', 'video')
  assert.equal(requestedUrl, 'http://courseware.test/courseware/projects/p1/download/video')
  assert.equal(result.type, 'video/mp4')
})
