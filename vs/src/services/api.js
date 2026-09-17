import { reactive } from 'vue'

const apiBaseUrl = (import.meta.env.VITE_API_BASE_URL || '/api').replace(/\/$/, '')
const wsBaseUrl = (import.meta.env.VITE_WS_BASE_URL || '/ws').replace(/\/$/, '')

export const connection = reactive({
  baseUrl: apiBaseUrl,
  token: '',
  userId: null,
  username: '访客',
  role: null,
  authRequired: false
})

let refreshPromise = null

export function saveConnection(data) {
  connection.token = data.accessToken || data.token || ''
  connection.userId = data.userId ?? null
  connection.username = data.username || '访客'
  connection.role = data.role || null
  connection.authRequired = false
}

export function clearConnection() {
  connection.token = ''
  connection.userId = null
  connection.username = '访客'
  connection.role = null
}

export function webSocketUrl(path = '') {
  const suffix = path ? `/${path.replace(/^\//, '')}` : ''
  if (/^wss?:\/\//i.test(wsBaseUrl)) return `${wsBaseUrl}${suffix}`
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  const basePath = wsBaseUrl.startsWith('/') ? wsBaseUrl : `/${wsBaseUrl}`
  return `${protocol}//${window.location.host}${basePath}${suffix}`
}

async function fetchApi(path, options = {}, retryAfterRefresh = true) {
  const headers = { ...(options.headers || {}) }
  if (connection.token) headers.Authorization = `Bearer ${connection.token}`
  const response = await fetch(`${connection.baseUrl}${path}`, {
    ...options,
    headers,
    credentials: 'include'
  })
  if (response.status === 401 && retryAfterRefresh && !path.startsWith('/auth/')) {
    const problem = await readProblem(response)
    if (problem.errorCode === 'TOKEN_EXPIRED') {
      await refreshAccessToken()
      return fetchApi(path, options, false)
    }
    throw problem
  }
  return response
}

async function readProblem(response) {
  const raw = await response.text()
  let data = {}
  try { data = JSON.parse(raw) } catch {}
  const error = new Error(data.message || data.msg || raw || `请求失败：${response.status}`)
  error.status = response.status
  error.errorCode = data.errorCode || data.code
  return error
}

async function requireSuccess(response) {
  if (!response.ok) throw await readProblem(response)
  return response
}

export async function refreshAccessToken() {
  if (!refreshPromise) {
    refreshPromise = (async () => {
      const response = await fetch(`${connection.baseUrl}/auth/refresh`, {
        method: 'POST',
        credentials: 'include'
      })
      if (!response.ok) throw await readProblem(response)
      const data = await response.json()
      saveConnection(data)
      return data
    })().catch(error => {
      clearConnection()
      connection.authRequired = true
      throw error
    }).finally(() => {
      refreshPromise = null
    })
  }
  return refreshPromise
}

export async function restoreSession() {
  try {
    await refreshAccessToken()
    return true
  } catch {
    return false
  }
}

export async function logout() {
  try {
    await fetch(`${connection.baseUrl}/auth/logout`, {
      method: 'POST',
      credentials: 'include'
    })
  } finally {
    clearConnection()
    connection.authRequired = true
  }
}

export async function request(path, options = {}) {
  const response = await requireSuccess(await fetchApi(path, options))
  if (response.status === 204) return null
  const type = response.headers.get('content-type') || ''
  if (type.includes('json')) return response.json()
  if (type.includes('audio') || type.includes('video') || type.includes('octet-stream')) return response.blob()
  return response.text()
}

export async function streamRequest(path, options = {}) {
  return requireSuccess(await fetchApi(path, options))
}

export function multipart(entries) {
  const data = new FormData()
  entries.forEach(([key, value]) => data.append(key, value))
  return data
}
