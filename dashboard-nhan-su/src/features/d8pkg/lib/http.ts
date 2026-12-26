// Bộ chuyển HTTP cho D8PkgApi. Chỉ nối các route backend D8-PKG mà B đã xác nhận (worktrees/D8-PKG-20261110-021634/evidence/
// takeover-1794256268770/API-CHO-A.md và local-dev/D8_PKG_API_CHOT_CHO_A.md, đối chiếu với controller/DTO của bản cô lập):
// gói, suất, đặt, hủy, tiếp nhận, danh sách lịch gói, danh sách phiếu, tiến trình, lệnh bước, quản trị. Phương thức chưa có API
// (thu phát sinh, thêm phát sinh) ném CLIENT_HTTP_NOT_AVAILABLE: KHÔNG tự đoán endpoint, KHÔNG âm thầm rơi về mock
// (muốn dùng mock phải khai báo tường minh qua createHybridApi).
import { AppError } from './errors'
import type { D8PkgApi } from './api'
import { BUCKET_MINUTES, OPEN_FROM, OPEN_UNTIL, fromMinutes, hhmm, toMinutes, withSeconds } from './time'
import type {
  AppointmentDto,
  AppointmentStatus,
  CancelResult,
  ExtraDto,
  InvoiceLineDto,
  PackageDto,
  PackageLabSummary,
  ResourceDto,
  ResourceImpactDto,
  SlotAdminDto,
  PackageStep,
  ReceptionResult,
  Role,
  SlotDto,
  StepProgressDto,
  StepType,
} from './types'

export interface HttpRequest {
  method: 'GET' | 'POST' | 'PUT'
  /** Đường dẫn sau /api, bắt đầu bằng "/" (vd. "/appointments/12/cancel"). */
  path: string
  query?: Record<string, string | number | undefined | null>
  body?: unknown
}

export interface HttpResponse {
  status: number
  /** JSON đã parse; undefined nếu thân rỗng; chuỗi nếu không phải JSON. */
  body: unknown
}

/**
 * Transport do ứng dụng cung cấp: gắn token, đặt base URL, và TRẢ về mọi HTTP status (không ném khi 4xx/5xx).
 * Chỉ ném khi không nhận được phản hồi (mất mạng, CORS, hết thời gian); adapter đổi lỗi đó thành CLIENT_NETWORK.
 */
export type HttpTransport = (req: HttpRequest) => Promise<HttpResponse>

export interface HttpApiOptions {
  /** Vai trò của người đang đăng nhập (từ phiên thật). Bác sĩ hoặc chưa đăng nhập không được liệt kê lịch. */
  getRole: () => Role | null
  /**
   * Nguồn danh sách lịch gói. 'packages' (mặc định): GET /appointments/packages (mảng phẳng có recordId và cancelReason,
   * không phân trang). 'legacy-paged': route cũ /appointments/me và /appointments (Spring Page, adapter tải hết các trang);
   * chỉ dùng khi chủ động chọn, KHÔNG phải đường dự phòng tự động.
   */
  appointmentsSource?: 'packages' | 'legacy-paged'
}

/** Các phương thức D8PkgApi mà bộ chuyển HTTP hỗ trợ (B đã xác nhận route). */
export const HTTP_SUPPORTED = [
  'getPackages',
  'getPackage',
  'getSlots',
  'listAppointments',
  'book',
  'cancel',
  'receive',
  'getReception',
  'listRecords',
  'getProgress',
  'getLabSummary',
  'concludeStep',
  'stepCommand',
  'completeRecord',
  'admin.slots',
  'admin.upsertSlot',
  'admin.bulkOpen',
  'admin.resources',
  'admin.resourceImpact',
  'admin.upsertResource',
  'admin.setAllocation',
  'admin.removeAllocation',
  'admin.createVersion',
  'admin.setSales',
  'admin.adjustResource',
  'payExtra',
  'addExtra',
] as const

/** Phương thức chưa có API: hiện không còn (payExtra, addExtra nối qua route cũ theo DOI-CHIEU-CLOSEOUT của B). markNoShow không nằm trong D8PkgApi. */
export const HTTP_UNSUPPORTED = [] as const

// ---------------------------------------------------------------- phản hồi và lỗi
type Obj = Record<string, unknown>
const isObj = (v: unknown): v is Obj => typeof v === 'object' && v !== null && !Array.isArray(v)

/** Lỗi theo khuôn backend: { data: "<MÃ>", message } (+ affected cho RCP_409_RESOURCE_UNAVAILABLE). Phản hồi khác khuôn vẫn ra lỗi rõ ràng. */
export function toAppError(res: HttpResponse): AppError {
  const body = res.body
  if (isObj(body) && typeof body.data === 'string' && body.data) {
    const details = Array.isArray(body.affected) ? body.affected : undefined
    return new AppError(body.data, details, undefined, res.status)
  }
  if (isObj(body) && typeof body.message === 'string' && body.message) {
    return new AppError('CLIENT_HTTP_ERROR', { httpStatus: res.status }, body.message, res.status)
  }
  if (Array.isArray(body) && body.every((x) => typeof x === 'string') && body.length) {
    // MethodArgumentNotValidException: mảng chuỗi thuần, không có mã nghiệp vụ
    return new AppError('CLIENT_HTTP_ERROR', { httpStatus: res.status }, (body as string[]).join('; '), res.status)
  }
  return new AppError('CLIENT_HTTP_ERROR', { httpStatus: res.status }, undefined, res.status)
}

const decodeError = (what: string) => new AppError('CLIENT_DECODE', { what })

/** Thành công: HTTP 2xx và thân có khóa `data`. Thiếu khuôn thì KHÔNG đoán: CLIENT_DECODE. */
function unwrap(res: HttpResponse, what: string): unknown {
  if (res.status < 200 || res.status >= 300) throw toAppError(res)
  if (!isObj(res.body) || !('data' in res.body)) throw decodeError(`${what}: thiếu {data, message}`)
  return res.body.data
}

