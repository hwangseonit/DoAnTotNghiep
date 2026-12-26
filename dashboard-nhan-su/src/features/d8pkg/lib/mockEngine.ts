// "Backend giả" trong bộ nhớ cho D8-PKG v2.0 (CHỜ DUYỆT): thực thi các quy tắc đã chốt trong hợp đồng để dựng và kiểm giao diện song song với B.
// KHÔNG thay thế backend: không có khóa, không có tranh chấp thật. Các ca đồng thời (N1, N2, L1–L2, T3) thuộc MySQL IT của backend;
// ở đây chỉ kiểm kết quả tuần tự tương đương (bên nào "lấy khóa trước" thì thắng) và bất biến "không có phiếu/hóa đơn dở".
import { AppError } from './errors'
import { can, stepAction } from './permissions'
import {
  DRAFT_META,
  SEED_DOCTORS,
  SEED_PACKAGES,
  SEED_PATIENTS,
  SEED_RESOURCES,
  SEED_SLOT_CAPACITY,
  SEED_SLOT_TIMES,
  seedAllocationKeys,
} from './mockData'
import { BUCKET_MINUTES, OPEN_UNTIL, addDays, bucketKey, bucketsOf, hhmm, minutesBetween, shiftOf, toMinutes, vnParts, withSeconds } from './time'
import type {
  Actor,
  AllocationRequest,
  AppointmentDto,
  AppointmentStatus,
  BookRequest,
  CancelRequest,
  CancelResult,
  DraftMeta,
  ExtraDto,
  InvoiceDto,
  InvoiceLineDto,
  PackageDto,
  PackageStep,
  PackageVersionRequest,
  ReceptionRequest,
  ReceptionResult,
  RecordStatus,
  ResourceAdjustmentRequest,
  ResourceDto,
  ResourceImpactDto,
  ResourceUpsertRequest,
  SalesRequest,
  SlotAdminDto,
  SlotBulkRequest,
  SlotDto,
  SlotUpsertRequest,
  StepAction,
  StepCommandRequest,
  StepProgressDto,
  StepState,
} from './types'

interface VersionRec {
  id: number
  packageId: number
  price: number
  steps: PackageStep[]
}
interface PackageRec {
  id: number
  code: string
  name: string
  description: string
  salesOpen: boolean
  version: number // phiên bản bản ghi (expectedVersion của lệnh tắt/bật bán)
  currentVersionId: number
}
interface ResourceRec {
  id: number
  type: 'PHONG' | 'NHAN_LUC'
  refId: string
  name: string
  active: boolean
  defaultCapacity: number
  capacityByBucket: Record<string, number>
  version: number
}
interface SlotRec {
  id: number
  packageId: number
  date: string
  time: string // HH:mm
  capacity: number
  state: 'OPEN' | 'CLOSED'
  version: number
}
interface AppointmentRec {
  id: number
  patientId: number
  healthPlanId: number
  versionId: number
  slotId: number
  date: string
  time: string
  status: AppointmentStatus
  symptoms: string | null
  lockedPrice: number
  bookedBy: number
  cancelReason: string | null
  recordId: number | null
  adjustments: { stepId: number; fromResourceId: number | null; toResourceId: number; reason: string; by: string }[]
}
interface HoldRec {
  appointmentId: number
  stepId: number
  resourceId: number
  bucket: string
}
interface StepRec {
  stepId: number
  order: number
  type: PackageStep['type']
  name: string
  required: boolean
  prerequisiteStepIds: number[]
  state: StepState
  startedAt: string | null
  finishedAt: string | null
  performedBy: string | null
  labOrderId: number | null
  skipReason: string | null
  version: number
}
interface ExtraRec {
  kind: 'LAB' | 'SERVICE'
  name: string
  fee: number
  paid: number
}
interface RecordRec {
  id: number
  code: string
  appointmentId: number
  patientId: number
  versionId: number
  doctorId: number | null
  doctorName: string | null
  completed: boolean
  invoiceId: number
  invoiceCode: string
  packageFee: number
  cashier: string
  steps: StepRec[]
  extras: ExtraRec[]
}
interface Allocation {
  doctorId: number
  bucketStart: string
  resourceId: number
}
interface State {
  seq: Record<string, number>
  packages: PackageRec[]
  versions: VersionRec[]
  resources: ResourceRec[]
  slots: SlotRec[]
  allocations: Allocation[]
  appointments: AppointmentRec[]
  holds: HoldRec[]
  records: RecordRec[]
}

const OCCUPYING: AppointmentStatus[] = ['DA_XAC_NHAN', 'HOAN_THANH', 'KHONG_DEN']
const CANCEL_DEADLINE_MINUTES = 120 // M2: bệnh nhân hủy trước giờ hẹn tối thiểu 2 giờ
const MAX_DAYS_AHEAD = 8

export interface EngineOptions {
  now?: () => Date
  seed?: boolean
}

export class D8PkgEngine {
  private state: State
  private nowFn: () => Date
  readonly draft: DraftMeta = DRAFT_META

  constructor(options: EngineOptions = {}) {
    this.nowFn = options.now ?? (() => new Date())
    this.state = this.emptyState()
    if (options.seed !== false) this.seed()
  }

  // ------------------------------------------------------------------ nền tảng
  setNow(now: () => Date) {
    this.nowFn = now
  }
  today(): string {
    return vnParts(this.nowFn()).date
  }
  private clock() {
    return vnParts(this.nowFn())
  }
  private nextId(name: string): number {
    this.state.seq[name] = (this.state.seq[name] ?? 0) + 1
    return this.state.seq[name]
  }
  private emptyState(): State {
    return { seq: {}, packages: [], versions: [], resources: [], slots: [], allocations: [], appointments: [], holds: [], records: [] }
  }
  toJSON(): State {
    return JSON.parse(JSON.stringify(this.state)) as State
  }
  loadJSON(data: State) {
    this.state = JSON.parse(JSON.stringify(data)) as State
  }
  reset() {
    this.state = this.emptyState()
    this.seed()
  }

