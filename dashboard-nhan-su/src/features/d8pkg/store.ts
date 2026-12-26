// Kho mock D8-PKG cho dashboard: một engine duy nhất trong bộ nhớ (lưu sessionStorage), vai trò và đồng hồ giả do bộ chọn đặt.
// B thay `getApi()` bằng bộ chuyển HTTP; các trang chỉ phụ thuộc interface D8PkgApi.
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react'
import { toast } from 'sonner'
import { useAuthStore } from '@/stores/auth-store'
import { D8PkgEngine, MOCK_ACTORS, createHttpApi, createHybridApi, createMockApi, describeError, resolveD8Config, resolveMode, type Actor, type D8PkgApi, type Role } from './lib'
import { createAxiosTransport } from './http-transport'

const STORAGE_KEY = 'd8pkg-mock-v1'
export type ActorKey = keyof typeof MOCK_ACTORS

interface Persisted {
  engine?: ReturnType<D8PkgEngine['toJSON']>
  actorKey?: ActorKey
  clockOffsetMinutes?: number
}

let clockOffsetMinutes = 0
let actorKey: ActorKey = 'AD'
let version = 0
const listeners = new Set<() => void>()
const engine = new D8PkgEngine({ now: () => new Date(Date.now() + clockOffsetMinutes * 60000) })

function load() {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY)
    if (!raw) return
    const saved = JSON.parse(raw) as Persisted
    if (saved.engine) engine.loadJSON(saved.engine)
    if (saved.actorKey && saved.actorKey in MOCK_ACTORS) actorKey = saved.actorKey
    clockOffsetMinutes = saved.clockOffsetMinutes ?? 0
  } catch {
    /* không có sessionStorage hoặc dữ liệu hỏng: dùng dữ liệu mẫu */
  }
}
load()

function persist() {
  try {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify({ engine: engine.toJSON(), actorKey, clockOffsetMinutes } satisfies Persisted))
  } catch {
    /* bỏ qua */
  }
}
function notify() {
  version += 1
  persist()
  listeners.forEach((l) => l())
}
/** Tải lại mọi truy vấn đang mở (không ghi mock): dùng khi quay lại từ màn khác hoặc người dùng bấm "Tải lại". */
export const refreshD8 = () => {
  version += 1
  listeners.forEach((l) => l())
}
const subscribe = (l: () => void) => {
  listeners.add(l)
  return () => listeners.delete(l)
}

export const getEngine = () => engine
// Chế độ nguồn dữ liệu. Mặc định mock. 'http' dùng backend thật; phương thức chưa có API chỉ dùng mock khi khai tường minh
// (VITE_D8PKG_MOCK_METHODS), nếu không thì báo CLIENT_HTTP_NOT_AVAILABLE. Cấu hình sai thì ném lỗi ngay khi tải trang.
const resolved = resolveMode(import.meta.env.VITE_D8PKG_MODE as string | undefined, import.meta.env.VITE_D8PKG_MOCK_METHODS as string | undefined)
export const d8Mode = resolved.mode
export const mockServedMethods = resolved.mockMethods
export const isHttpMode = () => d8Mode === 'http'
// Hồ sơ cấu hình (target.ts): release = backend chính trong bản phát hành; acceptance = backend thử, chỉ dev server; mock bị từ chối trong bản build.
// Chế độ HTTP bắt buộc có URL tường minh; pk_local và khác máy chủ đăng nhập bị chặn ngay khi khởi động.
const config = resolveD8Config({
  mode: d8Mode,
  isProd: import.meta.env.PROD === true,
  profile: import.meta.env.VITE_D8PKG_PROFILE as string | undefined,
  acceptanceOrigin: import.meta.env.VITE_D8PKG_ACCEPTANCE_ORIGIN as string | undefined,
  d8Url: import.meta.env.VITE_D8PKG_API_BASE_URL as string | undefined,
  appUrl: import.meta.env.VITE_API_BASE_URL as string | undefined,
  blockedOrigins: import.meta.env.VITE_D8PKG_BLOCKED_ORIGINS as string | undefined,
})
export const d8Profile = config.profile
export const backendTarget = config.target

