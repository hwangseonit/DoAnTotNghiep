// Tính năng gói khám D8-PKG mặc định TẮT: không menu, route trả 404, và không nạp mã tính năng khi tắt.
import { afterEach, describe, expect, it, vi } from 'vitest'

type Item = { url?: string; items?: Item[] }
type Group = { items: Item[] }
const urlsOf = (groups: Group[]): string[] => {
  const out: string[] = []
  const walk = (items: Item[]) => items.forEach((i) => (i.url && out.push(i.url), i.items && walk(i.items)))
  groups.forEach((g) => walk(g.items))
  return out
}

async function loadNav() {
  vi.resetModules()
  return import('@/components/layout/data/role-based-nav')
}

afterEach(() => vi.unstubAllEnvs())

describe('cờ VITE_D8PKG_ENABLED (mặc định tắt)', () => {
  it('không đặt hoặc giá trị khác "true": menu của cả 3 vai trò không có mục gói khám', async () => {
    for (const value of [undefined, '', 'false', '1', 'TRUE', 'yes']) {
      if (value === undefined) vi.stubEnv('VITE_D8PKG_ENABLED', '')
      else vi.stubEnv('VITE_D8PKG_ENABLED', value)
      const nav = await loadNav()
      for (const groups of [nav.leTanNavGroups, nav.bacSiNavGroups, nav.adminNavGroups] as Group[][]) {
        expect(urlsOf(groups).filter((u) => u.startsWith('/d8pkg')), String(value)).toEqual([])
        expect(urlsOf(groups), String(value)).not.toContain('/admin/specialty-services')
      }
    }
  })

  it('đặt true: lễ tân và bác sĩ có mục tiến trình, tiếp nhận vẫn dùng lịch hẹn chung', async () => {
    vi.stubEnv('VITE_D8PKG_ENABLED', 'true')
    const nav = await loadNav()
    expect(urlsOf(nav.leTanNavGroups as Group[]).filter((u) => u.startsWith('/d8pkg'))).toEqual(['/d8pkg/progress'])
    expect(urlsOf(nav.bacSiNavGroups as Group[]).filter((u) => u.startsWith('/d8pkg'))).toEqual(['/d8pkg/progress'])
    expect(urlsOf(nav.adminNavGroups as Group[]).filter((u) => u.startsWith('/d8pkg')).sort()).toEqual(['/d8pkg/admin'])
    expect(urlsOf(nav.adminNavGroups as Group[])).toContain('/admin/specialty-services')
    expect(urlsOf(nav.leTanNavGroups as Group[])).not.toContain('/admin/specialty-services')
    expect(urlsOf(nav.leTanNavGroups as Group[])).toContain('/appointments')
    expect(urlsOf(nav.bacSiNavGroups as Group[])).toContain('/doctor-medical-records')
    expect(urlsOf(nav.adminNavGroups as Group[])).toContain('/admin/rooms')
  })

  it('route /d8pkg/*: tắt thì beforeLoad ném notFound (404); bật thì cho qua', { timeout: 60000 }, async () => {
    for (const page of ['reception', 'progress', 'admin']) {
      vi.resetModules()
      vi.stubEnv('VITE_D8PKG_ENABLED', '')
      const off = await import(`@/routes/_authenticated/d8pkg/${page}.tsx`)
      let thrown: unknown
      try {
        off.Route.options.beforeLoad({})
      } catch (e) {
        thrown = e
      }
      expect(thrown, page).toBeTruthy()
      expect((thrown as { isNotFound?: boolean }).isNotFound, page).toBe(true)

      vi.resetModules()
      vi.stubEnv('VITE_D8PKG_ENABLED', 'true')
      const on = await import(`@/routes/_authenticated/d8pkg/${page}.tsx`)
      expect(() => on.Route.options.beforeLoad({}), page).not.toThrow()
    }
  })

  it('khi tắt, nạp menu và route không kéo theo mã/cấu hình của tính năng (store không được nạp, nên cấu hình D8 sai không gây lỗi)', { timeout: 60000 }, async () => {
    vi.resetModules()
    vi.stubEnv('VITE_D8PKG_ENABLED', '')
    vi.stubEnv('VITE_D8PKG_MODE', 'htpp') // cấu hình sai: nếu store bị nạp sẽ ném lỗi
    await expect(import('@/components/layout/data/role-based-nav')).resolves.toBeTruthy()
    await expect(import('@/routes/_authenticated/d8pkg/reception.tsx')).resolves.toBeTruthy()
  })
})
