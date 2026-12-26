import { describe, expect, it } from 'vitest'
import { LOCAL_RELEASE_ORIGIN, assertNotPkLocal, resolveBackendTarget, resolveD8Config } from './target'

const T = 'http://127.0.0.1:8081'

describe('đích backend của chế độ HTTP', () => {
  it('không có địa chỉ mặc định: thiếu hoặc rỗng → lỗi', () => {
    expect(() => resolveBackendTarget(undefined, T)).toThrow(/VITE_D8PKG_API_BASE_URL/)
    expect(() => resolveBackendTarget('   ', T)).toThrow(/VITE_D8PKG_API_BASE_URL/)
  })

  it('chặn pk_local: mọi dạng loopback ở cổng 8080, có hoặc không /api, hoa thường', () => {
    for (const bad of [
      'http://127.0.0.1:8080', 'http://localhost:8080', 'http://LOCALHOST:8080/', 'http://127.0.0.1:8080/api', 'http://[::1]:8080',
      'http://0.0.0.0:8080', 'http://127.0.0.2:8080', 'http://127.1.2.3:8080/api/',
    ]) {
      expect(() => resolveBackendTarget(bad, bad), bad).toThrow(/pk_local/)
      expect(() => assertNotPkLocal(bad, 'X'), bad).toThrow(/pk_local/)
    }
  })

  it('cho phép backend thử ở cổng khác hoặc máy khác', () => {
    for (const ok of ['http://127.0.0.1:8081', 'http://localhost:18080', 'http://localhost:8081/api', 'https://thu-nghiem.example.org', 'http://192.168.1.20:8080']) {
      const origin = new URL(ok).origin
      const t = resolveBackendTarget(ok, ok)
      expect(t.origin).toBe(origin)
      expect(t.apiBase).toBe(origin + '/api')
    }
  })

  it('cổng ngầm định không bị nhầm với 8080', () => {
    expect(resolveBackendTarget('http://localhost', 'http://localhost').origin).toBe('http://localhost')
    expect(resolveBackendTarget('https://localhost', 'https://localhost').origin).toBe('https://localhost')
  })

  it('URL sai dạng bị từ chối: không phải URL, giao thức lạ, có mật khẩu, query, đường dẫn khác /api', () => {
    for (const bad of ['khong-phai-url', 'ftp://127.0.0.1:8081', 'http://user:pw@127.0.0.1:8081', 'http://127.0.0.1:8081/?x=1', 'http://127.0.0.1:8081/v2', 'http://127.0.0.1:8081/api/extra']) {
      expect(() => resolveBackendTarget(bad, T), bad).toThrow()
    }
  })

  it('URL chung của ứng dụng (đăng nhập) phải đặt tường minh, không trỏ pk_local và cùng backend với API gói khám', () => {
    expect(() => resolveBackendTarget(T, undefined)).toThrow(/VITE_API_BASE_URL chưa đặt.*pk_local/)
    expect(() => resolveBackendTarget(T, 'http://localhost:8080')).toThrow(/VITE_API_BASE_URL trỏ vào pk_local/)
    expect(() => resolveBackendTarget(T, 'http://127.0.0.1:8082')).toThrow(/khác/)
    expect(resolveBackendTarget(T, T + '/api').origin).toBe(T) // web bệnh nhân khai kèm /api
  })

  it('danh sách chặn bổ sung theo origin', () => {
    expect(() => resolveBackendTarget('http://chung.example.org', 'http://chung.example.org', 'http://chung.example.org')).toThrow(/pk_local/)
    expect(resolveBackendTarget(T, T, 'http://chung.example.org').origin).toBe(T)
    expect(() => resolveBackendTarget(T, T, 'not a url')).toThrow(/VITE_D8PKG_BLOCKED_ORIGINS/)
  })

  it('thông báo lỗi chỉ nêu origin, không in mật khẩu hay query', () => {
    try {
      resolveBackendTarget('http://user:matkhau-bi-mat@127.0.0.1:8080', T)
    } catch (e) {
      expect(String((e as Error).message)).not.toContain('matkhau-bi-mat')
    }
  })
})


