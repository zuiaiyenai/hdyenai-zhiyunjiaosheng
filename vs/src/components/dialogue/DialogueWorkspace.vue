<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { connection } from '../../services/api'
import { listDialogueScenarios } from '../../services/dialogue'
import { createSession, finishSession, getReport, getSession, listSessions, retryReport, sendTurn } from '../../services/coach'

const props = defineProps({ connected: Boolean })
const scenes = ref([]), history = ref([]), selected = ref('travel'), session = ref(null)
const draft = ref(''), partial = ref(''), pending = ref(null), issue = ref(''), busy = ref(false)
const report = ref(null)
let epoch = 0, controller, timer
const last = computed(() => session.value?.messages?.at(-1))
const active = computed(() => session.value?.status === 'ACTIVE')
const generating = computed(() => last.value?.status === 'GENERATING')
const key = () => 'coach-session-' + connection.userId
function cancel() {
  clearTimeout(timer)
  controller?.abort()
  epoch++
}
function poll(e) {
  clearTimeout(timer)
  if (e !== epoch) return
  timer = setTimeout(() => sync(e).catch(error => {
    if (e === epoch) { issue.value = error.message; poll(e) }
  }), 2500)
}
async function sync(e) {
  const id = session.value?.sessionId
  if (!id || e !== epoch) return
  const detail = await getSession(id)
  if (e !== epoch) return
  session.value = detail
  if (detail.messages.some(m => m.clientMessageId === pending.value?.clientMessageId)) pending.value = null
  if (detail.status === 'FINISHED') {
    const result = await getReport(id)
    if (e !== epoch) return
    report.value = { status: result.status, data: typeof result.reportJson === 'string' ? JSON.parse(result.reportJson) : result.reportJson }
  }
  if (generating.value || ['PENDING', 'PROCESSING'].includes(report.value?.status)) poll(e)
}
async function open(item, e) {
  if (e !== epoch) return
  session.value = item
  sessionStorage.setItem(key(), item.sessionId)
  draft.value = ''; partial.value = ''; pending.value = null; report.value = null
  await sync(e)
}
async function action(fn) {
  if (busy.value) return
  const e = epoch
  busy.value = true; issue.value = ''
  try { await fn(e) }
  catch (error) { if (e === epoch) issue.value = error.message || '网络连接中断' }
  finally { if (e === epoch) busy.value = false }
}
async function refresh(e) {
  const [catalog, rows] = await Promise.all([listDialogueScenarios(), listSessions()])
  if (e !== epoch) return
  scenes.value = catalog; history.value = rows
  const saved = rows.find(item => item.sessionId === sessionStorage.getItem(key()))
  if (saved) await open(saved, e)
}
function select(item) {
  cancel(); busy.value = false
  action(e => open(item, e))
}
function start() {
  action(async e => {
    const item = await createSession(selected.value)
    if (e !== epoch) return
    history.value = [item, ...history.value]
    await open(item, e)
  })
}
function send(retry = false) {
  const failed = session.value.messages.find(m => m.role === 'USER' && m.clientMessageId === last.value?.clientMessageId)
  const body = retry && failed ? { clientMessageId: failed.clientMessageId, content: failed.content, retry: true }
    : pending.value || { clientMessageId: crypto.randomUUID(), content: draft.value.trim() }
  if (!body.content) return
  action(async e => {
    clearTimeout(timer)
    pending.value = body; partial.value = ''; draft.value = ''
    controller = new AbortController()
    let terminal = false, existing = false
    try {
      await sendTurn(session.value.sessionId, body, controller.signal, (name, data) => {
        if (e !== epoch) return
        if (name === 'message_started') existing = data.status === 'GENERATING'
        if (name === 'token') partial.value += data.text
        if (name === 'message_completed') terminal = true
        if (name === 'error') {
          terminal = true
          throw new Error(data.code === 'model_rate_limited' ? '模型请求限流，请稍后重试本轮。' : '本轮回复失败，请重试。')
        }
      })
      if (!terminal && !existing) throw new Error('连接中断，正在查询本轮状态。')
    } finally {
      if (e === epoch) {
        partial.value = ''
        try { await sync(e) } catch (error) { poll(e); throw error }
      }
    }
  })
}
function finish() {
  action(async e => {
    await finishSession(session.value.sessionId)
    await sync(e)
    const rows = await listSessions()
    if (e === epoch) history.value = rows
  })
}
watch(() => [props.connected, connection.userId], () => {
  cancel()
  session.value = null; history.value = []; report.value = null
  draft.value = ''; partial.value = ''; pending.value = null; issue.value = ''; busy.value = false
  if (props.connected) action(refresh)
}, { immediate: true })
onBeforeUnmount(cancel)
</script>

