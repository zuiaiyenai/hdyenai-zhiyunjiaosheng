<script setup>
defineProps({
  page: { type: String, required: true },
  username: { type: String, default: '访客' },
  role: { type: String, default: null },
  connected: Boolean
})
defineEmits(['navigate', 'login', 'logout'])

const nav = [
  ['home', '首页'],
  ['voices', '文本转语音'],
  ['clone', '声音克隆'],
  ['providers', '方言与复刻'],
  ['assist', '语音辅助'],
  ['teacher', '教师辅助工具'],
  ['courseware', '课件工作台'],
  ['speaking', '口语练习'],
  ['dialogue', '情景对话'],
  ['realtime', '实时识别'],
  ['tasks', '任务中心'],
  ['report', '学习报告']
]
</script>

<template>
  <header class="topbar">
    <div class="brand"><span class="brand-mark">声</span><span class="brand-copy"><b>智韵教声</b><small>AI 语音教学工作台</small></span></div>
    <nav aria-label="主导航">
      <button v-for="[id, label] in nav" :key="id" class="nav-btn" :class="{ active: page === id }" @click="$emit('navigate', id)">{{ label }}</button>
    </nav>
    <button class="user" :title="connected ? '点击退出登录' : '点击登录'" @click="$emit(connected ? 'logout' : 'login')">
      <span class="connection-state" :class="{ online: connected }"><i></i>{{ connected ? '服务已连接' : '预览模式' }}</span>
      <span class="avatar">师</span>
      <span class="user-copy"><b>{{ username }}</b><small>{{ role || '访客' }} · {{ connected ? '退出' : '登录' }}</small></span>
    </button>
  </header>
</template>
