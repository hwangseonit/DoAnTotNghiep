/**
 * D8-R2-FE: luồng tiếp nhận lịch hẹn theo bác sĩ trên dashboard (hợp đồng local-dev/D8_R1_CONTRACT.md).
 *
 * Lõi thuần TypeScript (không React) để kiểm bằng `node --test`. Quy tắc:
 * - Dữ liệu lịch/bệnh nhân/bác sĩ/giá chỉ lấy từ GET /api/appointments/{id}/reception (server), không từ localStorage.
 * - Chỉ tiếp nhận mới khi khoản ban đầu S hợp lệ: số hữu hạn, không âm, và S = 0 đi cùng NONE, S > 0 đi cùng REQUIRED.
 *   Sai/thiếu → khóa, báo cần kiểm tra dữ liệu (không coi là miễn phí).
 * - S > 0: phải tick "đã thu khoản ban đầu" (mặc định KHÔNG tick); S = 0: "Không cần thu", không đòi xác nhận.
 * - Body POST chỉ có symptoms và paymentCollected; không gửi giá/bệnh nhân/bác sĩ/người thu.
 * - Một phiên (session) cho mỗi lần mở/đổi lịch; kết quả async của phiên cũ không cập nhật UI (đổi lịch, đóng, unmount).
 * - fix1: trạng thái POST (pending/uncertain) giữ theo appointment ID trong `ReceptionRegistry`, độc lập với phiên:
 *   phiên cũ vẫn ghi kết quả nghiệp vụ vào registry; mở lại lịch còn mục trong registry thì khóa POST, chỉ cho GET kiểm
 *   tra. NOT_RECEIVED sau kết quả chưa rõ KHÔNG chứng minh POST thất bại.
 * - UNRECONCILED/INCONSISTENT: dừng, báo cần đối soát; không tự sửa.
 */
import type { ReceptionPostTrack, ReceptionRegistry } from './registry'

export type ReceptionState = 'NOT_RECEIVED' | 'RECEIVED' | 'UNRECONCILED' | 'INCONSISTENT' | 'NOT_APPLICABLE'
export type ReceptionOutcome = 'CREATED' | 'EXISTING'
export type PaymentRequirement = 'REQUIRED' | 'NONE'

/** ReceptionResponse của backend (chỉ các trường dashboard dùng). */
export interface ReceptionView {
  outcome?: ReceptionOutcome | null
  state: ReceptionState
  appointmentId: number
  appointmentStatus?: string | null
  appointmentDate?: string | null
  patientId?: number | null
  patientName?: string | null
  doctorId?: number | null
  doctorName?: string | null
  serviceId?: number | null
  /** TRUE: lịch theo dịch vụ này tiếp nhận được (gói khám, khám theo dịch vụ chuyên khoa); do backend trả ở GET. */
  serviceReceptionSupported?: boolean | null
  amount?: number | null
  paymentRequirement?: PaymentRequirement | null
  paymentLabel?: string | null
  medicalRecordId?: number | null
  medicalRecordCode?: string | null
  invoiceId?: number | null
  invoiceCode?: string | null
  invoicePaid?: number | null
}

/** Lỗi đã chuẩn hóa: có phản hồi HTTP (kèm mã nghiệp vụ nếu có) hoặc không có phản hồi (mạng/timeout/hủy). */
export type ReceptionApiError =
  | { kind: 'http'; status: number; code?: string | null; message?: string | null }
  | { kind: 'no-response' }

export interface ReceptionRequestBody {
  symptoms?: string
  paymentCollected?: boolean
}

export interface ReceptionApi {
  get: (appointmentId: number) => Promise<ReceptionView>
  post: (appointmentId: number, body: ReceptionRequestBody) => Promise<ReceptionView>
}

/**
 * idle: chưa mở; loading: đang GET; ready: có thể tiếp nhận; submitting: phiên này đang POST;
 * pending: lịch đang có POST của một phiên trước chưa phản hồi (khóa); checking: đang GET khôi phục;
 * uncertain: kết quả POST chưa rõ, khóa gửi; done: đã tiếp nhận (RECEIVED); blocked: dừng (đối soát, dịch vụ chưa hỗ
 * trợ, dữ liệu phí không hợp lệ, trạng thái/ngày/bác sĩ không hợp lệ, không có quyền); error: không tải được trạng thái.
 */
