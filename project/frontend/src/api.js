// 로그인 정보는 탭을 닫으면 지워지는 sessionStorage에 둔다 (HTTP Basic 헤더 값 + 이름·역할)
const AUTH_KEY = 'auth'

export function getAuth() {
  try { return JSON.parse(sessionStorage.getItem(AUTH_KEY)) } catch { return null }
}

export function logout() {
  sessionStorage.removeItem(AUTH_KEY)
  window.location.href = '/login'
}

// 아이디·비밀번호로 /api/me를 불러 확인되면 저장한다. 틀리면 예외
export async function login(username, password) {
  const token = 'Basic ' + btoa(`${username}:${password}`)
  const res = await fetch('/api/me', { headers: { Authorization: token } })
  if (!res.ok) throw new Error(res.status === 401 ? '아이디 또는 비밀번호가 틀렸습니다.' : `${res.status} 오류`)
  const me = await res.json()
  sessionStorage.setItem(AUTH_KEY, JSON.stringify({ token, ...me }))
  return me
}

export const isApprover = () => getAuth()?.role === 'APPROVER'

// Spring API 호출. 401이면 로그인 화면으로, 그 밖의 실패는 서버의 ProblemDetail.detail을 메시지로 던진다
async function request(method, path, body) {
  const headers = { Authorization: getAuth()?.token ?? '' }
  if (body) headers['Content-Type'] = 'application/json'
  const res = await fetch('/api' + path, { method, headers, body: body ? JSON.stringify(body) : undefined })
  if (res.status === 401) return logout()
  const text = await res.text()
  const data = text ? JSON.parse(text) : null
  if (!res.ok) {
    const error = new Error(data?.detail || `${res.status} 오류`)
    error.status = res.status
    throw error
  }
  return data
}

export const api = {
  get: (path) => request('GET', path),
  post: (path, body) => request('POST', path, body),
}

export const formatDate = (value) => (value ? value.replace('T', ' ').slice(0, 16) : '-')
