import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api } from '../api.js'

const IN_PROGRESS = ['PENDING', 'SEARCHING', 'CANDIDATES_READY', 'ANALYZING']
const STATUS_TEXT = {
  PENDING: '대기 중', SEARCHING: '유사 사례 검색 중', CANDIDATES_READY: '유사 사례 준비됨 · AI 분석 대기',
  ANALYZING: 'AI가 원인 후보를 정리하는 중 (1~3분)', COMPLETED: '분석 완료',
  NO_CANDIDATES: '근거로 쓸 유사 사례가 없습니다', FAILED: '분석 실패',
}
const INVALID_TEXT = { DELETED: '삭제됨', NOT_RESOLVED: '미해결', STALE_VERSION: '수정됨(재적재 전)' }

// 4) AI 분석 결과 + 담당자 판단. AI 영역과 담당자 영역을 나눠 보여준다. 진행 중이면 5초마다 다시 조회 (SSE 대신)
export default function AnalysisPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const [target, setTarget] = useState(null)
  const [analysis, setAnalysis] = useState(undefined) // undefined: 로딩, null: 분석 없음
  const [form, setForm] = useState({ rootCause: '', correctiveAction: '', resultSummary: '' })
  const [error, setError] = useState(null)

  const loadAnalysis = () => api.get(`/quality-cases/${id}/analysis`)
    .then(setAnalysis, (e) => (e.status === 404 ? setAnalysis(null) : setError(e.message)))

  useEffect(() => {
    api.get(`/quality-cases/${id}`).then(setTarget, (e) => setError(e.message))
    loadAnalysis()
  }, [id])

  useEffect(() => {
    if (!analysis || !IN_PROGRESS.includes(analysis.status)) return
    const timer = setInterval(loadAnalysis, 5000)
    return () => clearInterval(timer)
  }, [analysis?.status])

  const start = async () => {
    setError(null)
    try { await api.post(`/quality-cases/${id}/analyses`) } catch (e) { if (e.status !== 409) return setError(e.message) }
    loadAnalysis()
  }

  const resolve = async (e) => {
    e.preventDefault()
    try {
      await api.post(`/quality-cases/${id}/resolve`, { ...form, resultSummary: form.resultSummary || null })
      navigate(`/cases/${id}`)
    } catch (err) {
      setError(err.message)
    }
  }

  if (!target || analysis === undefined) return error ? <p className="error">{error}</p> : <p>불러오는 중…</p>
  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }))
  const running = analysis && IN_PROGRESS.includes(analysis.status)
  const done = analysis && !running

  return (
    <section>
      <h2><Link to={`/cases/${id}`}>{target.title}</Link> <span className={`badge ${target.status}`}>{target.status}</span></h2>
      {error && <p className="error">{error}</p>}

      <div className="split">
        <div className="panel ai">
          <h3>AI 영역 <small>참고용 · 원인을 확정하지 않습니다</small></h3>
          {!analysis && <p>아직 분석하지 않았습니다. <button onClick={start} disabled={target.status !== 'OPEN'}>AI 분석 시작</button></p>}
          {analysis && <p className={`status ${analysis.status}`}>{running && <span className="spinner" />}{STATUS_TEXT[analysis.status]}
            {done && target.status === 'OPEN' && <button className="secondary small" onClick={start}>다시 분석</button>}</p>}
          {analysis?.errorMessage && <p className="error small-text">{analysis.errorMessage}</p>}

          {analysis?.aiRootCauseCandidates && <>
            <h4>원인 후보</h4>
            <ul>{analysis.aiRootCauseCandidates.map((t, i) => <li key={i}>{t}</li>)}</ul>
            <h4>추가 확인사항</h4>
            <ul>{analysis.aiCheckItems.map((t, i) => <li key={i}>{t}</li>)}</ul>
            <h4>요약</h4>
            <p>{analysis.aiSummary}</p>
          </>}

          {analysis?.candidates?.length > 0 && <>
            <h4>유사 과거 사례</h4>
            <table className="compact">
              <thead><tr><th>순위</th><th>사례</th><th>유사도</th><th></th></tr></thead>
              <tbody>
                {analysis.candidates.map((c) => (
                  <tr key={c.qdrantRank} className={c.invalidReason ? 'invalid' : ''}>
                    <td>{c.qdrantRank}</td>
                    <td><Link to={`/cases/${c.qualityCaseId}`} target="_blank">{c.title}</Link></td>
                    <td>{Number(c.vectorScore).toFixed(3)}</td>
                    <td>{c.invalidReason ? INVALID_TEXT[c.invalidReason] : ''}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>}
        </div>

        <div className="panel human">
          <h3>담당자 영역</h3>
          {target.status === 'OPEN' ? (
            <form className="stack-form" onSubmit={resolve}>
              <label>최종 원인<textarea required rows={3} value={form.rootCause} onChange={set('rootCause')} /></label>
              <label>조치 내용<textarea required rows={3} value={form.correctiveAction} onChange={set('correctiveAction')} /></label>
              <label>처리 결과<textarea rows={2} value={form.resultSummary} onChange={set('resultSummary')} /></label>
              <button>해결 사례 확정</button>
              <p className="muted">확정하면 이 사례가 과거 사례로 저장되어 이후 검색에 쓰입니다.</p>
            </form>
          ) : (
            <dl className="info">
              <dt>최종 원인</dt><dd className="pre">{target.rootCause}</dd>
              <dt>조치 내용</dt><dd className="pre">{target.correctiveAction}</dd>
              <dt>처리 결과</dt><dd className="pre">{target.resultSummary ?? '-'}</dd>
            </dl>
          )}
        </div>
      </div>
    </section>
  )
}