async function send(transport: HttpTransport, req: HttpRequest): Promise<HttpResponse> {
  try {
    return await transport(req)
  } catch (cause) {
    throw new AppError('CLIENT_NETWORK', { cause: cause instanceof Error ? cause.message : String(cause) })
  }
}

// ---------------------------------------------------------------- ánh xạ
const num = (v: unknown, what: string): number => {
  if (typeof v === 'number' && Number.isFinite(v)) return v
  if (typeof v === 'string' && v.trim() !== '' && Number.isFinite(Number(v))) return Number(v)
  throw decodeError(`${what}: không phải số`)
}
const str = (v: unknown, what: string): string => {
  if (typeof v === 'string') return v
  throw decodeError(`${what}: không phải chuỗi`)
}
const numOrNull = (v: unknown, what: string): number | null => (v == null ? null : num(v, what))
const strOrNull = (v: unknown): string | null => (typeof v === 'string' ? v : null)

/** Jackson có thể ghi LocalTime là "HH:mm:ss" hoặc mảng [h, m(, s)]; LocalDateTime là chuỗi ISO hoặc mảng. Chuẩn hóa. */
function timeOf(v: unknown, what: string): string {
  if (typeof v === 'string' && /^\d{2}:\d{2}(:\d{2})?/.test(v)) return withSeconds(v)
  if (Array.isArray(v) && v.length >= 2) return `${String(v[0]).padStart(2, '0')}:${String(v[1]).padStart(2, '0')}:00`
  throw decodeError(`${what}: giờ sai định dạng`)
}
function dateOf(v: unknown, what: string): string {
  if (typeof v === 'string' && /^\d{4}-\d{2}-\d{2}/.test(v)) return v.slice(0, 10)
  if (Array.isArray(v) && v.length >= 3) return `${v[0]}-${String(v[1]).padStart(2, '0')}-${String(v[2]).padStart(2, '0')}`
  throw decodeError(`${what}: ngày sai định dạng`)
}
function isoOrNull(v: unknown): string | null {
  if (typeof v === 'string') return v
  if (Array.isArray(v) && v.length >= 5) {
    const [y, mo, d, h, mi, s = 0] = v as number[]
    const p = (n: number) => String(n).padStart(2, '0')
    return `${y}-${p(mo)}-${p(d)}T${p(h)}:${p(mi)}:${p(s)}`
  }
  return null
}

const APPT_STATUSES: AppointmentStatus[] = ['DA_XAC_NHAN', 'HOAN_THANH', 'HUY', 'KHONG_DEN']

/**
 * AppointmentResponse của backend là LỒNG: patientResponse{id, fullName…}, healthPlanResponse{id, name…}. Làm phẳng thành
 * AppointmentDto. Trả null nếu không phải lịch gói (packageVersionId trống: lịch theo bác sĩ). Backend KHÔNG trả recordId và
 * cancelReason trong phản hồi lịch; adapter để null (điểm B cần chốt).
 */
export function mapAppointment(raw: unknown, strict = true): AppointmentDto | null {
  if (!isObj(raw)) throw decodeError('lịch hẹn: không phải đối tượng')
  if (raw.packageVersionId == null) {
    if (strict) throw decodeError('lịch hẹn: không có packageVersionId (không phải lịch gói)')
    return null
  }
  const patient = raw.patientResponse
  const plan = raw.healthPlanResponse
  if (!isObj(patient)) throw decodeError('lịch hẹn: thiếu patientResponse')
  if (!isObj(plan)) throw decodeError('lịch hẹn: thiếu healthPlanResponse')
  const status = str(raw.status, 'lịch hẹn.status') as AppointmentStatus
  if (!APPT_STATUSES.includes(status)) throw decodeError(`lịch hẹn.status lạ: ${status}`)
  return {
    id: num(raw.id, 'lịch hẹn.id'),
    patientId: num(patient.id, 'patientResponse.id'),
    patientName: typeof patient.fullName === 'string' ? patient.fullName : '',
    healthPlanId: num(plan.id, 'healthPlanResponse.id'),
    packageName: typeof plan.name === 'string' ? plan.name : '',
    date: dateOf(raw.date, 'lịch hẹn.date'),
    time: timeOf(raw.time, 'lịch hẹn.time'),
    status,
    symptoms: strOrNull(raw.symptoms),
    slotId: num(raw.slotId, 'lịch hẹn.slotId'),
    packageVersionId: num(raw.packageVersionId, 'lịch hẹn.packageVersionId'),
    lockedPrice: num(raw.lockedPrice ?? raw.totalAmount, 'lịch hẹn.lockedPrice'),
    recordId: null,
    cancelReason: null,
  }
}

const STEP_TYPES: StepType[] = ['TIEP_NHAN', 'SINH_HIEU', 'XET_NGHIEM', 'KHAM', 'KET_LUAN']

function mapPackageStep(raw: unknown): PackageStep {
  if (!isObj(raw)) throw decodeError('bước gói: không phải đối tượng')
  const type = str(raw.type, 'bước.type') as StepType
  if (!STEP_TYPES.includes(type)) throw decodeError(`bước.type lạ: ${type}`)
  return {
    id: num(raw.id, 'bước.id'),
    order: num(raw.order, 'bước.order'),
    type,
    name: str(raw.name, 'bước.name'),
    required: raw.required !== false,
    roomNumber: strOrNull(raw.roomNumber),
    roomName: strOrNull(raw.roomName),
    offsetMinutes: num(raw.offsetMinutes, 'bước.offsetMinutes'),
    durationMinutes: num(raw.durationMinutes, 'bước.durationMinutes'),
    prerequisiteStepIds: Array.isArray(raw.prerequisiteStepIds) ? raw.prerequisiteStepIds.map((x) => num(x, 'bước.prerequisiteStepIds')) : [],
    // backend: roomResourceId/staffResourceId; A (mock): resourceId/staffGroupId
    resourceId: numOrNull(raw.roomResourceId, 'bước.roomResourceId'),
    staffGroupId: numOrNull(raw.staffResourceId, 'bước.staffResourceId'),
  }
}