  private seed() {
    const today = this.today()
    this.state.seq = { version: 100, slot: 0, appointment: 0, record: 0, invoice: 0, lab: 0, step: 10000 }
    for (const r of SEED_RESOURCES) {
      this.state.resources.push({ id: r.id, type: r.type, refId: r.refId, name: r.name, active: true, defaultCapacity: r.defaultCapacity, capacityByBucket: {}, version: 1 })
    }
    for (const p of SEED_PACKAGES) {
      const versionId = p.id * 10 + 1
      this.state.versions.push({ id: versionId, packageId: p.id, price: p.price, steps: JSON.parse(JSON.stringify(p.steps)) as PackageStep[] })
      this.state.packages.push({ id: p.id, code: p.code, name: p.name, description: p.description, salesOpen: true, version: 1, currentVersionId: versionId })
    }
    for (const a of seedAllocationKeys(today)) this.state.allocations.push(a)
    for (const p of SEED_PACKAGES) {
      for (let d = 1; d <= MAX_DAYS_AHEAD; d += 1) {
        for (const time of SEED_SLOT_TIMES) {
          this.state.slots.push({ id: this.nextId('slot'), packageId: p.id, date: addDays(today, d), time, capacity: SEED_SLOT_CAPACITY, state: 'OPEN', version: 1 })
        }
      }
    }
  }

  // ------------------------------------------------------------------ truy cập dữ liệu
  private pkgRec(id: number): PackageRec | undefined {
    return this.state.packages.find((p) => p.id === id)
  }
  private versionRec(id: number): VersionRec | undefined {
    return this.state.versions.find((v) => v.id === id)
  }
  private resRec(id: number | null | undefined): ResourceRec | undefined {
    return this.state.resources.find((r) => r.id === id)
  }
  private patientName(id: number): string {
    return SEED_PATIENTS.find((p) => p.id === id)?.name ?? `Bệnh nhân #${id}`
  }
  private doctorName(id: number | null): string | null {
    if (id == null) return null
    return SEED_DOCTORS.find((d) => d.id === id)?.name ?? `Bác sĩ #${id}`
  }
  private requireCan(actor: Actor, action: Parameters<typeof can>[1], code = 'APPT_403') {
    if (!can(actor.role, action)) throw new AppError(code)
  }
  private requireAdmin(actor: Actor) {
    if (actor.role !== 'ADMIN') throw new AppError('ADM_403_FORBIDDEN')
  }

  // ------------------------------------------------------------------ sức chứa
  private capacityOf(resource: ResourceRec, bucket: string): number {
    if (resource.type === 'NHAN_LUC') {
      return this.state.allocations.filter((a) => a.resourceId === resource.id && a.bucketStart === bucket).length
    }
    return resource.capacityByBucket[bucket] ?? resource.defaultCapacity
  }
  private heldOf(resourceId: number, bucket: string, exceptAppointmentId?: number): number {
    return this.state.holds.filter((h) => h.resourceId === resourceId && h.bucket === bucket && h.appointmentId !== exceptAppointmentId).length
  }
  /** Danh sách (bước, nguồn lực, khung) mà một lịch đặt ở giờ đến `time` cần giữ. */
  private requirements(version: VersionRec, date: string, time: string): { stepId: number; resourceId: number; bucket: string }[] {
    const arrival = toMinutes(hhmm(time))
    const out: { stepId: number; resourceId: number; bucket: string }[] = []
    for (const step of version.steps) {
      const buckets = bucketsOf(date, arrival + step.offsetMinutes, step.durationMinutes)
      for (const resourceId of [step.resourceId, step.staffGroupId]) {
        if (resourceId == null) continue
        for (const bucket of buckets) out.push({ stepId: step.id, resourceId, bucket })
      }
    }
    return out
  }
  private bookedCount(slot: SlotRec): number {
    return this.state.appointments.filter((a) => a.slotId === slot.id && OCCUPYING.includes(a.status)).length
  }

  // ------------------------------------------------------------------ danh mục
  private toPackageDto(p: PackageRec): PackageDto {
    const v = this.versionRec(p.currentVersionId) as VersionRec
    return { id: p.id, code: p.code, name: p.name, price: v.price, description: p.description, type: 'DICH_VU', salesOpen: p.salesOpen, version: p.version, versionId: v.id, steps: v.steps.map((s) => ({ ...s, prerequisiteStepIds: [...s.prerequisiteStepIds] })) }
  }
  getPackages(actor: Actor): PackageDto[] {
    this.requireCan(actor, 'VIEW_CATALOG')
    return this.state.packages.map((p) => this.toPackageDto(p))
  }
  getPackage(actor: Actor, id: number): PackageDto {
    this.requireCan(actor, 'VIEW_CATALOG')
    const p = this.pkgRec(id)
    if (!p) throw new AppError('APPT_400_SERVICE')
    return this.toPackageDto(p)
  }
  getSlots(actor: Actor, packageId: number, date: string): SlotDto[] {
    this.requireCan(actor, 'VIEW_CATALOG')
    const pkg = this.pkgRec(packageId)
    if (!pkg) throw new AppError('APPT_400_SERVICE')
    const version = this.versionRec(pkg.currentVersionId) as VersionRec
    return this.state.slots
      .filter((s) => s.packageId === packageId && s.date === date)
      .sort((a, b) => a.time.localeCompare(b.time))
      .map((slot) => {
        const remaining = Math.max(0, slot.capacity - this.bookedCount(slot))
        let state: SlotDto['state'] = slot.state === 'CLOSED' ? 'CLOSED' : 'OPEN'
        let reasonCode: string | null = slot.state === 'CLOSED' ? 'APPT_409_PACKAGE_SLOT_CLOSED' : null
        if (state === 'OPEN' && !pkg.salesOpen) {
          state = 'CLOSED'
          reasonCode = 'APPT_409_PACKAGE_NOT_ON_SALE'
        }
        if (state === 'OPEN' && remaining === 0) {
          state = 'FULL'
          reasonCode = 'APPT_409_PACKAGE_FULL'
        }
        if (state === 'OPEN' && this.resourceBlock(version, slot.date, slot.time, undefined)) {
          state = 'FULL'
          reasonCode = 'APPT_409_PACKAGE_RESOURCE_FULL'
        }
        return { slotId: slot.id, time: withSeconds(slot.time), shift: shiftOf(slot.time), remaining, state, reasonCode }
      })
  }

