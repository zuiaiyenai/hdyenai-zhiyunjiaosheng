<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AppHeader from './components/AppHeader.vue'
import LoginModal from './components/LoginModal.vue'
import CoursewareWorkspace from './components/courseware/CoursewareWorkspace.vue'
import DialogueWorkspace from './components/dialogue/DialogueWorkspace.vue'
import SpeechProviders from './components/providers/SpeechProviders.vue'
import RealtimeAsr from './components/asr/RealtimeAsr.vue'
import AsyncTaskStatus from './components/tasks/AsyncTaskStatus.vue'
import TaskCenter from './components/tasks/TaskCenter.vue'
import { useAsyncTask } from './composables/useAsyncTask'
import { connection, logout as logoutSession, multipart, request, restoreSession, streamRequest } from './services/api'
import { formatAsrResult, formatSpeakingEvaluation, formatVoiceNote, requireSuccessfulTask, resultValue } from './services/taskResults'
import { canAccessPage } from './navigation'
import './tasks.css'
import './courseware.css'
import './providers.css'
import './interactive.css'

const page = ref(window.location.hash === '#coach' ? 'dialogue' : 'home')
const loginOpen = ref(true)
const toast = ref({ text: '', error: false, show: false })
const working = ref('')
const text = ref('')
const voice = ref('样本')
const readingStyle = ref('natural')
const speed = ref(1.05)
const audioUrl = ref('')
const streamStatus = ref('')
let liveAudioContext = null
const voiceLibrary = ref([])
const voiceSearch = ref('')
const voiceBusy = ref('')
const voiceUploadKey = ref(0)
const voiceUpload = ref({ name: '', scene: '', publicVisible: false, file: null })
const editingVoice = ref(null)
const voicePreviewUrl = ref('')
const voicePreviewName = ref('')
const voicePreviewPlayer = ref(null)
const clone = ref({ file: null, promptText: '', promptLang: 'zh', text: '', lang: 'zh', audio: '' })
const summaryText = ref('')
const summaryResult = ref('摘要结果将显示在这里')
const readFile = ref(null)
const readResult = ref('等待上传文件')
const asrFile = ref(null)
const asrResult = ref('识别文本及评分会显示在这里')
const noteTitle = ref('')
const noteFile = ref(null)
const noteResult = ref('可上传录音生成文字笔记')
const notes = ref([])
const pptFile = ref(null)
const pptResult = ref('对话与总结内容')
const videoFile = ref(null)
const videoUrl = ref('')
const subtitleResult = ref('字幕与识别文本将在这里显示')
const speakingText = ref('')
const speakingFile = ref(null)
const speakingResult = ref('评测后展示流利度、发音和准确度')
const scores = ref([76, 79, 82, 78, 85, 88, 86])
const taskCenter = ref(null)
const coursewareWorkspace = ref(null)
const speechProviders = ref(null)
const cloneTask = useAsyncTask()
const asrTask = useAsyncTask()
const noteTask = useAsyncTask()
const pptTask = useAsyncTask()
const videoTask = useAsyncTask()
const subtitleTask = useAsyncTask()
const speakingTask = useAsyncTask()
const connected = computed(() => Boolean(connection.token))
const workingLabel = computed(() => ({
  tts: '正在生成并播放语音',
  clone: '正在生成克隆语音',
  summary: '正在生成智能摘要',
  read: '正在解析文件',
  asr: '正在识别录音',
  notes: '正在加载语音笔记',
  note: '正在保存语音笔记',
  ppt: '正在生成课件总结',
  'ppt-read': '正在提取课件文本',
  video: '正在处理视频',
  dialogue: '正在创建练习对话',
  evaluate: '正在生成口语评测'
}[working.value] || '正在处理任务'))
const readingStyles = [
  { id: 'natural', name: '自然', speed: 1.05 },
  { id: 'gentle', name: '温柔', speed: 0.9 },
  { id: 'lively', name: '活泼', speed: 1.15 }
]

