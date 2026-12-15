<script setup>
import { computed, onUnmounted, ref } from 'vue'
import { request, saveConnection } from '../services/api'

const props = defineProps({ open: Boolean })
const emit = defineEmits(['close', 'success', 'message'])
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const phone = ref('')
const code = ref('')
const loading = ref(false)
const codeLoading = ref(false)
const cooldown = ref(0)
const mode = ref('phone')
let cooldownTimer

const title = computed(() => ({
  phone: '手机号登录智韵教声',
  login: '密码登录智韵教声',
  register: '注册智韵教声'
})[mode.value])

const intro = computed(() => ({
  phone: '输入手机号获取演示验证码；新手机号验证成功后会自动创建账号。',
  login: '使用已有用户名和密码登录，系统会安全恢复当前会话。',
  register: '创建个人账号后，即可保存音色、任务、笔记和课件项目。'
})[mode.value])

const submitLabel = computed(() => ({
  phone: '手机号登录 / 注册',
  login: '登录',
  register: '创建账号'
})[mode.value])

function switchMode(nextMode) {
  if (mode.value !== nextMode) {
    username.value = ''
    password.value = ''
    confirmPassword.value = ''
  }
  mode.value = nextMode
}

async function authenticateWithPassword(usernameValue, passwordValue) {
  const data = await request('/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: usernameValue, password: passwordValue })
  })
  const token = data.accessToken || data.token
  if (!token) throw new Error(data.msg || '登录响应中没有访问令牌')
  saveConnection(data)
}

async function login() {
  loading.value = true
  try {
    await authenticateWithPassword(username.value, password.value)
    emit('success', 'login')
  } catch (error) {
    emit('message', error.message, true)
  } finally {
    loading.value = false
  }
}

async function register() {
  if (password.value !== confirmPassword.value) {
    emit('message', '两次输入的密码不一致', true)
    return
  }
  loading.value = true
  try {
    await request('/auth/register', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: username.value, password: password.value })
    })
    await authenticateWithPassword(username.value, password.value)
    switchMode('login')
    emit('success', 'register')
  } catch (error) {
    emit('message', error.message, true)
  } finally {
    loading.value = false
  }
}

function startCooldown(seconds = 60) {
  cooldown.value = seconds
  clearInterval(cooldownTimer)
  cooldownTimer = setInterval(() => {
    cooldown.value -= 1
    if (cooldown.value <= 0) clearInterval(cooldownTimer)
  }, 1000)
}

async function sendPhoneCode() {
  codeLoading.value = true
  try {
    const data = await request('/auth/phone/code', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ phone: phone.value })
    })
    if (data.mockCode) code.value = data.mockCode
    startCooldown(60)
    emit('message', data.mockCode
      ? '演示验证码：' + data.mockCode + '（已自动填入）'
      : (data.msg || '验证码已发送'))
  } catch (error) {
    emit('message', error.message, true)
  } finally {
    codeLoading.value = false
  }
}

async function phoneLogin() {
  loading.value = true
  try {
    const data = await request('/auth/phone/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ phone: phone.value, code: code.value })
    })
    const token = data.accessToken || data.token
    if (!token) throw new Error(data.msg || '登录响应中没有访问令牌')
    saveConnection(data)
    emit('success', 'phone')
  } catch (error) {
    emit('message', error.message, true)
  } finally {
    loading.value = false
  }
}

function submit() {
  if (mode.value === 'phone') return phoneLogin()
  return mode.value === 'login' ? login() : register()
}

onUnmounted(() => clearInterval(cooldownTimer))
</script>

<template>
  <div v-if="props.open" class="modal" role="dialog" aria-modal="true" aria-labelledby="login-title">
    <div class="login-card">
      <div class="login-brand"><span class="brand-mark">声</span><div><span>AI 语音教学工作台</span><h2 id="login-title">{{ title }}</h2></div></div>
      <div class="login-tabs">
        <button :class="{ active: mode === 'phone' }" @click="switchMode('phone')">手机号</button>
        <button :class="{ active: mode === 'login' }" @click="switchMode('login')">密码登录</button>
        <button :class="{ active: mode === 'register' }" @click="switchMode('register')">注册</button>
      </div>
      <p class="login-intro">{{ intro }}</p>
      <template v-if="mode === 'phone'">
        <label class="login-field"><span>手机号</span><input v-model.trim="phone" autocomplete="tel" inputmode="numeric" maxlength="11" placeholder="请输入手机号"></label>
        <div class="phone-code-row">
          <label class="login-field"><span>验证码</span><input v-model.trim="code" autocomplete="one-time-code" inputmode="numeric" maxlength="6" placeholder="6位验证码" @keyup.enter="submit"></label>
          <button class="secondary" :disabled="codeLoading || cooldown > 0" @click="sendPhoneCode">
            {{ cooldown > 0 ? cooldown + 's' : (codeLoading ? '获取中…' : '获取验证码') }}
          </button>
        </div>
        <small class="mock-code-hint">演示模式不发送真实短信，验证码将显示并自动填入。</small>
      </template>
      <template v-else>
        <label class="login-field"><span>用户名</span><input v-model="username" autocomplete="username" placeholder="请输入用户名"></label>
        <label class="login-field"><span>密码</span><input v-model="password" type="password" :autocomplete="mode === 'login' ? 'current-password' : 'new-password'" placeholder="请输入密码" @keyup.enter="submit"></label>
        <label v-if="mode === 'register'" class="login-field"><span>确认密码</span><input v-model="confirmPassword" type="password" autocomplete="new-password" placeholder="请再次输入密码" @keyup.enter="submit"></label>
      </template>
      <button class="primary login-submit" :disabled="loading" @click="submit">{{ loading ? '提交中…' : submitLabel }}</button>
      <button class="link-btn" :disabled="loading" @click="emit('close')">暂不登录，仅预览界面</button>
    </div>
  </div>
</template>