/** Chi tiết dịch vụ + trường gói. Trả null nếu không phải gói đặt trực tuyến (versionId trống). */
export function mapPackage(raw: unknown): PackageDto | null {
  if (!isObj(raw)) throw decodeError('gói: không phải đối tượng')
  if (raw.versionId == null) return null
  return {
    id: num(raw.id, 'gói.id'),
    code: typeof raw.code === 'string' ? raw.code : '',
    name: str(raw.name, 'gói.name'),
    price: num(raw.price, 'gói.price'),
    description: typeof raw.description === 'string' ? raw.description : '',
    type: 'DICH_VU',
    salesOpen: raw.salesOpen === true,
    version: num(raw.version, 'gói.version'),
    versionId: num(raw.versionId, 'gói.versionId'),
    steps: Array.isArray(raw.steps) ? raw.steps.map(mapPackageStep) : [],
  }
}

function mapSlot(raw: unknown): SlotDto {
  if (!isObj(raw)) throw decodeError('suất: không phải đối tượng')
  const state = str(raw.state, 'suất.state')
  if (state !== 'OPEN' && state !== 'FULL' && state !== 'CLOSED') throw decodeError(`suất.state lạ: ${state}`)
  const shift = str(raw.shift, 'suất.shift')
  if (shift !== 'SANG' && shift !== 'CHIEU') throw decodeError(`suất.shift lạ: ${shift}`)
  return {
    slotId: num(raw.slotId, 'suất.slotId'),
    time: timeOf(raw.time, 'suất.time'),
    shift,
    remaining: num(raw.remaining, 'suất.remaining'),
    state,
    reasonCode: strOrNull(raw.reasonCode),
  }
}

function mapStep(raw: unknown): StepProgressDto {
  if (!isObj(raw)) throw decodeError('bước tiến trình: không phải đối tượng')
  const type = str(raw.type, 'tiến trình.type') as StepType
  if (!STEP_TYPES.includes(type)) throw decodeError(`tiến trình.type lạ: ${type}`)
  const state = str(raw.state, 'tiến trình.state')
  if (!['CHO', 'DANG_THUC_HIEN', 'HOAN_THANH', 'BO_QUA'].includes(state)) throw decodeError(`tiến trình.state lạ: ${state}`)
  return {
    stepId: num(raw.stepId, 'tiến trình.stepId'),
    order: num(raw.order, 'tiến trình.order'),
    type,
    name: str(raw.name, 'tiến trình.name'),
    required: raw.required !== false,
    state: state as StepProgressDto['state'],
    startedAt: isoOrNull(raw.startedAt),
    finishedAt: isoOrNull(raw.finishedAt),
    // Backend chốt: performedBy = tên hiển thị (chuỗi), performedById = id người dùng (số).
    performedBy: raw.performedBy == null ? null : String(raw.performedBy),
    performedById: numOrNull(raw.performedById, 'tiến trình.performedById'),
    labOrderId: numOrNull(raw.labOrderId, 'tiến trình.labOrderId'),
    room: raw.room === undefined ? undefined : strOrNull(raw.room),
    skipReason: strOrNull(raw.skipReason),
    canStart: raw.canStart === true,
    blockedBy: Array.isArray(raw.blockedBy) ? raw.blockedBy.map((x) => num(x, 'tiến trình.blockedBy')) : [],
    version: num(raw.version, 'tiến trình.version'),
    conclusion: typeof raw.conclusion === 'boolean' ? raw.conclusion : undefined,
    permissions: isObj(raw.permissions) ? {
      canStart: raw.permissions.canStart === true,
      canAcceptLab: raw.permissions.canAcceptLab === true,
      canComplete: raw.permissions.canComplete === true,
      canSkip: raw.permissions.canSkip === true,
      canConclude: raw.permissions.canConclude === true,
      reason: strOrNull(raw.permissions.reason),
    } : undefined,
  }
}

/**
 * Ghép khoản phát sinh với dòng hóa đơn bằng `lineId` (định danh B xác nhận; KHÔNG ghép theo thứ tự hay theo tiền).
 * Chỉ cho thu khi ghép được DUY NHẤT: có lineId, đúng một dòng EXTRA cùng lineId (và không có hai khoản trùng lineId), serviceId của khoản
 * (nếu có) khớp dòng, và pay-cash (theo serviceId) không nhập nhằng với khoản chưa thu khác cùng dịch vụ. Ngược lại gán `payBlockedReason`.
 */
export function pairExtras(lines: InvoiceLineDto[], extras: ExtraDto[]): ExtraDto[] {
  const lineIdCount = new Map<number, number>()
  for (const x of extras) if (x.lineId != null) lineIdCount.set(x.lineId, (lineIdCount.get(x.lineId) ?? 0) + 1)
  return extras.map((x) => {
    const block = (reason: string): ExtraDto => ({ ...x, serviceId: null, payBlockedReason: reason })
    if (x.lineId == null) return block('Backend không trả định danh dòng (lineId) cho khoản này nên không xác định được dòng hóa đơn để thu.')
    if ((lineIdCount.get(x.lineId) ?? 0) > 1) return block(`Có nhiều khoản phát sinh cùng lineId ${x.lineId}: không ghép được duy nhất.`)
    const matches = lines.filter((l) => l.kind === 'EXTRA' && l.lineId === x.lineId)
    if (matches.length !== 1) return block(matches.length === 0 ? `Không có dòng hóa đơn phát sinh nào có lineId ${x.lineId}.` : `Có ${matches.length} dòng hóa đơn trùng lineId ${x.lineId}: không ghép được duy nhất.`)
    const line = matches[0]
    if (line.serviceId == null) return block('Dòng hóa đơn tương ứng không có mã dịch vụ để thu.')
    if (x.serviceId != null && x.serviceId !== line.serviceId) return block('Mã dịch vụ của khoản không khớp mã dịch vụ của dòng hóa đơn cùng lineId.')
    const sameService = extras.filter((o) => (o.serviceId ?? lines.find((l) => l.lineId === o.lineId)?.serviceId) === line.serviceId && o.paid < o.fee)
    if (x.paid < x.fee && sameService.length > 1) return block('Có nhiều khoản phát sinh chưa thu cùng một dịch vụ: thu tiền mặt theo dịch vụ không phân biệt được từng khoản.')
    return { ...x, serviceId: line.serviceId, payBlockedReason: null }
  })
}