describe('hồ sơ cấu hình: phát hành và nghiệm thu', () => {
  const MAIN = 'https://phongkham.example.org'
  const base = { mode: 'http' as const, isProd: false, d8Url: T, appUrl: T }

  it('mock: cho dev/test, bị từ chối trong bản build phát hành; không được kèm biến hồ sơ', () => {
    expect(resolveD8Config({ mode: 'mock', isProd: false })).toEqual({ profile: null, target: null })
    expect(() => resolveD8Config({ mode: 'mock', isProd: true })).toThrow(/dữ liệu giả/)
    expect(() => resolveD8Config({ mode: 'mock', isProd: false, profile: 'release' })).toThrow(/chỉ dùng cùng/)
  })

  it('http: bắt buộc chọn hồ sơ release hoặc acceptance, giá trị khác bị từ chối', () => {
    for (const p of [undefined, '', 'prod', 'ACCEPTANCE', 'test']) expect(() => resolveD8Config({ ...base, profile: p }), String(p)).toThrow(/VITE_D8PKG_PROFILE/)
  })

  it('release: dùng backend chính (URL gói = URL đăng nhập, cùng origin), được chạy trong bản build; không được có biến nghiệm thu', () => {
    const cfg = resolveD8Config({ mode: 'http', isProd: true, profile: 'release', d8Url: MAIN, appUrl: MAIN + '/api' })
    expect(cfg.profile).toBe('release')
    expect(cfg.target).toEqual({ origin: MAIN, apiBase: MAIN + '/api' })
    expect(() => resolveD8Config({ mode: 'http', isProd: true, profile: 'release', d8Url: MAIN, appUrl: MAIN, acceptanceOrigin: T })).toThrow(/không được có VITE_D8PKG_ACCEPTANCE_ORIGIN/)
    expect(() => resolveD8Config({ mode: 'http', isProd: true, profile: 'release', d8Url: MAIN, appUrl: 'https://khac.example.org' })).toThrow(/cùng một backend/) // khác origin
    expect(() => resolveD8Config({ mode: 'http', isProd: true, profile: 'release', d8Url: 'http://127.0.0.1:8080', appUrl: 'http://127.0.0.1:8080' })).toThrow(/pk_local/) // vẫn chặn pk_local
  })

  it('acceptance: chỉ chạy ở dev server; cần khai origin backend thử và nó phải trùng URL gói + URL đăng nhập', () => {
    const ok = resolveD8Config({ ...base, profile: 'acceptance', acceptanceOrigin: T })
    expect(ok).toEqual({ profile: 'acceptance', target: { origin: T, apiBase: T + '/api' } })
    expect(() => resolveD8Config({ ...base, isProd: true, profile: 'acceptance', acceptanceOrigin: T })).toThrow(/dev server/)
    expect(() => resolveD8Config({ ...base, profile: 'acceptance' })).toThrow(/VITE_D8PKG_ACCEPTANCE_ORIGIN/)
    expect(() => resolveD8Config({ ...base, profile: 'acceptance', acceptanceOrigin: 'http://127.0.0.1:8082' })).toThrow(/khác backend thử đã khai/)
  })

  it('acceptance không thể trỏ backend chính: pk_local, origin bị chặn, hoặc khai nhầm origin chính đều bị từ chối', () => {
    for (const bad of ['http://127.0.0.1:8080', 'http://localhost:8080']) {
      expect(() => resolveD8Config({ mode: 'http', isProd: false, profile: 'acceptance', acceptanceOrigin: bad, d8Url: bad, appUrl: bad }), bad).toThrow(/pk_local/)
    }
    expect(() => resolveD8Config({ mode: 'http', isProd: false, profile: 'acceptance', acceptanceOrigin: MAIN, d8Url: MAIN, appUrl: MAIN, blockedOrigins: MAIN })).toThrow(/pk_local hoặc origin bị chặn/)
  })
})

