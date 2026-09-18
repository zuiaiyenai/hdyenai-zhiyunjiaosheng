<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  createAliyunClone, getDialectVoices, getSoundCloneCapabilities,
  streamDialect, synthesizeAliyunClone, synthesizeDialect
} from '../../services/speechProviders'

const props = defineProps({ connected: Boolean })
const emit = defineEmits(['notify'])
const tab = ref('dialect')
const catalog = ref({ dialects: {}, total: 0, provider: '' })
const capabilities = ref(null)
const loading = ref(false)
const dialectText = ref('欢迎使用智韵教声方言朗读，请选择喜欢的方言音色。')
const dialectVoice = ref('cuijie')
const dialectAudio = ref('')
const dialectStatus = ref('')
const cloneForm = ref({ audioUrl: '', voicePrefix: '', voiceName: '', text: '' })
const cloneAudio = ref('')

const dialectGroups = computed(() => Object.entries(catalog.value.dialects || {}))
const aliyun = computed(() => capabilities.value?.aliyun || {})
const local = computed(() => capabilities.value?.local || {})

function replaceUrl(target, blob) {
  if (target.value) URL.revokeObjectURL(target.value)
  target.value = URL.createObjectURL(blob)
}

async function loadCapabilities() {
  if (!props.connected) return
  loading.value = true
  try {
    const [voices, providers] = await Promise.all([getDialectVoices(), getSoundCloneCapabilities()])
    catalog.value = voices
    capabilities.value = providers
    const first = Object.values(voices.dialects || {}).flat()[0]
    if (first?.id) dialectVoice.value = first.id
  } catch (error) { emit('notify', error.message, true) }
  finally { loading.value = false }
}

async function generateDialect(streaming) {
  if (!dialectText.value.trim()) throw new Error('请输入方言合成文本')
  dialectStatus.value = streaming ? '正在接收流式音频…' : '正在生成方言音频…'
  const blob = streaming
    ? await streamDialect(dialectText.value, dialectVoice.value, bytes => { dialectStatus.value = `正在接收流式音频 · ${(bytes / 1024).toFixed(0)} KB` })
    : await synthesizeDialect(dialectText.value, dialectVoice.value)
  replaceUrl(dialectAudio, blob)
  dialectStatus.value = '生成完成，可播放或下载'
  emit('notify', '方言语音生成完成')
}

async function cloneAliyun() {
  const form = cloneForm.value
  if (!form.audioUrl.trim() || !form.voicePrefix.trim()) throw new Error('请填写 HTTPS 音频地址和音色前缀')
  const data = await createAliyunClone(form.audioUrl.trim(), form.voicePrefix.trim())
  form.voiceName = data.voiceName || ''
  emit('notify', `复刻音色已创建：${form.voiceName}`)
}

async function synthesizeClone() {
  const form = cloneForm.value
  if (!form.voiceName.trim() || !form.text.trim()) throw new Error('请填写 VoiceName 和合成文本')
  replaceUrl(cloneAudio, await synthesizeAliyunClone(form.text.trim(), form.voiceName.trim()))
  emit('notify', '复刻音色 MP3 已生成')
}

async function run(action) {
  loading.value = true
  try { await action() } catch (error) { emit('notify', error.message, true) }
  finally { loading.value = false }
}

watch(() => props.connected, connected => connected ? loadCapabilities() : (capabilities.value = null), { immediate: true })
onBeforeUnmount(() => {
  if (dialectAudio.value) URL.revokeObjectURL(dialectAudio.value)
  if (cloneAudio.value) URL.revokeObjectURL(cloneAudio.value)
})
defineExpose({ refresh: loadCapabilities })
</script>

