// Route /admin/specialty-services: cờ D8-PKG tắt → 404; bật nhưng không phải ADMIN → 404 (không hiện nút bật/tắt); ADMIN → cho qua.
import { afterEach, describe, expect, it, vi } from 'vitest'

async function loadRoute(role: string | undefined) {
  vi.resetModules()
  const { useAuthStore } = await import('@/stores/auth-store')
  useAuthStore.setState({ user: role ? ({ id: 1, role } as never) : null, isAuthenticated: Boolean(role) } as never)
  const mod = await import('@/routes/_authenticated/admin/specialty-services.tsx')
  // beforeLoad của route không dùng tham số; gọi qua kiểu lỏng như test cờ D8
  const guard = mod.Route.options.beforeLoad as unknown as (ctx: object) => unknown
  return () => guard({})
}

const notFoundOf = (fn: () => unknown): boolean => {
  try {
    fn()
  } catch (e) {
    return (e as { isNotFound?: boolean }).isNotFound === true
  }
  return false
}

afterEach(() => vi.unstubAllEnvs())

describe('route /admin/specialty-services', () => {
  it('cờ tắt: 404 kể cả ADMIN', { timeout: 60000 }, async () => {
    vi.stubEnv('VITE_D8PKG_ENABLED', '')
    const { UserRole } = await import('@/types/auth')
    const route = await loadRoute(UserRole.ADMIN)
    expect(notFoundOf(() => route())).toBe(true)
  })

  it('cờ bật: lễ tân, bác sĩ, bệnh nhân hoặc chưa đăng nhập → 404; ADMIN → cho qua', { timeout: 60000 }, async () => {
    vi.stubEnv('VITE_D8PKG_ENABLED', 'true')
    const { UserRole } = await import('@/types/auth')
    // BENH_NHAN không có trong UserRole của dashboard: thử bằng chuỗi thô như dữ liệu từ máy chủ
    for (const role of [UserRole.LE_TAN, UserRole.BAC_SI, 'BENH_NHAN', undefined]) {
      const route = await loadRoute(role)
      expect(notFoundOf(() => route()), String(role)).toBe(true)
    }
    const admin = await loadRoute(UserRole.ADMIN)
    expect(() => admin()).not.toThrow()
  })
})