export type ReceptionPhase =
  | 'idle' | 'loading' | 'ready' | 'submitting' | 'pending' | 'checking' | 'uncertain' | 'done' | 'blocked' | 'error'

export type BlockReason = 'RECONCILE' | 'SERVICE_UNSUPPORTED' | 'NOT_APPLICABLE' | 'INVALID_PAYMENT_DATA' | 'REJECTED'

export interface ReceptionSnapshot {
  phase: ReceptionPhase
  appointmentId: number | null
  view: ReceptionView | null
  paymentConfirmed: boolean
  symptoms: string
  /** Thông báo hiển thị (lỗi, cảnh báo, kết quả). */
  message: string | null
  /** Mã lỗi nghiệp vụ cuối cùng (nếu có). */
  errorCode: string | null
  blockReason: BlockReason | null
  /** Phiếu cần mở ngay (POST CREATED/EXISTING hoặc khôi phục thành RECEIVED sau pending/chưa rõ). */
  openRecordId: number | null
  canSubmit: boolean
}

/** Mã server từ chối chắc chắn mà người dùng có thể sửa tại chỗ (không ghi gì); giữ ở trạng thái ready. */
const FIXABLE_CODES = new Set(['RCP_400_PAYMENT'])
/** Mã cần đối soát. */
const RECONCILE_CODES = new Set(['RCP_409_UNRECONCILED', 'RCP_409_INCONSISTENT'])
/**
 * fix2: allowlist từ chối CHẮC CHẮN của POST /reception — mã nghiệp vụ + HTTP status phải khớp đúng cặp.
 * Đối chiếu source R1 (`AppointmentReceptionCommand.receive`, `BookingActorResolver.requireActor`, `ErrorCode`): mọi mã
 * dưới đây được ném TRƯỚC lần ghi đầu tiên (`medicalRecordRepository.save`), trong transaction của `BookingTransactions`,
 * nên không có gì được ghi:
 * - quyền: AUTH_401_REQUIRED (chưa đăng nhập), APPT_403 (sai vai trò hoặc tài khoản ngừng hoạt động);
 * - yêu cầu/định tuyến: RCP_400_REQ, APPT_404, RCP_409_SERVICE_UNSUPPORTED, RCP_409_TARGET, APPT_409_RETRY;
 * - trạng thái dưới khóa: RCP_409_INCONSISTENT, RCP_409_UNRECONCILED, RCP_409_STATUS;
 * - kiểm tra nghiệp vụ: RCP_409_DATE, RCP_409_DOCTOR_INACTIVE, RCP_409_AMOUNT, RCP_400_PAYMENT.
 * - nhánh gói khám (`PackageReceptionCommand.receive`, kiểm TRƯỚC lần ghi đầu tiên): RCP_409_RESOURCE_UNAVAILABLE (nguồn lực bước
 *   không còn đáp ứng, kèm `affected`), RCP_409_PACKAGE_VERSION_MISSING (phiên bản đã chốt không còn).
 * KHÔNG thuộc allowlist (giữ chưa rõ, GET khôi phục): APPT_409_LOCK, RCP_409_CONFLICT (khóa/ràng buộc khi flush/commit),
 * EXAM_FEE_500*, mọi 5xx, thiếu mã, mã lạ, mã đúng nhưng sai status, 408/429/401/403 không mã (proxy/tầng trung gian),
 * không có phản hồi.
 */
export const DEFINITE_REJECTIONS: Readonly<Record<string, number>> = Object.freeze({
  AUTH_401_REQUIRED: 401,
  APPT_403: 403,
  RCP_400_REQ: 400,
  APPT_404: 404,
  RCP_409_SERVICE_UNSUPPORTED: 409,
  RCP_409_TARGET: 409,
  APPT_409_RETRY: 409,
  RCP_409_INCONSISTENT: 409,
  RCP_409_UNRECONCILED: 409,
  RCP_409_STATUS: 409,
  RCP_409_DATE: 409,
  RCP_409_DOCTOR_INACTIVE: 409,
  RCP_409_AMOUNT: 409,
  RCP_400_PAYMENT: 400,
  RCP_409_RESOURCE_UNAVAILABLE: 409,
  RCP_409_PACKAGE_VERSION_MISSING: 409,
})

