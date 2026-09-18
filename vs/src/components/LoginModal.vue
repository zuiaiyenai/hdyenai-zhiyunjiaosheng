<script setup>
import { ref } from 'vue'
import { request, saveConnection } from '../services/api'

const props = defineProps({ open: Boolean })
const emit = defineEmits(['close', 'success', 'message'])
const username = ref('')
const password = ref('')
const loading = ref(false)
const mode = ref('login')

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

async function register() {
  loading.value = true
  try {
    const data = await request('/auth/register', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: username.value, password: password.value })
    })
    mode.value = 'login'
    emit('message', data.msg || '注册成功，请登录')
  } catch (error) {
    emit('message', error.message, true)
  } finally {
    loading.value = false
  }
}

function submit() {
  return mode.value === 'login' ? login() : register()
}
</script>

<template>
  <div v-if="props.open" class="modal" role="dialog" aria-modal="true" aria-labelledby="login-title">
    <div class="login-card">
      <div class="login-brand"><span class="brand-mark">声</span><div><span>AI 语音教学工作台</span><h2 id="login-title">{{ mode === 'login' ? '登录智韵教声' : '注册智韵教声' }}</h2></div></div>
      <div class="login-tabs"><button :class="{ active: mode === 'login' }" @click="mode = 'login'">登录</button><button :class="{ active: mode === 'register' }" @click="mode = 'register'">注册</button></div>
      <p class="login-intro">{{ mode === 'login' ? '登录后即可调用语音教学服务，系统会安全恢复当前会话。' : '创建个人账号后，即可保存音色、任务、笔记和课件项目。' }}</p>
      <label class="login-field"><span>用户名</span><input v-model="username" autocomplete="username" placeholder="请输入用户名"></label>
      <label class="login-field"><span>密码</span><input v-model="password" type="password" :autocomplete="mode === 'login' ? 'current-password' : 'new-password'" placeholder="请输入密码" @keyup.enter="submit"></label>
      <button class="primary login-submit" :disabled="loading" @click="submit">{{ loading ? '提交中…' : (mode === 'login' ? '登录' : '创建账号') }}</button>
      <div class="login-note"><span>安全会话</span><small>访问令牌过期后将自动刷新，无需重复登录</small></div>
      <button class="link-btn" :disabled="loading" @click="emit('close')">暂不登录，仅预览界面</button>
    </div>
  </div>
</template>
