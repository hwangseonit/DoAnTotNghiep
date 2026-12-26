import process from 'node:process'
import { mergeConfig } from 'vite'
import baseConfig from './vite.config'

// Main local release: separate from the acceptance configuration on 18080.
const target = 'http://127.0.0.1:8080'
for (const key of Object.keys(process.env)) {
  if (key.startsWith('VITE_')) delete process.env[key]
}
const local = {
  VITE_API_BASE_URL: target,
  VITE_WS_BASE_URL: `${target}/ws`,
  VITE_D8PKG_ENABLED: 'true',
  VITE_D8PKG_MODE: 'http',
  VITE_D8PKG_PROFILE: 'local-release',
  VITE_D8PKG_API_BASE_URL: target,
  VITE_D8PKG_ACCEPTANCE_ORIGIN: '',
  VITE_D8PKG_MOCK_METHODS: '',
  VITE_D8PKG_BLOCKED_ORIGINS: '',
  VITE_D8PKG_SLOT_ADMIN: 'false',
}

export default mergeConfig(baseConfig, {
  envDir: false,
  define: Object.fromEntries(Object.entries(local).map(([key, value]) => [
    `import.meta.env.${key}`, JSON.stringify(value),
  ])),
  server: { host: '127.0.0.1', port: 5174, strictPort: true, open: false },
})
