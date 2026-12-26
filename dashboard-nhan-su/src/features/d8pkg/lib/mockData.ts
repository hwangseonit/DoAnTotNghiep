// Dữ liệu giả cho 6 gói (D8-PKG v2.0). TOÀN BỘ NỘI DUNG Ở ĐÂY LÀ NHÁP: tên bước, giá, phòng, ca, sức chứa và phụ thuộc
// chưa được duyệt (phụ lục nội dung 6 gói do người dùng duyệt riêng). Giao diện phải hiện nhãn "nháp" cho các giá trị này.
import type { Actor, DraftMeta, PackageStep, ResourceType } from './types'
import { addDays, bucketKey, fromMinutes, toMinutes } from './time'

export const DRAFT_META: DraftMeta = {
  draft: true,
  note: 'Giá, ca và sức chứa của 6 gói đang ở trạng thái NHÁP, chưa được duyệt. Dữ liệu chỉ để dựng giao diện.',
}

export interface SeedResource {
  id: number
  type: ResourceType
  refId: string
  name: string
  defaultCapacity: number
}

export interface SeedPackage {
  id: number
  code: string
  name: string
  description: string
  price: number
  steps: PackageStep[]
}

export interface SeedDoctor {
  id: number
  name: string
}

export const SEED_RESOURCES: SeedResource[] = [
  { id: 1, type: 'PHONG', refId: '101A', name: 'Phòng khám Nội tổng quát (101A)', defaultCapacity: 2 },
  { id: 2, type: 'PHONG', refId: '204A', name: 'Phòng Xét nghiệm (204A)', defaultCapacity: 3 },
  { id: 3, type: 'PHONG', refId: 'XN01', name: 'Phòng xét nghiệm đường huyết (XN01)', defaultCapacity: 2 },
  { id: 4, type: 'PHONG', refId: 'A01', name: 'Phòng khám tổng quát 01 (A01)', defaultCapacity: 2 },
  { id: 5, type: 'PHONG', refId: 'A02', name: 'Phòng khám tổng quát 02 (A02)', defaultCapacity: 2 },
  { id: 6, type: 'PHONG', refId: 'TN02', name: 'Quầy tiếp nhận và hướng dẫn khám (TN02)', defaultCapacity: 4 },
  { id: 11, type: 'NHAN_LUC', refId: 'NHOM-NOI', name: 'Nhóm bác sĩ Nội', defaultCapacity: 0 },
  { id: 12, type: 'NHAN_LUC', refId: 'NHOM-XN', name: 'Nhóm bác sĩ Xét nghiệm', defaultCapacity: 0 },
]

export const SEED_DOCTORS: SeedDoctor[] = [
  { id: 11, name: 'BS Trần Văn Sơn' },
  { id: 12, name: 'BS Nguyễn Sỹ Quang Huy' },
  { id: 13, name: 'BS Võ Anh Tuấn' },
  { id: 14, name: 'BS Phạm Hoàng Nam' },
  { id: 15, name: 'BS Lê Thị Hồng' }, // nháp: thêm để gói tổng quát (4 bước xét nghiệm gần nhau) khả thi
  { id: 16, name: 'BS Đặng Minh Khoa' },
]

/** Phân bổ bác sĩ → nhóm theo khung (admin nhập tay, M5). Bác sĩ 11 và 12 thuộc nhóm Nội; 13–16 thuộc nhóm Xét nghiệm. NHÁP. */
export const SEED_ALLOCATION_GROUPS: Record<number, number> = { 11: 11, 12: 11, 13: 12, 14: 12, 15: 12, 16: 12 }

export const SEED_PATIENTS = [
  { id: 1, name: 'Nguyễn Văn An' },
  { id: 2, name: 'Nguyễn Thị Lan' }, // người thân đã liên kết với tài khoản bệnh nhân 101
  { id: 3, name: 'Trần Quốc Bảo' }, // thuộc tài khoản bệnh nhân khác (102)
]

export const MOCK_ACTORS: Record<'BN' | 'BN2' | 'LT' | 'BS' | 'BS2' | 'AD', Actor> = {
  BN: { role: 'BENH_NHAN', userId: 101, name: 'Nguyễn Văn An (bệnh nhân)', patientIds: [1, 2] },
  BN2: { role: 'BENH_NHAN', userId: 102, name: 'Trần Quốc Bảo (bệnh nhân)', patientIds: [3] },
  LT: { role: 'LE_TAN', userId: 201, name: 'Lễ tân Minh Anh' },
  BS: { role: 'BAC_SI', userId: 301, name: 'BS Trần Văn Sơn', doctorId: 11 },
  BS2: { role: 'BAC_SI', userId: 302, name: 'BS Võ Anh Tuấn', doctorId: 13 },
  AD: { role: 'ADMIN', userId: 401, name: 'Quản trị viên' },
}

type StepDef = Omit<PackageStep, 'id' | 'order' | 'roomNumber' | 'roomName'> & { key: string; resource: number | null }