  /** Trả lý do chặn nếu nguồn lực không đáp ứng một lượt đặt mới (hoặc kiểm nhất quán khi tiếp nhận). */
  private resourceBlock(version: VersionRec, date: string, time: string, existing?: number): { resourceId: number; bucket: string; reason: 'INACTIVE' | 'FULL' } | null {
    // Các bước song song của CHÍNH lượt đặt này cũng cạnh tranh nhau trên cùng nguồn lực/khung: cộng dồn trước khi so với sức chứa.
    const own = new Map<string, number>()
    for (const need of this.requirements(version, date, time)) {
      const res = this.resRec(need.resourceId)
      if (!res || !res.active) return { resourceId: need.resourceId, bucket: need.bucket, reason: 'INACTIVE' }
      const key = `${need.resourceId}|${need.bucket}`
      const mine = (own.get(key) ?? 0) + 1
      own.set(key, mine)
      if (this.heldOf(need.resourceId, need.bucket, existing) + mine > this.capacityOf(res, need.bucket)) return { resourceId: need.resourceId, bucket: need.bucket, reason: 'FULL' }
    }
    return null
  }

  // ------------------------------------------------------------------ lịch hẹn
  private toAppointmentDto(a: AppointmentRec): AppointmentDto {
    const pkg = this.pkgRec(a.healthPlanId)
    return {
      id: a.id,
      patientId: a.patientId,
      patientName: this.patientName(a.patientId),
      healthPlanId: a.healthPlanId,
      packageName: pkg?.name ?? '',
      date: a.date,
      time: withSeconds(a.time),
      status: a.status,
      symptoms: a.symptoms,
      slotId: a.slotId,
      packageVersionId: a.versionId,
      lockedPrice: a.lockedPrice,
      recordId: a.recordId,
      cancelReason: a.cancelReason,
    }
  }
  private visibleTo(actor: Actor, a: AppointmentRec): boolean {
    if (actor.role === 'LE_TAN' || actor.role === 'ADMIN') return true
    if (actor.role === 'BENH_NHAN') return (actor.patientIds ?? []).includes(a.patientId)
    return false
  }
  listAppointments(actor: Actor, filter: { status?: AppointmentStatus; date?: string } = {}): AppointmentDto[] {
    if (!can(actor.role, 'VIEW_OWN_APPOINTMENTS') && !can(actor.role, 'VIEW_ALL_APPOINTMENTS')) throw new AppError('APPT_403')
    return this.state.appointments
      .filter((a) => this.visibleTo(actor, a))
      .filter((a) => (filter.status ? a.status === filter.status : true) && (filter.date ? a.date === filter.date : true))
      .sort((x, y) => (x.date + x.time).localeCompare(y.date + y.time) || x.id - y.id)
      .map((a) => this.toAppointmentDto(a))
  }
  getAppointment(actor: Actor, id: number): AppointmentDto {
    const a = this.state.appointments.find((x) => x.id === id)
    // Không lộ sự tồn tại của lịch người khác (như APPT_404 hiện hành)
    if (!a || !this.visibleTo(actor, a)) throw new AppError('APPT_404')
    return this.toAppointmentDto(a)
  }

  book(actor: Actor, req: BookRequest): AppointmentDto {
    this.requireCan(actor, 'BOOK')
    if (!req || !req.patientId || !req.date || !req.time || !req.healthPlanId) throw new AppError('APPT_400_REQ')
    const pkg = this.pkgRec(req.healthPlanId)
    if (!pkg) throw new AppError('APPT_400_SERVICE')
    if (actor.role === 'BENH_NHAN' && !(actor.patientIds ?? []).includes(req.patientId)) throw new AppError('APPT_403')
    if (!SEED_PATIENTS.some((p) => p.id === req.patientId)) throw new AppError('APPT_400_PATIENT')

    const { date: today, time: nowTime } = this.clock()
    const first = actor.role === 'BENH_NHAN' ? addDays(today, 1) : today
    if (req.date < first || req.date > addDays(today, MAX_DAYS_AHEAD)) throw new AppError('APPT_400_DATE')
    const time = hhmm(req.time)
    if (req.date === today && toMinutes(time) <= toMinutes(nowTime)) throw new AppError('APPT_400_PAST')

    if (!pkg.salesOpen) throw new AppError('APPT_409_PACKAGE_NOT_ON_SALE')
    const slot = this.state.slots.find((s) => s.packageId === pkg.id && s.date === req.date && s.time === time)
    if (!slot || slot.state !== 'OPEN') throw new AppError('APPT_409_PACKAGE_SLOT_CLOSED')
    if (this.bookedCount(slot) >= slot.capacity) throw new AppError('APPT_409_PACKAGE_FULL')
    const version = this.versionRec(pkg.currentVersionId) as VersionRec
    const blocked = this.resourceBlock(version, req.date, time)
    if (blocked) throw new AppError('APPT_409_PACKAGE_RESOURCE_FULL', blocked)
    const arrival = toMinutes(time)
    const busy = this.state.appointments.some(
      (a) => a.patientId === req.patientId && a.date === req.date && OCCUPYING.includes(a.status) && Math.abs(toMinutes(a.time) - arrival) < BUCKET_MINUTES,
    )
    if (busy) throw new AppError('APPT_409_PATIENT')

    // ----- ghi (sau khi mọi điều kiện đã đạt) -----
    const rec: AppointmentRec = {
      id: this.nextId('appointment'),
      patientId: req.patientId,
      healthPlanId: pkg.id,
      versionId: version.id,
      slotId: slot.id,
      date: req.date,
      time,
      status: 'DA_XAC_NHAN',
      symptoms: req.symptoms ?? null,
      lockedPrice: version.price,
      bookedBy: actor.userId,
      cancelReason: null,
      recordId: null,
      adjustments: [],
    }
    this.state.appointments.push(rec)
    for (const need of this.requirements(version, req.date, time)) this.state.holds.push({ appointmentId: rec.id, ...need })
    return this.toAppointmentDto(rec)
  }