<template>
  <section class="page dialogue-workspace">
    <div class="page-heading"><span class="eyebrow">Speaking Practice</span><h1>AI 口语陪练</h1></div>
    <div v-if="!connected" class="panel empty-state"><b>登录后开始练习</b></div>
    <template v-else>
      <article class="panel dialogue-scenarios">
        <h2 class="panel-title">选择练习场景</h2>
        <div class="panel-body scenario-grid"><button v-for="s in scenes" :key="s.id" :class="{ active: selected === s.id }" :disabled="busy" @click="selected = s.id"><b>{{ s.title }}</b><small>{{ s.firstLine }}</small></button></div>
        <button class="primary small-action" :disabled="busy || !scenes.length" @click="start">开始新练习</button>
      </article>
      <p v-if="issue" role="alert">{{ issue }} <button v-if="!busy" class="link-btn" @click="action(session ? sync : refresh)">刷新状态</button></p>
      <article v-if="session" class="panel dialogue-stage">
        <div class="dialogue-stage-head"><h2>{{ session.scenarioName }}</h2><span>{{ active ? '练习中' : '已结束' }} · 第 {{ session.currentTurn }} 轮</span></div>
        <div class="dialogue-timeline"><div v-for="m in session.messages" :key="m.messageId" class="dialogue-turn" :class="{ learner: m.role === 'USER' }"><strong>{{ m.role === 'USER' ? '我' : 'AI 陪练' }}</strong><p>{{ m.content || (m.status === 'FAILED' ? '回复失败' : '正在生成…') }}</p></div>
          <div v-if="pending && !session.messages?.some(m => m.clientMessageId === pending.clientMessageId)" class="dialogue-turn learner"><strong>我</strong><p>{{ pending.content }}</p></div>
          <div v-if="busy && pending" class="dialogue-turn"><strong>AI 陪练</strong><p>{{ partial || '正在生成…' }}</p></div>
        </div>
        <div v-if="active" class="dialogue-next">
          <label><span>我的回答</span><textarea v-model="draft" class="editor" maxlength="2000" :disabled="busy || generating || !!pending" placeholder="用英语开始对话，也可以询问之前说过的话。"></textarea></label>
          <div class="coach-actions">
            <button class="primary" :disabled="busy || generating || (!pending && !draft.trim())" @click="send()">{{ pending ? '重新提交本轮' : '发送回答' }}</button>
            <button v-if="last?.status === 'FAILED'" class="secondary" :disabled="busy" @click="send(true)">重试本轮</button>
            <button v-if="busy && pending" class="link-btn" @click="controller?.abort()">断开接收</button>
            <button class="secondary" :disabled="busy || generating || !session.currentTurn || !!pending" @click="finish">结束练习</button>
          </div>
        </div>
        <div v-if="report" class="panel-body"><h3>练习复盘</h3>
          <p v-if="report.status === 'FAILED'">报告生成失败。 <button class="secondary" :disabled="busy" @click="action(async e => { await retryReport(session.sessionId); await sync(e) })">重新生成复盘</button></p>
          <p v-else-if="report.status !== 'COMPLETED'" role="status">复盘报告生成中…</p>
          <template v-else-if="report.data"><h4>场景完成情况</h4><p>{{ report.data.scenarioCompletion }}</p><h4>练习总结</h4><p>{{ report.data.summary }}</p>
            <h4>值得保留的表达</h4><p v-for="s in report.data.strengths" :key="s">{{ s }}</p>
            <h4>表达改进</h4><p v-if="!report.data.corrections?.length">本次没有需要修改的表达。</p>
            <blockquote v-for="c in report.data.corrections" :key="c.messageId + c.revised"><strong>{{ c.type }}</strong><p>原句 · {{ c.original }}</p><p>建议 · {{ c.revised }}</p><small>{{ c.explanation }}</small></blockquote>
            <h4>下次练习目标</h4><p v-for="s in report.data.nextGoals" :key="s">{{ s }}</p>
          </template>
        </div>
      </article>
      <article class="panel"><h2 class="panel-title">历史练习</h2><div class="panel-body coach-history"><small v-if="!history.length">暂无练习记录</small><button v-for="h in history" :key="h.sessionId" class="secondary" :disabled="busy" @click="select(h)">{{ h.scenarioName }} · {{ String(h.startedAt).replace('T',' ').slice(0,16) }} · {{ h.status === 'ACTIVE' ? '继续练习' : '查看复盘' }}</button></div></article>
    </template>
  </section>
</template>

<style scoped>
.dialogue-scenarios > .small-action { margin: 0 1.2rem 1rem }
.dialogue-turn p { white-space: pre-wrap; overflow-wrap: anywhere }
.dialogue-turn.learner { margin-inline-start: 12%; background: #eff6fb }
.coach-actions, .coach-history { display: flex; gap: .6rem; flex-wrap: wrap }
[role="alert"] { color: #923c24 }
</style>