const resourceRoom = (id: number | null | undefined): { roomNumber: string | null; roomName: string | null } => {
  const r = SEED_RESOURCES.find((x) => x.id === id)
  return r && r.type === 'PHONG' ? { roomNumber: r.refId, roomName: r.name } : { roomNumber: null, roomName: null }
}

function build(pkgId: number, defs: StepDef[]): PackageStep[] {
  const ids = new Map<string, number>()
  defs.forEach((d, i) => ids.set(d.key, pkgId * 100 + i + 1))
  return defs.map((d, i) => ({
    id: pkgId * 100 + i + 1,
    order: i + 1,
    type: d.type,
    name: d.name,
    required: d.required,
    ...resourceRoom(d.resource),
    offsetMinutes: d.offsetMinutes,
    durationMinutes: d.durationMinutes,
    prerequisiteStepIds: d.prerequisiteStepIds.map((k) => ids.get(String(k)) as number),
    resourceId: d.resource,
    staffGroupId: d.staffGroupId ?? null,
  }))
}

// prerequisiteStepIds trong StepDef là KHÓA (key) của bước, được đổi thành id khi build.
const s = (
  key: string,
  type: PackageStep['type'],
  name: string,
  resource: number | null,
  offsetMinutes: number,
  durationMinutes: number,
  pre: string[],
  extra: { required?: boolean; staffGroupId?: number | null } = {},
): StepDef => ({
  key,
  type,
  name,
  resource,
  required: extra.required ?? true,
  offsetMinutes,
  durationMinutes,
  prerequisiteStepIds: pre as unknown as number[],
  staffGroupId: extra.staffGroupId ?? null,
})

