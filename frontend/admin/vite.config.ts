import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 백엔드 주소: 개발은 bootRun 8089 (구현 IM-343 A). /api/**만 넘겨 같은 출처로 둔다.
// 관리자 세션 쿠키 SHOP_ADMIN_SESSION과 CSRF 쿠키 SHOP_ADMIN_CSRF(SameSite=Strict, IM-123 A)가 그대로 실린다.
const backendUrl = process.env.BACKEND_URL ?? 'http://localhost:8089'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: backendUrl, changeOrigin: false },
      '/media': { target: backendUrl, changeOrigin: false }, // 상품 이미지 (로컬 저장소, IM-337 A)
    },
  },
})
