import { useState } from 'react'
import { login } from '../api.js'

// 가상 사용자 (ADR 0002 1단계). 비밀번호는 서버의 APP_USERS_PASSWORD (기본 1234)
const ACCOUNTS = [
  { username: 'member1', label: '팀원 1 (MEMBER)' },
  { username: 'member2', label: '팀원 2 (MEMBER)' },
  { username: 'approver1', label: '최종 담당자 (APPROVER)' },
]

export default function LoginPage() {
  const [username, setUsername] = useState('member1')
  const [password, setPassword] = useState('')
  const [error, setError] = useState(null)

  const submit = async (e) => {
    e.preventDefault()
    try {
      await login(username, password)
      window.location.href = '/' // 상단 메뉴(역할별)를 다시 그리도록 새로 불러온다
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <section className="login">
      <h2>로그인</h2>
      <form className="stack-form" onSubmit={submit}>
        <label>사용자
          <select value={username} onChange={(e) => setUsername(e.target.value)}>
            {ACCOUNTS.map((a) => <option key={a.username} value={a.username}>{a.label}</option>)}
          </select>
        </label>
        <label>비밀번호<input type="password" required value={password} onChange={(e) => setPassword(e.target.value)} /></label>
        {error && <p className="error">{error}</p>}
        <button>로그인</button>
        <p className="muted">팀원은 해결 확정 대신 승인 요청을 보내고, 최종 담당자가 승인합니다.</p>
      </form>
    </section>
  )
}
