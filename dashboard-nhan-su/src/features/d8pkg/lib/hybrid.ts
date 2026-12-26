// Chọn nguồn dữ liệu D8PkgApi. HTTP không bao giờ âm thầm rơi về mock: phương thức nào dùng mock phải được KHAI BÁO tường minh
// (VITE_D8PKG_MOCK_METHODS), tên sai hoặc chế độ sai thì ném lỗi ngay khi khởi động.
import type { D8PkgApi } from './api'
import { HTTP_SUPPORTED, HTTP_UNSUPPORTED } from './http'

export type D8Mode = 'mock' | 'http'

const ALL_METHODS: readonly string[] = [...HTTP_SUPPORTED, ...HTTP_UNSUPPORTED]

export interface ResolvedMode {
  mode: D8Mode
  /** Phương thức dùng dữ liệu giả khi mode = 'http'. Rỗng khi mode = 'mock' (tất cả đều mock). */
  mockMethods: string[]
}

/**
 * VITE_D8PKG_MODE: 'mock' (mặc định khi bỏ trống) | 'http'.
 * VITE_D8PKG_MOCK_METHODS (chỉ ý nghĩa khi http): danh sách phân tách bằng dấu phẩy, hoặc 'unsupported' = mọi phương thức
 * backend chưa có API (HTTP_UNSUPPORTED). Bỏ trống: phương thức chưa có API sẽ báo lỗi CLIENT_HTTP_NOT_AVAILABLE.
 */
export function resolveMode(modeRaw: string | undefined, methodsRaw: string | undefined): ResolvedMode {
  const mode = (modeRaw ?? '').trim().toLowerCase() || 'mock'
  if (mode !== 'mock' && mode !== 'http') throw new Error(`VITE_D8PKG_MODE không hợp lệ: "${modeRaw}" (chỉ nhận mock hoặc http)`)
  const listRaw = (methodsRaw ?? '').trim()
  if (mode === 'mock') {
    if (listRaw) throw new Error('VITE_D8PKG_MOCK_METHODS chỉ dùng cùng VITE_D8PKG_MODE=http')
    return { mode, mockMethods: [] }
  }
  if (!listRaw) return { mode, mockMethods: [] }
  const names = listRaw === 'unsupported' ? [...HTTP_UNSUPPORTED] : listRaw.split(',').map((s) => s.trim()).filter(Boolean)
  const unknown = names.filter((n) => !ALL_METHODS.includes(n))
  if (unknown.length) throw new Error(`VITE_D8PKG_MOCK_METHODS có tên lạ: ${unknown.join(', ')}`)
  const supported = names.filter((n) => (HTTP_SUPPORTED as readonly string[]).includes(n))
  if (supported.length) {
    // Một phương thức đã có API thật mà vẫn khai mock sẽ trộn dữ liệu thật với giả: chỉ cho khi người vận hành tự nêu rõ.
    // Ở đây từ chối để tránh nhầm; muốn dùng thì gọi createHybridApi trực tiếp.
    throw new Error(`Phương thức đã có API thật không được chuyển sang mock bằng biến môi trường: ${supported.join(', ')}`)
  }
  return { mode, mockMethods: names }
}

/** Gộp: phương thức trong `mockMethods` đi mock, còn lại đi HTTP. Trả thêm `source(name)` để giao diện gắn nhãn. */
export function createHybridApi(http: D8PkgApi, mock: D8PkgApi, mockMethods: readonly string[]): D8PkgApi {
  const unknown = mockMethods.filter((n) => !ALL_METHODS.includes(n))
  if (unknown.length) throw new Error(`Phương thức lạ: ${unknown.join(', ')}`)
  const useMock = new Set(mockMethods)
  const pick = <T,>(name: string, fromHttp: T, fromMock: T): T => (useMock.has(name) ? fromMock : fromHttp)
  const top = (name: Exclude<keyof D8PkgApi, 'admin'>) => pick(name, http[name], mock[name]) as never
  const adm = (name: keyof D8PkgApi['admin']) => pick(`admin.${name}`, http.admin[name], mock.admin[name]) as never
  return {
    getPackages: top('getPackages'),
    getPackage: top('getPackage'),
    getSlots: top('getSlots'),
    listAppointments: top('listAppointments'),
    book: top('book'),
    cancel: top('cancel'),
    receive: top('receive'),
    getReception: top('getReception'),
    listRecords: top('listRecords'),
    getProgress: top('getProgress'),
    getLabSummary: top('getLabSummary'),
    concludeStep: top('concludeStep'),
    stepCommand: top('stepCommand'),
    completeRecord: top('completeRecord'),
    payExtra: top('payExtra'),
    addExtra: top('addExtra'),
    admin: {
      slots: adm('slots'),
      upsertSlot: adm('upsertSlot'),
      bulkOpen: adm('bulkOpen'),
      resources: adm('resources'),
      resourceImpact: adm('resourceImpact'),
      upsertResource: adm('upsertResource'),
      setAllocation: adm('setAllocation'),
      removeAllocation: adm('removeAllocation'),
      createVersion: adm('createVersion'),
      setSales: adm('setSales'),
      adjustResource: adm('adjustResource'),
    },
  }
}