  cancel(actor: Actor, id: number, req: CancelRequest = {}): CancelResult {
    this.requireCan(actor, 'CANCEL')
    const a = this.state.appointments.find((x) => x.id === id)
    if (!a) throw new AppError('APPT_404')
    if (!this.visibleTo(actor, a)) throw new AppError('APPT_403') // backend: ngoài quyền = 403
    if (a.status === 'HUY') return { appointmentId: a.id, status: 'HUY', outcome: 'EXISTING' }
    if (a.recordId != null || a.status === 'HOAN_THANH') throw new AppError('APPT_409_CANCEL_AFTER_RECEPTION')
    if (a.status !== 'DA_XAC_NHAN') throw new AppError('APPT_409_CANCEL_NOT_ALLOWED')
    const reason = (req.reason ?? '').trim()
    if (actor.role === 'BENH_NHAN') {
      const { date, time } = this.clock()
      if (minutesBetween(date, time, a.date, a.time) < CANCEL_DEADLINE_MINUTES) throw new AppError('APPT_409_CANCEL_NOT_ALLOWED')
    } else if (!reason) {
      throw new AppError('APPT_400_CANCEL_REASON')
    }
    a.status = 'HUY'
    a.cancelReason = reason || null
    this.state.holds = this.state.holds.filter((h) => h.appointmentId !== a.id) // trả suất và nguồn lực trong cùng một bước
    return { appointmentId: a.id, status: 'HUY', outcome: 'CANCELLED' }
  }

  markNoShow(actor: Actor, id: number): AppointmentDto {
    if (actor.role !== 'LE_TAN' && actor.role !== 'ADMIN') throw new AppError('APPT_403')
    const a = this.state.appointments.find((x) => x.id === id)
    if (!a) throw new AppError('APPT_404')
    const { date, time } = this.clock()
    if (a.status !== 'DA_XAC_NHAN' || minutesBetween(date, time, a.date, a.time) > 0) throw new AppError('APPT_409_CANCEL_NOT_ALLOWED')
    a.status = 'KHONG_DEN' // M3: vẫn chiếm suất và giữ chỗ
    return this.toAppointmentDto(a)
  }

  // ------------------------------------------------------------------ tiếp nhận
  private stepView(rec: RecordRec, step: StepRec): StepProgressDto {
    const done = (s: StepRec) => s.state === 'HOAN_THANH' || (s.state === 'BO_QUA' && !s.required)
    const blockedBy = step.prerequisiteStepIds.filter((pid) => {
      const p = rec.steps.find((x) => x.stepId === pid)
      return p ? !done(p) : false
    })
    return {
      stepId: step.stepId,
      order: step.order,
      type: step.type,
      name: step.name,
      required: step.required,
      state: step.state,
      startedAt: step.startedAt,
      finishedAt: step.finishedAt,
      performedBy: step.performedBy,
      labOrderId: step.labOrderId,
      skipReason: step.skipReason,
      canStart: step.state === 'CHO' && blockedBy.length === 0 && !rec.completed,
      blockedBy,
      version: step.version,
    }
  }
  private recordStatus(rec: RecordRec): RecordStatus {
    if (rec.completed) return 'HOAN_THANH'
    const kham = rec.steps.find((s) => s.type === 'KHAM')
    const labsPending = rec.steps.some((s) => s.type === 'XET_NGHIEM' && s.state !== 'HOAN_THANH' && s.state !== 'BO_QUA')
    if (kham && kham.state === 'HOAN_THANH' && labsPending) return 'CHO_XET_NGHIEM'
    if (rec.steps.some((s) => s.type === 'KHAM' && s.state !== 'CHO')) return 'DANG_KHAM'
    return 'CHO_KHAM'
  }
  private invoiceView(rec: RecordRec): InvoiceDto {
    const pkgName = this.pkgRec(this.versionRec(rec.versionId)?.packageId ?? 0)?.name ?? 'Gói khám'
    const lines: InvoiceLineDto[] = [{ kind: 'PACKAGE', description: pkgName, fee: rec.packageFee, paid: rec.packageFee, status: 'DA_THANH_TOAN' }]
    for (const x of rec.extras) lines.push({ kind: 'EXTRA', description: x.name, fee: x.fee, paid: x.paid, status: x.paid >= x.fee ? 'DA_THANH_TOAN' : 'CHUA_THANH_TOAN' })
    const total = lines.reduce((n, l) => n + l.fee, 0)
    const paid = lines.reduce((n, l) => n + l.paid, 0)
    return { id: rec.invoiceId, code: rec.invoiceCode, total, paid, due: total - paid, status: paid >= total ? 'DA_THANH_TOAN' : 'THANH_TOAN_MOT_PHAN', lines }
  }
  private recordView(rec: RecordRec, outcome: ReceptionResult['outcome']): ReceptionResult {
    const extras: ExtraDto[] = rec.extras.map((x) => ({ ...x }))
    return {
      outcome,
      appointmentId: rec.appointmentId,
      recordId: rec.id,
      recordCode: rec.code,
      recordStatus: this.recordStatus(rec),
      invoice: this.invoiceView(rec),
      steps: rec.steps.map((s) => this.stepView(rec, s)),
      extras,
    }
  }