/** ReceptionResponse: trường cũ + recordId, recordCode, recordStatus, invoice, steps, extras. state NOT_RECEIVED → null. */
export function mapReception(raw: unknown, forceOutcome?: 'EXISTING'): ReceptionResult | null {
  if (!isObj(raw)) throw decodeError('tiếp nhận: không phải đối tượng')
  const state = raw.state
  if (state === 'NOT_RECEIVED' || state === 'NOT_APPLICABLE') return null
  if (state === 'UNRECONCILED') throw new AppError('RCP_409_UNRECONCILED')
  if (state === 'INCONSISTENT') throw new AppError('RCP_409_INCONSISTENT')
  const inv = raw.invoice
  if (!isObj(inv)) throw decodeError('tiếp nhận: thiếu invoice')
  const outcomeRaw = raw.outcome ?? forceOutcome
  if (outcomeRaw !== 'CREATED' && outcomeRaw !== 'EXISTING') throw decodeError(`tiếp nhận.outcome lạ: ${String(outcomeRaw)}`)
  const lines = Array.isArray(inv.lines) ? inv.lines : []
  const result: ReceptionResult = {
    outcome: outcomeRaw,
    appointmentId: raw.appointmentLinked === false ? null : num(raw.appointmentId, 'tiếp nhận.appointmentId'),
    appointmentLinked: raw.appointmentLinked !== false,
    recordId: num(raw.recordId, 'tiếp nhận.recordId'),
    recordCode: str(raw.recordCode, 'tiếp nhận.recordCode'),
    recordStatus: str(raw.recordStatus, 'tiếp nhận.recordStatus') as ReceptionResult['recordStatus'],
    invoice: {
      id: num(inv.id, 'invoice.id'),
      code: str(inv.code, 'invoice.code'),
      total: num(inv.total, 'invoice.total'),
      paid: num(inv.paid, 'invoice.paid'),
      due: num(inv.due, 'invoice.due'),
      status: str(inv.status, 'invoice.status') as ReceptionResult['invoice']['status'],
      lines: lines.map((l) => {
        if (!isObj(l)) throw decodeError('invoice.lines: không phải đối tượng')
        const kind = str(l.kind, 'dòng.kind')
        if (kind !== 'PACKAGE' && kind !== 'EXTRA') throw decodeError(`dòng.kind lạ: ${kind}`)
        return {
          kind,
          lineId: numOrNull(l.lineId, 'dòng.lineId'),
          serviceId: numOrNull(l.serviceId, 'dòng.serviceId'),
          description: typeof l.description === 'string' ? l.description : '',
          fee: num(l.fee, 'dòng.fee'),
          paid: num(l.paid, 'dòng.paid'),
          status: str(l.status, 'dòng.status') as ReceptionResult['invoice']['lines'][number]['status'],
        }
      }),
    },
    steps: Array.isArray(raw.steps) ? raw.steps.map(mapStep) : [],
    conclusionStepId: raw.conclusionStepId == null ? null : numOrNull(raw.conclusionStepId, 'conclusionStepId'),
    labSummaryReadable: typeof raw.labSummaryReadable === 'boolean' ? raw.labSummaryReadable : undefined,
    extras: Array.isArray(raw.extras)
      ? raw.extras.map((x) => {
          if (!isObj(x)) throw decodeError('extras: không phải đối tượng')
          return {
            kind: (x.kind === 'LAB' ? 'LAB' : 'SERVICE') as 'LAB' | 'SERVICE',
            name: str(x.name, 'extras.name'),
            fee: num(x.fee, 'extras.fee'),
            paid: num(x.paid, 'extras.paid'),
            lineId: numOrNull(x.lineId, 'extras.lineId'),
            serviceId: numOrNull(x.serviceId, 'extras.serviceId'),
          }
        })
      : [],
  }
  result.extras = pairExtras(result.invoice.lines, result.extras)
  return result
}

function mapCancel(raw: unknown): CancelResult {
  if (!isObj(raw)) throw decodeError('hủy: không phải đối tượng')
  const outcome = str(raw.outcome, 'hủy.outcome')
  if (outcome !== 'CANCELLED' && outcome !== 'EXISTING') throw decodeError(`hủy.outcome lạ: ${outcome}`)
  const status = str(raw.status, 'hủy.status') as AppointmentStatus
  if (!APPT_STATUSES.includes(status)) throw decodeError(`hủy.status lạ: ${status}`)
  return { appointmentId: num(raw.appointmentId, 'hủy.appointmentId'), status, outcome }
}

// ---------------------------------------------------------------- ánh xạ bổ sung (route đã xác nhận ở lượt 3)
/** AppointmentDto PHẲNG của GET /appointments/packages và POST resource-adjustment (khác AppointmentResponse lồng của POST /appointments). */
export function mapFlatAppointment(raw: unknown): AppointmentDto {
  if (!isObj(raw)) throw decodeError('lịch hẹn phẳng: không phải đối tượng')
  const status = str(raw.status, 'lịch hẹn.status') as AppointmentStatus
  if (!APPT_STATUSES.includes(status)) throw decodeError(`lịch hẹn.status lạ: ${status}`)
  return {
    id: num(raw.id, 'lịch hẹn.id'),
    patientId: num(raw.patientId, 'lịch hẹn.patientId'),
    patientName: typeof raw.patientName === 'string' ? raw.patientName : '',
    healthPlanId: num(raw.healthPlanId, 'lịch hẹn.healthPlanId'),
    packageName: typeof raw.packageName === 'string' ? raw.packageName : '',
    date: dateOf(raw.date, 'lịch hẹn.date'),
    time: timeOf(raw.time, 'lịch hẹn.time'),
    status,
    symptoms: strOrNull(raw.symptoms),
    slotId: num(raw.slotId, 'lịch hẹn.slotId'),
    packageVersionId: num(raw.packageVersionId, 'lịch hẹn.packageVersionId'),
    lockedPrice: num(raw.lockedPrice, 'lịch hẹn.lockedPrice'),
    recordId: numOrNull(raw.recordId, 'lịch hẹn.recordId'),
    cancelReason: strOrNull(raw.cancelReason),
  }
}

