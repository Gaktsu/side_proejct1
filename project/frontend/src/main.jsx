import React from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter, Link, Navigate, Route, Routes } from 'react-router-dom'
import { getAuth, isApprover, logout } from './api.js'
import CaseList from './pages/CaseList.jsx'
import CaseNew from './pages/CaseNew.jsx'
import CaseDetail from './pages/CaseDetail.jsx'
import AnalysisPage from './pages/AnalysisPage.jsx'
import LoginPage from './pages/LoginPage.jsx'
import ApprovalsPage from './pages/ApprovalsPage.jsx'
import './style.css'

// 로그인 안 했으면 로그인 화면으로
const Private = ({ children }) => (getAuth() ? children : <Navigate to="/login" replace />)

function App() {
  const auth = getAuth()
  return (
    <BrowserRouter>
      <header className="top">
        <Link to="/" className="brand">품질사례 원인조사 지원</Link>
        {auth && (
          <nav>
            <Link to="/">사례 목록</Link>
            <Link to="/cases/new">신규 문제 등록</Link>
            {isApprover() && <Link to="/approvals">승인 요청</Link>}
          </nav>
        )}
        {auth && (
          <div className="user">
            {auth.username} <span className="badge">{auth.role}</span>
            <button className="secondary small" onClick={logout}>로그아웃</button>
          </div>
        )}
      </header>
      <main>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/" element={<Private><CaseList /></Private>} />
          <Route path="/cases/new" element={<Private><CaseNew /></Private>} />
          <Route path="/cases/:id" element={<Private><CaseDetail /></Private>} />
          <Route path="/cases/:id/analysis" element={<Private><AnalysisPage /></Private>} />
          <Route path="/approvals" element={<Private><ApprovalsPage /></Private>} />
        </Routes>
      </main>
    </BrowserRouter>
  )
}

ReactDOM.createRoot(document.getElementById('root')).render(<App />)
