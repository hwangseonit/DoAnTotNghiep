// D8-PKG v2.0 mục 11: ma trận quyền. Một bảng dữ liệu dùng cho cả engine mock lẫn giao diện (ẩn/hiện nút);
// điều kiện theo ngữ cảnh (chỉ hồ sơ đã liên kết, hạn hủy 2 giờ, bác sĩ được phân công) do engine/backend kiểm thêm.
import type { Role } from './types'

export type PermissionAction =
  | 'VIEW_CATALOG'
  | 'BOOK'
  | 'VIEW_OWN_APPOINTMENTS'
  | 'VIEW_ALL_APPOINTMENTS'
  | 'CANCEL'
  | 'RECEIVE'
  | 'VIEW_PROGRESS'
  | 'STEP_SINH_HIEU'
  | 'STEP_XET_NGHIEM'
  | 'STEP_KHAM_KETLUAN'
  | 'SKIP_OPTIONAL'
  | 'COMPLETE_RECORD'
  | 'PAY_EXTRA'
  | 'MANAGE_PACKAGES'
  | 'MANAGE_SLOTS'
  | 'MANAGE_RESOURCES'
  | 'RESOLVE_RESOURCE_ISSUE'

export const ROLES: Role[] = ['BENH_NHAN', 'LE_TAN', 'BAC_SI', 'ADMIN']

export const ROLE_LABEL: Record<Role, string> = {
  BENH_NHAN: 'Bệnh nhân',
  LE_TAN: 'Lễ tân',
  BAC_SI: 'Bác sĩ',
  ADMIN: 'Quản trị viên',
}

/** Thứ tự cột: [BENH_NHAN, LE_TAN, BAC_SI, ADMIN]. Phải trùng bảng mục 11 của hợp đồng (có test so khớp). */
const MATRIX: Record<PermissionAction, [boolean, boolean, boolean, boolean]> = {
  VIEW_CATALOG: [true, true, true, true],
  BOOK: [true, true, false, true],
  VIEW_OWN_APPOINTMENTS: [true, false, false, false],
  VIEW_ALL_APPOINTMENTS: [false, true, false, true],
  CANCEL: [true, true, false, true],
  RECEIVE: [false, true, false, true],
  VIEW_PROGRESS: [true, true, true, true],
  STEP_SINH_HIEU: [false, true, true, true],
  STEP_XET_NGHIEM: [false, false, true, true],
  STEP_KHAM_KETLUAN: [false, false, true, true],
  SKIP_OPTIONAL: [false, true, true, true],
  COMPLETE_RECORD: [false, false, true, false],
  PAY_EXTRA: [false, true, false, true],
  MANAGE_PACKAGES: [false, false, false, true],
  MANAGE_SLOTS: [false, false, false, true],
  MANAGE_RESOURCES: [false, false, false, true],
  RESOLVE_RESOURCE_ISSUE: [false, false, false, true],
}

export const PERMISSION_ACTIONS = Object.keys(MATRIX) as PermissionAction[]

export function can(role: Role | null | undefined, action: PermissionAction): boolean {
  if (!role) return false
  const index = ROLES.indexOf(role)
  return index >= 0 && MATRIX[action][index]
}

/** Dạng bảng để test và để màn hình trợ giúp hiển thị. */
export function permissionMatrix(): Record<PermissionAction, Record<Role, boolean>> {
  const out = {} as Record<PermissionAction, Record<Role, boolean>>
  for (const action of PERMISSION_ACTIONS) {
    out[action] = {
      BENH_NHAN: MATRIX[action][0],
      LE_TAN: MATRIX[action][1],
      BAC_SI: MATRIX[action][2],
      ADMIN: MATRIX[action][3],
    }
  }
  return out
}

/** Quyền thao tác một loại bước (chưa tính điều kiện được phân công). */
export function stepAction(type: string): PermissionAction | null {
  switch (type) {
    case 'SINH_HIEU':
      return 'STEP_SINH_HIEU'
    case 'XET_NGHIEM':
      return 'STEP_XET_NGHIEM'
    case 'KHAM':
    case 'KET_LUAN':
      return 'STEP_KHAM_KETLUAN'
    default:
      return null // TIEP_NHAN tự hoàn thành trong giao dịch tiếp nhận
  }
}