function mapSlotAdmin(raw: unknown): SlotAdminDto {
  if (!isObj(raw)) throw decodeError('suất quản trị: không phải đối tượng')
  const state = str(raw.state, 'suất.state')
  if (state !== 'OPEN' && state !== 'CLOSED') throw decodeError(`suất.state lạ: ${state}`)
  return {
    slotId: num(raw.slotId, 'suất.slotId'),
    packageId: num(raw.packageId, 'suất.packageId'),
    date: dateOf(raw.date, 'suất.date'),
    time: timeOf(raw.time, 'suất.time'),
    capacity: num(raw.capacity, 'suất.capacity'),
    state,
    booked: num(raw.booked, 'suất.booked'),
    version: num(raw.version, 'suất.version'),
  }
}

/**
 * ResourceDto của backend: { id, type, refId (SỐ), name, active, capacityByBucket {"HH:mm": n}, version }, KHÔNG có defaultCapacity.
 * Adapter: refId → chuỗi; defaultCapacity = sức chứa lớn nhất trong các khung đã khai (0 nếu không khai); capacityByBucket giữ nguyên
 * khóa "HH:mm" của backend (khác khóa "YYYY-MM-DD HH:mm" của mock: chỉ hiển thị, không suy ra ngày).
 */
function mapResource(raw: unknown): ResourceDto {
  if (!isObj(raw)) throw decodeError('nguồn lực: không phải đối tượng')
  const type = str(raw.type, 'nguồn lực.type')
  if (type !== 'PHONG' && type !== 'NHAN_LUC') throw decodeError(`nguồn lực.type lạ: ${type}`)
  const buckets: Record<string, number> = {}
  if (isObj(raw.capacityByBucket)) for (const [k, v] of Object.entries(raw.capacityByBucket)) buckets[k] = num(v, 'nguồn lực.capacityByBucket')
  return {
    id: num(raw.id, 'nguồn lực.id'),
    type,
    refId: String(num(raw.refId, 'nguồn lực.refId')),
    name: str(raw.name, 'nguồn lực.name'),
    active: raw.active === true,
    defaultCapacity: Math.max(0, ...Object.values(buckets)),
    capacityByBucket: buckets,
    version: num(raw.version, 'nguồn lực.version'),
  }
}

function mapImpact(raw: unknown): ResourceImpactDto {
  if (!isObj(raw)) throw decodeError('ảnh hưởng nguồn lực: không phải đối tượng')
  const list = (v: unknown, what: string): Obj[] => {
    if (!Array.isArray(v)) throw decodeError(`${what}: không phải mảng`)
    return v.map((x) => {
      if (!isObj(x)) throw decodeError(`${what}: phần tử không phải đối tượng`)
      return x
    })
  }
  return {
    affectedAppointments: list(raw.affectedAppointments, 'affectedAppointments').map((x) => ({ id: num(x.id, 'affected.id'), date: dateOf(x.date, 'affected.date'), time: timeOf(x.time, 'affected.time') })),
    openProgress: list(raw.openProgress, 'openProgress').map((x) => ({ recordId: num(x.recordId, 'openProgress.recordId'), stepId: num(x.stepId, 'openProgress.stepId') })),
  }
}

function mapAllocation(raw: unknown): { doctorId: number; bucketStart: string; resourceId: number | null } {
  if (!isObj(raw)) throw decodeError('phân bổ: không phải đối tượng')
  const bucket = isoOrNull(raw.bucketStart)
  if (!bucket) throw decodeError('phân bổ.bucketStart: sai định dạng')
  return { doctorId: num(raw.doctorId, 'phân bổ.doctorId'), bucketStart: bucket, resourceId: numOrNull(raw.resourceId, 'phân bổ.resourceId') }
}

const bucketTime = (key: string): string => key.slice(-5) // "YYYY-MM-DD HH:mm" hoặc "HH:mm" → "HH:mm" (backend khai theo giờ trong ngày)

/** Trải sức chứa đều ra các khung 30 phút trong giờ hoạt động (backend không có defaultCapacity: khung không khai = 0). */
function spreadCapacity(capacity: number): Record<string, number> {
  const out: Record<string, number> = {}
  for (let m = toMinutes(OPEN_FROM); m < toMinutes(OPEN_UNTIL); m += BUCKET_MINUTES) out[fromMinutes(m)] = capacity
  return out
}

// ---------------------------------------------------------------- adapter
/** Kích thước trang và giới hạn an toàn số trang cho nguồn 'legacy-paged' (100 × 100 = 10.000 lịch cho một truy vấn). */
const LIST_PAGE_SIZE = 100
const LIST_MAX_PAGES = 100

