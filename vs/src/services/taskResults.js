export function requireSuccessfulTask(outcome, label = '任务') {
  if (outcome?.task?.status === 'SUCCESS') return outcome.result
  const message = outcome?.task?.errorMessage || `${label}${statusMessage(outcome?.task?.status)}`
  const error = new Error(message)
  error.errorCode = outcome?.task?.errorCode
  throw error
}

export function resultValue(result, expectedKind) {
  if (!result || (expectedKind && result.kind !== expectedKind)) {
    throw new Error('任务结果格式与预期不一致')
  }
  return result.value
}

export function formatAsrResult(value) {
  return [
    `识别文本：${value?.text || '未识别到文本'}`,
    `流利度：${score(value?.fluency)}`,
    `发音：${score(value?.pronunciation)}`,
    `准确度：${score(value?.accuracy)}`
  ].join('\n')
}

export function formatSpeakingEvaluation(value) {
  const lines = [
    `流利度：${score(value?.fluency)}`,
    `发音：${score(value?.pronunciation)}`,
    `准确度：${score(value?.accuracy)}`,
    `正确率：${score(value?.correctness_rate)}`
  ]
  if (value?.user_speech) lines.push(`识别内容：${value.user_speech}`)
  if (value?.mistakes) lines.push(`需要注意：${value.mistakes}`)
  if (value?.feedback) lines.push(`改进建议：${value.feedback}`)
  return lines.join('\n')
}

export function formatVoiceNote(value) {
  return [value?.title ? `标题：${value.title}` : '', value?.transcribedText || '', value?.message || '']
    .filter(Boolean).join('\n') || '语音笔记已完成'
}

function score(value) {
  return Number.isFinite(Number(value)) ? Number(value).toFixed(2).replace(/\.00$/, '') : '—'
}

function statusMessage(status) {
  return ({ FAILED: '执行失败', CANCELLED: '已取消', TIMEOUT: '已超时' })[status] || '未成功完成'
}
