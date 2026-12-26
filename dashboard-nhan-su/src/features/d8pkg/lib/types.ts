// D8-PKG v2.0 (local-dev/D8_PKG_CONTRACT.md, CHỜ DUYỆT): kiểu dữ liệu theo mục 12 (trạng thái) và mục 14 (DTO).
// Tệp này dùng chung cho web bệnh nhân và dashboard (đồng bộ bằng shared/sync-shared.mjs). Không import gì từ ứng dụng.

export type Role = 'BENH_NHAN' | 'LE_TAN' | 'BAC_SI' | 'ADMIN'

export type StepType = 'TIEP_NHAN' | 'SINH_HIEU' | 'XET_NGHIEM' | 'KHAM' | 'KET_LUAN'
export type StepState = 'CHO' | 'DANG_THUC_HIEN' | 'HOAN_THANH' | 'BO_QUA'
export type AppointmentStatus = 'DA_XAC_NHAN' | 'HOAN_THANH' | 'HUY' | 'KHONG_DEN'
export type RecordStatus = 'CHO_KHAM' | 'DANG_KHAM' | 'CHO_XET_NGHIEM' | 'HOAN_THANH'
export type SlotState = 'OPEN' | 'CLOSED'
export type SlotView = 'OPEN' | 'FULL' | 'CLOSED'
export type Shift = 'SANG' | 'CHIEU'
export type ResourceType = 'PHONG' | 'NHAN_LUC'
export type StepAction = 'start' | 'complete' | 'skip'

/** Bước của phiên bản gói (mục 14: Gói và bước). `resourceId`/`staffGroupId` là phần mở rộng của mock để tính sức chứa. */
export interface PackageStep {
  id: number
  order: number
  type: StepType
  name: string
  required: boolean
  roomNumber: string | null
  roomName: string | null
  offsetMinutes: number
  durationMinutes: number
  prerequisiteStepIds: number[]
  resourceId?: number | null
  staffGroupId?: number | null
  /** Chỉ dùng khi TẠO phiên bản: bắt buộc khi và chỉ khi type = XET_NGHIEM (dịch vụ xét nghiệm của bước). Backend không trả trường này. */
  labServiceId?: number | null
}

export interface PackageDto {
  id: number
  code: string
  name: string
  price: number
  description: string
  type: 'DICH_VU'
  salesOpen: boolean
  /** Phiên bản bản ghi gói (expectedVersion của lệnh tắt/bật bán). Hợp đồng mục 14 chưa nêu trường này: điểm hở cần B chốt. */
  version: number
  versionId: number
  steps: PackageStep[]
}

export interface SlotDto {
  slotId: number
  time: string // HH:mm:ss
  shift: Shift
  remaining: number
  state: SlotView
  reasonCode: string | null
}

export interface BookRequest {
  patientId: number
  healthPlanId: number
  date: string // YYYY-MM-DD
  time: string // HH:mm hoặc HH:mm:ss
  symptoms?: string
}

export interface AppointmentDto {
  id: number
  patientId: number
  patientName: string
  healthPlanId: number
  packageName: string
  date: string
  time: string
  status: AppointmentStatus
  symptoms: string | null
  slotId: number
  packageVersionId: number
  lockedPrice: number
  recordId: number | null
  cancelReason: string | null
}

export interface CancelRequest {
  reason?: string
}

export interface CancelResult {
  appointmentId: number
  status: AppointmentStatus
  outcome: 'CANCELLED' | 'EXISTING'
}

export interface ReceptionRequest {
  paymentCollected?: boolean
  symptoms?: string
}

export interface InvoiceLineDto {
  kind: 'PACKAGE' | 'EXTRA'
  /** Định danh ổn định của dòng hóa đơn (chi_tiet_hoa_don.id); khớp ExtraDto.lineId. */
  lineId?: number | null
  /** Id dịch vụ của dòng; dùng cho pay-cash (healthPlanIds). */
  serviceId?: number | null
  description: string
  fee: number
  paid: number
  status: 'DA_THANH_TOAN' | 'CHUA_THANH_TOAN'
}

export interface InvoiceDto {
  id: number
  code: string
  total: number
  paid: number
  due: number
  status: 'DA_THANH_TOAN' | 'THANH_TOAN_MOT_PHAN'
  lines: InvoiceLineDto[]
}

export interface StepProgressDto {
  stepId: number
  order: number
  type: StepType
  name: string
  required: boolean
  state: StepState
  startedAt: string | null
  finishedAt: string | null
  /** Tên hiển thị người thực hiện (backend chốt: chuỗi). */
  performedBy: string | null
  performedById?: number | null
  labOrderId: number | null
  room?: string | null
  skipReason: string | null
  canStart: boolean
  blockedBy: number[]
  version: number
  /** D8-PKG-STEP-ACCESS: đây là bước kết luận duy nhất của phiên bản gói. */
  conclusion?: boolean
  /** Quyền của NGƯỜI ĐANG XEM với bước này (cùng quy tắc API bước/API xét nghiệm); thiếu (mock/backend cũ) thì dùng ma trận vai trò. */
  permissions?: StepPermissions
}