function notify(message, error = false) {
  toast.value = { text: message, error, show: true }
  setTimeout(() => { toast.value.show = false }, 3200)
}
async function run(name, action) {
  working.value = name
  try { await action() } catch (error) {
    if (error.status === 401) loginOpen.value = true
    notify(error.message, true)
  } finally { working.value = '' }
}
function blobUrl(blob) { return URL.createObjectURL(blob) }
function fileFrom(event) { return event.target.files?.[0] || null }
async function cancelAsync(flow) {
  await flow.cancel()
  taskCenter.value?.refresh(false)
}
function selectPage(next) {
  if (!canAccessPage(next, connection.role)) {
    page.value = 'home'
    notify('任务中心仅对管理员开放', true)
    return
  }
  page.value = next
  if (next === 'dialogue' || window.location.hash === '#coach') window.history.replaceState(null, '', window.location.pathname + window.location.search + (next === 'dialogue' ? '#coach' : ''))
  if (next === 'report') loadReport()
  if (next === 'voices' && connected.value) loadVoices()
  if (next === 'tasks' && connected.value) taskCenter.value?.refresh()
  if (next === 'courseware' && connected.value) coursewareWorkspace.value?.refresh()
  if (next === 'providers' && connected.value) speechProviders.value?.refresh()
  if (next === 'speaking' && connected.value) loadSpeakingExample()
}
async function logout() {
  await logoutSession()
  voiceLibrary.value = []
  stopVoicePreview()
  loginOpen.value = true
  notify('已退出登录')
}
async function onLoginSuccess(source) {
  loginOpen.value = false
  page.value = 'profile'
  notify(source === 'register' ? '注册并登录成功' : '登录成功')
  await loadVoices()
}
function selectReadingStyle(style) {
  readingStyle.value = style.id
  speed.value = style.speed
  streamStatus.value = `已选择${style.name}风格，语速 ${style.speed}×`
}
function appendBytes(first, second) {
  const result = new Uint8Array(first.length + second.length)
  result.set(first)
  result.set(second, first.length)
  return result
}
function consumePcmChunk(context, state, chunk) {
  let bytes = chunk
  if (!state.headerParsed) {
    state.header = appendBytes(state.header, bytes)
    if (state.header.length < 44) return
    const view = new DataView(state.header.buffer, state.header.byteOffset, state.header.byteLength)
    state.sampleRate = view.getUint32(24, true) || 32000
    bytes = state.header.slice(44)
    state.headerParsed = true
  }
  bytes = appendBytes(state.remainder, bytes)
  const usableLength = bytes.length - (bytes.length % 2)
  if (!usableLength) {
    state.remainder = bytes
    return
  }
  const samples = new Float32Array(usableLength / 2)
  const view = new DataView(bytes.buffer, bytes.byteOffset, usableLength)
  for (let index = 0; index < samples.length; index += 1) {
    samples[index] = view.getInt16(index * 2, true) / 32768
  }
  state.remainder = bytes.slice(usableLength)
  const buffer = context.createBuffer(1, samples.length, state.sampleRate)
  buffer.copyToChannel(samples, 0)
  const source = context.createBufferSource()
  source.buffer = buffer
  source.connect(context.destination)
  const startAt = Math.max(context.currentTime + 0.08, state.nextStartTime)
  source.start(startAt)
  state.nextStartTime = startAt + buffer.duration
}
function completeStreamingWav(chunks) {
  const length = chunks.reduce((sum, chunk) => sum + chunk.length, 0)
  const bytes = new Uint8Array(length)
  let offset = 0
  chunks.forEach(chunk => {
    bytes.set(chunk, offset)
    offset += chunk.length
  })
  if (length >= 44 && String.fromCharCode(...bytes.slice(0, 4)) === 'RIFF') {
    const view = new DataView(bytes.buffer)
    view.setUint32(4, length - 8, true)
    view.setUint32(40, length - 44, true)
  }
  return new Blob([bytes], { type: 'audio/wav' })
}
async function synthesize() {
  if (!text.value.trim()) throw new Error('请输入需要合成的文本')
  if (liveAudioContext) await liveAudioContext.close()
  liveAudioContext = new (window.AudioContext || window.webkitAudioContext)()
  await liveAudioContext.resume()
  streamStatus.value = '正在连接语音模型…'
  const response = await streamRequest('/voice/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ text: text.value, voice: voice.value, speed: +speed.value })
  })
  if (!response.body) {
    const blob = await response.blob()
    if (audioUrl.value) URL.revokeObjectURL(audioUrl.value)
    audioUrl.value = blobUrl(blob)
    streamStatus.value = '生成完成'
    notify('语音生成完成')
    return
  }
  const reader = response.body.getReader()
  const chunks = []
  const playback = {
    header: new Uint8Array(),
    headerParsed: false,
    remainder: new Uint8Array(),
    sampleRate: 32000,
    nextStartTime: liveAudioContext.currentTime + 0.1
  }
  let received = 0
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    chunks.push(value)
    received += value.length
    consumePcmChunk(liveAudioContext, playback, value)
    streamStatus.value = `正在生成并播放 · ${(received / 1024).toFixed(0)} KB`
  }
  const blob = completeStreamingWav(chunks)
  if (audioUrl.value) URL.revokeObjectURL(audioUrl.value)
  audioUrl.value = blobUrl(blob)
  streamStatus.value = '生成完成，可重新播放或下载'
  notify('语音生成完成')
}
function voiceRows(data) {
  if (Array.isArray(data)) return data
  return data?.content || data?.items || data?.data || []
}
function canManageVoice(item) {
  if (connection.role === 'ADMIN') return true
  if (item.ownerUserId != null && connection.userId != null) {
    return String(item.ownerUserId) === String(connection.userId)
  }
  return item.ownerUserId == null && item.ownerUsername === connection.username
}
function voiceInitial(item) {
  return (item.voiceName || '音').trim().slice(0, 1)
}
function formatFileSize(bytes) {
  const size = Number(bytes)
  if (!Number.isFinite(size) || size <= 0) return '大小未知'
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(0)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}
async function loadVoices() {
  if (!connected.value) {
    voiceLibrary.value = []
    return
  }
  voiceBusy.value = 'list'
  try {
    const query = voiceSearch.value.trim()
    const data = await request(query
      ? `/voice_library/search?name=${encodeURIComponent(query)}`
      : '/voice_library/list')
    voiceLibrary.value = voiceRows(data)
  } catch (error) {
    if (error.status === 401) loginOpen.value = true
    notify(error.message, true)
  } finally {
    voiceBusy.value = ''
  }
}
function stopVoicePreview() {
  voicePreviewPlayer.value?.pause()
  if (voicePreviewUrl.value) URL.revokeObjectURL(voicePreviewUrl.value)
  voicePreviewUrl.value = ''
  voicePreviewName.value = ''
}
async function previewVoice(item) {
  voiceBusy.value = `preview:${item.voiceId}`
  try {
    const blob = await request(`/voice_library/${item.voiceId}/audio`)
    stopVoicePreview()
    voicePreviewUrl.value = blobUrl(blob)
    voicePreviewName.value = item.voiceName
    await nextTick()
    await voicePreviewPlayer.value?.play().catch(() => {
      notify('音频已加载，请点击播放器播放')
    })
  } finally {
    voiceBusy.value = ''
  }
}
async function uploadVoice() {
  const form = voiceUpload.value
  if (!form.name.trim() || !form.file) throw new Error('请填写音色名称并选择音频文件')
  voiceBusy.value = 'upload'
  try {
    await request('/voice_library/upload', {
      method: 'POST',
      body: multipart([
        ['name', form.name.trim()],
        ['scene', form.scene.trim()],
        ['public', String(form.publicVisible)],
        ['file', form.file]
      ])
    })
    voiceUpload.value = { name: '', scene: '', publicVisible: false, file: null }
    voiceUploadKey.value += 1
    notify('音色上传成功')
    await loadVoices()
  } finally {
    voiceBusy.value = ''
  }
}
function editVoice(item) {
  editingVoice.value = {
    voiceId: item.voiceId,
    voiceName: item.voiceName || '',
    applicationScene: item.applicationScene || '',
    publicVisible: Boolean(item.publicVisible)
  }
}
async function saveVoiceEdit() {
  if (!editingVoice.value?.voiceName.trim()) throw new Error('音色名称不能为空')
  voiceBusy.value = `edit:${editingVoice.value.voiceId}`
  try {
    await request('/voice_library/update', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(editingVoice.value)
    })
    editingVoice.value = null
    notify('音色信息已更新')
    await loadVoices()
  } finally {
    voiceBusy.value = ''
  }
}
async function deleteVoice(item) {
  if (!window.confirm(`确定删除音色“${item.voiceName}”吗？删除后无法恢复。`)) return
  voiceBusy.value = `delete:${item.voiceId}`
  try {
    await request(`/voice_library/delete/${item.voiceId}`, { method: 'DELETE' })
    if (editingVoice.value?.voiceId === item.voiceId) editingVoice.value = null
    notify('音色已删除')
    await loadVoices()
  } finally {
    voiceBusy.value = ''
  }
}
async function cloneVoice() {
  if (!clone.value.file || !clone.value.promptText || !clone.value.text) throw new Error('请完整填写参考音频、参考文本和合成文本')
  const outcome = await cloneTask.submit('/sound_clone/upload', { method: 'POST', body: multipart([
    ['prompt_text', clone.value.promptText], ['prompt_lang', clone.value.promptLang],
    ['text', clone.value.text], ['text_lang', clone.value.lang], ['audioFile', clone.value.file]
  ]) })
  const blob = resultValue(requireSuccessfulTask(outcome, '声音克隆'), 'audio')
  if (clone.value.audio) URL.revokeObjectURL(clone.value.audio)
  clone.value.audio = blobUrl(blob)
  taskCenter.value?.refresh(false)
  notify('克隆语音生成完成')
}
async function summarize() {
  const data = await request('/accessibility/generate-summary', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ text: summaryText.value })
  })
  summaryResult.value = data.summary || data.content || JSON.stringify(data, null, 2)
}
async function parseFile() {
  if (!readFile.value) throw new Error('请选择文件')
  const data = await request('/accessibility/read-file', { method: 'POST', body: multipart([['file', readFile.value]]) })
  readResult.value = data.text || data.content || JSON.stringify(data, null, 2)
}
async function transcribe() {
  if (!asrFile.value) throw new Error('请选择音频文件')
  const outcome = await asrTask.submit('/asr/transcribe', { method: 'POST', body: multipart([['file', asrFile.value], ['language', 'zh']]) })
  asrResult.value = formatAsrResult(resultValue(requireSuccessfulTask(outcome, '语音识别'), 'json'))
  taskCenter.value?.refresh(false)
}
async function saveVoiceNote() {
  if (!noteFile.value) throw new Error('请选择语音笔记录音')
  const outcome = await noteTask.submit('/accessibility/voice-note', {
    method: 'POST',
    body: multipart([['audio', noteFile.value], ['title', noteTitle.value || '未命名笔记']])
  })
  noteResult.value = formatVoiceNote(resultValue(requireSuccessfulTask(outcome, '语音笔记'), 'json'))
  notify('语音笔记已保存')
  await loadNotes()
  taskCenter.value?.refresh(false)
}
async function loadNotes() {
  const data = await request('/accessibility/voice-notes')
  notes.value = Array.isArray(data) ? data : (data.notes || data.data || [])
}
async function handlePpt(read = false) {
  if (!pptFile.value) throw new Error('请选择 PPT 文件')
  if (read) {
    const data = await request('/accessibility/read-ppt', { method: 'POST', body: multipart([['file', pptFile.value]]) })
    pptResult.value = data.text || JSON.stringify(data, null, 2)
    return
  }
  const outcome = await pptTask.submit('/courseware/summary', { method: 'POST', body: multipart([['file', pptFile.value]]) })
  pptResult.value = resultValue(requireSuccessfulTask(outcome, '课件摘要'), 'text')
  taskCenter.value?.refresh(false)
}
async function processVideo() {
  if (!videoFile.value) throw new Error('请选择视频')
  const outcome = await videoTask.submit('/video_voice_swap/process', { method: 'POST', body: multipart([['video', videoFile.value], ['voiceType', voice.value]]) })
  const blob = resultValue(requireSuccessfulTask(outcome, '视频换声'), 'video')
  if (videoUrl.value) URL.revokeObjectURL(videoUrl.value)
  videoUrl.value = blobUrl(blob)
  taskCenter.value?.refresh(false)
  notify('视频处理完成')
}
async function extractVideoSubtitles() {
  if (!videoFile.value) throw new Error('请选择视频')
  const outcome = await subtitleTask.submit('/video_voice_swap/subtitles', { method: 'POST', body: multipart([['video', videoFile.value]]) })
  const data = resultValue(requireSuccessfulTask(outcome, '视频字幕提取'), 'json')
  subtitleResult.value = `识别文本：${data.transcript || ''}\n\n字幕：\n${data.subtitles || ''}\n\n时长：${data.durationSeconds ?? '—'} 秒 · 时间轴来源：${data.timingSource || '—'}`
  taskCenter.value?.refresh(false)
}
async function loadSpeakingExample() {
  try {
    const data = await request('/speaking_practice/example')
    if (!speakingText.value.trim()) speakingText.value = data.example_text || ''
  } catch (error) {
    notify(error.message, true)
  }
}
async function evaluate() {
  if (!speakingFile.value || !speakingText.value.trim()) throw new Error('请填写参考文本并上传录音')
  const outcome = await speakingTask.submit('/speaking_practice/evaluate', { method: 'POST', body: multipart([
    ['file', speakingFile.value], ['text', speakingText.value], ['mode', 'standard'], ['language', 'zh']
  ]) })
  const report = resultValue(requireSuccessfulTask(outcome, '口语评测'), 'json')
  speakingResult.value = formatSpeakingEvaluation(report)
  taskCenter.value?.refresh(false)
}
async function loadReport() {
  try {
    const data = await request('/speaking_practice/history')
    const rows = Array.isArray(data) ? data : (data.history || data.data || [])
    if (rows.length) scores.value = rows.slice(-7).map(item => +(item.score || item.fluency || 75))
  } catch {}
}
function onVideo(event) {
  videoFile.value = fileFrom(event)
  if (videoFile.value) videoUrl.value = blobUrl(videoFile.value)
}
watch(() => connection.authRequired, required => {
  if (required) {
    loginOpen.value = true
    voiceLibrary.value = []
    stopVoicePreview()
  }
})
watch(() => connection.role, role => {
  if (!canAccessPage(page.value, role)) page.value = 'home'
})
onMounted(async () => {
  loginOpen.value = !(await restoreSession())
  if (connected.value) {
    loadReport()
    loadVoices()
  }
})
onBeforeUnmount(stopVoicePreview)
</script>