const ROLES: Role[] = ['BENH_NHAN', 'LE_TAN', 'BAC_SI', 'ADMIN']
const realRole = (): Role | null => {
  const role = useAuthStore.getState().user?.role as string | undefined
  return role && (ROLES as string[]).includes(role) ? (role as Role) : null
}
// Mock: do bộ chọn vai trò. HTTP: người dùng đăng nhập thật (vai trò từ phiên; không có hồ sơ bệnh nhân/bác sĩ giả).
export const getActor = (): Actor => {
  if (!isHttpMode()) return MOCK_ACTORS[actorKey]
  const user = useAuthStore.getState().user
  return { role: realRole() ?? 'BENH_NHAN', userId: user?.id ?? 0, name: (user?.name as string | undefined) ?? 'Người dùng' }
}
// Phương thức khai mock ở chế độ HTTP chạy với tài khoản giả CÙNG vai trò thật (dữ liệu giả, không liên quan dữ liệu thật).
const mockActor = (): Actor => {
  if (!isHttpMode()) return MOCK_ACTORS[actorKey]
  const role = realRole()
  return role === 'ADMIN' ? MOCK_ACTORS.AD : role === 'BAC_SI' ? MOCK_ACTORS.BS : MOCK_ACTORS.LT
}
const mockApi: D8PkgApi = createMockApi(engine, mockActor)
const api: D8PkgApi = backendTarget ? createHybridApi(createHttpApi(createAxiosTransport(backendTarget.apiBase), { getRole: realRole }), mockApi, mockServedMethods) : mockApi
export const getApi = () => api

export const setActorKey = (key: ActorKey) => {
  actorKey = key
  notify()
}
export const advanceClock = (minutes: number) => {
  clockOffsetMinutes += minutes
  notify()
}
/** Tua đồng hồ giả đến `HH:mm` của `daysAhead` ngày sau (giờ VN) để thử tiếp nhận đúng ngày hẹn. */
export const jumpClockTo = (daysAhead: number, hhmm: string) => {
  const nowVn = new Date(Date.now() + 7 * 3600000)
  const [h, m] = hhmm.split(':').map(Number)
  const target = Date.UTC(nowVn.getUTCFullYear(), nowVn.getUTCMonth(), nowVn.getUTCDate() + daysAhead, h, m)
  clockOffsetMinutes = Math.round((target - nowVn.getTime()) / 60000)
  notify()
}
export const resetMock = () => {
  clockOffsetMinutes = 0
  engine.reset()
  notify()
}
export const mockClockOffset = () => clockOffsetMinutes
export const mockToday = () => engine.today()

/** Re-render khi dữ liệu hoặc vai trò đổi. */
export function useD8Version() {
  return useSyncExternalStore(subscribe, () => version)
}
export function useActor(): Actor {
  useD8Version()
  return getActor()
}

export function useD8Query<T>(load: (api: D8PkgApi) => Promise<T>, deps: unknown[] = []) {
  const v = useD8Version()
  const depsKey = JSON.stringify(deps)
  // `key` ghi lại tham số của lần tải: khi tham số đổi, dữ liệu của tham số cũ không bị hiện nhầm (không cần setState trong effect).
  const [state, setState] = useState<{ key: string; data: T | undefined; error: ReturnType<typeof describeError> | null }>({ key: '', data: undefined, error: null })
  const loadRef = useRef(load)
  useEffect(() => {
    loadRef.current = load // cập nhật trong effect, không ghi ref lúc render
  })
  useEffect(() => {
    let alive = true
    loadRef
      .current(api)
      .then((data) => alive && setState({ key: depsKey, data, error: null }))
      .catch((err) => alive && setState({ key: depsKey, data: undefined, error: describeError(err) }))
    return () => {
      alive = false
    }
  }, [v, depsKey])
  return state.key === depsKey ? { data: state.data, error: state.error, loading: false } : { data: undefined, error: null as ReturnType<typeof describeError> | null, loading: true }
}

/** Chạy một lệnh ghi: lỗi hiện qua `error` (có mã, thông báo, gợi ý) và toast; thành công thì làm mới mọi truy vấn. */
export function useD8Action() {
  const [error, setError] = useState<ReturnType<typeof describeError> | null>(null)
  const [busy, setBusy] = useState(false)
  const run = useCallback(async <T,>(fn: (api: D8PkgApi) => Promise<T>, success?: string): Promise<T | undefined> => {
    setBusy(true)
    try {
      const out = await fn(api)
      setError(null)
      if (success) toast.success(success)
      notify()
      return out
    } catch (err) {
      const d = describeError(err)
      setError(d)
      toast.error(d.message)
      return undefined
    } finally {
      setBusy(false)
    }
  }, [])
  return { run, error, busy, clearError: () => setError(null) }
}
