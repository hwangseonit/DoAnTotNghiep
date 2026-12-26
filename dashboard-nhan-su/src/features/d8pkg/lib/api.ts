// Mặt tiền API D8-PKG: giao diện chỉ gọi interface này. B thay `createMockApi` bằng bộ chuyển HTTP (createHttpApi) khi backend sẵn sàng.
import type { D8PkgEngine } from './mockEngine'
import { AppError } from './errors'
import type {
  Actor,
  AllocationRequest,
  AppointmentDto,
  AppointmentStatus,
  BookRequest,
  CancelRequest,
  CancelResult,
  CompleteRecordContent,
  PackageDto,
  PackageLabSummary,
  PackageVersionRequest,
  ReceptionRequest,
  ReceptionResult,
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
} from './types'

export interface D8PkgApi {
  getPackages(): Promise<PackageDto[]>
  getPackage(id: number): Promise<PackageDto>
  getSlots(packageId: number, date: string): Promise<SlotDto[]>
  listAppointments(filter?: { status?: AppointmentStatus; date?: string }): Promise<AppointmentDto[]>
  book(req: BookRequest): Promise<AppointmentDto>
  cancel(appointmentId: number, req?: CancelRequest): Promise<CancelResult>
  receive(appointmentId: number, req: ReceptionRequest): Promise<ReceptionResult>
  getReception(appointmentId: number): Promise<ReceptionResult | null>
  listRecords(filter?: { date?: string }): Promise<ReceptionResult[]>
  getProgress(recordId: number): Promise<ReceptionResult>
  getLabSummary(recordId: number): Promise<PackageLabSummary>
  concludeStep(recordId: number, stepId: number, content: CompleteRecordContent & { expectedStepVersion: number }): Promise<'DONE' | 'ALREADY'>
  stepCommand(recordId: number, stepId: number, action: StepAction, req: StepCommandRequest): Promise<StepProgressDto>
  /** `content`: nội dung khám đủ 5 trường + expectedVersion (API hoàn tất phiếu cũ). Mock bỏ qua; HTTP bắt buộc. */
  completeRecord(recordId: number, content?: CompleteRecordContent): Promise<ReceptionResult>
  payExtra(recordId: number, index: number): Promise<ReceptionResult>
  /** HTTP: `healthPlanId` (mã dịch vụ xét nghiệm) bắt buộc, gửi qua luồng chỉ định hiện có; mock dùng name/fee. */
  addExtra(recordId: number, extra: { name: string; fee: number; healthPlanId?: number }): Promise<ReceptionResult>
  admin: {
    slots(filter?: { packageId?: number; date?: string }): Promise<SlotAdminDto[]>
    upsertSlot(req: SlotUpsertRequest): Promise<SlotAdminDto>
    bulkOpen(req: SlotBulkRequest): Promise<SlotAdminDto[]>
    resources(): Promise<ResourceDto[]>
    resourceImpact(resourceId: number): Promise<ResourceImpactDto>
    upsertResource(req: ResourceUpsertRequest): Promise<ResourceDto>
    setAllocation(req: AllocationRequest): Promise<unknown>
    removeAllocation(doctorId: number, bucketStart: string): Promise<void>
    createVersion(packageId: number, req: PackageVersionRequest): Promise<PackageDto>
    setSales(packageId: number, req: SalesRequest): Promise<PackageDto>
    adjustResource(appointmentId: number, req: ResourceAdjustmentRequest): Promise<AppointmentDto>
  }
}

/** Bộ chuyển mock: mỗi lời gọi chạy với người dùng hiện tại do `getActor` trả về, nên đổi vai trò là đổi quyền ngay. */
export function createMockApi(engine: D8PkgEngine, getActor: () => Actor): D8PkgApi {
  const run = <T>(fn: (actor: Actor) => T): Promise<T> =>
    new Promise<T>((resolve, reject) => {
      try {
        resolve(fn(getActor()))
      } catch (err) {
        reject(err)
      }
    })
  return {
    getPackages: () => run((a) => engine.getPackages(a)),
    getPackage: (id) => run((a) => engine.getPackage(a, id)),
    getSlots: (packageId, date) => run((a) => engine.getSlots(a, packageId, date)),
    listAppointments: (filter) => run((a) => engine.listAppointments(a, filter)),
    book: (req) => run((a) => engine.book(a, req)),
    cancel: (id, req) => run((a) => engine.cancel(a, id, req)),
    receive: (id, req) => run((a) => engine.receive(a, id, req)),
    getReception: (id) => run((a) => engine.getReception(a, id)),
    listRecords: (filter) => run((a) => engine.listRecords(a, filter)),
    getProgress: (id) => run((a) => engine.getProgress(a, id)),
    getLabSummary: async () => { throw new AppError('CLIENT_HTTP_NOT_AVAILABLE') },
    concludeStep: async () => { throw new AppError('CLIENT_HTTP_NOT_AVAILABLE') },
    stepCommand: (r, s, action, req) => run((a) => engine.stepCommand(a, r, s, action, req)),
    completeRecord: (id) => run((a) => engine.completeRecord(a, id)),
    payExtra: (id, i) => run((a) => engine.payExtra(a, id, i)),
    addExtra: (id, extra) => run((a) => engine.addExtra(a, id, extra)),
    admin: {
      slots: (f) => run((a) => engine.adminSlots(a, f)),
      upsertSlot: (r) => run((a) => engine.upsertSlot(a, r)),
      bulkOpen: (r) => run((a) => engine.bulkOpenSlots(a, r)),
      resources: () => run((a) => engine.listResources(a)),
      resourceImpact: (id) => run((a) => engine.resourceImpact(a, id)),
      upsertResource: (r) => run((a) => engine.upsertResource(a, r)),
      setAllocation: (r) => run((a) => engine.setAllocation(a, r)),
      removeAllocation: (d, b) => run((a) => engine.removeAllocation(a, d, b)),
      createVersion: (id, r) => run((a) => engine.createVersion(a, id, r)),
      setSales: (id, r) => run((a) => engine.setSales(a, id, r)),
      adjustResource: (id, r) => run((a) => engine.adjustResource(a, id, r)),
    },
  }
}
