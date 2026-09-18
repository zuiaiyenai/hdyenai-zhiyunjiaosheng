import { onBeforeUnmount, ref } from 'vue'
import { cancelTask, getTaskResult, pollTask, submitTask } from '../services/tasks'

export function useAsyncTask(defaults = {}) {
  const task = ref(null)
  const result = ref(null)
  const error = ref(null)
  const polling = ref(false)
  let controller = null

  function stop() {
    controller?.abort()
    controller = null
    polling.value = false
  }

  async function follow(taskId, options = {}) {
    stop()
    error.value = null
    result.value = null
    polling.value = true
    controller = new AbortController()
    const activeController = controller
    try {
      const completed = await pollTask(taskId, {
        ...defaults,
        ...options,
        signal: activeController.signal,
        onUpdate: value => {
          task.value = value
          options.onUpdate?.(value)
        }
      })
      task.value = completed
      if (completed.status === 'SUCCESS' && options.fetchResult !== false) {
        result.value = await getTaskResult(completed.id)
      }
      return { task: completed, result: result.value }
    } catch (cause) {
      if (cause?.name === 'AbortError') return { task: task.value, result: null, cancelled: true }
      error.value = cause
      throw cause
    } finally {
      if (controller === activeController) {
        controller = null
        polling.value = false
      }
    }
  }

  async function submit(path, requestOptions, followOptions = {}) {
    const submission = await submitTask(path, requestOptions)
    task.value = { id: submission.taskId, status: 'PENDING', progress: 0, duplicate: submission.duplicate }
    return follow(submission.taskId, followOptions)
  }

  async function cancel() {
    if (!task.value?.id) return null
    const cancelled = await cancelTask(task.value.id)
    stop()
    task.value = cancelled
    return cancelled
  }

  onBeforeUnmount(stop)
  return { task, result, error, polling, submit, follow, cancel, stop }
}
