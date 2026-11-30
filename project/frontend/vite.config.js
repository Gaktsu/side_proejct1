import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// /api는 Spring(8080)으로 넘긴다 → 백엔드 CORS 설정 불필요. 컨테이너에서는 nginx가 같은 역할
export default defineConfig({
  plugins: [react()],
  server: { port: 5173, proxy: { '/api': process.env.API_URL || 'http://localhost:8080' } },
})