<template>
  <section class="page provider-workspace">
    <div class="page-heading compact-heading"><div><span class="eyebrow">Speech Providers</span><h1>方言与声音复刻</h1><p>在普通 TTS 之外使用阿里云方言音色，并管理云端复刻音色。</p></div><button class="secondary small-action" :disabled="loading" @click="loadCapabilities">刷新能力</button></div>
    <div class="mode-tabs"><button :class="{ active: tab === 'dialect' }" @click="tab = 'dialect'">方言 TTS</button><button :class="{ active: tab === 'clone' }" @click="tab = 'clone'">阿里云声音复刻</button></div>
    <div v-if="!connected" class="panel empty-state"><b>登录后使用云端语音能力</b><small>实际可用性取决于后端 Provider 配置。</small></div>
    <template v-else-if="tab === 'dialect'">
      <div class="provider-status panel"><div><span class="provider-dot" :class="{ off: !aliyun.synthesisReady }"></span><b>阿里云 NLS 2.0</b><small>{{ aliyun.synthesisReady ? '方言合成配置就绪' : '方言合成配置不完整' }}</small></div><span>{{ catalog.total || 0 }} 个音色</span></div>
      <div class="provider-layout">
        <article class="panel dialect-catalog"><h2 class="panel-title">方言音色目录</h2><div class="panel-body"><div v-for="[name, voices] in dialectGroups" :key="name" class="dialect-group"><h3>{{ name }}</h3><button v-for="item in voices" :key="item.id" :class="{ active: dialectVoice === item.id }" @click="dialectVoice = item.id"><b>{{ item.name }}</b><small>{{ item.description }}</small></button></div></div></article>
        <article class="panel"><h2 class="panel-title"><span>方言合成</span><small>普通与流式传输共用同一音色目录</small></h2><div class="panel-body"><textarea v-model="dialectText" class="editor" maxlength="5000"></textarea><div class="actions"><button class="secondary" :disabled="loading || !aliyun.synthesisReady" @click="run(() => generateDialect(false))">普通合成</button><button class="primary" :disabled="loading || !aliyun.synthesisReady" @click="run(() => generateDialect(true))">流式合成</button></div><p class="stream-note">{{ dialectStatus }}</p><audio v-if="dialectAudio" :src="dialectAudio" controls></audio><a v-if="dialectAudio" :href="dialectAudio" download="dialect.mp3" class="secondary download-link">下载 MP3</a></div></article>
      </div>
    </template>
    <template v-else>
      <div class="provider-cards"><article class="panel provider-card"><span class="provider-dot" :class="{ off: !aliyun.cloneReady }"></span><h3>阿里云声音复刻</h3><b>{{ aliyun.cloneReady ? '配置就绪' : '配置不完整' }}</b><small>需要阿里云可访问的 HTTPS 参考音频地址</small></article><article class="panel provider-card"><span class="provider-dot" :class="{ off: !local.available }"></span><h3>本地 GPT-SoVITS</h3><b>{{ local.available ? '服务在线' : '服务未连接' }}</b><small>{{ local.apiUrl || '未配置地址' }}</small></article></div>
      <article class="panel clone-provider-panel"><h2 class="panel-title">创建阿里云复刻音色</h2><div class="panel-body provider-form"><label><span>参考音频 HTTPS 地址</span><input v-model="cloneForm.audioUrl" class="wide" placeholder="https://..."></label><label><span>音色前缀（1–10 位小写字母或数字）</span><input v-model="cloneForm.voicePrefix" class="wide" placeholder="teacher01"></label><button class="primary" :disabled="loading || !aliyun.cloneReady" @click="run(cloneAliyun)">创建复刻音色</button></div></article>
      <article class="panel clone-provider-panel"><h2 class="panel-title">使用复刻音色生成 MP3</h2><div class="panel-body provider-form"><label><span>VoiceName</span><input v-model="cloneForm.voiceName" class="wide" placeholder="创建成功后自动填入，也可填写已有名称"></label><label><span>合成文本</span><textarea v-model="cloneForm.text" class="editor"></textarea></label><button class="primary" :disabled="loading || !aliyun.synthesisReady" @click="run(synthesizeClone)">生成 MP3</button><audio v-if="cloneAudio" :src="cloneAudio" controls></audio><a v-if="cloneAudio" :href="cloneAudio" download="aliyun-clone.mp3" class="secondary download-link">下载 MP3</a></div></article>
    </template>
  </section>
</template>
