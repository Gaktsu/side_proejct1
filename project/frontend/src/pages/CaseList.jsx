import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api, formatDate } from '../api.js'

// 1) 품질사례 목록: 사례번호, 제품명, 불량유형, 제목, 발생일, 상태 (서버 목록은 페이징 없음)
export default function CaseList() {
  const [cases, setCases] = useState(null)
  const [products, setProducts] = useState({})
  const [status, setStatus] = useState('ALL')
  const [keyword, setKeyword] = useState('')
  const [error, setError] = useState(null)

  useEffect(() => {
    Promise.all([api.get('/quality-cases'), api.get('/products')])
      .then(([caseList, productList]) => {
        setCases([...caseList].sort((a, b) => b.id - a.id))
        setProducts(Object.fromEntries(productList.map((p) => [p.id, p.name])))
      })
      .catch((e) => setError(e.message))
  }, [])

  if (error) return <p className="error">{error}</p>
  if (!cases) return <p>불러오는 중…</p>

  const shown = cases.filter((c) =>
    (status === 'ALL' || c.status === status) &&
    (!keyword || c.title.includes(keyword) || c.defectType.includes(keyword)))

  return (
    <section>
      <div className="toolbar">
        <h2>품질사례 목록 <small>{shown.length}건</small></h2>
        <select value={status} onChange={(e) => setStatus(e.target.value)}>
          <option value="ALL">전체 상태</option>
          <option value="OPEN">OPEN (미해결)</option>
          <option value="RESOLVED">RESOLVED (해결)</option>
        </select>
        <input placeholder="제목·불량유형 검색" value={keyword} onChange={(e) => setKeyword(e.target.value)} />
      </div>
      <table>
        <thead>
          <tr><th>사례번호</th><th>제품명</th><th>불량유형</th><th>제목</th><th>발생일</th><th>상태</th></tr>
        </thead>
        <tbody>
          {shown.map((c) => (
            <tr key={c.id}>
              <td><Link to={`/cases/${c.id}`}>{c.caseCode}</Link></td>
              <td>{products[c.productId] ?? c.productId}</td>
              <td>{c.defectType}</td>
              <td><Link to={`/cases/${c.id}`}>{c.title}</Link></td>
              <td>{formatDate(c.occurredAt)}</td>
              <td><span className={`badge ${c.status}`}>{c.status}</span></td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}