  receive(actor: Actor, id: number, req: ReceptionRequest = {}): ReceptionResult {
    this.requireCan(actor, 'RECEIVE')
    const a = this.state.appointments.find((x) => x.id === id)
    if (!a) throw new AppError('APPT_404')
    const existing = this.state.records.find((r) => r.appointmentId === a.id)
    // Gọi lặp: luôn trả lại phiếu/hóa đơn cũ, không ghi, không áp lại bất kỳ kiểm tra nào (mục 9.3)
    if (existing) {
      if (a.status !== 'HOAN_THANH') throw new AppError('RCP_409_INCONSISTENT')
      return this.recordView(existing, 'EXISTING')
    }
    if (a.status === 'HOAN_THANH') throw new AppError('RCP_409_UNRECONCILED')
    if (a.status !== 'DA_XAC_NHAN') throw new AppError('RCP_409_STATUS')
    // ----- mọi điều kiện kiểm TRƯỚC lần ghi đầu tiên -----
    if (a.date !== this.today()) throw new AppError('RCP_409_DATE')
    const version = this.versionRec(a.versionId)
    if (!version) throw new AppError('RCP_409_PACKAGE_VERSION_MISSING')
    const bad = this.unavailableSteps(version, a)
    if (bad.length) throw new AppError('RCP_409_RESOURCE_UNAVAILABLE', bad)
    if (a.lockedPrice > 0 && req.paymentCollected !== true) throw new AppError('RCP_400_PAYMENT')

    // ----- ghi đủ bộ hoặc không gì cả -----
    const recId = this.nextId('record')
    const rec: RecordRec = {
      id: recId,
      code: `PKL${a.id}`,
      appointmentId: a.id,
      patientId: a.patientId,
      versionId: version.id,
      doctorId: null,
      doctorName: null,
      completed: false,
      invoiceId: this.nextId('invoice'),
      invoiceCode: `HDL${a.id}`,
      packageFee: a.lockedPrice,
      cashier: actor.name,
      steps: version.steps.map((st) => ({
        stepId: st.id,
        order: st.order,
        type: st.type,
        name: st.name,
        required: st.required,
        prerequisiteStepIds: [...st.prerequisiteStepIds],
        state: st.type === 'TIEP_NHAN' ? 'HOAN_THANH' : 'CHO',
        startedAt: st.type === 'TIEP_NHAN' ? this.stamp() : null,
        finishedAt: st.type === 'TIEP_NHAN' ? this.stamp() : null,
        performedBy: st.type === 'TIEP_NHAN' ? actor.name : null,
        labOrderId: st.type === 'XET_NGHIEM' ? this.nextId('lab') : null,
        skipReason: null,
        version: 0,
      })),
      extras: [],
    }
    this.state.records.push(rec)
    a.recordId = recId
    a.status = 'HOAN_THANH'
    return this.recordView(rec, 'CREATED')
  }
  private unavailableSteps(version: VersionRec, a: AppointmentRec): { stepId: number; resourceId: number; name: string }[] {
    const out: { stepId: number; resourceId: number; name: string }[] = []
    for (const need of this.requirements(version, a.date, a.time)) {
      const res = this.resRec(need.resourceId)
      const over = res ? this.heldOf(need.resourceId, need.bucket) > this.capacityOf(res, need.bucket) : true
      if (!res || !res.active || over) {
        if (!out.some((x) => x.stepId === need.stepId && x.resourceId === need.resourceId)) out.push({ stepId: need.stepId, resourceId: need.resourceId, name: res?.name ?? `#${need.resourceId}` })
      }
    }
    return out
  }
  getReception(actor: Actor, appointmentId: number): ReceptionResult | null {
    if (!can(actor.role, 'VIEW_PROGRESS')) throw new AppError('APPT_403')
    const a = this.state.appointments.find((x) => x.id === appointmentId)
    if (!a || !this.visibleTo(actor, a)) throw new AppError('APPT_404')
    const rec = this.state.records.find((r) => r.appointmentId === appointmentId)
    return rec ? this.recordView(rec, 'EXISTING') : null
  }
  private stamp(): string {
    const { date, time } = this.clock()
    return `${date}T${time}:00`
  }

  // ------------------------------------------------------------------ tiến trình bước
  private recFor(actor: Actor, recordId: number): RecordRec {
    const rec = this.state.records.find((r) => r.id === recordId)
    if (!rec) throw new AppError('STEP_404_NOT_FOUND')
    if (actor.role === 'BENH_NHAN' && !(actor.patientIds ?? []).includes(rec.patientId)) throw new AppError('STEP_404_NOT_FOUND')
    return rec
  }
  getProgress(actor: Actor, recordId: number): ReceptionResult {
    this.requireCan(actor, 'VIEW_PROGRESS', 'STEP_403_FORBIDDEN')
    return this.recordView(this.recFor(actor, recordId), 'EXISTING')
  }
  listRecords(actor: Actor, filter: { date?: string } = {}): ReceptionResult[] {
    this.requireCan(actor, 'VIEW_PROGRESS', 'STEP_403_FORBIDDEN')
    // backend: BN không được liệt kê phiếu (403); bệnh nhân xem từng phiếu qua getProgress
    if (actor.role === 'BENH_NHAN') throw new AppError('STEP_403_FORBIDDEN')
    return this.state.records
      .filter((r) => (filter.date ? this.state.appointments.find((a) => a.id === r.appointmentId)?.date === filter.date : true))
      .filter((r) => {
        if (actor.role === 'BENH_NHAN') return (actor.patientIds ?? []).includes(r.patientId)
        if (actor.role === 'BAC_SI') return r.doctorId == null || r.doctorId === actor.doctorId // hàng chờ chung hoặc được phân công
        return true
      })
      .map((r) => this.recordView(r, 'EXISTING'))
  }

  stepCommand(actor: Actor, recordId: number, stepId: number, action: StepAction, req: StepCommandRequest): StepProgressDto {
    const rec = this.recFor(actor, recordId)
    const step = rec.steps.find((s) => s.stepId === stepId)
    if (!step) throw new AppError('STEP_404_NOT_FOUND')
    if (rec.completed) throw new AppError('MR_409_COMPLETED')
    const needed = stepAction(step.type)
    if (!needed) throw new AppError('STEP_409_STATE') // bước tiếp nhận tự hoàn thành trong giao dịch tiếp nhận
    if (action === 'skip') {
      if (!can(actor.role, 'SKIP_OPTIONAL')) throw new AppError('STEP_403_FORBIDDEN')
    } else if (!can(actor.role, needed)) {
      throw new AppError('STEP_403_FORBIDDEN')
    }
    if (actor.role === 'BAC_SI' && (step.type === 'KHAM' || step.type === 'KET_LUAN')) {
      if (rec.doctorId != null && rec.doctorId !== actor.doctorId) throw new AppError('STEP_403_FORBIDDEN')
    }
    if (req.expectedVersion !== step.version) throw new AppError('STEP_409_STALE')

    const view = this.stepView(rec, step)
    if (action === 'start') {
      if (step.state !== 'CHO') throw new AppError('STEP_409_STATE')
      if (!view.canStart) throw new AppError('STEP_409_ORDER', { blockedBy: view.blockedBy })
      // Bác sĩ nhận phiếu từ hàng chờ chung khi bắt đầu bước bác sĩ đầu tiên. Gói không có bước Khám (xét nghiệm CBC, đường huyết)
      // thì bước Kết luận là bước bác sĩ đầu tiên: hợp đồng chưa nói ai nhận phiếu ở trường hợp này (đã ghi cho B).
      if ((step.type === 'KHAM' || step.type === 'KET_LUAN') && rec.doctorId == null && actor.role === 'BAC_SI') {
        rec.doctorId = actor.doctorId ?? null
        rec.doctorName = this.doctorName(rec.doctorId)
      }
      step.state = 'DANG_THUC_HIEN'
      step.startedAt = this.stamp()
      step.performedBy = actor.name
    } else if (action === 'complete') {
      if (step.state !== 'DANG_THUC_HIEN') throw new AppError('STEP_409_STATE')
      step.state = 'HOAN_THANH'
      step.finishedAt = this.stamp()
    } else {
      if (step.required) throw new AppError('STEP_409_SKIP_REQUIRED')
      if (step.state === 'HOAN_THANH' || step.state === 'BO_QUA') throw new AppError('STEP_409_STATE')
      if (!(req.note ?? '').trim()) throw new AppError('STEP_400_SKIP_REASON')
      step.state = 'BO_QUA'
      step.skipReason = (req.note ?? '').trim()
      step.finishedAt = this.stamp()
      step.performedBy = actor.name
    }
    step.version += 1
    return this.stepView(rec, step)
  }

