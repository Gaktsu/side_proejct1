import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api.js'

const EMPTY = {
  productId: '', processId: '', equipmentId: '', lotNo: '', occurredAt: '', defectType: '',
  productionQuantity: '', defectQuantity: '', title: '', problemDescription: '',
}

// 2) 신규 품질문제 등록. 공정을 고르면 그 공정의 설비만 보여준다. 검사 결과는 등록 뒤 상세 화면에서 추가
export default function CaseNew() {
  const navigate = useNavigate()
  const [form, setForm] = useState(EMPTY)
  const [products, setProducts] = useState([])
  const [processes, setProcesses] = useState([])
  const [equipments, setEquipments] = useState([])
  const [error, setError] = useState(null)
  const [saving, setSaving] = useState(false)
  const [drafting, setDrafting] = useState(false)

  useEffect(() => {
    Promise.all([api.get('/products'), api.get('/processes')])
      .then(([p, pr]) => { setProducts(p); setProcesses(pr) })
      .catch((e) => setError(e.message))
  }, [])

  useEffect(() => {
    setEquipments([])
    if (form.processId) api.get(`/processes/${form.processId}/equipments`).then(setEquipments).catch((e) => setError(e.message))
  }, [form.processId])

  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value, ...(key === 'processId' ? { equipmentId: '' } : {}) }))

  // 시연용: Claude가 과거 해결 사례 하나를 소재로 새 문제를 써서 입력란을 채운다 (저장은 등록 버튼으로)
  const fillSample = async () => {
    setDrafting(true)
    setError(null)
    try {
      const d = await api.post('/quality-cases/sample-draft')
      const str = (v) => (v == null ? '' : String(v))
      setForm({
        productId: str(d.productId), processId: str(d.processId), equipmentId: str(d.equipmentId), lotNo: d.lotNo,
        occurredAt: d.occurredAt.slice(0, 16), defectType: d.defectType, productionQuantity: str(d.productionQuantity),
        defectQuantity: str(d.defectQuantity), title: d.title, problemDescription: d.problemDescription,
      })
    } catch (err) {
      setError(err.message)
    } finally {
      setDrafting(false)
    }
  }

  const submit = async (e) => {
    e.preventDefault()
    setSaving(true)
    setError(null)
    try {
      const created = await api.post('/quality-cases', {
        ...form,
        productId: Number(form.productId),
        processId: Number(form.processId),
        equipmentId: form.equipmentId ? Number(form.equipmentId) : null,
        productionQuantity: Number(form.productionQuantity),
        defectQuantity: Number(form.defectQuantity),
      })
      navigate(`/cases/${created.id}`)
    } catch (err) {
      setError(err.message)
      setSaving(false)
    }
  }

  return (
    <section>
      <div className="toolbar">
        <h2>신규 품질문제 등록</h2>
        <button type="button" className="secondary" onClick={fillSample} disabled={drafting}>
          {drafting ? '작성 중… (수 초)' : '테스트 사례 자동 작성 (Claude)'}
        </button>
      </div>
      <form className="grid-form" onSubmit={submit}>
        <label>제품
          <select required value={form.productId} onChange={set('productId')}>
            <option value="">선택</option>
            {products.map((p) => <option key={p.id} value={p.id}>{p.name} ({p.productCode})</option>)}
          </select>
        </label>
        <label>공정
          <select required value={form.processId} onChange={set('processId')}>
            <option value="">선택</option>
            {processes.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select>
        </label>
        <label>설비 (선택)
          <select value={form.equipmentId} onChange={set('equipmentId')} disabled={!form.processId}>
            <option value="">없음</option>
            {equipments.map((eq) => <option key={eq.id} value={eq.id}>{eq.name}</option>)}
          </select>
        </label>
        <label>LOT<input required maxLength={100} value={form.lotNo} onChange={set('lotNo')} /></label>
        <label>발생일시<input required type="datetime-local" value={form.occurredAt} onChange={set('occurredAt')} /></label>
        <label>불량 유형<input required maxLength={50} value={form.defectType} onChange={set('defectType')} /></label>
        <label>생산 수량<input required type="number" min="0" value={form.productionQuantity} onChange={set('productionQuantity')} /></label>
        <label>불량 수량<input required type="number" min="0" value={form.defectQuantity} onChange={set('defectQuantity')} /></label>
        <label className="wide">제목<input required maxLength={200} value={form.title} onChange={set('title')} /></label>
        <label className="wide">문제 설명
          <textarea required rows={5} value={form.problemDescription} onChange={set('problemDescription')} />
        </label>
        {error && <p className="error wide">{error}</p>}
        <div className="wide"><button disabled={saving}>{saving ? '등록 중…' : '등록'}</button></div>
      </form>
    </section>
  )
}
