<script setup>
import { computed } from 'vue'
import { ACTIVE_TASK_STATUSES } from '../../services/tasks'

const props = defineProps({
  task: { type: Object, default: null },
  polling: Boolean,
  error: { type: Object, default: null }
})
defineEmits(['cancel'])

const labels = {
  PENDING: '正在排队', RUNNING: '正在处理', SUCCESS: '处理完成',
  FAILED: '处理失败', CANCELLED: '已取消', TIMEOUT: '已超时'
}
const active = computed(() => props.task && ACTIVE_TASK_STATUSES.has(props.task.status))
</script>

<template>
  <div v-if="task || error" class="inline-task" :class="task ? `inline-${task.status.toLowerCase()}` : 'inline-failed'">
    <div>
      <span class="status-pill" :class="task ? `status-${task.status.toLowerCase()}` : 'status-failed'">{{ task ? labels[task.status] || task.status : '请求失败' }}</span>
      <small v-if="task">{{ task.progress || 0 }}% · 尝试 {{ task.attempts || 0 }}/{{ task.maxAttempts || 1 }}</small>
      <small v-if="error">{{ error.message }}</small>
    </div>
    <span v-if="task" class="inline-progress"><i :style="{ width: `${Math.max(0, Math.min(100, task.progress || 0))}%` }"></i></span>
    <button v-if="active && polling" class="cancel-link" @click="$emit('cancel')">取消任务</button>
  </div>
</template>