  completeRecord(actor: Actor, recordId: number): ReceptionResult {
    const rec = this.recFor(actor, recordId)
    if (!can(actor.role, 'COMPLETE_RECORD') || rec.doctorId == null || rec.doctorId !== actor.doctorId) throw new AppError('STEP_403_FORBIDDEN')
    if (rec.completed) return this.recordView(rec, 'EXISTING')
    if (rec.steps.some((s) => s.required && s.state !== 'HOAN_THANH')) throw new AppError('MR_409_STEPS_PENDING')
    rec.completed = true
    return this.recordView(rec, 'EXISTING')
  }

  /** Dịch vụ phát sinh sau tiếp nhận (bác sĩ thêm): hiển thị riêng, thu riêng, không làm phiếu "INCONSISTENT". */
  addExtra(actor: Actor, recordId: number, extra: { name: string; fee: number; kind?: 'LAB' | 'SERVICE' }): ReceptionResult {
    const rec = this.recFor(actor, recordId)
    if (actor.role !== 'BAC_SI' && actor.role !== 'ADMIN') throw new AppError('STEP_403_FORBIDDEN')
    if (rec.completed) throw new AppError('MR_409_COMPLETED')
    rec.extras.push({ kind: extra.kind ?? 'SERVICE', name: extra.name, fee: extra.fee, paid: 0 })
    return this.recordView(rec, 'EXISTING')
  }
  payExtra(actor: Actor, recordId: number, index: number): ReceptionResult {
    this.requireCan(actor, 'PAY_EXTRA', 'APPT_403')
    const rec = this.recFor(actor, recordId)
    const x = rec.extras[index]
    if (!x) throw new AppError('PAY_409_UNRECONCILED')
    if (x.paid >= x.fee) throw new AppError('PAY_409_ALREADY_PAID')
    x.paid = x.fee
    return this.recordView(rec, 'EXISTING')
  }

  // ------------------------------------------------------------------ quản trị
  private slotAdmin(slot: SlotRec): SlotAdminDto {
    return { slotId: slot.id, packageId: slot.packageId, date: slot.date, time: withSeconds(slot.time), capacity: slot.capacity, state: slot.state, booked: this.bookedCount(slot), version: slot.version }
  }
  adminSlots(actor: Actor, filter: { packageId?: number; date?: string } = {}): SlotAdminDto[] {
    this.requireAdmin(actor)
    return this.state.slots
      .filter((s) => (filter.packageId ? s.packageId === filter.packageId : true) && (filter.date ? s.date === filter.date : true))
      .sort((a, b) => (a.date + a.time).localeCompare(b.date + b.time))
      .map((s) => this.slotAdmin(s))
  }
  private validateSlotHours(packageId: number, time: string) {
    const pkg = this.pkgRec(packageId)
    if (!pkg) throw new AppError('APPT_400_SERVICE')
    const version = this.versionRec(pkg.currentVersionId) as VersionRec
    const longest = Math.max(...version.steps.map((s) => s.offsetMinutes + s.durationMinutes))
    if (toMinutes(hhmm(time)) + longest > toMinutes(OPEN_UNTIL)) throw new AppError('ADM_400_SLOT_OUT_OF_HOURS')
  }
  upsertSlot(actor: Actor, req: SlotUpsertRequest): SlotAdminDto {
    this.requireAdmin(actor)
    const time = hhmm(req.time)
    const existing = req.slotId ? this.state.slots.find((s) => s.id === req.slotId) : this.state.slots.find((s) => s.packageId === req.packageId && s.date === req.date && s.time === time)
    if (existing) {
      if (req.expectedVersion != null && req.expectedVersion !== existing.version) throw new AppError('ADM_409_STALE')
      if (req.capacity < this.bookedCount(existing)) throw new AppError('ADM_409_CAPACITY_BELOW_HELD', { booked: this.bookedCount(existing) })
      const changed = existing.capacity !== req.capacity || existing.state !== req.state
      existing.capacity = req.capacity
      existing.state = req.state // đóng suất chỉ chặn đặt mới; lịch đã đặt giữ nguyên
      if (changed) existing.version += 1
      return this.slotAdmin(existing)
    }
    this.validateSlotHours(req.packageId, time)
    const slot: SlotRec = { id: this.nextId('slot'), packageId: req.packageId, date: req.date, time, capacity: req.capacity, state: req.state, version: 1 }
    this.state.slots.push(slot)
    return this.slotAdmin(slot)
  }
  bulkOpenSlots(actor: Actor, req: SlotBulkRequest): SlotAdminDto[] {
    this.requireAdmin(actor)
    for (const t of req.times) this.validateSlotHours(req.packageId, t) // kiểm hết trước khi ghi
    const out: SlotAdminDto[] = []
    for (let d = req.fromDate; d <= req.toDate; d = addDays(d, 1)) {
      for (const t of req.times) {
        const time = hhmm(t)
        const found = this.state.slots.find((s) => s.packageId === req.packageId && s.date === d && s.time === time)
        if (found) {
          out.push(this.slotAdmin(found))
          continue
        }
        const slot: SlotRec = { id: this.nextId('slot'), packageId: req.packageId, date: d, time, capacity: req.capacity, state: 'OPEN', version: 1 }
        this.state.slots.push(slot)
        out.push(this.slotAdmin(slot))
      }
    }
    return out
  }

