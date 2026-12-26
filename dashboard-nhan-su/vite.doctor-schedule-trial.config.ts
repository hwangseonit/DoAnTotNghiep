import { mergeConfig } from 'vite'
import baseConfig from './vite.config'

// Separate manual acceptance launcher: never loads dotenv or defaults to port 8080.
const target = 'http://127.0.0.1:18080'
const trial = {
  VITE_API_BASE_URL: target,
  VITE_WS_BASE_URL: `${target}/ws`,
  VITE_D8PKG_ENABLED: 'true',
  VITE_D8PKG_MODE: 'http',
  VITE_D8PKG_PROFILE: 'acceptance',
  VITE_D8PKG_ACCEPTANCE_ORIGIN: target,
  VITE_D8PKG_API_BASE_URL: target,
  VITE_D8PKG_MOCK_METHODS: '',
  VITE_D8PKG_BLOCKED_ORIGINS: '',
  VITE_D8PKG_SLOT_ADMIN: 'false',
}

export default mergeConfig(baseConfig, {
  envDir: false,
  define: Object.fromEntries(Object.entries(trial).map(([key, value]) => [
    `import.meta.env.${key}`, JSON.stringify(value),
  ])),
  server: { host: '127.0.0.1', port: 15174, strictPort: true, open: false },
})
