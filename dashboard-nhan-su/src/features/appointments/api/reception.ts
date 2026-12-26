import { isAxiosError } from 'axios'
import { get, post } from '@/lib/api-client'
import type {
  ReceptionApi,
  ReceptionApiError,
  ReceptionRequestBody,
  ReceptionView,
} from '../reception/reception-flow'

/**
 * D8-R1: tiếp nhận lịch hẹn theo bác sĩ.
 * GET  /api/appointments/{id}/reception  → trạng thái + snapshot (bệnh nhân, bác sĩ, ngày, phí) từ server
 * POST /api/appointments/{id}/reception  → body chỉ { symptoms?, paymentCollected? }
 */
interface ReceptionApiResponse {
  data?: ReceptionView
  message?: string
}

/** Chuẩn hóa lỗi axios: có phản hồi HTTP (mã nghiệp vụ nằm ở data.data) hoặc không có phản hồi. */
const toReceptionError = (error: unknown): ReceptionApiError => {
  if (isAxiosError(error) && error.response) {
    const body = error.response.data as { data?: unknown; message?: unknown } | undefined
    return {
      kind: 'http',
      status: error.response.status,
      code: typeof body?.data === 'string' ? body.data : null,
      message: typeof body?.message === 'string' ? body.message : null,
    }
  }
  return { kind: 'no-response' }
}

const unwrap = (response: ReceptionApiResponse | undefined): ReceptionView => {
  const view = response?.data
  if (!view || typeof view !== 'object' || typeof view.state !== 'string') {
    // Có phản hồi 2xx nhưng không đọc được: không coi là thất bại chắc chắn
    throw { kind: 'no-response' } satisfies ReceptionApiError
  }
  return view
}

export const getReception = async (appointmentId: number) => {
  try {
    const { data } = await get<ReceptionApiResponse>(`/appointments/${appointmentId}/reception`)
    return unwrap(data)
  } catch (error) {
    throw isReceptionError(error) ? error : toReceptionError(error)
  }
}

export const postReception = async (appointmentId: number, body: ReceptionRequestBody) => {
  try {
    const { data } = await post<ReceptionApiResponse>(`/appointments/${appointmentId}/reception`, body)
    return unwrap(data)
  } catch (error) {
    throw isReceptionError(error) ? error : toReceptionError(error)
  }
}

const isReceptionError = (error: unknown): error is ReceptionApiError =>
  typeof error === 'object' && error !== null && !isAxiosError(error) &&
  ((error as { kind?: unknown }).kind === 'no-response' || (error as { kind?: unknown }).kind === 'http')

export const receptionApi: ReceptionApi = { get: getReception, post: postReception }