  listResources(actor: Actor): ResourceDto[] {
    this.requireAdmin(actor)
    return this.state.resources.map((r) => ({ id: r.id, type: r.type, refId: r.refId, name: r.name, active: r.active, defaultCapacity: r.defaultCapacity, capacityByBucket: { ...r.capacityByBucket }, version: r.version }))
  }
  resourceImpact(actor: Actor, resourceId: number): ResourceImpactDto {
    this.requireAdmin(actor)
    const today = this.today()
    const apptIds = new Set(this.state.holds.filter((h) => h.resourceId === resourceId).map((h) => h.appointmentId))
    const affectedAppointments = this.state.appointments
      .filter((a) => apptIds.has(a.id) && a.status === 'DA_XAC_NHAN' && a.date >= today)
      .map((a) => ({ id: a.id, date: a.date, time: withSeconds(a.time) }))
    const openProgress: { recordId: number; stepId: number }[] = []
    for (const rec of this.state.records) {
      const version = this.versionRec(rec.versionId)
      if (!version) continue
      for (const st of rec.steps) {
        const def = version.steps.find((s) => s.id === st.stepId)
        if ((def?.resourceId === resourceId || def?.staffGroupId === resourceId) && (st.state === 'CHO' || st.state === 'DANG_THUC_HIEN') && !rec.completed) openProgress.push({ recordId: rec.id, stepId: st.stepId })
      }
    }
    return { affectedAppointments, openProgress }
  }
  upsertResource(actor: Actor, req: ResourceUpsertRequest): ResourceDto {
    this.requireAdmin(actor)
    const res = this.resRec(req.id)
    if (!res) throw new AppError('APPT_400_SERVICE')
    if (req.expectedVersion !== res.version) throw new AppError('ADM_409_STALE')
    // Rào quản trị (mục 6): tắt nguồn lực khi còn lịch/tiến trình dùng nó thì từ chối
    if (req.active === false && res.active) {
      const impact = this.resourceImpact(actor, res.id)
      if (impact.affectedAppointments.length || impact.openProgress.length) throw new AppError('ADM_409_RESOURCE_HAS_BOOKINGS', impact)
    }
    const nextDefault = req.defaultCapacity ?? res.defaultCapacity
    const nextBuckets = { ...res.capacityByBucket, ...(req.capacityByBucket ?? {}) }
    if (res.type === 'PHONG') {
      const probe = (bucket: string) => nextBuckets[bucket] ?? nextDefault
      for (const h of this.state.holds.filter((x) => x.resourceId === res.id)) {
        if (this.heldOf(res.id, h.bucket) > probe(h.bucket)) throw new AppError('ADM_409_CAPACITY_BELOW_HELD', { resourceId: res.id, bucket: h.bucket })
      }
    }
    res.active = req.active ?? res.active
    res.defaultCapacity = nextDefault
    res.capacityByBucket = nextBuckets
    res.version += 1
    return { id: res.id, type: res.type, refId: res.refId, name: res.name, active: res.active, defaultCapacity: res.defaultCapacity, capacityByBucket: { ...res.capacityByBucket }, version: res.version }
  }
  setAllocation(actor: Actor, req: AllocationRequest): Allocation {
    this.requireAdmin(actor)
    const target = this.resRec(req.resourceId)
    if (!target || target.type !== 'NHAN_LUC') throw new AppError('ADM_409_ALLOCATION_CONFLICT')
    const existing = this.state.allocations.find((a) => a.doctorId === req.doctorId && a.bucketStart === req.bucketStart)
    if (existing && existing.resourceId === req.resourceId) return existing // lặp: không đổi
    if (existing) throw new AppError('ADM_409_ALLOCATION_CONFLICT', { currentResourceId: existing.resourceId }) // UNIQUE (bác sĩ, khung)
    const alloc: Allocation = { doctorId: req.doctorId, bucketStart: req.bucketStart, resourceId: req.resourceId }
    this.state.allocations.push(alloc)
    return alloc
  }
  removeAllocation(actor: Actor, doctorId: number, bucketStart: string): void {
    this.requireAdmin(actor)
    const idx = this.state.allocations.findIndex((a) => a.doctorId === doctorId && a.bucketStart === bucketStart)
    if (idx < 0) return
    const resId = this.state.allocations[idx].resourceId
    const held = this.heldOf(resId, bucketStart)
    const capacityAfter = this.state.allocations.filter((a, i) => i !== idx && a.resourceId === resId && a.bucketStart === bucketStart).length
    if (held > capacityAfter) throw new AppError('ADM_409_CAPACITY_BELOW_HELD', { resourceId: resId, bucket: bucketStart })
    this.state.allocations.splice(idx, 1)
  }