<template>
  <AppHeader :page="page" :username="connection.username" :role="connection.role" :connected="connected" @navigate="selectPage" @login="loginOpen = true" />
  <div v-if="working" class="task-strip" role="status" aria-live="polite">
    <span class="spinner" aria-hidden="true"></span>
    <span><b>{{ workingLabel }}</b><small>请保持当前页面开启，完成后会自动更新结果</small></span>
  </div>
  <main>
    <section v-show="page === 'home'" class="page">
      <div class="page-heading">
        <div><span class="eyebrow">AI 语音教学工作台</span><h1>文本转语音</h1><p>输入教学内容，选择参考音色和朗读风格，即可流式生成并试听。</p></div>
        <div class="heading-status"><span class="status-pill" :class="{ ready: connected }">{{ connected ? '服务已连接' : '预览模式' }}</span><span class="status-pill neutral">GPT-SoVITS</span></div>
      </div>
      <div class="hero-grid">
        <aside class="side"><span class="side-kicker">快速开始</span><h3>使用说明</h3><div class="rank"><b>1</b><div>输入任意文字<small>输入框内容才是最终朗读内容</small></div></div><div class="rank"><b>2</b><div>选择参考音色<small>参考音频只决定说话人的声音</small></div></div><div class="rank"><b>3</b><div>生成并播放<small>生成后可重新播放或下载</small></div></div><button class="more-button" @click="selectPage('voices')">查看可用音色 →</button></aside>
        <div class="workspace">
          <div class="workspace-head"><div><b>合成内容</b><small>支持最多 5000 个字符</small></div><span class="status-pill neutral">流式播放</span></div>
          <textarea v-model="text" class="editor" maxlength="5000" aria-label="要合成的文字" placeholder="请输入希望语音朗读的文字，例如：欢迎使用智韵教声。"></textarea>
          <div class="editor-foot"><span>{{ text.length }} / 5000</span><span>输入的文字将作为实际合成内容</span></div>
          <div class="settings">
            <div class="box"><h4>选择声音</h4><label>参考音色<select v-model="voice"><option value="样本">自然女声（推荐）</option><option value="红豆生南国">古诗女声</option></select></label><p class="field-help">GPT-SoVITS 需要一段本地参考音频来确定说话人音色，但不会把它当作要朗读的内容。</p><div class="chips"><button v-for="style in readingStyles" :key="style.id" class="chip" :class="{ active: readingStyle === style.id }" :aria-pressed="readingStyle === style.id" @click="selectReadingStyle(style)">{{ style.name }}</button></div></div>
            <div class="box"><h4>朗读设置</h4><label>语速 <b>{{ Number(speed).toFixed(1) }}×</b><input v-model="speed" type="range" min=".5" max="2" step=".1" aria-label="语速"></label><p class="field-help">当前 GPT-SoVITS v2 接口支持语速调节；音调和韵律不提供独立参数。</p></div>
          </div>
          <div class="actions"><span v-if="streamStatus" class="stream-status">{{ streamStatus }}</span><a v-if="audioUrl" :href="audioUrl" class="secondary download" download="speech.wav">下载音频</a><button class="primary" :disabled="working === 'tts'" @click="run('tts', synthesize)">{{ working === 'tts' ? '生成中…' : '生成语音' }}</button></div>
          <audio v-if="audioUrl" :src="audioUrl" class="audio" controls></audio>
        </div>
      </div>
    </section>

    <section v-show="page === 'voices'" class="page panel">
      <h2 class="panel-title"><span>可用音色</span><small>当前已配置的 GPT-SoVITS 参考音色</small></h2><div class="panel-body">
        <div class="featured"><div class="voice-card"><span class="voice-avatar">👩🏻</span><div class="voice-copy"><b>自然女声</b><span class="mini-tag">推荐</span><small>连贯自然，推荐用于课文与讲稿朗读</small></div><button class="use-voice" @click="voice = '样本'; selectPage('home'); notify('已选择自然女声')">使用音色</button></div><div class="voice-card"><span class="voice-avatar">👩🏻</span><div class="voice-copy"><b>古诗女声</b><span class="mini-tag secondary-tag">诗词</span><small>节奏舒缓，适合诗词朗读</small></div><button class="use-voice" @click="voice = '红豆生南国'; selectPage('home'); notify('已选择古诗女声')">使用音色</button></div></div>
        <div class="library-head">
          <div><span class="eyebrow">声音样本库</span><h3>我的音色与公开音色</h3><p>可试听全部可见音色；只能修改或删除自己的音色。</p></div>
          <div v-if="connected" class="library-search"><input v-model="voiceSearch" class="wide" placeholder="按名称搜索音色" @keyup.enter="loadVoices"><button class="secondary" :disabled="voiceBusy === 'list'" @click="loadVoices">{{ voiceBusy === 'list' ? '加载中…' : '搜索' }}</button></div>
        </div>

        <div v-if="!connected" class="voice-login-prompt"><div><b>登录后查看声音样本库</b><span>音色列表、试听、上传和个人音色维护需要登录。</span></div><button class="primary" @click="loginOpen = true">立即登录</button></div>
        <template v-else>
          <div v-if="voicePreviewUrl" class="preview-player"><div><b>正在试听：{{ voicePreviewName }}</b><small>同一时间只播放一个音色样本</small></div><audio ref="voicePreviewPlayer" :src="voicePreviewUrl" controls></audio><button class="link-btn" @click="stopVoicePreview">关闭</button></div>

          <div v-if="voiceLibrary.length" class="voice-library-list">
            <article v-for="item in voiceLibrary" :key="item.voiceId" class="library-voice-card">
              <span class="library-avatar">{{ voiceInitial(item) }}</span>
              <div class="library-voice-copy"><div><b>{{ item.voiceName }}</b><span class="mini-tag" :class="{ 'secondary-tag': !item.publicVisible }">{{ item.publicVisible ? '公开' : '私有' }}</span><span v-if="canManageVoice(item)" class="mini-tag owner-tag">我的</span></div><p>{{ item.applicationScene || '通用场景' }}</p><small>{{ item.ownerUsername || '系统音色' }} · {{ formatFileSize(item.fileSize) }}</small></div>
              <div class="voice-actions"><button class="secondary" :disabled="voiceBusy === `preview:${item.voiceId}`" @click="run(`voice-preview:${item.voiceId}`, () => previewVoice(item))">{{ voiceBusy === `preview:${item.voiceId}` ? '加载中…' : '试听' }}</button><button v-if="canManageVoice(item)" class="secondary" @click="editVoice(item)">修改</button><button v-if="canManageVoice(item)" class="danger-button" :disabled="voiceBusy === `delete:${item.voiceId}`" @click="run(`voice-delete:${item.voiceId}`, () => deleteVoice(item))">删除</button></div>
            </article>
          </div>
          <div v-else-if="voiceBusy !== 'list'" class="empty-state"><b>{{ voiceSearch ? '没有匹配的音色' : '声音样本库为空' }}</b><span>可以在下方上传自己的第一个音色样本。</span></div>

          <div v-if="editingVoice" class="voice-editor">
            <div class="section-title"><span>编</span><div><h3>修改音色信息</h3><p>可修改名称、适用场景和公开状态；更换音频文件需要重新上传。</p></div></div>
            <div class="voice-form-grid"><label><span>音色名称</span><input v-model="editingVoice.voiceName" class="wide"></label><label><span>适用场景</span><input v-model="editingVoice.applicationScene" class="wide"></label><label class="checkbox-field"><input v-model="editingVoice.publicVisible" type="checkbox"><span>公开给其他用户试听</span></label></div>
            <div class="actions"><button class="link-btn" @click="editingVoice = null">取消</button><button class="primary" :disabled="voiceBusy === `edit:${editingVoice.voiceId}`" @click="run(`voice-edit:${editingVoice.voiceId}`, saveVoiceEdit)">{{ voiceBusy === `edit:${editingVoice.voiceId}` ? '保存中…' : '保存修改' }}</button></div>
          </div>

          <div class="voice-upload-panel">
            <div class="section-title"><span>传</span><div><h3>上传我的音色</h3><p>上传后可在列表中试听和维护，服务端会校验格式、大小和存储配额。</p></div></div>
            <div class="voice-upload-grid"><div><input v-model="voiceUpload.name" class="wide" placeholder="音色名称"><input v-model="voiceUpload.scene" class="wide" placeholder="适用场景，例如：课文朗读"><label class="checkbox-field"><input v-model="voiceUpload.publicVisible" type="checkbox"><span>公开给其他用户试听</span></label></div><label class="drop compact-drop"><span class="upload-icon">↑</span><b>{{ voiceUpload.file?.name || '选择 WAV / MP3 等音频文件' }}</b><small>请选择清晰、无背景噪声的人声样本</small><input :key="voiceUploadKey" type="file" accept="audio/*" @change="voiceUpload.file = fileFrom($event)"></label></div>
            <div class="actions"><button class="primary" :disabled="voiceBusy === 'upload'" @click="run('voice-upload', uploadVoice)">{{ voiceBusy === 'upload' ? '上传中…' : '上传音色' }}</button></div>
          </div>
        </template>
      </div>
    </section>

    <section v-show="page === 'clone'" class="page panel">
      <h2 class="panel-title"><span>声音克隆</span><small>使用参考音频生成指定说话人音色</small></h2><div class="panel-body">
        <div class="provider-bar"><div><span class="provider-dot"></span><b>本地 GPT-SoVITS</b></div><span class="status-pill neutral">参考音频模式</span></div>
        <div class="two clone-grid">
        <div class="form-section"><div class="section-title"><span>01</span><div><h3>上传参考音频</h3><p>建议使用 3–10 秒、环境安静的人声</p></div></div><label class="drop"><span class="upload-icon">↑</span><b>{{ clone.file?.name || '选择参考音频' }}</b><small>支持常见音频格式</small><input type="file" accept="audio/*" @change="clone.file = fileFrom($event)"></label><input v-model="clone.promptText" class="wide" placeholder="参考音频中说出的内容"><select v-model="clone.promptLang" class="wide"><option value="zh">中文</option><option value="en">英文</option></select></div>
        <div class="form-section"><div class="section-title"><span>02</span><div><h3>合成内容</h3><p>输入希望以该音色朗读的文字</p></div></div><textarea v-model="clone.text" class="editor" placeholder="输入希望克隆音色朗读的文本"></textarea><div class="actions"><button class="primary" :disabled="working === 'clone'" @click="run('clone', cloneVoice)">{{ working === 'clone' ? '生成中…' : '生成克隆语音' }}</button></div><AsyncTaskStatus :task="cloneTask.task.value" :polling="cloneTask.polling.value" :error="cloneTask.error.value" @cancel="cancelAsync(cloneTask)" /><audio v-if="clone.audio" :src="clone.audio" class="audio" controls></audio></div>
        </div>
      </div>
    </section>

    <section v-show="page === 'assist'" class="page three">
      <article class="panel tool-card"><h2 class="panel-title"><span>智能摘要</span><small>提炼长文本重点</small></h2><div class="panel-body"><textarea v-model="summaryText" class="editor" placeholder="输入大文本内容……"></textarea><button class="primary" :disabled="working === 'summary'" @click="run('summary', summarize)">{{ working === 'summary' ? '生成中…' : '智能摘要' }}</button><pre class="result">{{ summaryResult }}</pre></div></article>
      <article class="panel tool-card"><h2 class="panel-title"><span>文件朗读</span><small>解析文档文字内容</small></h2><div class="panel-body"><label class="drop"><span class="upload-icon">↑</span><b>{{ readFile?.name || '上传 TXT / DOCX' }}</b><small>选择需要解析的文档</small><input type="file" @change="readFile = fileFrom($event)"></label><button class="primary" :disabled="working === 'read'" @click="run('read', parseFile)">{{ working === 'read' ? '解析中…' : '解析文件' }}</button><pre class="result">{{ readResult }}</pre></div></article>
      <article class="panel tool-card"><h2 class="panel-title"><span>语音识别</span><small>FunASR 录音转写</small></h2><div class="panel-body"><label class="drop"><span class="upload-icon">↑</span><b>{{ asrFile?.name || '上传录音' }}</b><small>支持常见音频格式</small><input type="file" accept="audio/*" @change="asrFile = fileFrom($event)"></label><button class="primary" :disabled="working === 'asr'" @click="run('asr', transcribe)">{{ working === 'asr' ? '转写中…' : '开始转写' }}</button><AsyncTaskStatus :task="asrTask.task.value" :polling="asrTask.polling.value" :error="asrTask.error.value" @cancel="cancelAsync(asrTask)" /><pre class="result">{{ asrResult }}</pre></div></article>
    </section>
    <section v-show="page === 'assist'" class="page panel mt">
      <h2 class="panel-title">语音笔记</h2>
      <div class="panel-body notes-grid">
        <div>
          <input v-model="noteTitle" class="wide" placeholder="笔记标题">
          <label class="drop compact-drop"><span class="upload-icon">↑</span><b>{{ noteFile?.name || '上传录音生成文字笔记' }}</b><input type="file" accept="audio/*" @change="noteFile = fileFrom($event)"></label>
          <div class="actions"><button class="secondary" @click="run('notes', loadNotes)">查看笔记列表</button><button class="primary" @click="run('note', saveVoiceNote)">保存笔记</button></div>
          <AsyncTaskStatus :task="noteTask.task.value" :polling="noteTask.polling.value" :error="noteTask.error.value" @cancel="cancelAsync(noteTask)" />
        </div>
        <div>
          <pre class="result">{{ noteResult }}</pre>
          <div v-if="notes.length" class="note-list"><p v-for="(item, index) in notes" :key="item.id || index"><b>{{ item.title || `笔记 ${index + 1}` }}</b><span>{{ item.text || item.content || '' }}</span></p></div><div v-else class="empty-state"><b>暂无笔记列表</b><span>点击“查看笔记列表”加载已有内容</span></div>
        </div>
      </div>
    </section>

    <section v-show="page === 'teacher'" class="page two">
      <article class="panel"><h2 class="panel-title"><span>PPT 课件总结</span><small>提取内容并生成教学摘要</small></h2><div class="panel-body"><label class="drop"><span class="upload-icon">↑</span><b>{{ pptFile?.name || '上传 PPT / PPTX' }}</b><small>支持 PowerPoint 课件</small><input type="file" accept=".ppt,.pptx" @change="pptFile = fileFrom($event)"></label><div class="actions"><button class="primary" :disabled="working === 'ppt'" @click="run('ppt', () => handlePpt(false))">{{ working === 'ppt' ? '生成中…' : '生成总结' }}</button><button class="secondary" :disabled="working === 'ppt-read'" @click="run('ppt-read', () => handlePpt(true))">{{ working === 'ppt-read' ? '提取中…' : '提取文本' }}</button></div><AsyncTaskStatus :task="pptTask.task.value" :polling="pptTask.polling.value" :error="pptTask.error.value" @cancel="cancelAsync(pptTask)" /><pre class="result">{{ pptResult }}</pre></div></article>
      <article class="panel"><h2 class="panel-title"><span>视频换声</span><small>上传视频并替换目标音色</small></h2><div class="panel-body"><label class="drop compact-drop"><span class="upload-icon">↑</span><b>{{ videoFile?.name || '选择视频文件' }}</b><input type="file" accept="video/*" @change="onVideo"></label><video :src="videoUrl" class="video" controls></video><div class="actions"><button class="primary" :disabled="working === 'video'" @click="run('video', processVideo)">{{ working === 'video' ? '处理中…' : '开始处理' }}</button><button class="secondary" :disabled="working === 'subtitles'" @click="run('subtitles', extractVideoSubtitles)">提取字幕</button></div><AsyncTaskStatus :task="videoTask.task.value" :polling="videoTask.polling.value" :error="videoTask.error.value" @cancel="cancelAsync(videoTask)" /><AsyncTaskStatus :task="subtitleTask.task.value" :polling="subtitleTask.polling.value" :error="subtitleTask.error.value" @cancel="cancelAsync(subtitleTask)" /><pre class="result">{{ subtitleResult }}</pre></div></article>
    </section>

    <section v-show="page === 'speaking'" class="page">
      <article class="panel"><h2 class="panel-title"><span>定制场景对话</span><small>后端场景目录与多轮会话</small></h2><div class="panel-body"><div class="conversation"><span class="conversation-label">AI 助教</span><p class="bubble">新版情景对话已支持真实场景列表、session 上下文和多轮推进。</p></div><button class="primary" @click="selectPage('dialogue')">进入情景对话工作台</button></div></article>
      <article class="panel mt"><h2 class="panel-title">口语评测</h2><div class="panel-body two"><div><textarea v-model="speakingText" class="editor" placeholder="输入本次朗读的参考文本"></textarea><input type="file" accept="audio/*" @change="speakingFile = fileFrom($event)"><button class="primary" @click="run('evaluate', evaluate)">开始评测</button><AsyncTaskStatus :task="speakingTask.task.value" :polling="speakingTask.polling.value" :error="speakingTask.error.value" @cancel="cancelAsync(speakingTask)" /></div><pre class="result">{{ speakingResult }}</pre></div></article>
    </section>

    <section v-show="page === 'report'" class="page">
      <h1 class="report-title">我的近一周口语测评报告</h1><div class="two"><article class="panel"><h2 class="panel-title">平均评测分数</h2><div class="chart"><i v-for="(score, index) in scores" :key="index" :style="{ height: score + '%' }"><small>07/{{ 22 + index }}</small></i></div></article><article class="panel"><h2 class="panel-title">正确率趋势</h2><div class="chart"><i v-for="(score, index) in scores" :key="index" :style="{ height: Math.min(98, score + 5) + '%' }"><small>07/{{ 22 + index }}</small></i></div></article></div>
      <article class="panel mt"><h2 class="panel-title">专项表现</h2><div class="metrics"><p><span>平均流利度</span><b>82 分</b></p><p><span>发音准确度</span><b>87%</b></p><p><span>完成练习</span><b>{{ scores.length }} 次</b></p><p><span>提升建议</span><b>加强重音与句尾语调</b></p></div></article>
    </section>

    <SpeechProviders ref="speechProviders" v-show="page === 'providers'" :connected="connected" @notify="notify" />
    <DialogueWorkspace v-if="page === 'dialogue'" :connected="connected" @notify="notify" />
    <RealtimeAsr v-show="page === 'realtime'" :connected="connected" @notify="notify" />
    <CoursewareWorkspace ref="coursewareWorkspace" v-show="page === 'courseware'" :connected="connected" :voices="voiceLibrary" @notify="notify" />
    <TaskCenter ref="taskCenter" v-if="connection.role === 'ADMIN'" v-show="page === 'tasks'" :connected="connected" @notify="notify" />

    <section v-if="connected" v-show="page === 'profile'" class="page profile-page">
      <div class="page-heading"><div><span class="eyebrow">Account Center</span><h1>个人中心</h1><p>查看当前账号信息并管理登录状态。</p></div><span class="status-pill ready">账号已登录</span></div>
      <div class="profile-layout">
        <article class="panel profile-card">
          <span class="profile-avatar">{{ connection.username.trim().charAt(0) || '用' }}</span>
          <div class="profile-identity"><span>当前账号</span><h2>{{ connection.username }}</h2><small>{{ connection.role === 'ADMIN' ? '管理员' : '普通用户' }}</small></div>
          <dl class="profile-details">
            <div><dt>用户 ID</dt><dd>{{ connection.userId ?? '—' }}</dd></div>
            <div><dt>账号角色</dt><dd>{{ connection.role || 'USER' }}</dd></div>
            <div><dt>会话状态</dt><dd class="profile-online">正常</dd></div>
          </dl>
        </article>
        <article class="panel profile-actions-card">
          <h2 class="panel-title"><span>账号操作</span><small>快捷进入个人功能或退出当前账号</small></h2>
          <div class="panel-body profile-actions">
            <button class="secondary" @click="selectPage('voices')">我的音色</button>
            <button class="secondary" @click="selectPage('courseware')">我的课件</button>
            <button class="secondary" @click="selectPage('report')">学习报告</button>
            <button class="danger-button" @click="logout">退出登录</button>
          </div>
        </article>
      </div>
    </section>
  </main>
  <LoginModal :open="loginOpen" @close="loginOpen = false" @success="onLoginSuccess" @message="notify" />
  <div class="toast" :class="{ show: toast.show, error: toast.error }"><span>{{ toast.error ? '!' : '✓' }}</span>{{ toast.text }}</div>
</template>