export const SEED_PACKAGES: SeedPackage[] = [
  {
    id: 1,
    code: 'GOI_KSK_CB',
    name: 'Gói khám sức khỏe cơ bản',
    description: 'Một lượt khám Nội tổng quát kèm xét nghiệm máu tổng quát (CBC) và đường huyết (Glucose). [NHÁP]',
    price: 450000,
    steps: build(1, [
      s('tn', 'TIEP_NHAN', 'Tiếp nhận và xác nhận thanh toán', 6, 0, 10, []),
      s('sh', 'SINH_HIEU', 'Đo sinh hiệu, cân nặng, chiều cao', 6, 10, 10, ['tn']),
      s('cbc', 'XET_NGHIEM', 'Xét nghiệm máu tổng quát (CBC)', 2, 20, 30, ['sh'], { staffGroupId: 12 }),
      s('glu', 'XET_NGHIEM', 'Xét nghiệm đường huyết (Glucose)', 3, 20, 30, ['sh'], { staffGroupId: 12 }),
      s('kham', 'KHAM', 'Khám Nội tổng quát', 1, 20, 30, ['sh'], { staffGroupId: 11 }),
      s('kl', 'KET_LUAN', 'Bác sĩ kết luận và tư vấn', 1, 60, 20, ['cbc', 'glu', 'kham'], { staffGroupId: 11 }),
    ]),
  },
  {
    id: 2,
    code: 'GOI_KSK_TQ',
    name: 'Gói khám sức khỏe tổng quát',
    description: 'Gói mở rộng: thêm chức năng thận, mỡ máu và tổng phân tích nước tiểu. [NHÁP]',
    price: 750000,
    steps: build(2, [
      s('tn', 'TIEP_NHAN', 'Tiếp nhận và xác nhận thanh toán', 6, 0, 10, []),
      s('sh', 'SINH_HIEU', 'Đo sinh hiệu, cân nặng, chiều cao', 6, 10, 10, ['tn']),
      s('cbc', 'XET_NGHIEM', 'Xét nghiệm máu tổng quát (CBC)', 2, 20, 30, ['sh'], { staffGroupId: 12 }),
      s('glu', 'XET_NGHIEM', 'Xét nghiệm đường huyết (Glucose)', 3, 20, 30, ['sh'], { staffGroupId: 12 }),
      s('thn', 'XET_NGHIEM', 'Chức năng thận (Creatinin)', 2, 50, 30, ['sh'], { staffGroupId: 12 }),
      s('mo', 'XET_NGHIEM', 'Mỡ máu', 2, 80, 30, ['sh'], { staffGroupId: 12 }),
      s('nt', 'XET_NGHIEM', 'Tổng phân tích nước tiểu (không bắt buộc)', 2, 20, 30, ['sh'], { required: false, staffGroupId: 12 }),
      s('kham', 'KHAM', 'Khám Nội tổng quát', 1, 20, 30, ['sh'], { staffGroupId: 11 }),
      s('kl', 'KET_LUAN', 'Bác sĩ kết luận và tư vấn', 1, 110, 20, ['cbc', 'glu', 'thn', 'mo', 'kham'], { staffGroupId: 11 }),
    ]),
  },
  {
    id: 3,
    code: 'KHAM_DINH_DUONG',
    name: 'Khám tư vấn dinh dưỡng',
    description: 'Buổi khám tư vấn với bác sĩ về chế độ ăn uống và lối sống. [NHÁP]',
    price: 200000,
    steps: build(3, [
      s('tn', 'TIEP_NHAN', 'Tiếp nhận và xác nhận thanh toán', 6, 0, 10, []),
      s('sh', 'SINH_HIEU', 'Đo sinh hiệu, BMI, vòng eo', 6, 10, 10, ['tn']),
      s('glu', 'XET_NGHIEM', 'Xét nghiệm đường huyết (Glucose)', 3, 20, 30, ['sh'], { staffGroupId: 12 }),
      s('kham', 'KHAM', 'Khám tư vấn dinh dưỡng', 4, 20, 30, ['sh'], { staffGroupId: 11 }),
      s('kl', 'KET_LUAN', 'Kế hoạch ăn uống và lối sống', 4, 60, 20, ['glu', 'kham'], { staffGroupId: 11 }),
    ]),
  },
  {
    id: 4,
    code: 'GOI_XN_CBC',
    name: 'Gói xét nghiệm máu tổng quát (CBC)',
    description: 'Gói một bước xét nghiệm: lấy máu, trả kết quả và bác sĩ đọc kết quả. [NHÁP]',
    price: 150000,
    steps: build(4, [
      s('tn', 'TIEP_NHAN', 'Tiếp nhận và xác nhận thanh toán', 6, 0, 10, []),
      s('cbc', 'XET_NGHIEM', 'Xét nghiệm máu tổng quát (CBC)', 2, 10, 30, ['tn'], { staffGroupId: 12 }),
      s('kl', 'KET_LUAN', 'Bác sĩ đọc kết quả', 1, 40, 20, ['cbc'], { staffGroupId: 11 }),
    ]),
  },
  {
    id: 5,
    code: 'GOI_XN_GLUCOSE',
    name: 'Gói kiểm tra đường huyết (Glucose)',
    description: 'Gói một bước xét nghiệm đường huyết kèm tư vấn kết quả. [NHÁP]',
    price: 80000,
    steps: build(5, [
      s('tn', 'TIEP_NHAN', 'Tiếp nhận và xác nhận thanh toán', 6, 0, 10, []),
      s('glu', 'XET_NGHIEM', 'Xét nghiệm đường huyết (Glucose)', 3, 10, 30, ['tn'], { staffGroupId: 12 }),
      s('kl', 'KET_LUAN', 'Tư vấn kết quả', 1, 40, 20, ['glu'], { staffGroupId: 11 }),
    ]),
  },
  {
    id: 6,
    code: 'GOI_TAMSOAT_CH',
    name: 'Gói tầm soát chuyển hóa',
    description: 'Sinh hiệu, đường huyết, mỡ máu và khám Nội để tầm soát nguy cơ chuyển hóa. [NHÁP]',
    price: 600000,
    steps: build(6, [
      s('tn', 'TIEP_NHAN', 'Tiếp nhận và xác nhận thanh toán', 6, 0, 10, []),
      s('sh', 'SINH_HIEU', 'Đo sinh hiệu, cân nặng, chiều cao', 6, 10, 10, ['tn']),
      s('glu', 'XET_NGHIEM', 'Xét nghiệm đường huyết (Glucose)', 3, 20, 30, ['sh'], { staffGroupId: 12 }),
      s('mo', 'XET_NGHIEM', 'Mỡ máu', 2, 20, 30, ['sh'], { staffGroupId: 12 }),
      s('kham', 'KHAM', 'Khám Nội tổng quát', 5, 20, 30, ['sh'], { staffGroupId: 11 }),
      s('kl', 'KET_LUAN', 'Bác sĩ kết luận và tư vấn', 5, 60, 20, ['glu', 'mo', 'kham'], { staffGroupId: 11 }),
    ]),
  },
]

export const SEED_SLOT_TIMES = ['08:00', '09:00', '10:00', '13:00', '14:00', '15:00']
export const SEED_SLOT_CAPACITY = 3 // nháp

/** Các khung 30 phút cần có phân bổ nhân lực: 07:00–16:30. */
export function seedBucketMinutes(): number[] {
  const out: number[] = []
  for (let m = toMinutes('07:00'); m < toMinutes('17:00'); m += 30) out.push(m)
  return out
}

export function seedAllocationKeys(today: string, days = 12): { doctorId: number; bucketStart: string; resourceId: number }[] {
  const out: { doctorId: number; bucketStart: string; resourceId: number }[] = []
  for (let d = 0; d < days; d += 1) {
    const date = addDays(today, d)
    for (const m of seedBucketMinutes()) {
      for (const [doctorId, resourceId] of Object.entries(SEED_ALLOCATION_GROUPS)) {
        out.push({ doctorId: Number(doctorId), bucketStart: bucketKey(date, m), resourceId })
      }
    }
  }
  return out
}

export const slotTimeLabel = (time: string) => fromMinutes(toMinutes(time))