/** Phản hồi là từ chối chắc chắn theo allowlist (mã + status khớp) → không có gì được ghi; ngược lại null (chưa rõ). */
export function definiteRejection(error: ReceptionApiError | null | undefined): Extract<ReceptionApiError, { kind: 'http' }> | null {
  if (!error || error.kind !== 'http') return null
  const code = typeof error.code === 'string' ? error.code : null
  if (code == null || !Object.prototype.hasOwnProperty.call(DEFINITE_REJECTIONS, code)) return null
  return DEFINITE_REJECTIONS[code] === error.status ? error : null
}
/** Pha mà thay đổi registry của lịch đang xem phải kích hoạt GET lại (không gồm `submitting`: phiên tự xử lý). */
const REGISTRY_REACTIVE_PHASES = new Set<ReceptionPhase>(['loading', 'checking', 'pending', 'uncertain'])

export const RECEPTION_MESSAGES: Record<string, string> = {
  RCP_400_PAYMENT: 'Cần xác nhận đã thu đủ khoản phí ban đầu trước khi tiếp nhận.',
  RCP_409_DATE: 'Chỉ tiếp nhận đúng ngày hẹn (giờ Việt Nam).',
  RCP_409_DOCTOR_INACTIVE: 'Bác sĩ của lịch đã ngừng hoạt động; hệ thống không tự chuyển bác sĩ khác.',
  RCP_409_AMOUNT: 'Giá trên lịch hẹn không hợp lệ; cần kiểm tra dữ liệu lịch.',
  RCP_409_STATUS: 'Chỉ tiếp nhận lịch đang ở trạng thái đã xác nhận.',
  RCP_409_TARGET: 'Lịch hẹn không có đúng một bác sĩ/dịch vụ hoặc thiếu bệnh nhân.',
  RCP_409_SERVICE_UNSUPPORTED: 'Quầy chỉ tiếp nhận được lịch khám chuyên khoa và gói khám. Lịch của dịch vụ này (ví dụ xét nghiệm lẻ) chưa tiếp nhận được tại đây.',
  RCP_409_UNRECONCILED: 'Lịch đã ở trạng thái "đã tiếp nhận" nhưng không có phiếu liên kết: cần đối soát, không tạo mới.',
  RCP_409_INCONSISTENT: 'Dữ liệu tiếp nhận của lịch mâu thuẫn (phiếu/hóa đơn): cần đối soát, không tự sửa.',
  APPT_409_RETRY: 'Lịch hẹn vừa được thay đổi bởi thao tác khác; đã tải lại thông tin.',
  APPT_403: 'Tài khoản không có quyền tiếp nhận lịch hẹn.',
  AUTH_401_REQUIRED: 'Cần đăng nhập lại để tiếp nhận.',
  APPT_404: 'Không tìm thấy lịch hẹn.',
  RCP_400_REQ: 'Mã lịch hẹn không hợp lệ.',
  RCP_409_RESOURCE_UNAVAILABLE: 'Phòng hoặc nhân lực thực hiện gói không còn đáp ứng. Cần quản trị viên thay thế nguồn lực hoặc hủy lịch, sau đó mở lại để tiếp nhận.',
  RCP_409_PACKAGE_VERSION_MISSING: 'Phiên bản gói đã chốt của lịch không còn; cần quản trị viên kiểm tra cấu hình gói.',
}

const INVALID_PAYMENT_DATA_MESSAGE =
  'Khoản phí ban đầu của lịch không hợp lệ (thiếu, âm hoặc không khớp yêu cầu thu). Không thể tiếp nhận; ' +
  'cần kiểm tra dữ liệu lịch hẹn.'
const UNCERTAIN_MESSAGE =
  'Chưa xác định được kết quả tiếp nhận (mất kết nối, quá thời gian hoặc đang có thao tác khác). ' +
  'Đang kiểm tra lại trạng thái; không gửi lại tự động và không thu thêm tiền.'
const STILL_UNKNOWN_MESSAGE =
  'Chưa thấy kết quả tiếp nhận trên máy chủ. Yêu cầu trước có thể vẫn đang xử lý: hãy "Kiểm tra lại" sau ít phút; ' +
  'không gửi lại và không thu thêm tiền.'
