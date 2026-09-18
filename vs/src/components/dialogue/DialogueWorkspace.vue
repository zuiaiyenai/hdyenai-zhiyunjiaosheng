<script setup>
import { ref, watch } from 'vue'
import { continueDialogueSession, listDialogueScenarios, startDialogueSession } from '../../services/dialogue'

const props = defineProps({ connected: Boolean })
const emit = defineEmits(['notify'])
const scenarios = ref([])
const selectedScenario = ref('')
const session = ref(null)
const messages = ref([])
const practiceNote = ref('')
const loading = ref(false)

async function loadScenarios() {
  if (!props.connected) return
  loading.value = true
  try {
    scenarios.value = await listDialogueScenarios()
    if (!selectedScenario.value) selectedScenario.value = scenarios.value[0]?.id || ''
  } catch (error) { emit('notify', error.message, true) }
  finally { loading.value = false }
}

async function start() {
  if (!selectedScenario.value) throw new Error('请选择练习场景')
  const data = await startDialogueSession(selectedScenario.value)
  session.value = data
  messages.value = [{ turn: data.current_turn, text: data.ai_message }]
  practiceNote.value = ''
}

async function next() {
  if (!session.value?.session_id) return
  const data = await continueDialogueSession(session.value.session_id)
  session.value = { ...session.value, ...data }
  if (data.ai_message) messages.value.push({ turn: data.current_turn, text: data.ai_message, note: practiceNote.value.trim() })
  practiceNote.value = ''
  if (data.is_completed) emit('notify', data.message || '本次情景对话已完成')
}

function reset() {
  session.value = null
  messages.value = []
  practiceNote.value = ''
}

async function run(action) {
  loading.value = true
  try { await action() } catch (error) { emit('notify', error.message, true) }
  finally { loading.value = false }
}

watch(() => props.connected, connected => connected ? loadScenarios() : reset(), { immediate: true })
defineExpose({ refresh: loadScenarios })
</script>

<template>
  <section class="page dialogue-workspace">
    <div class="page-heading"><span class="eyebrow">Scenario Practice</span><h1>多轮情景对话</h1><p>选择真实后端场景，保存会话上下文并逐轮完成口语练习。</p></div>
    <div v-if="!connected" class="panel empty-state"><b>登录后开始情景练习</b><small>会话按当前用户隔离并具有服务端有效期。</small></div>
    <template v-else>
      <article class="panel dialogue-scenarios"><h2 class="panel-title"><span>选择场景</span><small>来自后端当前场景目录</small></h2><div class="panel-body scenario-grid"><button v-for="item in scenarios" :key="item.id" :class="{ active: selectedScenario === item.id }" :disabled="Boolean(session)" @click="selectedScenario = item.id"><span>话</span><b>{{ item.title }}</b><small>{{ item.firstLine }}</small></button></div></article>
      <article class="panel dialogue-stage">
        <div v-if="!session" class="empty-state"><b>准备开始</b><small>选定场景后，系统会返回 sessionId 和第一句 AI 台词。</small><button class="primary small-action" :disabled="loading || !selectedScenario" @click="run(start)">开始对话</button></div>
        <template v-else>
          <div class="dialogue-stage-head"><div><span class="eyebrow">{{ session.scenario_title || '情景练习' }}</span><h2>第 {{ (session.current_turn || 0) + 1 }} / {{ session.total_turns }} 轮</h2></div><button class="link-btn" @click="reset">结束本地练习</button></div>
          <div class="dialogue-timeline"><div v-for="(message, index) in messages" :key="index" class="dialogue-turn"><span>AI 助教</span><p>{{ message.text }}</p><small v-if="message.note">我的练习记录：{{ message.note }}</small></div></div>
          <div v-if="!session.is_completed" class="dialogue-next"><label><span>我的练习记录（仅保存在当前页面）</span><textarea v-model="practiceNote" class="editor" placeholder="可记录你的回答；当前后端 continue 接口不接收自由文本"></textarea></label><button class="primary" :disabled="loading" @click="run(next)">完成本轮，进入下一轮</button></div>
          <div v-else class="success-state"><b>本次练习已完成</b><button class="secondary small-action" @click="reset">重新选择场景</button></div>
        </template>
      </article>
      <p class="backend-gap-note"><b>能力边界：</b>当前后端只按 session 推进预设台词，没有接收用户自由文本、基于回答生成 AI 回复或显式结束会话的接口；页面不伪造这些能力。</p>
    </template>
  </section>
</template>
