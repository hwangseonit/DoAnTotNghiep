import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'

// Cấu hình test riêng, không ảnh hưởng vite.config.js dùng cho dev/build
export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.js'],
    include: ['src/**/*.test.{js,jsx}'],
    restoreMocks: true,
  },
})
