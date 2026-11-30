import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api, formatDate } from '../api.js'

const STATUS_TEXT = { PENDING: '승인 대기', APPROVED: '승인됨', REJECTED: '반려됨' }

// 최종 담당자용: 팀원의 해결 요청을 보고 승인(=그때 해결 확정) 또는 반려
export default function ApprovalsPage() {
  const [requests, setRequests] = useState(null)
  const [error, setError] = useState(null)

  const load = () => api.get('/change-requests').then(setRequests, (e) => setError(e.message))
  useEffect(() => { load() }, [])

  const approve = async (id) => {
    setError(null)
    try { await api.post(`/change-requests/${id}/approve`); load() } catch (e) { setError(e.message) }
  }

  const reject = async (id) => {
    const reason = window.prompt('반려 사유를 입력하세요')
    if (!reason) return
    setError(null)
    try { await api.post(`/change-requests/${id}/reject`, { reason }); load() } catch (e) { setError(e.message) }
  }

  if (!requests) return error ? <p className="error">{error}</p> : <p>불러오는 중…</p>
  const pending = requests.filter((r) => r.status === 'PENDING')
  const done = requests.filter((r) => r.status !== 'PENDING')

  const card = (r) => (
    <div key={r.id} className={`request ${r.status}`}>
      <div className="toolbar">
        <strong><Link to={`/cases/${r.qualityCaseId}`}>{r.caseTitle}</Link></strong>
        <span className="muted">{r.caseCode} · 요청 {r.requestedBy} · {formatDate(r.createdAt)}</span>
        <span className={`badge ${r.status}`}>{STATUS_TEXT[r.status]}</span>
      </div>
      <dl className="info">
        <dt>최종 원인</dt><dd className="pre">{r.payload.rootCause}</dd>
        <dt>조치 내용</dt><dd className="pre">{r.payload.correctiveAction}</dd>
        <dt>처리 결과</dt><dd className="pre">{r.payload.resultSummary ?? '-'}</dd>
        {r.decidedBy && <><dt>처리</dt><dd>{r.decidedBy} · {formatDate(r.decidedAt)}{r.rejectReason ? ` · 사유: ${r.rejectReason}` : ''}</dd></>}
      </dl>
      {r.status === 'PENDING' && (
        <div className="actions">
          <button onClick={() => approve(r.id)}>승인 (해결 확정)</button>
          <button className="secondary" onClick={() => reject(r.id)}>반려</button>
        </div>
      )}
    </div>
  )

  return (
    <section>
      <h2>승인 요청 <small>대기 {pending.length}건</small></h2>
      {error && <p className="error">{error}</p>}
      {pending.length === 0 ? <p className="muted">대기 중인 요청이 없습니다.</p> : pending.map(card)}
      {done.length > 0 && <><h3>처리한 요청</h3>{done.map(card)}</>}
    </section>
  )
}
