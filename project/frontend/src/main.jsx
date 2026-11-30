import React from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter, Link, Route, Routes } from 'react-router-dom'
import CaseList from './pages/CaseList.jsx'
import CaseNew from './pages/CaseNew.jsx'
import CaseDetail from './pages/CaseDetail.jsx'
import AnalysisPage from './pages/AnalysisPage.jsx'
import './style.css'

function App() {
  return (
    <BrowserRouter>
      <header className="top">
        <Link to="/" className="brand">품질사례 원인조사 지원</Link>
        <nav>
          <Link to="/">사례 목록</Link>
          <Link to="/cases/new">신규 문제 등록</Link>
        </nav>
      </header>
      <main>
        <Routes>
          <Route path="/" element={<CaseList />} />
          <Route path="/cases/new" element={<CaseNew />} />
          <Route path="/cases/:id" element={<CaseDetail />} />
          <Route path="/cases/:id/analysis" element={<AnalysisPage />} />
        </Routes>
      </main>
    </BrowserRouter>
  )
}

ReactDOM.createRoot(document.getElementById('root')).render(<App />)
