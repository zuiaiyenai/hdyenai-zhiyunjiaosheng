<script setup>
import { ref } from 'vue'
import { request, saveConnection } from '../services/api'

const props = defineProps({ open: Boolean })
const emit = defineEmits(['close', 'success', 'message'])
const username = ref('')
const password = ref('')
const loading = ref(false)

async function login() {
  loading.value = true
  try {
    const data = await request('/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: username.value, password: password.value })
    })
    const token = data.accessToken || data.token
    if (!token) throw new Error(data.msg || '登录响应中没有访问令牌')
    saveConnection(data)
    emit('success')
  } catch (error) {
    emit('message', error.message, true)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div v-if="props.open" class="modal" role="dialog" aria-modal="true" aria-labelledby="login-title">
    <div class="login-card">
      <div class="login-brand"><span class="brand-mark">声</span><div><span>AI 语音教学工作台</span><h2 id="login-title">登录智韵教声</h2></div></div>
      <p class="login-intro">登录后即可调用语音教学服务，系统会安全恢复当前会话。</p>
      <label class="login-field"><span>用户名</span><input v-model="username" autocomplete="username" placeholder="请输入用户名"></label>
      <label class="login-field"><span>密码</span><input v-model="password" type="password" autocomplete="current-password" placeholder="请输入密码" @keyup.enter="login"></label>
      <button class="primary login-submit" :disabled="loading" @click="login">{{ loading ? '登录中…' : '登录' }}</button>
      <div class="login-note"><span>安全会话</span><small>访问令牌过期后将自动刷新，无需重复登录</small></div>
      <button class="link-btn" :disabled="loading" @click="emit('close')">暂不登录，仅预览界面</button>
    </div>
  </div>
</template>
