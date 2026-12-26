import process from 'node:process'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Patient UI for the isolated candidate; keep vite.local.config.js unchanged.
const TRIAL_ENV = {
  VITE_API_BASE_URL: 'http://127.0.0.1:18080/api',
  VITE_WS_BASE_URL: 'http://127.0.0.1:18080',
  VITE_AI_API_BASE_URL: 'http://127.0.0.1:8000',
  VITE_D8PKG_ENABLED: 'true',
}

for (const key of Object.keys(process.env)) {
  if (key.startsWith('VITE_')) delete process.env[key]
}
Object.assign(process.env, TRIAL_ENV)

export default defineConfig({
  plugins: [react()],
  define: { global: 'window' },
  envDir: false,
  server: { host: '127.0.0.1', port: 15173, strictPort: true, open: false },
})
