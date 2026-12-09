// 管理端独立的登录态存储：与主前端（screenroom-user）隔离，避免互相顶掉。
const STORAGE_KEY = 'screenroom-admin-user'
const AUTH_EXPIRED_EVENT = 'screenroom-admin:auth-expired'

export function getStoredAdmin() {
  try {
    return JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null')
  } catch {
    return null
  }
}

export function setStoredAdmin(admin) {
  if (admin) localStorage.setItem(STORAGE_KEY, JSON.stringify(admin))
  else localStorage.removeItem(STORAGE_KEY)
}

export function clearStoredAdmin() {
  localStorage.removeItem(STORAGE_KEY)
}

export async function adminFetch(path, options = {}) {
  const admin = getStoredAdmin()
  const headers = { ...(options.headers || {}) }
  if (admin?.token) headers.Authorization = `Bearer ${admin.token}`
  const hasBody = options.body !== undefined && options.body !== null
  const hasContentType = Object.keys(headers).some(key => key.toLowerCase() === 'content-type')
  if (hasBody && !(typeof FormData !== 'undefined' && options.body instanceof FormData) && !hasContentType) {
    headers['Content-Type'] = 'application/json'
  }
  const response = await fetch(path, { ...options, headers })
  if (response.status === 401 && !path.includes('/admin/login')) {
    clearStoredAdmin()
    window.dispatchEvent(new CustomEvent(AUTH_EXPIRED_EVENT))
  }
  return response
}

export async function adminJson(path, options = {}) {
  const response = await adminFetch(path, options)
  const text = await response.text()
  let data = {}
  try { data = text ? JSON.parse(text) : {} } catch { /* 非 JSON 响应保留空对象 */ }
  if (!response.ok) throw new Error(data.message || data.error || `请求失败（HTTP ${response.status}）`)
  return data
}

export function onAuthExpired(handler) {
  window.addEventListener(AUTH_EXPIRED_EVENT, handler)
  return () => window.removeEventListener(AUTH_EXPIRED_EVENT, handler)
}
