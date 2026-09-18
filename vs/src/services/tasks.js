import { request } from './api'

export const TASK_STATUSES = Object.freeze([
  'PENDING', 'RUNNING', 'SUCCESS', 'FAILED', 'CANCELLED', 'TIMEOUT'
])
export const TERMINAL_TASK_STATUSES = new Set(['SUCCESS', 'FAILED', 'CANCELLED', 'TIMEOUT'])
export const ACTIVE_TASK_STATUSES = new Set(['PENDING', 'RUNNING'])

const TASKS_PATH = '/api/tasks'

export class TaskPollingTimeoutError extends Error {
  constructor(message = '任务轮询超时，请稍后到任务中心查看') {
    super(message)
    this.name = 'TaskPollingTimeoutError'
    this.code = 'TASK_POLL_TIMEOUT'
  }
}

export function normalizeTask(value) {
  if (!value || typeof value !== 'object' || !value.id) throw new Error('任务响应格式无效')
  const status = String(value.status || '').toUpperCase()
  if (!TASK_STATUSES.includes(status)) throw new Error(`未知任务状态：${status || 'EMPTY'}`)
  return {
    ...value,
    status,
    progress: Number.isFinite(Number(value.progress)) ? Number(value.progress) : 0,
    attempts: Number.isFinite(Number(value.attempts)) ? Number(value.attempts) : 0,
    maxAttempts: Number.isFinite(Number(value.maxAttempts)) ? Number(value.maxAttempts) : 1
  }
}

export async function submitTask(path, options = {}) {
  const submission = await request(path, options)
  if (!submission?.taskId) throw new Error('后端未返回 taskId')
  return { taskId: String(submission.taskId), duplicate: Boolean(submission.duplicate) }
}

export async function listTasks({ page = 0, size = 20 } = {}) {
  const data = await request(`${TASKS_PATH}?page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
  return {
    content: Array.isArray(data?.content) ? data.content.map(normalizeTask) : [],
    page: Number(data?.page) || 0,
    size: Number(data?.size) || size,
    hasNext: Boolean(data?.hasNext)
  }
}

export async function getTask(taskId) {
  return normalizeTask(await request(`${TASKS_PATH}/${encodeURIComponent(taskId)}`))
}

export async function cancelTask(taskId) {
  return normalizeTask(await request(`${TASKS_PATH}/${encodeURIComponent(taskId)}/cancel`, { method: 'POST' }))
}

export function classifyTaskResult(value) {
  if (typeof Blob !== 'undefined' && value instanceof Blob) {
    const contentType = value.type || 'application/octet-stream'
    if (contentType.startsWith('audio/')) return { kind: 'audio', value, contentType }
    if (contentType.startsWith('video/')) return { kind: 'video', value, contentType }
    return { kind: 'blob', value, contentType }
  }
  if (typeof value === 'string') return { kind: 'text', value, contentType: 'text/plain' }
  return { kind: 'json', value, contentType: 'application/json' }
}

export async function getTaskResult(taskId) {
  return classifyTaskResult(await request(`${TASKS_PATH}/${encodeURIComponent(taskId)}/result`))
}

function abortError() {
  const error = new Error('任务轮询已停止')
  error.name = 'AbortError'
  return error
}

function delay(milliseconds, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(abortError())
    const timer = setTimeout(resolve, milliseconds)
    signal?.addEventListener('abort', () => {
      clearTimeout(timer)
      reject(abortError())
    }, { once: true })
  })
}

export async function pollTask(taskId, {
  intervalMs = 1500,
  timeoutMs = 15 * 60 * 1000,
  maxConsecutiveErrors = 3,
  signal,
  onUpdate,
  loadTask = getTask,
  wait = delay
} = {}) {
  const startedAt = Date.now()
  let consecutiveErrors = 0
  while (true) {
    if (signal?.aborted) throw abortError()
    if (Date.now() - startedAt >= timeoutMs) throw new TaskPollingTimeoutError()
    try {
      const task = normalizeTask(await loadTask(taskId))
      consecutiveErrors = 0
      onUpdate?.(task)
      if (TERMINAL_TASK_STATUSES.has(task.status)) return task
    } catch (error) {
      if (error?.name === 'AbortError') throw error
      consecutiveErrors += 1
      if (consecutiveErrors > maxConsecutiveErrors) throw error
    }
    await wait(intervalMs, signal)
  }
}
