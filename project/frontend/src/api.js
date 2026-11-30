// Spring API 호출. 실패하면 서버의 ProblemDetail.detail을 메시지로 던진다
async function request(method, path, body) {
  const res = await fetch('/api' + path, {
    method,
    headers: body ? { 'Content-Type': 'application/json' } : undefined,
    body: body ? JSON.stringify(body) : undefined,
  })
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