describe('hồ sơ local-release: backend chính cục bộ ' + LOCAL_RELEASE_ORIGIN, () => {
  const L = 'http://127.0.0.1:8080'
  const ok = { mode: 'http' as const, isProd: false, profile: 'local-release', d8Url: L, appUrl: L }

  it('cấu hình đúng: cả URL gói và URL đăng nhập về 127.0.0.1:8080 (có hoặc không /api; dev và bản build)', () => {
    for (const isProd of [false, true]) {
      for (const [d8, app] of [[L, L], [L + '/api', L + '/api'], [L, L + '/api'], [L + '/', L]]) {
        const cfg = resolveD8Config({ ...ok, isProd, d8Url: d8, appUrl: app })
        expect(cfg, d8 + ' | ' + app).toEqual({ profile: 'local-release', target: { origin: L, apiBase: L + '/api' } })
      }
    }
    expect(LOCAL_RELEASE_ORIGIN).toBe(L)
  })

  it('thiếu hồ sơ hoặc gõ sai tên: bị từ chối, 8080 KHÔNG tự được phép', () => {
    for (const p of [undefined, '', 'local', 'localrelease', 'LOCAL-RELEASE', 'local_release']) {
      expect(() => resolveD8Config({ ...ok, profile: p }), String(p)).toThrow(/VITE_D8PKG_PROFILE/)
    }
    // không khai hồ sơ nhưng đích là 8080: vẫn do hồ sơ quyết định, không có đường tắt
    expect(() => resolveD8Config({ mode: 'http', isProd: false, d8Url: L, appUrl: L })).toThrow(/VITE_D8PKG_PROFILE/)
  })

  it('sai đích: URL gói hoặc URL đăng nhập không đúng backend chính cục bộ, thiếu URL, localhost, cổng khác, https, máy khác', () => {
    for (const bad of ['http://localhost:8080', 'http://127.0.0.1:8081', 'http://127.0.0.2:8080', 'https://127.0.0.1:8080', 'http://[::1]:8080', 'https://phongkham.example.org']) {
      expect(() => resolveD8Config({ ...ok, d8Url: bad }), 'gói ' + bad).toThrow(/phải đúng http:\/\/127\.0\.0\.1:8080/)
      expect(() => resolveD8Config({ ...ok, appUrl: bad }), 'đăng nhập ' + bad).toThrow(/phải đúng http:\/\/127\.0\.0\.1:8080/)
    }
    expect(() => resolveD8Config({ ...ok, d8Url: undefined })).toThrow(/VITE_D8PKG_API_BASE_URL/)
    expect(() => resolveD8Config({ ...ok, d8Url: '  ' })).toThrow(/VITE_D8PKG_API_BASE_URL/)
    expect(() => resolveD8Config({ ...ok, appUrl: undefined })).toThrow(/VITE_API_BASE_URL/)
    expect(() => resolveD8Config({ ...ok, appUrl: '' })).toThrow(/VITE_API_BASE_URL/)
  })

  it('không kèm biến nghiệm thu; origin bị chặn tường minh vẫn được tôn trọng; mock vẫn bị từ chối trong bản build', () => {
    expect(() => resolveD8Config({ ...ok, acceptanceOrigin: 'http://127.0.0.1:8081' })).toThrow(/không được có VITE_D8PKG_ACCEPTANCE_ORIGIN/)
    expect(() => resolveD8Config({ ...ok, blockedOrigins: L })).toThrow(/VITE_D8PKG_BLOCKED_ORIGINS/)
    expect(resolveD8Config({ ...ok, blockedOrigins: 'http://127.0.0.1:8081' }).profile).toBe('local-release')
    expect(() => resolveD8Config({ mode: 'mock', isProd: true })).toThrow(/dữ liệu giả/)
    expect(() => resolveD8Config({ mode: 'mock', isProd: false, profile: 'local-release' })).toThrow(/chỉ dùng cùng/)
  })

  it('các hồ sơ khác vẫn chặn cổng 8080: release và acceptance không dùng được backend chính cục bộ', () => {
    expect(() => resolveD8Config({ mode: 'http', isProd: false, profile: 'release', d8Url: L, appUrl: L })).toThrow(/pk_local/)
    expect(() => resolveD8Config({ mode: 'http', isProd: true, profile: 'release', d8Url: L, appUrl: L })).toThrow(/pk_local/)
    expect(() => resolveD8Config({ mode: 'http', isProd: false, profile: 'acceptance', acceptanceOrigin: L, d8Url: L, appUrl: L })).toThrow(/pk_local/)
    expect(() => resolveBackendTarget(L, L)).toThrow(/pk_local/)
    expect(() => assertNotPkLocal(L, 'X')).toThrow(/pk_local/)
  })
})