const PENDING_MESSAGE =
  'Yêu cầu tiếp nhận trước đó cho lịch này vẫn đang chờ phản hồi. Không gửi lại và không thu thêm tiền; ' +
  'kết quả sẽ được kiểm tra khi có phản hồi hoặc bấm "Kiểm tra lại".'
const EXISTING_MESSAGE = 'Lịch đã được tiếp nhận trước đó; mở phiếu đã lưu, không thu thêm.'
const CREATED_MESSAGE = 'Tiếp nhận thành công.'
const RECOVERED_MESSAGE = 'Đã xác nhận: lịch đã được tiếp nhận.'

function blank(appointmentId: number | null): ReceptionSnapshot {
  return {
    phase: appointmentId == null ? 'idle' : 'loading',
    appointmentId,
    view: null,
    paymentConfirmed: false,
    symptoms: '',
    message: null,
    errorCode: null,
    blockReason: null,
    openRecordId: null,
    canSubmit: false,
  }
}

/**
 * Yêu cầu thu khoản ban đầu theo hợp đồng R1, hoặc null nếu dữ liệu không hợp lệ:
 * S phải là số hữu hạn, không âm; S = 0 ↔ NONE, S > 0 ↔ REQUIRED.
 */
export function initialPaymentRequirement(view: ReceptionView | null | undefined): PaymentRequirement | null {
  if (!view) return null
  const amount = view.amount
  if (typeof amount !== 'number' || !Number.isFinite(amount) || amount < 0) return null
  if (amount === 0 && view.paymentRequirement === 'NONE') return 'NONE'
  if (amount > 0 && view.paymentRequirement === 'REQUIRED') return 'REQUIRED'
  return null
}

/** Lịch theo dịch vụ (không có bác sĩ) mà backend KHÔNG báo là tiếp nhận được (gói khám/khám chuyên khoa được báo true). */
function isServiceBranch(view: ReceptionView): boolean {
  return view.serviceId != null && view.doctorId == null && view.serviceReceptionSupported !== true
}

export interface ReceptionController {
  open: (appointmentId: number) => void
  close: () => void
  setPaymentConfirmed: (value: boolean) => void
  setSymptoms: (value: string) => void
  submit: () => void
  recheck: () => void
  /** Đánh dấu đã điều hướng tới phiếu (để không mở lại lần nữa). */
  consumeOpenRecord: () => void
  getSnapshot: () => ReceptionSnapshot
  /** Đăng ký nhận snapshot mới (tương thích useSyncExternalStore). */
  subscribe: (listener: () => void) => () => void
  /** Nghe registry để phản ứng khi request của phiên trước kết thúc; trả hàm ngắt. */
  connect: () => () => void
}

