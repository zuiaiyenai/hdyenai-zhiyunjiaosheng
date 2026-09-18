<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import AsyncTaskStatus from '../tasks/AsyncTaskStatus.vue'
import { useAsyncTask } from '../../composables/useAsyncTask'
import { requireSuccessfulTask } from '../../services/taskResults'
import {
  createCoursewareRequest, downloadCoursewareArtifact, generateCoursewareAudioRequest,
  generateCoursewareVideoRequest, getCoursewareProject, listCoursewareProjects,
  optimizeCoursewareRequest, updateCoursewareScript, uploadCoursewareAvatar
} from '../../services/courseware'

const props = defineProps({ connected: Boolean, voices: { type: Array, default: () => [] } })
const emit = defineEmits(['notify'])
const projects = ref([])
const selected = ref(null)
const loading = ref(false)
const page = ref(0)
const hasNext = ref(false)
const createFile = ref(null)
const instruction = ref('请优化讲稿结构、口语表达和课堂重点')
const script = ref('')
const avatar = ref(null)
const voice = ref('样本')
const speed = ref(1)
const pitch = ref(1)
const rhythm = ref(1)
const downloadUrl = ref('')
const createTask = useAsyncTask()
const optimizeTask = useAsyncTask()
const audioTask = useAsyncTask()
const videoTask = useAsyncTask()

const voiceOptions = computed(() => {
  const names = props.voices.map(item => item.voiceName).filter(Boolean)
  return [...new Set(['样本', '红豆生南国', ...names])]
})

async function loadProjects(targetPage = page.value) {
  if (!props.connected) return
  loading.value = true
  try {
    const data = await listCoursewareProjects({ page: targetPage, size: 12 })
    projects.value = data.content
    page.value = data.page
    hasNext.value = data.hasNext
    if (selected.value) {
      const latest = projects.value.find(item => item.id === selected.value.id)
      if (latest) setSelected(latest)
    }
  } catch (error) {
    emit('notify', error.message, true)
  } finally {
    loading.value = false
  }
}

function setSelected(project) {
  selected.value = project
  script.value = project.script || ''
  voice.value = project.voice || voice.value
  speed.value = project.speed || 1
  pitch.value = project.pitch || 1
  rhythm.value = project.rhythm || 1
}

async function openProject(project) {
  try { setSelected(await getCoursewareProject(project.id)) } catch (error) { emit('notify', error.message, true) }
}

async function refreshSelected() {
  if (!selected.value) return
  setSelected(await getCoursewareProject(selected.value.id))
  await loadProjects()
}

async function createProject() {
  if (!createFile.value) throw new Error('请选择 PPT 或 PPTX 课件')
  const { path, options } = createCoursewareRequest(createFile.value)
  const outcome = await createTask.submit(path, options, { fetchResult: false })
  requireSuccessfulTask(outcome, '课件创建')
  createFile.value = null
  await loadProjects(0)
  const project = projects.value.find(item => item.id === outcome.task.resultData)
  if (project) await openProject(project)
  emit('notify', '课件项目创建完成')
}

async function saveScript() {
  if (!selected.value) return
  setSelected(await updateCoursewareScript(selected.value.id, script.value))
  await loadProjects()
  emit('notify', '讲稿已保存')
}

async function optimize() {
  if (!selected.value) return
  const { path, options } = optimizeCoursewareRequest(selected.value.id, instruction.value)
  const outcome = await optimizeTask.submit(path, options, { fetchResult: false })
  requireSuccessfulTask(outcome, '讲稿优化')
  await refreshSelected()
  emit('notify', '讲稿优化完成')
}

async function generateAudio() {
  if (!selected.value) return
  const { path, options } = generateCoursewareAudioRequest(selected.value.id, {
    voice: voice.value, speed: +speed.value, pitch: +pitch.value, rhythm: +rhythm.value
  })
  const outcome = await audioTask.submit(path, options, { fetchResult: false })
  requireSuccessfulTask(outcome, '课件音频生成')
  await refreshSelected()
  emit('notify', '课件音频生成完成')
}

async function uploadAvatar() {
  if (!selected.value || !avatar.value) throw new Error('请选择虚拟形象图片')
  setSelected(await uploadCoursewareAvatar(selected.value.id, avatar.value))
  emit('notify', '虚拟形象已上传')
}

async function generateVideo() {
  if (!selected.value) return
  const { path, options } = generateCoursewareVideoRequest(selected.value.id)
  const outcome = await videoTask.submit(path, options, { fetchResult: false })
  requireSuccessfulTask(outcome, '课件视频生成')
  await refreshSelected()
  emit('notify', '录播课程生成完成')
}

async function download(artifact) {
  if (!selected.value) return
  try {
    const blob = await downloadCoursewareArtifact(selected.value.id, artifact)
    if (downloadUrl.value) URL.revokeObjectURL(downloadUrl.value)
    downloadUrl.value = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = downloadUrl.value
    anchor.download = `${selected.value.title || 'courseware'}-${artifact}`
    anchor.click()
  } catch (error) { emit('notify', error.message, true) }
}

async function run(action) {
  try { await action() } catch (error) { emit('notify', error.message, true) }
}

watch(() => props.connected, value => value ? loadProjects(0) : (projects.value = []), { immediate: true })
onBeforeUnmount(() => { if (downloadUrl.value) URL.revokeObjectURL(downloadUrl.value) })
defineExpose({ refresh: loadProjects })
</script>

