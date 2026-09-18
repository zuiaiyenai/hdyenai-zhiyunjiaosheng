<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ACTIVE_TASK_STATUSES, cancelTask, getTaskResult, listTasks } from '../../services/tasks'

const props = defineProps({ connected: Boolean })
const emit = defineEmits(['notify'])
const tasks = ref([])
const page = ref(0)
const hasNext = ref(false)
const loading = ref(false)
const statusFilter = ref('ALL')
const typeFilter = ref('ALL')
const selected = ref(null)
const result = ref(null)
const resultUrl = ref('')
let refreshTimer = null

const statusLabels = {
  PENDING: '等待中', RUNNING: '执行中', SUCCESS: '已成功',
  FAILED: '失败', CANCELLED: '已取消', TIMEOUT: '已超时'
}
const typeLabels = {
  ASR_TRANSCRIBE: '语音识别', VOICE_NOTE: '语音笔记', VIDEO_SUBTITLES: '字幕提取',
  VIDEO_VOICE_SWAP: '视频换声', SOUND_CLONE: '声音克隆',
  SPEAKING_EVALUATION: '口语评测', PPT_SUMMARY: '课件摘要',
  COURSEWARE_CREATE: '创建课件', COURSEWARE_OPTIMIZE: '优化讲稿',
  COURSEWARE_AUDIO: '课件音频', COURSEWARE_VIDEO: '课件视频'
}

const types = computed(() => [...new Set(tasks.value.map(item => item.type))])
const visibleTasks = computed(() => tasks.value.filter(item =>
  (statusFilter.value === 'ALL' || item.status === statusFilter.value) &&
  (typeFilter.value === 'ALL' || item.type === typeFilter.value)))
const hasActive = computed(() => tasks.value.some(item => ACTIVE_TASK_STATUSES.has(item.status)))

function clearResultUrl() {
  if (resultUrl.value) URL.revokeObjectURL(resultUrl.value)
  resultUrl.value = ''
}

function scheduleRefresh() {
  clearTimeout(refreshTimer)
  if (!hasActive.value || !props.connected) return
  refreshTimer = setTimeout(() => refresh(false), 3000)
}

async function refresh(showError = true) {
  if (!props.connected || loading.value) return
  loading.value = true
  try {
    const data = await listTasks({ page: page.value, size: 20 })
    tasks.value = data.content
    page.value = data.page
    hasNext.value = data.hasNext
    if (selected.value) selected.value = tasks.value.find(item => item.id === selected.value.id) || selected.value
  } catch (error) {
    if (showError) emit('notify', error.message, true)
  } finally {
    loading.value = false
    scheduleRefresh()
  }
}

async function changePage(next) {
  page.value = next
  await refresh()
}

async function openTask(task) {
  selected.value = task
  result.value = null
  clearResultUrl()
  if (task.status !== 'SUCCESS') return
  if (task.type.startsWith('COURSEWARE_')) {
    result.value = { kind: 'text', value: `课件项目 ${task.resultData || ''} 已更新，请到课件工作台查看。` }
    return
  }
  try {
    result.value = await getTaskResult(task.id)
    if (['audio', 'video', 'blob'].includes(result.value.kind)) resultUrl.value = URL.createObjectURL(result.value.value)
  } catch (error) {
    emit('notify', error.message, true)
  }
}

async function cancel(task) {
  try {
    const updated = await cancelTask(task.id)
    tasks.value = tasks.value.map(item => item.id === updated.id ? updated : item)
    if (selected.value?.id === updated.id) selected.value = updated
    emit('notify', '任务已取消')
    scheduleRefresh()
  } catch (error) {
    emit('notify', error.message, true)
  }
}

function formatTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
}

function closeDetail() {
  selected.value = null
  result.value = null
  clearResultUrl()
}

watch(() => props.connected, connected => {
  if (connected) refresh(false)
  else {
    clearTimeout(refreshTimer)
    tasks.value = []
  }
}, { immediate: true })

onBeforeUnmount(() => {
  clearTimeout(refreshTimer)
  clearResultUrl()
})

defineExpose({ refresh })
</script>

