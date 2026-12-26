// Đích backend của chế độ HTTP. Chế độ HTTP KHÔNG có địa chỉ mặc định: phải đặt tường minh URL backend thử, và đích
// trùng pk_local (backend chạy local mặc định ở 127.0.0.1:8080, xem run-backend-local.ps1) bị chặn ngay khi khởi động.
// Lý do chặn cả URL chung của ứng dụng (VITE_API_BASE_URL): token đăng nhập đến từ máy chủ đó, và mặc định của hai ứng dụng
// khi quên đặt biến là localhost:8080. Hàm thuần, không đụng mạng.

export interface BackendTarget {
  /** vd. http://127.0.0.1:8081 */
  origin: string
  /** vd. http://127.0.0.1:8081/api */
  apiBase: string
}

/** Cổng của pk_local (backend local mặc định). */
export const PK_LOCAL_PORT = '8080'
const LOOPBACK = /^(localhost|0\.0\.0\.0|127(\.\d{1,3}){3}|\[::1\]|\[::\]|\[0:0:0:0:0:0:0:1\])$/i

const fail = (message: string): never => {
  throw new Error(message)
}

function parse(raw: string, label: string): URL {
  let url: URL
  try {
    url = new URL(raw.trim())
  } catch {
    return fail(`${label} không phải URL hợp lệ: "${raw}"`)
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') fail(`${label} chỉ nhận http hoặc https`)
  if (url.username || url.password) fail(`${label} không được chứa tên đăng nhập hoặc mật khẩu`)
  if (url.search || url.hash) fail(`${label} không được có query hoặc fragment`)
  const path = url.pathname.replace(/\/+$/, '')
  if (path !== '' && path !== '/api') fail(`${label} chỉ gồm địa chỉ máy chủ (có thể kèm /api), nhận được đường dẫn "${url.pathname}"`)
  return url
}

const portOf = (url: URL): string => url.port || (url.protocol === 'https:' ? '443' : '80')

/** Đích có phải pk_local hay không (loopback + cổng 8080), hoặc nằm trong danh sách chặn bổ sung (origin đầy đủ). */
export function isPkLocal(url: URL, extraBlocked: readonly string[] = []): boolean {
  if (LOOPBACK.test(url.hostname) && portOf(url) === PK_LOCAL_PORT) return true
  return extraBlocked.some((o) => o.trim() && new URL(o.trim()).origin === url.origin)
}

/** Dùng cho công cụ ngoài ứng dụng (vd. E2E): ném lỗi nếu URL trỏ vào pk_local. Trả origin đã chuẩn hóa. */
export function assertNotPkLocal(raw: string, label: string, extraBlocked: readonly string[] = []): string {
  const url = parse(raw, label)
  if (isPkLocal(url, extraBlocked)) {
    fail(`${label} trỏ vào pk_local (${url.origin}). Chế độ HTTP bị chặn với pk_local: hãy chạy backend thử trên DB cô lập ở một cổng khác 8080.`)
  }
  return url.origin
}

/**
 * @param d8Raw   VITE_D8PKG_API_BASE_URL: URL backend thử dành cho tính năng gói khám (BẮT BUỘC, không có mặc định).
 * @param appRaw  VITE_API_BASE_URL: máy chủ mà ứng dụng dùng để đăng nhập và gọi API khác; phải đặt tường minh và cùng origin với d8Raw.
 * @param extraBlockedRaw  VITE_D8PKG_BLOCKED_ORIGINS: các origin bị chặn thêm, phân tách bằng dấu phẩy (vd. backend dùng chung).
 */
export function resolveBackendTarget(d8Raw: string | undefined, appRaw: string | undefined, extraBlockedRaw?: string): BackendTarget {
  const extra = (extraBlockedRaw ?? '').split(',').map((s) => s.trim()).filter(Boolean)
  for (const o of extra) parse(o, 'VITE_D8PKG_BLOCKED_ORIGINS')

  if (!d8Raw || !d8Raw.trim()) {
    fail('Chế độ HTTP cần VITE_D8PKG_API_BASE_URL (URL backend thử, ví dụ http://127.0.0.1:8081). Không có địa chỉ mặc định để tránh ghi nhầm vào pk_local.')
  }
  const d8 = parse(d8Raw as string, 'VITE_D8PKG_API_BASE_URL')
  if (isPkLocal(d8, extra)) {
    fail(`VITE_D8PKG_API_BASE_URL trỏ vào pk_local (${d8.origin}). Chế độ HTTP bị chặn với pk_local: hãy chạy backend thử trên DB cô lập ở một cổng khác ${PK_LOCAL_PORT}.`)
  }

  if (!appRaw || !appRaw.trim()) {
    fail(`VITE_API_BASE_URL chưa đặt: ứng dụng sẽ đăng nhập vào mặc định localhost:${PK_LOCAL_PORT} (pk_local). Đặt VITE_API_BASE_URL trùng backend thử ${d8.origin}.`)
  }
  const app = parse(appRaw as string, 'VITE_API_BASE_URL')
  if (isPkLocal(app, extra)) {
    fail(`VITE_API_BASE_URL trỏ vào pk_local (${app.origin}): đăng nhập và các API khác sẽ chạm pk_local. Đặt trùng backend thử ${d8.origin}.`)
  }
  if (app.origin !== d8.origin) {
    fail(`VITE_API_BASE_URL (${app.origin}) khác VITE_D8PKG_API_BASE_URL (${d8.origin}): token đăng nhập và API gói khám phải cùng một backend thử.`)
  }
  return { origin: d8.origin, apiBase: `${d8.origin}/api` }
}

// ---------------------------------------------------------------- hồ sơ cấu hình: phát hành / nghiệm thu
export type D8Profile = 'release' | 'local-release' | 'acceptance'

/** Backend chính chạy local (= pk_local). Chỉ hồ sơ local-release, chọn tường minh, được phép dùng đích này. */
export const LOCAL_RELEASE_ORIGIN = 'http://127.0.0.1:8080'

export interface D8ConfigInput {
  /** VITE_D8PKG_MODE đã qua resolveMode. */
  mode: 'mock' | 'http'
  /** import.meta.env.PROD: bản build phát hành. */
  isProd: boolean
  /** VITE_D8PKG_PROFILE */
  profile?: string
  /** VITE_D8PKG_ACCEPTANCE_ORIGIN: origin backend thử được khai tường minh (chỉ cho hồ sơ nghiệm thu). */
  acceptanceOrigin?: string
  d8Url?: string
  appUrl?: string
  blockedOrigins?: string
}

export interface D8Config {
  profile: D8Profile | null
  target: BackendTarget | null
}

/**
 * Hai hồ sơ tách bạch, khi tính năng gói bật:
 * - release (bản phát hành): chạy backend CHÍNH (VITE_API_BASE_URL = VITE_D8PKG_API_BASE_URL, cùng origin); không được có biến nghiệm thu;
 *   không bao giờ chạy dữ liệu giả trong bản build (isProd + mock bị từ chối).
 * - local-release (bản phát hành chạy local, CHỌN TƯỜNG MINH): backend chính cục bộ đúng origin http://127.0.0.1:8080; URL đăng nhập (VITE_API_BASE_URL) và URL API gói (VITE_D8PKG_API_BASE_URL) đều phải trỏ về đúng origin đó; là hồ sơ DUY NHẤT được phép dùng cổng 8080; không được có biến nghiệm thu; localhost hay cổng khác bị từ chối; vẫn tôn trọng VITE_D8PKG_BLOCKED_ORIGINS.
 * - acceptance (nghiệm thu): chỉ backend thử khai tường minh ở VITE_D8PKG_ACCEPTANCE_ORIGIN, trùng origin của URL gói khám và URL đăng nhập,
 *   không phải pk_local; chỉ chạy bằng dev server (bản build bị từ chối) nên không thể lọt vào bản phát hành.
 * Mock (mặc định, dùng cho test/demo) không cần hồ sơ và bị từ chối trong bản build.
 */
export function resolveD8Config(input: D8ConfigInput): D8Config {
  const profileRaw = (input.profile ?? '').trim()
  const acceptanceRaw = (input.acceptanceOrigin ?? '').trim()
  if (input.mode === 'mock') {
    if (input.isProd) fail('Bản phát hành không được chạy dữ liệu giả của gói khám: đặt VITE_D8PKG_MODE=http với VITE_D8PKG_PROFILE=release hoặc local-release, hoặc tắt VITE_D8PKG_ENABLED.')
    if (profileRaw || acceptanceRaw) fail('VITE_D8PKG_PROFILE và VITE_D8PKG_ACCEPTANCE_ORIGIN chỉ dùng cùng VITE_D8PKG_MODE=http.')
    return { profile: null, target: null }
  }
  if (profileRaw !== 'release' && profileRaw !== 'local-release' && profileRaw !== 'acceptance') {
    fail(`Chế độ HTTP cần VITE_D8PKG_PROFILE = release (bản phát hành, backend chính), local-release (bản phát hành chạy local, backend chính ${LOCAL_RELEASE_ORIGIN}) hoặc acceptance (nghiệm thu, backend thử); nhận được "${input.profile ?? ''}".`)
  }
  const profile = profileRaw as D8Profile
  if (profile === 'local-release') {
    if (acceptanceRaw) fail('Hồ sơ local-release không được có VITE_D8PKG_ACCEPTANCE_ORIGIN: biến nghiệm thu không được nằm trong cấu hình phát hành.')
    const extraBlocked = (input.blockedOrigins ?? '').split(',').map((x) => x.trim()).filter(Boolean)
    for (const o of extraBlocked) parse(o, 'VITE_D8PKG_BLOCKED_ORIGINS')
    if (!input.d8Url || !input.d8Url.trim()) fail(`Hồ sơ local-release cần VITE_D8PKG_API_BASE_URL = ${LOCAL_RELEASE_ORIGIN} (backend chính cục bộ).`)
    if (!input.appUrl || !input.appUrl.trim()) fail(`Hồ sơ local-release cần VITE_API_BASE_URL (URL đăng nhập) trỏ về ${LOCAL_RELEASE_ORIGIN}.`)
    const d8 = parse(input.d8Url as string, 'VITE_D8PKG_API_BASE_URL')
    const app = parse(input.appUrl as string, 'VITE_API_BASE_URL')
    if (d8.origin !== LOCAL_RELEASE_ORIGIN) fail(`VITE_D8PKG_API_BASE_URL (${d8.origin}) phải đúng ${LOCAL_RELEASE_ORIGIN} với hồ sơ local-release.`)
    if (app.origin !== LOCAL_RELEASE_ORIGIN) fail(`VITE_API_BASE_URL (${app.origin}) phải đúng ${LOCAL_RELEASE_ORIGIN} với hồ sơ local-release: URL đăng nhập và URL API gói phải cùng trỏ về backend chính.`)
    if (extraBlocked.some((o) => new URL(o).origin === LOCAL_RELEASE_ORIGIN)) fail(`${LOCAL_RELEASE_ORIGIN} đang nằm trong VITE_D8PKG_BLOCKED_ORIGINS nên local-release bị từ chối.`)
    return { profile, target: { origin: LOCAL_RELEASE_ORIGIN, apiBase: `${LOCAL_RELEASE_ORIGIN}/api` } }
  }
  if (profile === 'release') {
    if (acceptanceRaw) fail('Hồ sơ release không được có VITE_D8PKG_ACCEPTANCE_ORIGIN: biến nghiệm thu không được nằm trong cấu hình phát hành.')
    return { profile, target: resolveBackendTarget(input.d8Url, input.appUrl, input.blockedOrigins) }
  }
  if (input.isProd) fail('Hồ sơ acceptance (nghiệm thu) chỉ chạy bằng dev server, không được đưa vào bản build phát hành.')
  if (!acceptanceRaw) fail('Hồ sơ acceptance cần VITE_D8PKG_ACCEPTANCE_ORIGIN: khai tường minh origin backend thử (vd. http://127.0.0.1:8081).')
  const declared = parse(acceptanceRaw, 'VITE_D8PKG_ACCEPTANCE_ORIGIN')
  const extra = (input.blockedOrigins ?? '').split(',').map((s) => s.trim()).filter(Boolean)
  if (isPkLocal(declared, extra)) fail(`VITE_D8PKG_ACCEPTANCE_ORIGIN trỏ vào pk_local hoặc origin bị chặn (${declared.origin}): nghiệm thu chỉ dùng backend thử.`)
  const target = resolveBackendTarget(input.d8Url, input.appUrl, input.blockedOrigins)
  if (target.origin !== declared.origin) {
    fail(`VITE_D8PKG_API_BASE_URL (${target.origin}) khác backend thử đã khai ở VITE_D8PKG_ACCEPTANCE_ORIGIN (${declared.origin}).`)
  }
  return { profile, target }
}
