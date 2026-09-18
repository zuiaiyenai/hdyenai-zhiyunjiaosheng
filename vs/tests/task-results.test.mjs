import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createServer } from 'vite'

let server
let results

before(async () => {
  server = await createServer({ root: process.cwd(), appType: 'custom', logLevel: 'silent', server: { middlewareMode: true } })
  results = await server.ssrLoadModule('/src/services/taskResults.js')
})

after(async () => server.close())

test('formats ASR result fields without raw JSON', () => {
  const text = results.formatAsrResult({ text: '你好', fluency: 88, pronunciation: 90.5, accuracy: 92 })
  assert.match(text, /识别文本：你好/)
  assert.match(text, /准确度：92/)
})

test('formats speaking advice and preserves backend scores', () => {
  const text = results.formatSpeakingEvaluation({
    fluency: 80, pronunciation: 81, accuracy: 82, correctness_rate: 83,
    user_speech: '示例', mistakes: '重音', feedback: '放慢语速'
  })
  assert.match(text, /正确率：83/)
  assert.match(text, /改进建议：放慢语速/)
})

test('rejects non-success terminal task with backend message', () => {
  assert.throws(() => results.requireSuccessfulTask({
    task: { status: 'FAILED', errorMessage: 'ASR 服务不可用' }
  }, '语音识别'), /ASR 服务不可用/)
})