export function createHttpApi(transport: HttpTransport, options: HttpApiOptions): D8PkgApi {
  const call = async (req: HttpRequest, what: string): Promise<unknown> => unwrap(await send(transport, req), what)
  const arrayOf = (data: unknown, what: string): unknown[] => {
    if (!Array.isArray(data)) throw decodeError(`${what}: không phải mảng`)
    return data
  }

  const getPackage = async (id: number): Promise<PackageDto> => {
    const pkg = mapPackage(await call({ method: 'GET', path: `/services/optional/${id}` }, 'chi tiết gói'))
    if (!pkg) throw new AppError('APPT_400_SERVICE') // dịch vụ tồn tại nhưng không phải gói đặt trực tuyến
    return pkg
  }

  const getProgress = async (recordId: number): Promise<ReceptionResult> => {
    const out = mapReception(await call({ method: 'GET', path: `/medical-record/${recordId}/steps` }, 'tiến trình phiếu'), 'EXISTING')
    if (!out) throw decodeError('tiến trình phiếu: phản hồi không có phiếu')
    return out
  }

  // Nguồn cũ (Spring Page): tải HẾT các trang của một truy vấn (page bắt đầu từ 1; data.content, data.totalPages, data.last).
  // Tuần tự từng trang để thứ tự ổn định. Một trang lỗi thì CẢ truy vấn lỗi (không trả danh sách thiếu mà người dùng tưởng đủ).
  const fetchAllPages = async (path: string, query: Record<string, string | number | undefined>): Promise<unknown[]> => {
    const rows: unknown[] = []
    for (let page = 1; page <= LIST_MAX_PAGES; page += 1) {
      const data = await call({ method: 'GET', path, query: { ...query, page, limit: LIST_PAGE_SIZE } }, `danh sách lịch (trang ${page})`)
      if (!isObj(data) || !Array.isArray(data.content)) throw decodeError(`danh sách lịch (trang ${page}): thiếu content`)
      rows.push(...data.content)
      const totalPages = typeof data.totalPages === 'number' ? data.totalPages : null
      if (totalPages !== null) {
        if (totalPages > LIST_MAX_PAGES) {
          throw new AppError('CLIENT_DECODE', { totalPages }, `Danh sách có ${totalPages} trang, vượt giới hạn an toàn ${LIST_MAX_PAGES} trang của giao diện. Hãy lọc theo ngày hoặc trạng thái.`)
        }
        if (page >= totalPages) return rows
      } else if (data.last === true || data.content.length < LIST_PAGE_SIZE) {
        return rows // thiếu totalPages: dừng khi có cờ `last` hoặc trang chưa đầy (kể cả trang rỗng)
      }
    }
    throw new AppError('CLIENT_DECODE', { maxPages: LIST_MAX_PAGES }, `Danh sách vượt giới hạn an toàn ${LIST_MAX_PAGES} trang của giao diện. Hãy lọc theo ngày hoặc trạng thái.`)
  }

  const listLegacyPaged = async (role: Role, filter: { status?: AppointmentStatus; date?: string }): Promise<AppointmentDto[]> => {
    let rows: unknown[]
    if (role === 'BENH_NHAN') {
      rows = await fetchAllPages('/appointments/me', { date: filter.date, status: filter.status })
    } else {
      // GET /appointments mặc định chỉ trả DA_XAC_NHAN khi không có `status`: muốn đủ phải gọi từng trạng thái
      const statuses = filter.status ? [filter.status] : APPT_STATUSES
      rows = (await Promise.all(statuses.map((status) => fetchAllPages('/appointments', { date: filter.date, status })))).flat()
    }
    // Dữ liệu đổi giữa hai lần lấy trang có thể làm một lịch xuất hiện hai lần: gộp theo id (giữ bản đến sau).
    const byId = new Map<number, AppointmentDto>()
    for (const raw of rows) {
      const appt = mapAppointment(raw, false)
      if (appt) byId.set(appt.id, appt)
    }
    return [...byId.values()].sort((x, y) => (x.date + x.time).localeCompare(y.date + y.time) || x.id - y.id)
  }

  return {
    getPackage,

    // Danh sách gói đầy đủ (bước, salesOpen, version, versionId) trong MỘT lời gọi.
    async getPackages() {
      const list = arrayOf(await call({ method: 'GET', path: '/packages' }, 'danh sách gói'), 'danh sách gói')
      return list.map((x) => mapPackage(x)).filter((p): p is PackageDto => p !== null)
    },

    async getSlots(packageId, date) {
      const data = await call({ method: 'GET', path: '/appointments/package-slots', query: { packageId, date } }, 'suất')
      return arrayOf(data, 'suất').map(mapSlot)
    },

    async listAppointments(filter = {}) {
      const role = options.getRole()
      if (role !== 'BENH_NHAN' && role !== 'LE_TAN' && role !== 'ADMIN') throw new AppError('APPT_403')
      if (options.appointmentsSource === 'legacy-paged') return listLegacyPaged(role, filter)
      // GET /appointments/packages: mảng phẳng, mọi trạng thái khi không truyền status, có recordId và cancelReason, không phân trang.
      // BN chỉ thấy hồ sơ có liên kết đã xác thực (backend lọc).
      const data = await call({ method: 'GET', path: '/appointments/packages', query: { status: filter.status, date: filter.date } }, 'danh sách lịch gói')
      const byId = new Map<number, AppointmentDto>()
      for (const raw of arrayOf(data, 'danh sách lịch gói')) {
        const appt = mapFlatAppointment(raw)
        byId.set(appt.id, appt)
      }
      return [...byId.values()].sort((x, y) => (x.date + x.time).localeCompare(y.date + y.time) || x.id - y.id)
    },

    async book(req) {
      const body = { patientId: req.patientId, healthPlanId: req.healthPlanId, date: req.date, time: hhmm(req.time), symptoms: req.symptoms }
      return mapAppointment(await call({ method: 'POST', path: '/appointments', body }, 'đặt lịch')) as AppointmentDto
    },

    async cancel(appointmentId, req = {}) {
      return mapCancel(await call({ method: 'POST', path: `/appointments/${appointmentId}/cancel`, body: { reason: req.reason } }, 'hủy lịch'))
    },

    async receive(appointmentId, req) {
      const out = mapReception(await call({ method: 'POST', path: `/appointments/${appointmentId}/reception`, body: { paymentCollected: req.paymentCollected, symptoms: req.symptoms } }, 'tiếp nhận'))
      if (!out) throw decodeError('tiếp nhận: phản hồi POST không có phiếu')
      return out
    },

    // GET chưa tiếp nhận → state NOT_RECEIVED → null. Backend chỉ cho LE_TAN/ADMIN (BN và BS nhận 403); bệnh nhân dùng getProgress.
    async getReception(appointmentId) {
      return mapReception(await call({ method: 'GET', path: `/appointments/${appointmentId}/reception` }, 'trạng thái tiếp nhận'), 'EXISTING')
    },

    // Phiếu gói trong ngày (mặc định hôm nay): LT, AD, BS (trong phạm vi phiếu của mình/hàng chờ); BN nhận 403.
    async listRecords(filter = {}) {
      const data = await call({ method: 'GET', path: '/package-records', query: { date: filter.date } }, 'danh sách phiếu gói')
      return arrayOf(data, 'danh sách phiếu gói')
        .map((x) => mapReception(x, 'EXISTING'))
        .filter((r): r is ReceptionResult => r !== null)
    },

    // Tiến trình theo MÃ PHIẾU. Bệnh nhân lấy recordId từ danh sách lịch gói rồi gọi route này (backend kiểm liên kết đã xác thực).
    getProgress,

    async getLabSummary(recordId): Promise<PackageLabSummary> {
      const raw = await call({ method: 'GET', path: `/medical-record/${recordId}/lab-summary` }, 'tổng hợp xét nghiệm')
      if (!isObj(raw) || raw.recordId !== recordId || !Array.isArray(raw.labs) ||
          typeof raw.labsDone !== 'boolean' || typeof raw.canStartExam !== 'boolean') {
        throw decodeError('tổng hợp xét nghiệm: sai phiếu hoặc thiếu dữ liệu')
      }
      const stepState = (value: unknown): StepProgressDto['state'] => {
        if (value === 'CHO' || value === 'DANG_THUC_HIEN' || value === 'HOAN_THANH' || value === 'BO_QUA') return value
        throw decodeError('tổng hợp xét nghiệm: trạng thái bước không hợp lệ')
      }
      const exam = raw.exam
      if (exam !== null && !isObj(exam)) throw decodeError('tổng hợp xét nghiệm: thiếu bước khám')
      return {
        recordId,
        packageName: strOrNull(raw.packageName),
        labsDone: raw.labsDone,
        canStartExam: raw.canStartExam,
        exam: exam && {
          stepId: num(exam.stepId, 'bước khám.stepId'),
          order: num(exam.order, 'bước khám.order'),
          state: stepState(exam.state),
          version: num(exam.version, 'bước khám.version'),
        },
        labs: raw.labs.map((lab) => {
          if (!isObj(lab) || !Array.isArray(lab.values)) throw decodeError('tổng hợp xét nghiệm: bước xét nghiệm không hợp lệ')
          const finished = lab.labStatus === 'HOAN_THANH'
          return {
            stepId: num(lab.stepId, 'xét nghiệm.stepId'),
            name: str(lab.name, 'xét nghiệm.name'),
            room: strOrNull(lab.room),
            state: stepState(lab.state),
            summary: finished ? strOrNull(lab.summary) : null,
            explanation: finished ? strOrNull(lab.explanation) : null,
            note: finished ? strOrNull(lab.note) : null,
            values: finished ? lab.values.map((value) => {
              if (!isObj(value)) throw decodeError('tổng hợp xét nghiệm: chỉ số không hợp lệ')
              return { name: str(value.name, 'chỉ số.name'), value: strOrNull(value.value), unit: strOrNull(value.unit), range: strOrNull(value.range) }
            }) : [],
          }
        }),
      }
    },

    async concludeStep(recordId, stepId, content) {
      const data = await call({ method: 'POST', path: `/medical-record/${recordId}/steps/${stepId}/conclude`, body: content }, 'lưu kết luận phiếu gói')
      if (!isObj(data) || data.id !== recordId || data.status !== 'HOAN_THANH' || (data.outcome !== 'DONE' && data.outcome !== 'ALREADY')) {
        throw decodeError('lưu kết luận phiếu gói: phản hồi không khớp')
      }
      return data.outcome
    },

    async stepCommand(recordId, stepId, action, req) {
      return mapStep(
        await call({ method: 'POST', path: `/medical-record/${recordId}/steps/${stepId}/${action}`, body: { note: req.note, expectedVersion: req.expectedVersion } }, `lệnh bước ${action}`),
      )
    },

    // Hoàn tất phiếu dùng API cũ POST /medical-record/{id}/complete: bắt buộc đủ nội dung khám và expectedVersion (backend:
    // MR_400_REQ nếu thiếu trường). Trang gói khám không thu nội dung này, nên thiếu `content` thì báo ngay, KHÔNG gửi thân rỗng.
    async completeRecord(recordId, content) {
      if (!content) {
        throw new AppError('CLIENT_COMPLETE_NEEDS_CONTENT')
      }
      await call({ method: 'POST', path: `/medical-record/${recordId}/complete`, body: content }, 'hoàn tất phiếu')
      return getProgress(recordId) // phản hồi complete là kết quả luồng khám, không phải ReceptionResult: đọc lại tiến trình
    },

    // Thu tiền mặt khoản phát sinh bằng route cũ (B: DOI-CHIEU-CLOSEOUT mục 2): POST /invoices/pay-cash {medicalRecordId, healthPlanIds:[serviceId], totalAmount}.
    // serviceId lấy từ dòng hóa đơn ghép với khoản bằng lineId (pairExtras); không ghép được duy nhất thì KHÔNG gửi tiền. Thu lặp: backend trả 409 PAY_409_ALREADY_PAID.
    async payExtra(recordId, index) {
      const view = await getProgress(recordId)
      const extra = view.extras[index]
      if (!extra) throw new AppError('CLIENT_EXTRA_UNMAPPED', { recordId, index }, 'Không tìm thấy khoản phát sinh này trên phiếu. Tải lại phiếu.')
      if (extra.payBlockedReason || extra.serviceId == null) throw new AppError('CLIENT_EXTRA_UNMAPPED', { recordId, index }, extra.payBlockedReason ?? undefined)
      if (extra.paid >= extra.fee) throw new AppError('PAY_409_ALREADY_PAID', { recordId, index })
      await call({ method: 'POST', path: '/invoices/pay-cash', body: { medicalRecordId: recordId, healthPlanIds: [extra.serviceId], totalAmount: extra.fee - extra.paid } }, 'thu tiền phát sinh')
      return getProgress(recordId)
    },

    // Chỉ định phát sinh bằng luồng chỉ định hiện có (B): bác sĩ POST /lab-orders {recordId, healthPlanId} khi đang khám; số bước không đổi,
    // khoản hiện ở extras (LAB). Dịch vụ không phải xét nghiệm chưa được B kiểm (NOT RUN) nên giao diện chỉ cho chọn xét nghiệm.
    async addExtra(recordId, extra) {
      if (!extra.healthPlanId) throw new AppError('CLIENT_EXTRA_NEEDS_SERVICE')
      await call({ method: 'POST', path: '/lab-orders', body: { recordId, healthPlanId: extra.healthPlanId } }, 'thêm chỉ định phát sinh')
      return getProgress(recordId)
    },

    admin: {
      async slots(filter = {}) {
        // BE bắt buộc cả packageId và date; thiếu → ADM_400_REQUEST (để backend trả, không chặn ở client)
        const data = await call({ method: 'GET', path: '/admin/package-slots', query: { packageId: filter.packageId, date: filter.date } }, 'suất quản trị')
        return arrayOf(data, 'suất quản trị').map(mapSlotAdmin)
      },

      async upsertSlot(req) {
        if (req.slotId) {
          return mapSlotAdmin(
            await call({ method: 'PUT', path: '/admin/package-slots', body: { slotId: req.slotId, capacity: req.capacity, state: req.state, expectedVersion: req.expectedVersion } }, 'sửa suất'),
          )
        }
        // tạo mới; suất đã có thì backend trả suất hiện tại
        return mapSlotAdmin(
          await call({ method: 'POST', path: '/admin/package-slots', body: { packageId: req.packageId, date: req.date, time: hhmm(req.time), capacity: req.capacity, state: req.state } }, 'tạo suất'),
        )
      },

      async bulkOpen(req) {
        const body = { packageId: req.packageId, fromDate: req.fromDate, toDate: req.toDate, times: req.times.map(hhmm), capacity: req.capacity }
        return arrayOf(await call({ method: 'POST', path: '/admin/package-slots/bulk', body }, 'mở suất hàng loạt'), 'mở suất hàng loạt').map(mapSlotAdmin)
      },

      async resources() {
        return arrayOf(await call({ method: 'GET', path: '/admin/resources' }, 'nguồn lực'), 'nguồn lực').map(mapResource)
      },

      async resourceImpact(resourceId) {
        return mapImpact(await call({ method: 'GET', path: `/admin/resources/${resourceId}/impact` }, 'ảnh hưởng nguồn lực'))
      },

      async upsertResource(req) {
        // Backend khai sức chứa theo "HH:mm"; defaultCapacity (nếu có và không kèm capacityByBucket) được trải ra mọi khung giờ hoạt động.
        let capacityByBucket: Record<string, number> | undefined
        if (req.capacityByBucket) {
          capacityByBucket = {}
          for (const [k, v] of Object.entries(req.capacityByBucket)) capacityByBucket[bucketTime(k)] = v
        } else if (req.defaultCapacity !== undefined) {
          capacityByBucket = spreadCapacity(req.defaultCapacity)
        }
        const body = { id: req.id, active: req.active, capacityByBucket, expectedVersion: req.expectedVersion }
        return mapResource(await call({ method: 'PUT', path: '/admin/resources', body }, 'sửa nguồn lực'))
      },

      async setAllocation(req) {
        return mapAllocation(await call({ method: 'PUT', path: '/admin/doctor-allocations', body: { doctorId: req.doctorId, bucketStart: req.bucketStart, resourceId: req.resourceId } }, 'phân bổ bác sĩ'))
      },

      // Gỡ phân bổ = PUT /admin/doctor-allocations với resourceId: null (B chốt)
      async removeAllocation(doctorId, bucketStart) {
        await call({ method: 'PUT', path: '/admin/doctor-allocations', body: { doctorId, bucketStart, resourceId: null } }, 'gỡ phân bổ')
      },

      async createVersion(packageId, req) {
        // Tiên quyết khai theo `order` trong cùng yêu cầu; id cục bộ của A (nếu có) → order của bước tương ứng.
        const orderOf = new Map<number, number>()
        req.steps.forEach((st, i) => {
          if (st.id != null) orderOf.set(st.id, st.order ?? i + 1)
        })
        const steps = req.steps.map((st, i) => ({
          order: st.order ?? i + 1,
          type: st.type,
          name: st.name,
          required: st.required,
          roomResourceId: st.resourceId ?? null,
          staffResourceId: st.staffGroupId ?? null,
          labServiceId: st.labServiceId ?? null,
          offsetMinutes: st.offsetMinutes,
          durationMinutes: st.durationMinutes,
          prerequisiteOrders: st.prerequisiteStepIds.map((id) => {
            const order = orderOf.get(id)
            if (order === undefined) throw new AppError('ADM_400_STEP_GRAPH_INVALID', { stepName: st.name, missingPrerequisite: id })
            return order
          }),
        }))
        const pkg = mapPackage(await call({ method: 'POST', path: `/admin/packages/${packageId}/versions`, body: { price: req.price, steps } }, 'tạo phiên bản gói'))
        if (!pkg) throw decodeError('tạo phiên bản gói: phản hồi không phải gói')
        return pkg
      },

      async setSales(packageId, req) {
        const pkg = mapPackage(await call({ method: 'PUT', path: `/admin/packages/${packageId}/sales`, body: { salesOpen: req.salesOpen, expectedVersion: req.expectedVersion } }, 'bật/tắt bán'))
        if (!pkg) throw decodeError('bật/tắt bán: phản hồi không phải gói')
        return pkg
      },

      async adjustResource(appointmentId, req) {
        return mapFlatAppointment(
          await call({ method: 'POST', path: `/admin/appointments/${appointmentId}/resource-adjustment`, body: { stepId: req.stepId, newResourceId: req.newResourceId, reason: req.reason } }, 'điều chỉnh nguồn lực'),
        )
      },
    },
  }
}