<template>
  <section class="page courseware-workspace">
    <div class="page-heading compact-heading"><div><span class="eyebrow">Courseware Studio</span><h1>课件项目工作台</h1><p>从课件解析、讲稿编辑，到音频和录播视频的完整制作流程。</p></div><button class="secondary small-action" :disabled="loading" @click="loadProjects()">刷新项目</button></div>
    <div v-if="!connected" class="panel empty-state"><b>登录后使用课件工作台</b><small>项目、任务与成果均按当前用户隔离。</small></div>
    <template v-else>
      <article class="panel courseware-create"><label class="drop compact-drop"><span class="upload-icon">↑</span><b>{{ createFile?.name || '选择 PPT / PPTX 创建项目' }}</b><input type="file" accept=".ppt,.pptx" @change="createFile = $event.target.files?.[0] || null"></label><button class="primary small-action" :disabled="createTask.polling.value" @click="run(createProject)">创建课件项目</button><AsyncTaskStatus :task="createTask.task.value" :polling="createTask.polling.value" :error="createTask.error.value" @cancel="createTask.cancel" /></article>
      <div class="courseware-layout">
        <aside class="panel project-list"><div class="project-list-title"><h2>我的项目</h2><span>{{ projects.length }} 个</span></div><button v-for="project in projects" :key="project.id" :class="{ active: selected?.id === project.id }" @click="openProject(project)"><b>{{ project.title }}</b><small>{{ project.fileName }}</small><span class="status-pill" :class="`status-${String(project.status).toLowerCase()}`">{{ project.status }}</span></button><div v-if="!projects.length && !loading" class="empty-state"><b>暂无课件项目</b><small>从上方上传课件开始。</small></div><div class="pager"><button :disabled="page <= 0" @click="loadProjects(page - 1)">上一页</button><span>{{ page + 1 }}</span><button :disabled="!hasNext" @click="loadProjects(page + 1)">下一页</button></div></aside>
        <main v-if="selected" class="project-detail">
          <article class="panel project-overview"><div><span class="eyebrow">项目详情</span><h2>{{ selected.title }}</h2><p>{{ selected.fileName }} · 修订 {{ selected.revision }}</p></div><div class="artifact-badges"><span :class="{ ready: selected.audioReady }">音频</span><span :class="{ ready: selected.avatarReady }">形象</span><span :class="{ ready: selected.videoReady }">视频</span></div></article>
          <article class="panel"><h2 class="panel-title"><span>讲稿</span><small>保留当前版本并支持 AI 优化</small></h2><div class="panel-body"><textarea v-model="script" class="courseware-script"></textarea><div class="actions"><button class="secondary" @click="run(saveScript)">保存讲稿</button></div><div class="optimize-row"><input v-model="instruction" class="wide"><button class="primary small-action" :disabled="optimizeTask.polling.value" @click="run(optimize)">AI 优化</button></div><AsyncTaskStatus :task="optimizeTask.task.value" :polling="optimizeTask.polling.value" :error="optimizeTask.error.value" @cancel="optimizeTask.cancel" /></div></article>
          <div class="two">
            <article class="panel"><h2 class="panel-title">生成讲稿音频</h2><div class="panel-body"><select v-model="voice"><option v-for="name in voiceOptions" :key="name" :value="name">{{ name }}</option></select><div class="three parameter-grid"><label>语速<input v-model="speed" type="number" min="0.5" max="2" step="0.1"></label><label>音调<input v-model="pitch" type="number" min="0.5" max="2" step="0.1"></label><label>节奏<input v-model="rhythm" type="number" min="0.5" max="2" step="0.1"></label></div><button class="primary" :disabled="audioTask.polling.value" @click="run(generateAudio)">生成音频</button><AsyncTaskStatus :task="audioTask.task.value" :polling="audioTask.polling.value" :error="audioTask.error.value" @cancel="audioTask.cancel" /><button v-if="selected.audioReady" class="secondary" @click="download('audio')">下载音频</button></div></article>
            <article class="panel"><h2 class="panel-title">虚拟形象与视频</h2><div class="panel-body"><label class="drop compact-drop"><b>{{ avatar?.name || '选择教师形象图片' }}</b><input type="file" accept="image/*" @change="avatar = $event.target.files?.[0] || null"></label><button class="secondary" @click="run(uploadAvatar)">上传形象</button><button class="primary" :disabled="videoTask.polling.value || !selected.audioReady || !selected.avatarReady" @click="run(generateVideo)">生成录播视频</button><AsyncTaskStatus :task="videoTask.task.value" :polling="videoTask.polling.value" :error="videoTask.error.value" @cancel="videoTask.cancel" /><div class="actions"><button v-if="selected.videoReady" class="secondary" @click="download('video')">下载视频</button><button class="secondary" @click="download('package')">下载项目包</button></div></div></article>
          </div>
          <div v-if="selected.errorMessage" class="task-error"><b>项目处理失败</b><span>{{ selected.errorMessage }}</span></div>
        </main>
        <div v-else class="panel empty-state project-placeholder"><b>选择一个课件项目</b><small>查看并继续讲稿、音频、形象和视频制作。</small></div>
      </div>
    </template>
  </section>
</template>
