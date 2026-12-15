<script setup>
import { computed } from 'vue'
import { navigationForRole } from '../navigation'

const props = defineProps({
  page: { type: String, required: true },
  username: { type: String, default: '访客' },
  role: { type: String, default: null },
  connected: Boolean
})
const emit = defineEmits(['navigate', 'login'])

const nav = computed(() => navigationForRole(props.role))
const avatarText = computed(() => props.connected ? (props.username.trim().charAt(0) || '用') : '师')

function openAccount() {
  if (props.connected) emit('navigate', 'profile')
  else emit('login')
}
</script>

<template>
  <header class="topbar">
    <div class="brand"><span class="brand-mark">声</span><span class="brand-copy"><b>智韵教声</b><small>AI 语音教学工作台</small></span></div>
    <nav aria-label="主导航">
      <button v-for="[id, label] in nav" :key="id" class="nav-btn" :class="{ active: page === id }" @click="$emit('navigate', id)">{{ label }}</button>
    </nav>
    <button class="user" :title="connected ? '打开个人中心' : '点击登录'" @click="openAccount">
      <span class="connection-state" :class="{ online: connected }"><i></i>{{ connected ? '服务已连接' : '预览模式' }}</span>
      <span class="avatar">{{ avatarText }}</span>
      <span class="user-copy"><b>{{ username }}</b><small>{{ role || '访客' }} · {{ connected ? '个人中心' : '登录' }}</small></span>
    </button>
  </header>
</template>
