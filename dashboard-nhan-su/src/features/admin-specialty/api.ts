import { get, put } from '@/lib/api-client'

/** Mục đặt lịch trực tuyến theo dịch vụ (GET /api/specialty-services): dịch vụ khám (DICH_VU) và xét nghiệm lẻ (XET_NGHIEM). */
export interface SpecialtyService {
  id: number
  code: string
  name: string
  /** Backend cũ chưa trả trường này: coi là dịch vụ khám. */
  type?: 'DICH_VU' | 'XET_NGHIEM' | null
  price: number | null
  description: string | null
  roomNumber: string | null
  roomName: string | null
  departmentName: string | null
  salesOpen: boolean
  version: number
}

const unwrap = <T,>(body: unknown): T => {
  const record = body as { data?: T } | null
  return (record && typeof record === 'object' && 'data' in record ? record.data : body) as T
}

export const fetchSpecialtyServices = async (): Promise<SpecialtyService[]> => {
  const { data } = await get<unknown>('/specialty-services')
  const list = unwrap<SpecialtyService[]>(data)
  return Array.isArray(list) ? list : []
}

/** Admin bật/tắt đặt trực tuyến một dịch vụ khám (PUT /api/admin/specialty-services/{id}/sales). */
export const setSpecialtySales = async (
  id: number,
  salesOpen: boolean,
  expectedVersion: number
): Promise<SpecialtyService> => {
  const { data } = await put<unknown>(`/admin/specialty-services/${id}/sales`, { salesOpen, expectedVersion })
  return unwrap<SpecialtyService>(data)
}
