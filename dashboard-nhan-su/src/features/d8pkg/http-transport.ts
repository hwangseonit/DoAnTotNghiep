// Transport HTTP của dashboard cho D8-PKG: dùng chính axios instance của ứng dụng (gắn JWT) nhưng ĐẶT baseURL theo đích backend
// thử đã được kiểm (không phải pk_local), và TRẢ MỌI HTTP status cho adapter (validateStatus luôn đúng), nên interceptor lỗi
// (toast, chuyển trang đăng nhập) không chạy cho lệnh D8: lỗi nghiệp vụ được hiện bằng ErrorNotice theo mã.
// Chỉ ném khi không có phản hồi (adapter đổi thành CLIENT_NETWORK).
import apiClient from '@/lib/api-client'
import type { HttpTransport } from './lib'

/** @param apiBase vd. http://127.0.0.1:8081/api (kết quả của resolveBackendTarget) */
export const createAxiosTransport = (apiBase: string): HttpTransport => async ({ method, path, query, body }) => {
  const params: Record<string, string | number> = {}
  for (const [k, v] of Object.entries(query ?? {})) {
    if (v !== undefined && v !== null && v !== '') params[k] = v
  }
  const res = await apiClient.request({
    baseURL: apiBase,
    method,
    url: path,
    params: Object.keys(params).length ? params : undefined,
    data: body,
    validateStatus: () => true,
    // trả thân thô để phân biệt JSON/không JSON; axios tự parse JSON, chuỗi rỗng thành undefined
    transformResponse: [(data: unknown) => {
      if (typeof data !== 'string') return data
      if (data === '') return undefined
      try {
        return JSON.parse(data)
      } catch {
        return data
      }
    }],
  })
  return { status: res.status, body: res.data }
}
