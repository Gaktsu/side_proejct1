import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api, formatDate } from '../api.js'

const EMPTY_RESULT = { inspectionItem: '', inspectionMethod: '', numericValue: '', textValue: '', unit: '', resultStatus: 'PASS' }

// 3) 품질사례 상세: 기본 정보 + 검사 결과, 추가 검사결과 입력, AI 분석 시작
export default function CaseDetail() {
  const { id } = useParams()
  const navigate = useNavigate()
  const [detail, setDetail] = useState(null)
  const [names, setNames] = useState({})
  const [hasAnalysis, setHasAnalysis] = useState(false)
  const [result, setResult] = useState(EMPTY_RESULT)
  const [error, setError] = useState(null)

  const load = async () => {
    try {
      const d = await api.get(`/quality-cases/${id}`)
      setDetail(d)
      const [product, process, equipment] = await Promise.all([
        api.get(`/products/${d.productId}`),
        api.get(`/processes/${d.processId}`),
        d.equipmentId ? api.get(`/equipments/${d.equipmentId}`) : null,
      ])
      setNames({ product: product.name, process: process.name, equipment: equipment?.name })
      setHasAnalysis(await api.get(`/quality-cases/${id}/analysis`).then(() => true, () => false))
    } catch (e) {
      setError(e.message)
    }
  }

  useEffect(() => { load() }, [id])

  const startAnalysis = async () => {
    try {
      await api.post(`/quality-cases/${id}/analyses`)
    } catch (e) {
      if (e.status !== 409) return setError(e.message) // 409 = 이미 진행 중 → 그 분석을 보러 간다
    }
    navigate(`/cases/${id}/analysis`)
  }

  const addResult = async (e) => {
    e.preventDefault()
    try {
      await api.post(`/quality-cases/${id}/inspection-results`, {
        ...result,
        numericValue: result.numericValue === '' ? null : Number(result.numericValue),
        textValue: result.textValue || null,
        inspectionMethod: result.inspectionMethod || null,
        unit: result.unit || null,
      })
      setResult(EMPTY_RESULT)
      load()
    } catch (err) {
      setError(err.message)
    }
  }

  if (!detail) return error ? <p className="error">{error}</p> : <p>불러오는 중…</p>
  const setR = (key) => (e) => setResult((r) => ({ ...r, [key]: e.target.value }))
  const open = detail.status === 'OPEN'

  return (
    <section>
      <div className="toolbar">
        <h2>{detail.title} <span className={`badge ${detail.status}`}>{detail.status}</span></h2>
        {open && <button onClick={startAnalysis}>{hasAnalysis ? 'AI 분석 결과 보기' : 'AI 분석 시작'}</button>}
        {open && hasAnalysis && <button className="secondary" onClick={() => navigate(`/cases/${id}/analysis`)}>담당자 판단</button>}
      </div>
      {error && <p className="error">{error}</p>}

      <dl className="info">
        <dt>사례번호</dt><dd>{detail.caseCode}</dd>
        <dt>제품 / 공정 / 설비</dt><dd>{names.product} / {names.process} / {names.equipment ?? '-'}</dd>
        <dt>LOT</dt><dd>{detail.lotNo}</dd>
        <dt>발생일시</dt><dd>{formatDate(detail.occurredAt)}</dd>
        <dt>생산 / 불량 수량</dt><dd>{detail.productionQuantity} / {detail.defectQuantity}</dd>
        <dt>불량 유형</dt><dd>{detail.defectType}</dd>
        <dt>문제 내용</dt><dd className="pre">{detail.problemDescription}</dd>
        {!open && <>
          <dt>확정 원인</dt><dd className="pre">{detail.rootCause}</dd>
          <dt>조치 내용</dt><dd className="pre">{detail.correctiveAction}</dd>
          <dt>처리 결과</dt><dd className="pre">{detail.resultSummary ?? '-'}</dd>
        </>}
      </dl>

      <h3>검사 결과</h3>
      {detail.inspectionResults.length === 0 ? <p className="muted">등록된 검사 결과가 없습니다.</p> : (
        <table>
          <thead><tr><th>검사 항목</th><th>방법</th><th>측정값</th><th>판정</th><th>등록</th></tr></thead>
          <tbody>
            {detail.inspectionResults.map((r) => (
              <tr key={r.id}>
                <td>{r.inspectionItem}</td><td>{r.inspectionMethod ?? '-'}</td>
                <td>{r.numericValue ?? ''}{r.unit ? ` ${r.unit}` : ''} {r.textValue ?? ''}</td>
                <td><span className={`badge ${r.resultStatus}`}>{r.resultStatus}</span></td>
                <td>{formatDate(r.createdAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      <form className="inline-form" onSubmit={addResult}>
        <input required placeholder="검사 항목" value={result.inspectionItem} onChange={setR('inspectionItem')} />
        <input placeholder="방법" value={result.inspectionMethod} onChange={setR('inspectionMethod')} />
        <input type="number" step="any" placeholder="측정값" value={result.numericValue} onChange={setR('numericValue')} />
        <input placeholder="단위" value={result.unit} onChange={setR('unit')} />
        <input placeholder="문자값 (측정값 대신)" value={result.textValue} onChange={setR('textValue')} />
        <select value={result.resultStatus} onChange={setR('resultStatus')}>
          <option value="PASS">PASS</option><option value="FAIL">FAIL</option>
        </select>
        <button>검사 결과 추가</button>
      </form>
      <p><Link to="/">← 목록으로</Link></p>
    </section>
  )
}