export function createReceptionController(api: ReceptionApi, registry: ReceptionRegistry): ReceptionController {
  let snapshot = blank(null)
  /** Phiên hiển thị: tăng khi mở/đổi lịch/đóng. */
  let session = 0
  /** Lần GET: tăng mỗi lần tải, để chỉ nhận kết quả GET mới nhất trong phiên. */
  let loadSeq = 0
  const listeners = new Set<() => void>()

  const trackOf = (appointmentId: number | null): ReceptionPostTrack | undefined =>
    appointmentId == null ? undefined : registry.get(appointmentId)

  const computeCanSubmit = (s: ReceptionSnapshot): boolean => {
    if (s.phase !== 'ready' || s.view == null || s.view.state !== 'NOT_RECEIVED') return false
    if (trackOf(s.appointmentId) != null) return false
    const requirement = initialPaymentRequirement(s.view)
    if (requirement == null) return false
    return requirement === 'NONE' || s.paymentConfirmed
  }

  const publish = (next: ReceptionSnapshot) => {
    snapshot = { ...next, canSubmit: computeCanSubmit(next) }
    for (const listener of [...listeners]) listener()
  }
  const update = (patch: Partial<ReceptionSnapshot>) => publish({ ...snapshot, ...patch })
  const isCurrent = (token: number) => token === session

  /** Pha khóa tương ứng mục registry. */
  const lockedPatch = (track: ReceptionPostTrack): Partial<ReceptionSnapshot> =>
    track === 'pending'
      ? { phase: 'pending', message: PENDING_MESSAGE }
      : { phase: 'uncertain', message: STILL_UNKNOWN_MESSAGE }

  /**
   * Áp dữ liệu server cho phiên hiện tại.
   * fromPost: phản hồi POST của chính phiên này; recovery: GET khôi phục (sau pending/chưa rõ của lịch này).
   */
  const applyView = (view: ReceptionView, opts: { fromPost?: boolean; recovery?: boolean } = {}) => {
    const id = snapshot.appointmentId
    const base: Partial<ReceptionSnapshot> = { view, errorCode: null, blockReason: null }
    if (view.state === 'RECEIVED') {
      const open = opts.fromPost || opts.recovery ? (view.medicalRecordId ?? null) : null
      const message = opts.fromPost
        ? view.outcome === 'EXISTING' ? EXISTING_MESSAGE : CREATED_MESSAGE
        : opts.recovery ? RECOVERED_MESSAGE : null
      update({ ...base, phase: 'done', message, openRecordId: open })
      // Xóa SAU khi đã sang `done` để thông báo registry không kích hoạt GET lặp
      if (id != null) registry.clear(id)
      return
    }
    if (view.state === 'UNRECONCILED' || view.state === 'INCONSISTENT') {
      update({ ...base, phase: 'blocked', blockReason: 'RECONCILE',
        message: RECEPTION_MESSAGES[view.state === 'UNRECONCILED' ? 'RCP_409_UNRECONCILED' : 'RCP_409_INCONSISTENT'] })
      return
    }
    if (view.state === 'NOT_APPLICABLE') {
      update({ ...base, phase: 'blocked', blockReason: 'NOT_APPLICABLE', message: RECEPTION_MESSAGES.RCP_409_STATUS })
      return
    }
    // NOT_RECEIVED
    if (isServiceBranch(view)) {
      update({ ...base, phase: 'blocked', blockReason: 'SERVICE_UNSUPPORTED', message: RECEPTION_MESSAGES.RCP_409_SERVICE_UNSUPPORTED })
      return
    }
    const track = trackOf(id)
    if (track != null) {
      // Request trước còn chờ/chưa rõ: NOT_RECEIVED không chứng minh thất bại → giữ khóa, chỉ cho kiểm tra lại
      update({ ...base, ...lockedPatch(track) })
      return
    }
    if (initialPaymentRequirement(view) == null) {
      update({ ...base, phase: 'blocked', blockReason: 'INVALID_PAYMENT_DATA', message: INVALID_PAYMENT_DATA_MESSAGE })
      return
    }
    update({ ...base, phase: 'ready', message: opts.recovery ? null : snapshot.message })
  }

  const load = (token: number, recovery: boolean) => {
    const id = snapshot.appointmentId
    if (id == null) return
    loadSeq += 1
    const seq = loadSeq
    const fresh = () => isCurrent(token) && seq === loadSeq && snapshot.appointmentId === id
    api.get(id).then(
      (view) => {
        if (!fresh()) return
        applyView(view, { recovery })
      },
      (error: ReceptionApiError) => {
        if (!fresh()) return
        const track = trackOf(id)
        if (track != null) {
          update(lockedPatch(track))
          return
        }
        const code = error?.kind === 'http' ? error.code ?? null : null
        update({ phase: 'error', errorCode: code,
          message: (code && RECEPTION_MESSAGES[code]) || 'Không tải được thông tin tiếp nhận. Hãy thử "Kiểm tra lại".' })
      },
    )
  }

  const onRegistryChange = (appointmentId: number) => {
    if (appointmentId !== snapshot.appointmentId) return
    if (!REGISTRY_REACTIVE_PHASES.has(snapshot.phase)) return
    // Request của phiên trước vừa có kết quả (hoặc vừa thành chưa rõ): kiểm tra lại bằng GET, không POST
    update({ phase: 'checking' })
    load(session, true)
  }

  return {
    open(appointmentId) {
      session += 1
      publish(blank(appointmentId))
      const track = trackOf(appointmentId)
      if (track != null) update({ phase: 'checking', message: track === 'pending' ? PENDING_MESSAGE : UNCERTAIN_MESSAGE })
      load(session, track != null)
    },
    close() {
      session += 1
      publish(blank(null))
    },
    setPaymentConfirmed(value) {
      if (snapshot.phase !== 'ready') return
      update({ paymentConfirmed: value })
    },
    setSymptoms(value) {
      if (snapshot.phase !== 'ready') return
      update({ symptoms: value })
    },
    submit() {
      if (!snapshot.canSubmit || snapshot.appointmentId == null || snapshot.view == null) return
      const token = session
      const id = snapshot.appointmentId
      const symptoms = snapshot.symptoms.trim()
      const body: ReceptionRequestBody = {}
      if (symptoms) body.symptoms = symptoms
      if (initialPaymentRequirement(snapshot.view) === 'REQUIRED') body.paymentCollected = true
      update({ phase: 'submitting', message: null, errorCode: null })
      registry.set(id, 'pending')
      api.post(id, body).then(
        (view) => {
          // Kết quả nghiệp vụ của đúng lịch `id`, ghi vào registry bất kể phiên hiển thị
          if (view.state === 'RECEIVED') registry.clear(id)
          else registry.set(id, 'uncertain')
          if (!isCurrent(token)) return
          if (view.state === 'RECEIVED') {
            applyView(view, { fromPost: true })
            return
          }
          update({ phase: 'checking', message: UNCERTAIN_MESSAGE })
          load(token, true)
        },
        (error: ReceptionApiError) => {
          const rejection = definiteRejection(error)
          if (rejection == null) registry.set(id, 'uncertain')
          else registry.clear(id) // server từ chối chắc chắn: không có gì được ghi
          if (!isCurrent(token)) return
          if (rejection == null) {
            update({ phase: 'checking', message: UNCERTAIN_MESSAGE,
              errorCode: error?.kind === 'http' ? error.code ?? null : null })
            load(token, true)
            return
          }
          const code = rejection.code ?? null
          const message = (code && RECEPTION_MESSAGES[code]) || rejection.message || 'Máy chủ từ chối tiếp nhận.'
          if (code === 'APPT_409_RETRY') {
            // Lịch vừa đổi: tải lại và bắt xác nhận thu lại theo dữ liệu mới
            update({ phase: 'loading', errorCode: code, message, paymentConfirmed: false })
            load(token, false)
            return
          }
          if (code && FIXABLE_CODES.has(code)) {
            update({ phase: 'ready', errorCode: code, message })
            return
          }
          update({ phase: 'blocked', errorCode: code, message,
            blockReason: code && RECONCILE_CODES.has(code) ? 'RECONCILE'
              : code === 'RCP_409_SERVICE_UNSUPPORTED' ? 'SERVICE_UNSUPPORTED' : 'REJECTED' })
        },
      )
    },
    recheck() {
      if (snapshot.appointmentId == null) return
      if (!['pending', 'uncertain', 'error', 'blocked', 'done'].includes(snapshot.phase)) return
      const recovery = trackOf(snapshot.appointmentId) != null
      update({ phase: recovery ? 'checking' : 'loading', openRecordId: null })
      load(session, recovery)
    },
    consumeOpenRecord() {
      if (snapshot.openRecordId != null) update({ openRecordId: null })
    },
    getSnapshot() {
      return snapshot
    },
    subscribe(listener) {
      listeners.add(listener)
      return () => {
        listeners.delete(listener)
      }
    },
    connect() {
      return registry.subscribe(onRegistryChange)
    },
  }
}

/** Đích điều hướng khi cần mở phiếu (trang chi tiết phiếu của lễ tân), hoặc null. */
export function recordRouteFor(openRecordId: number | null): { to: '/medical-records/$id'; params: { id: string } } | null {
  if (openRecordId == null) return null
  return { to: '/medical-records/$id', params: { id: String(openRecordId) } }
}

/** Nhãn trạng thái lịch hẹn theo D8-R1: HOAN_THANH của LỊCH nghĩa là "đã tiếp nhận" (không phải khám xong). */
export const APPOINTMENT_RECEIVED_LABEL = 'Đã tiếp nhận'

/** Định dạng tiền VNĐ cho hiển thị; không dùng để quyết định nghiệp vụ. */
export function formatAmount(amount: number | null | undefined): string {
  if (typeof amount !== 'number' || !Number.isFinite(amount)) return '—'
  return `${amount.toLocaleString('vi-VN')} đ`
}