export interface StepPermissions {
  canStart: boolean
  canAcceptLab: boolean
  canComplete: boolean
  canSkip: boolean
  canConclude: boolean
  /** Mã lỗi khi bị chặn: STEP_409_ORDER (chờ tiên quyết) hoặc STEP_403_FORBIDDEN (sai khoa/phòng hoặc đã giao người khác). */
  reason: string | null
}

export interface ExtraDto {
  kind: 'LAB' | 'SERVICE'
  name: string
  fee: number
  paid: number
  /** Định danh B xác nhận: cùng giá trị với InvoiceLineDto.lineId của dòng phát sinh tương ứng. */
  lineId?: number | null
  /** Id dịch vụ của khoản (đã đối chiếu với dòng cùng lineId); dùng cho pay-cash. */
  serviceId?: number | null
  /**
   * Chỉ chế độ HTTP đặt: có chuỗi = KHÔNG ghép được duy nhất khoản với dòng hóa đơn, nên không được thu (giao diện khóa nút và hiện lý do).
   * Không đặt (mock hoặc ghép được) = cho thu.
   */
  payBlockedReason?: string | null
}

export interface ReceptionResult {
  outcome: 'CREATED' | 'EXISTING'
  appointmentId: number | null
  appointmentLinked?: boolean
  recordId: number
  recordCode: string
  recordStatus: RecordStatus
  invoice: InvoiceDto
  steps: StepProgressDto[]
  extras: ExtraDto[]
  /** D8-PKG-STEP-ACCESS: bước kết luận duy nhất do backend xác định; quyền đọc kết quả tổng hợp của người xem. */
  conclusionStepId?: number | null
  labSummaryReadable?: boolean
}

/** Nội dung khám bắt buộc của API hoàn tất phiếu cũ (POST /medical-record/{id}/complete): đủ 5 trường + expectedVersion (null được nhận). */
export interface CompleteRecordContent {
  symptoms: string | null
  clinicalExamination: string | null
  diagnosis: string | null
  treatmentPlan: string | null
  note: string | null
  expectedVersion: string | null
}

export interface StepCommandRequest {
  note?: string
  expectedVersion: number
}

export interface PackageLabSummary {
  recordId: number
  packageName: string | null
  labsDone: boolean
  canStartExam: boolean
  exam: Pick<StepProgressDto, 'stepId' | 'order' | 'state' | 'version'> | null
  labs: {
    stepId: number
    name: string
    room: string | null
    state: StepState
    summary: string | null
    explanation: string | null
    note: string | null
    values: { name: string; value: string | null; unit: string | null; range: string | null }[]
  }[]
}

// ---------------- Quản trị ----------------
export interface SlotAdminDto {
  slotId: number
  packageId: number
  date: string
  time: string
  capacity: number
  state: SlotState
  booked: number
  version: number
}

export interface SlotUpsertRequest {
  slotId?: number
  packageId: number
  date: string
  time: string
  capacity: number
  state: SlotState
  expectedVersion?: number
}

export interface SlotBulkRequest {
  packageId: number
  fromDate: string
  toDate: string
  times: string[]
  capacity: number
}

export interface ResourceDto {
  id: number
  type: ResourceType
  refId: string
  name: string
  active: boolean
  defaultCapacity: number
  capacityByBucket: Record<string, number>
  version: number
}

export interface ResourceUpsertRequest {
  id: number
  active?: boolean
  defaultCapacity?: number
  capacityByBucket?: Record<string, number>
  expectedVersion: number
}

export interface ResourceImpactDto {
  affectedAppointments: { id: number; date: string; time: string }[]
  openProgress: { recordId: number; stepId: number }[]
}

export interface AllocationRequest {
  doctorId: number
  bucketStart: string // YYYY-MM-DD HH:mm
  resourceId: number
}

export interface PackageVersionRequest {
  price: number
  steps: (Omit<PackageStep, 'id'> & { id?: number })[]
}

export interface SalesRequest {
  salesOpen: boolean
  expectedVersion: number
}

export interface ResourceAdjustmentRequest {
  stepId: number
  newResourceId: number
  reason: string
}

/** Ngữ cảnh người gọi (mock: do bộ chọn vai trò đặt; thật: do backend suy từ token). */
export interface Actor {
  role: Role
  userId: number
  name: string
  /** Hồ sơ bệnh nhân mà tài khoản bệnh nhân có liên kết đã xác thực. */
  patientIds?: number[]
  doctorId?: number
}

/** Trạng thái nháp: giá, ca và sức chứa của 6 gói chưa được duyệt (phụ lục nội dung). */
export interface DraftMeta {
  draft: boolean
  note: string
}
