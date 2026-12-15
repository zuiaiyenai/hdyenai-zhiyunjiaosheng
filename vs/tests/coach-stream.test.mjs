import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createServer } from 'vite'

let server, readEvents
before(async () => {
  server = await createServer({ appType: 'custom', logLevel: 'silent', server: { middlewareMode: true } })
  ;({ readEvents } = await server.ssrLoadModule('/src/services/coach.js'))
})
after(() => server.close())

function chunks(text) {
  return new ReadableStream({ start(controller) {
    for (const b of new TextEncoder().encode(text)) controller.enqueue(Uint8Array.of(b))
    controller.close()
  } })
}

test('SSE keeps UTF-8 and CRLF intact across one-byte network fragments', async () => {
  const received = []
  await readEvents(chunks('event:token\r\ndata:{"text":"车站"}\r\n\r\nevent:message_completed\ndata:{"content":"车站"}\n\n'),
    (name, data) => received.push([name, data]))
  assert.deepEqual(received, [['token', {text:'车站'}], ['message_completed', {content:'车站'}]])
})
test('SSE detects an incomplete terminal event', async () => {
  await assert.rejects(readEvents(chunks('event:message_completed\ndata:{'), () => {}), /中断/)
})