<template>
  <section class="page task-center">
    <div class="page-heading compact-heading">
      <div><span class="eyebrow">Task Center</span><h1>任务中心</h1><p>集中查看异步语音与课件任务的状态、错误和最终成果。</p></div>
      <button class="primary small-action" :disabled="loading" @click="refresh()">{{ loading ? '刷新中…' : '刷新任务' }}</button>
    </div>
    <article class="panel task-panel">
      <div class="task-toolbar">
        <label>状态<select v-model="statusFilter"><option value="ALL">全部状态</option><option v-for="(label, key) in statusLabels" :key="key" :value="key">{{ label }}</option></select></label>
        <label>类型<select v-model="typeFilter"><option value="ALL">全部类型</option><option v-for="type in types" :key="type" :value="type">{{ typeLabels[type] || type }}</option></select></label>
        <span class="task-filter-note">筛选范围：当前页</span>
      </div>
      <div v-if="!connected" class="empty-state"><b>登录后查看我的任务</b><small>任务记录按当前用户隔离。</small></div>
      <div v-else-if="!loading && !visibleTasks.length" class="empty-state"><b>当前页暂无任务</b><small>提交语音识别、评测或课件任务后会显示在这里。</small></div>
      <div v-else class="task-list">
        <button v-for="task in visibleTasks" :key="task.id" class="task-row" @click="openTask(task)">
          <span class="task-kind">{{ typeLabels[task.type] || task.type }}</span>
          <span class="status-pill" :class="`status-${task.status.toLowerCase()}`">{{ statusLabels[task.status] || task.status }}</span>
          <span class="task-progress"><i :style="{ width: `${Math.max(0, Math.min(100, task.progress))}%` }"></i></span>
          <span>{{ task.progress }}%</span><small>{{ formatTime(task.createdAt) }}</small><span class="row-arrow">›</span>
        </button>
      </div>
      <div class="pager"><button :disabled="page <= 0 || loading" @click="changePage(page - 1)">上一页</button><span>第 {{ page + 1 }} 页</span><button :disabled="!hasNext || loading" @click="changePage(page + 1)">下一页</button></div>
    </article>

    <div v-if="selected" class="modal-backdrop" @click.self="closeDetail">
      <article class="modal task-detail">
        <button class="modal-close" aria-label="关闭" @click="closeDetail">×</button>
        <span class="eyebrow">任务详情</span><h2>{{ typeLabels[selected.type] || selected.type }}</h2>
        <div class="task-meta-grid">
          <div><small>状态</small><b>{{ statusLabels[selected.status] || selected.status }}</b></div>
          <div><small>进度</small><b>{{ selected.progress }}%</b></div>
          <div><small>尝试次数</small><b>{{ selected.attempts }} / {{ selected.maxAttempts }}</b></div>
          <div><small>创建时间</small><b>{{ formatTime(selected.createdAt) }}</b></div>
          <div><small>开始时间</small><b>{{ formatTime(selected.startedAt) }}</b></div>
          <div><small>完成时间</small><b>{{ formatTime(selected.finishedAt) }}</b></div>
        </div>
        <div v-if="selected.errorMessage" class="task-error"><b>{{ selected.errorCode || 'TASK_FAILED' }}</b><span>{{ selected.errorMessage }}</span></div>
        <button v-if="ACTIVE_TASK_STATUSES.has(selected.status)" class="danger" @click="cancel(selected)">取消任务</button>
        <div v-if="result" class="task-result">
          <h3>任务结果</h3>
          <pre v-if="result.kind === 'json'">{{ JSON.stringify(result.value, null, 2) }}</pre>
          <pre v-else-if="result.kind === 'text'">{{ result.value }}</pre>
          <audio v-else-if="result.kind === 'audio'" :src="resultUrl" controls></audio>
          <video v-else-if="result.kind === 'video'" :src="resultUrl" controls></video>
          <a v-if="resultUrl" class="primary download-link" :href="resultUrl" :download="`${selected.type.toLowerCase()}-result`">下载结果</a>
        </div>
      </article>
    </div>
  </section>
</template>