  createVersion(actor: Actor, packageId: number, req: PackageVersionRequest): PackageDto {
    this.requireAdmin(actor)
    const pkg = this.pkgRec(packageId)
    if (!pkg) throw new AppError('APPT_400_SERVICE')
    // `id` trong yêu cầu chỉ là tham chiếu cục bộ để nối tiên quyết; phiên bản mới luôn cấp id bước mới (phiên bản cũ không bị đụng).
    const remap = new Map<number, number>()
    const fresh = req.steps.map((s) => {
      const id = this.nextId('step')
      if (s.id != null) remap.set(s.id, id)
      return { s, id }
    })
    const steps: PackageStep[] = fresh.map(({ s, id }, i) => ({
      ...s,
      id,
      order: i + 1,
      prerequisiteStepIds: s.prerequisiteStepIds.map((p) => remap.get(p) ?? -1),
    }))
    const ids = new Set(steps.map((s) => s.id))
    for (const s of steps) if (s.prerequisiteStepIds.some((p) => !ids.has(p) || p === s.id)) throw new AppError('ADM_400_STEP_GRAPH_INVALID')
    // phát hiện chu trình (DFS)
    const state = new Map<number, 0 | 1 | 2>()
    const byId = new Map(steps.map((s) => [s.id, s]))
    const visit = (id: number): boolean => {
      const mark = state.get(id)
      if (mark === 1) return true
      if (mark === 2) return false
      state.set(id, 1)
      for (const p of byId.get(id)?.prerequisiteStepIds ?? []) if (visit(p)) return true
      state.set(id, 2)
      return false
    }
    if (steps.some((s) => visit(s.id))) throw new AppError('ADM_400_STEP_GRAPH_INVALID')
    for (const s of steps) {
      const finish = Math.max(0, ...s.prerequisiteStepIds.map((p) => (byId.get(p)?.offsetMinutes ?? 0) + (byId.get(p)?.durationMinutes ?? 0)))
      if (s.offsetMinutes < finish) throw new AppError('ADM_400_OFFSET_INVALID', { stepId: s.id })
    }
    const version: VersionRec = { id: this.nextId('version'), packageId, price: req.price, steps }
    this.state.versions.push(version) // phiên bản chỉ thêm, không sửa tại chỗ
    pkg.currentVersionId = version.id
    pkg.version += 1
    return this.toPackageDto(pkg)
  }
  setSales(actor: Actor, packageId: number, req: SalesRequest): PackageDto {
    this.requireAdmin(actor)
    const pkg = this.pkgRec(packageId)
    if (!pkg) throw new AppError('APPT_400_SERVICE')
    if (req.expectedVersion !== pkg.version) throw new AppError('ADM_409_STALE')
    if (pkg.salesOpen !== req.salesOpen) {
      pkg.salesOpen = req.salesOpen // chỉ chặn đặt mới; lịch đã đặt vẫn tiếp nhận theo phiên bản đã chốt
      pkg.version += 1
    }
    return this.toPackageDto(pkg)
  }
  /** Xử lý nguồn lực không đáp ứng cho một lịch đã đặt: chọn nguồn lực thay thế tương đương và ghi lý do (M6: chỉ admin). */
  adjustResource(actor: Actor, appointmentId: number, req: ResourceAdjustmentRequest): AppointmentDto {
    this.requireAdmin(actor)
    if (!req.reason?.trim()) throw new AppError('ADM_400_REQUEST')
    const a = this.state.appointments.find((x) => x.id === appointmentId)
    if (!a) throw new AppError('APPT_404')
    if (a.status !== 'DA_XAC_NHAN') throw new AppError('ADM_409_ADJUST_STATE')
    const target = this.resRec(req.newResourceId)
    if (!target || !target.active) throw new AppError('APPT_409_PACKAGE_RESOURCE_FULL')
    const version = this.versionRec(a.versionId) as VersionRec
    const step = version.steps.find((s) => s.id === req.stepId)
    if (!step) throw new AppError('STEP_404_NOT_FOUND')
    const old = this.state.holds.filter((h) => h.appointmentId === a.id && h.stepId === step.id && this.resRec(h.resourceId)?.type === target.type)
    for (const h of old) {
      if (this.heldOf(target.id, h.bucket) + 1 > this.capacityOf(target, h.bucket)) throw new AppError('APPT_409_PACKAGE_RESOURCE_FULL', { resourceId: target.id, bucket: h.bucket })
    }
    for (const h of old) {
      a.adjustments.push({ stepId: step.id, fromResourceId: h.resourceId, toResourceId: target.id, reason: req.reason.trim(), by: actor.name })
      h.resourceId = target.id
    }
    return this.toAppointmentDto(a)
  }

  // ------------------------------------------------------------------ kiểm bất biến (dùng trong test)
  /** Không có phiếu hoặc hóa đơn dở: mọi lịch HOAN_THANH có đúng 1 phiếu đủ bước; mọi phiếu thuộc lịch HOAN_THANH. */
  checkInvariants(): string[] {
    const problems: string[] = []
    for (const a of this.state.appointments) {
      const recs = this.state.records.filter((r) => r.appointmentId === a.id)
      if (recs.length > 1) problems.push(`lịch ${a.id}: ${recs.length} phiếu`)
      if (a.status === 'HOAN_THANH' && recs.length !== 1) problems.push(`lịch ${a.id}: HOAN_THANH nhưng ${recs.length} phiếu`)
      if (a.status !== 'HOAN_THANH' && recs.length > 0) problems.push(`lịch ${a.id}: ${a.status} nhưng có phiếu`)
      if (a.status === 'HUY' && this.state.holds.some((h) => h.appointmentId === a.id)) problems.push(`lịch ${a.id}: HUY còn giữ chỗ`)
      if (a.status !== 'HUY' && !this.state.holds.some((h) => h.appointmentId === a.id) && this.versionRec(a.versionId)?.steps.some((s) => s.resourceId || s.staffGroupId)) problems.push(`lịch ${a.id}: thiếu giữ chỗ`)
    }
    for (const r of this.state.records) {
      const version = this.versionRec(r.versionId)
      if (!version || r.steps.length !== version.steps.length) problems.push(`phiếu ${r.id}: số bước không khớp phiên bản`)
      if (!this.state.appointments.some((a) => a.id === r.appointmentId && a.recordId === r.id)) problems.push(`phiếu ${r.id}: lịch không trỏ lại`)
      const labs = version ? version.steps.filter((s) => s.type === 'XET_NGHIEM').length : 0
      if (r.steps.filter((s) => s.labOrderId != null).length !== labs) problems.push(`phiếu ${r.id}: số chỉ định không khớp`)
    }
    for (const res of this.state.resources) {
      const buckets = new Set(this.state.holds.filter((h) => h.resourceId === res.id).map((h) => h.bucket))
      for (const b of buckets) if (this.heldOf(res.id, b) > this.capacityOf(res, b)) problems.push(`nguồn lực ${res.id} ${b}: giữ vượt sức chứa`)
    }
    return problems
  }
  counts() {
    return { appointments: this.state.appointments.length, records: this.state.records.length, holds: this.state.holds.length, versions: this.state.versions.length }
  }
  bucket(date: string, time: string): string {
    return bucketKey(date, toMinutes(hhmm(time)))
  }
}
