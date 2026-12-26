import process from 'node:process'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Cấu hình chạy/nghiệm thu local: không nạp file dotenv, endpoint ghim về máy local.
// Dùng: npx vite --config vite.local.config.js  |  npx vite build --config vite.local.config.js
const LOCAL_ENV = {
  VITE_API_BASE_URL: 'http://127.0.0.1:18080/api',
  VITE_WS_BASE_URL: 'http://127.0.0.1:18080',
  VITE_AI_API_BASE_URL: 'http://127.0.0.1:18000',
  // Mục Gói Khám (trang /goi-kham) hiển thị cho bệnh nhân (quyết định 14/11/2026)
  VITE_D8PKG_ENABLED: 'true',
}

// Vite vẫn đọc biến VITE_* kế thừa từ tiến trình (ưu tiên cao hơn file env), kể cả khi envDir: false.
// File cấu hình được nạp trước bước đọc env, nên bỏ mọi VITE_* kế thừa rồi ghi giá trị ghim.
for (const key of Object.keys(process.env)) {
  if (key.startsWith('VITE_')) delete process.env[key]
}
Object.assign(process.env, LOCAL_ENV)

export default defineConfig({
  plugins: [react()],
  define: {
    global: 'window',
  },
  envDir: false,
  build: {
    // Tách khỏi bản build mặc định; nằm trong dist nên đã được .gitignore và ESLint bỏ qua
    outDir: 'dist/acceptance',
  },
})
