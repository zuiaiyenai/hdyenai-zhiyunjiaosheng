import { multipart, request } from './api'

const PROJECTS_PATH = '/courseware/projects'

export async function listCoursewareProjects({ page = 0, size = 12 } = {}) {
  const data = await request(`${PROJECTS_PATH}?page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
  return {
    content: Array.isArray(data?.content) ? data.content : [],
    page: Number(data?.page) || 0,
    size: Number(data?.size) || size,
    hasNext: Boolean(data?.hasNext)
  }
}

export function getCoursewareProject(id) {
  return request(`${PROJECTS_PATH}/${encodeURIComponent(id)}`)
}

export function createCoursewareRequest(file) {
  return { path: PROJECTS_PATH, options: { method: 'POST', body: multipart([['file', file]]) } }
}

export function updateCoursewareScript(id, script) {
  return request(`${PROJECTS_PATH}/${encodeURIComponent(id)}/script`, {
    method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ script })
  })
}

export function optimizeCoursewareRequest(id, instruction) {
  return {
    path: `${PROJECTS_PATH}/${encodeURIComponent(id)}/optimize`,
    options: { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ instruction }) }
  }
}

export function generateCoursewareAudioRequest(id, settings) {
  return {
    path: `${PROJECTS_PATH}/${encodeURIComponent(id)}/audio`,
    options: { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(settings) }
  }
}

export function generateCoursewareVideoRequest(id) {
  return { path: `${PROJECTS_PATH}/${encodeURIComponent(id)}/video`, options: { method: 'POST' } }
}

export function uploadCoursewareAvatar(id, file) {
  return request(`${PROJECTS_PATH}/${encodeURIComponent(id)}/avatar`, {
    method: 'POST', body: multipart([['avatar', file]])
  })
}

export function downloadCoursewareArtifact(id, artifact) {
  return request(`${PROJECTS_PATH}/${encodeURIComponent(id)}/download/${encodeURIComponent(artifact)}`)
}
