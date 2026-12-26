import path from 'path'
import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react-swc'

// D8-R2-FE-fix2: cấu hình DOM test riêng (jsdom + React Testing Library), không ảnh hưởng vite.config.ts dùng cho dev/build.
// envDir: false → không nạp bất kỳ file .env* nào. Chỉ chạy file *.dom.test.ts(x); các file *.test.ts khác chạy bằng
// `node --test` (node:test) nên không đưa vào đây.
export default defineConfig({
  plugins: [react()],
  envDir: false,
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  define: {
    global: 'globalThis',
  },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.dom.test.{ts,tsx}'],
    setupFiles: ['./src/test/dom-setup.ts'],
    restoreMocks: true,
  },
})
