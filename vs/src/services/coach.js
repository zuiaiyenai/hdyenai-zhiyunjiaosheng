import { request, streamRequest } from './api'

const base = '/coach/sessions'
const post = data => ({ method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
export const listSessions = () => request(base)
export const createSession = scenarioCode => request(base, post({ scenarioCode }))
export const getSession = id => request(`${base}/${id}`)
export const finishSession = id => request(`${base}/${id}/finish`, { method: 'POST' })
export const retryReport = id => request(`${base}/${id}/report/retry`, { method: 'POST' })
export const getReport = id => request(`${base}/${id}/report`)

export async function readEvents(body, receive) {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  try {
    for (;;) {
      const { value, done } = await reader.read()
      buffer += done ? decoder.decode() : decoder.decode(value, { stream: true })
      const blocks = buffer.split(/\r?\n\r?\n/)
      buffer = blocks.pop()
      for (const block of blocks) {
        const lines = block.split(/\r?\n/)
        const name = lines.find(line => line.startsWith('event:'))?.slice(6).trim()
        if (name) receive(name, JSON.parse(lines.filter(line => line.startsWith('data:')).map(line => line.slice(5)).join('\n')))
      }
      if (done) {
        if (buffer.trim()) throw new Error('回复传输中断')
        return
      }
    }
  } finally { reader.releaseLock() }
}

export async function sendTurn(id, body, signal, receive) {
  const response = await streamRequest(`${base}/${id}/turns`, { ...post(body), signal })
  await readEvents(response.body, receive)
}
