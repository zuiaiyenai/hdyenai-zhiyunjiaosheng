<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { connection, webSocketUrl } from '../../services/api'
import { createStartMessage, encodePcm16, resampleAudio } from '../../services/realtimeAsr'

defineProps({ connected: Boolean })
const emit = defineEmits(['notify'])
const status = ref('IDLE')
const partialText = ref('')
const finalText = ref('')
const errorText = ref('')
let socket = null
let stream = null
let context = null
let source = null
let processor = null

function handleMessage(event) {
  let message
  try { message = JSON.parse(event.data) } catch { return }
  if (message.type === 'ready') status.value = 'RECORDING'
  else if (message.type === 'partial') partialText.value = message.text || ''
  else if (message.type === 'final') {
    if (message.text) finalText.value += message.text
    partialText.value = ''
  } else if (message.type === 'complete') {
    finalText.value = message.text || finalText.value
    status.value = 'COMPLETE'
    cleanupAudio()
  } else if (message.type === 'error') {
    errorText.value = `${message.code || 'ASR_ERROR'}：${message.message || '实时识别失败'}`
    status.value = 'ERROR'
    cleanupAudio()
  }
}

async function start() {
  if (!connection.token) throw new Error('请先登录后再使用实时识别')
  if (!navigator.mediaDevices?.getUserMedia) throw new Error('当前浏览器不支持麦克风采集')
  cleanup()
  finalText.value = ''
  partialText.value = ''
  errorText.value = ''
  status.value = 'CONNECTING'
  stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true } })
  context = new (window.AudioContext || window.webkitAudioContext)()
  source = context.createMediaStreamSource(stream)
  processor = context.createScriptProcessor(4096, 1, 1)
  processor.onaudioprocess = event => {
    if (socket?.readyState !== WebSocket.OPEN || status.value !== 'RECORDING') return
    const samples = event.inputBuffer.getChannelData(0)
    socket.send(encodePcm16(resampleAudio(samples, context.sampleRate)))
  }
  source.connect(processor)
  processor.connect(context.destination)
  socket = new WebSocket(webSocketUrl('/asr/stream'))
  socket.onopen = () => socket.send(createStartMessage(connection.token))
  socket.onmessage = handleMessage
  socket.onerror = () => {
    errorText.value = 'WebSocket 连接失败'
    status.value = 'ERROR'
    cleanupAudio()
  }
  socket.onclose = () => {
    cleanupAudio()
    if (!['COMPLETE', 'ERROR', 'IDLE'].includes(status.value)) status.value = 'STOPPED'
  }
}

function stop() {
  if (socket?.readyState === WebSocket.OPEN) {
    status.value = 'STOPPING'
    socket.send(JSON.stringify({ type: 'stop' }))
  } else cleanup()
  cleanupAudio()
}

function cleanupAudio() {
  if (processor) processor.onaudioprocess = null
  try { processor?.disconnect() } catch {}
  try { source?.disconnect() } catch {}
  stream?.getTracks().forEach(track => track.stop())
  context?.close().catch(() => {})
  processor = null
  source = null
  stream = null
  context = null
}

function cleanup() {
  cleanupAudio()
  if (socket && socket.readyState < WebSocket.CLOSING) socket.close()
  socket = null
}

async function runStart() {
  try { await start() } catch (error) {
    status.value = 'ERROR'
    errorText.value = error.message
    cleanup()
    emit('notify', error.message, true)
  }
}

onBeforeUnmount(cleanup)
</script>

<template>
  <section class="page realtime-workspace">
    <div class="page-heading"><span class="eyebrow">Realtime ASR</span><h1>实时语音识别</h1><p>麦克风音频按真实协议转换为 16 kHz 单声道 PCM，并实时显示中间与最终文本。</p></div>
    <article class="panel realtime-panel">
      <div class="realtime-state"><span class="mic-orb" :class="{ active: status === 'RECORDING' }">麦</span><div><small>连接状态</small><h2>{{ status }}</h2><p>{{ status === 'RECORDING' ? '正在监听并发送 PCM 音频' : '点击开始后允许浏览器使用麦克风' }}</p></div></div>
      <div class="actions"><button class="primary" :disabled="!connected || ['CONNECTING', 'RECORDING', 'STOPPING'].includes(status)" @click="runStart">开始录音</button><button class="secondary" :disabled="!['CONNECTING', 'RECORDING'].includes(status)" @click="stop">停止并完成识别</button></div>
      <div class="transcript-panel"><span>实时文本</span><p>{{ finalText }}<i v-if="partialText">{{ partialText }}</i></p><small v-if="!finalText && !partialText">识别内容将显示在这里</small></div>
      <div v-if="errorText" class="task-error"><b>实时识别失败</b><span>{{ errorText }}</span></div>
      <p class="protocol-note">协议：首帧 start + Access Token；中文；16 kHz 单声道 PCM16；支持 partial、final、complete 与 error 消息。</p>
    </article>
  </section>
</template>
