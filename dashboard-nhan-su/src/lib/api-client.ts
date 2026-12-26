import axios, {
  AxiosHeaders,
  type AxiosInstance,
  type AxiosRequestConfig,
  type InternalAxiosRequestConfig,
} from 'axios'
import { toast } from 'sonner'

import { getAuthToken } from './auth-storage'
import { endClientSession } from './session-end'
import { danhDauYeuCau, yeuCauCuaPhienHienTai } from './session-generation'

/**
 * API Base URL from environment variables
 * Default: http://localhost:8080 for development
 */
const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080'

/**
 * API prefix for all endpoints
 */
const API_PREFIX = '/api'

/**
 * Axios instance configured for backend API calls
 * - Base URL: localhost:8080/api (development)
 * - JWT token automatically attached to requests
 * - Error handling with toast notifications
 */
const apiClient: AxiosInstance = axios.create({
  baseURL: `${API_BASE_URL}${API_PREFIX}`,
  timeout: 30000,
  headers: {
    'Content-Type': 'application/json',
  },
})

/**
 * Request Interceptor
 * Automatically attaches JWT token from localStorage to all requests
 */
/** Đường xác thực (đăng nhập, đăng ký…): không gắn token cũ. Token hết hạn bị bộ lọc JWT từ chối trước khi kiểm mật khẩu, làm không đăng nhập lại được. */
export const isAuthRequest = (url: string | undefined): boolean => /^\/auth\//.test(url ?? '')

apiClient.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    const token = getAuthToken()

    const coToken = !!token && !isAuthRequest(config.url)
    if (coToken) {
      config.headers.Authorization = `Bearer ${token}`
    }
    // CHATBOT-HISTORY-FIX5: ghi thế hệ phiên lúc gửi (không lưu token)
    danhDauYeuCau(config, coToken)

    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

/**
 * Response Interceptor
 * Handles errors globally and shows appropriate toast messages
 */
/** Mã từ chối xác định của POST /appointments/{id}/reception mà hộp thoại tiếp nhận tự hiển thị (không cần toast chung). */
export const RECEPTION_DIALOG_HANDLED_CODES: ReadonlySet<string> = new Set([
  'RCP_409_RESOURCE_UNAVAILABLE',
  'RCP_409_PACKAGE_VERSION_MISSING',
])

export const isReceptionPost = (method: string | undefined, url: string): boolean =>
  method === 'post' && /^\/appointments\/\d+\/reception$/.test(url)

/**
 * CHATBOT-HISTORY-FIX3: sau khi request ĐÃ GỬI, che header Authorization trong config của response/lỗi.
 * Nhiều nơi log nguyên response hoặc AxiosError (config.headers mang JWT) → console lộ token khi mở object.
 * Không có luồng nào gửi lại request bằng response.config / error.config nên việc che không đổi hành vi.
 */
export const redactAuthHeader = (config?: { headers?: unknown } | null): void => {
  const headers = config?.headers
  if (!headers) return
  if (headers instanceof AxiosHeaders) {
    headers.delete('Authorization')
  } else if (typeof headers === 'object') {
    delete (headers as Record<string, unknown>).Authorization
    delete (headers as Record<string, unknown>).authorization
  }
}

apiClient.interceptors.response.use(
  (response) => {
    redactAuthHeader(response.config)
    // Return response data directly
    return response
  },
  (error) => {
    redactAuthHeader(error?.config)
    // Handle different error scenarios
    if (error.response) {
      const status = error.response.status
      const url = error.config?.url || ''
      const isCreateLabOrder = error.config?.method === 'post' && url === '/lab-orders'
      const serverMessage = error.response.data?.message
      const message = isCreateLabOrder
        ? (typeof serverMessage === 'string' && serverMessage.trim() ? serverMessage : undefined)
        : serverMessage || error.message

      // Don't show toast for login errors (handled in login form)
      const isLoginRequest = url.includes('/auth/dashboard/login')

      switch (status) {
        case 401:
          // Unauthorized - token invalid or expired
          // CHATBOT-HISTORY-FIX5: chỉ khi yêu cầu có token của PHIÊN HIỆN TẠI. 401 của yêu cầu gửi lúc đã đăng xuất
          // (truy vấn còn gắn trên trang) hoặc phản hồi đến muộn của phiên cũ không được đăng xuất/chuyển hướng phiên mới.
          if (!isLoginRequest && yeuCauCuaPhienHienTai(error.config)) {
            toast.error('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.')
            // CHATBOT-HISTORY-FIX5: dùng chung luồng kết thúc phiên (socket, đăng ký, cache, chưa đọc, token)
            endClientSession()
            // Redirect to login page
            window.location.href = '/sign-in'
          }
          break

        case 403:
          // Forbidden
          toast.error(
            error.config?.method === 'post' && url === '/users/change-password' &&
              typeof serverMessage === 'string' && serverMessage.trim()
              ? serverMessage
              : 'Bạn không có quyền truy cập tài nguyên này.'
          )
          break

        case 404:
          // Not found - only show for non-login requests
          if (!isLoginRequest) {
            toast.error('Không tìm thấy tài nguyên.')
          }
          break

        case 422:
          // Validation error
          if (!isLoginRequest) {
            toast.error(message || 'Lỗi xác thực. Vui lòng kiểm tra lại thông tin.')
          }
          break

        case 500:
          // Server error
          console.error('❌ 500 Error:', {
            url,
            message,
            responseData: error.response.data,
          })
          toast.error(`Lỗi máy chủ: ${message || 'Vui lòng thử lại sau'}`)
          break

        default:
          // Tiếp nhận gói khám: hộp thoại tiếp nhận tự hiện nguyên nhân của hai mã từ chối xác định này; không bật thêm toast chung
          if (status === 409 && isReceptionPost(error.config?.method, url) && RECEPTION_DIALOG_HANDLED_CODES.has(String(error.response.data?.data))) {
            break
          }
          if (!isLoginRequest) {
            toast.error(message || (isCreateLabOrder
              ? 'Không thể thêm chỉ định. Vui lòng thử lại.'
              : 'Đã xảy ra lỗi. Vui lòng thử lại.'))
          }
      }
    } else if (error.request) {
      // Network error - no response received
      toast.error('Lỗi kết nối mạng. Vui lòng kiểm tra kết nối Internet.')
    } else {
      // Other errors
      toast.error('Đã xảy ra lỗi không mong muốn.')
    }

    return Promise.reject(error)
  }
)

/**
 * Generic GET request
 */
export const get = <T = unknown>(url: string, config?: AxiosRequestConfig) => {
  return apiClient.get<T>(url, config)
}

/**
 * GET request with body (non-standard but required by some endpoints)
 * Used for endpoints that require request body with GET method
 */
export const getWithBody = <T = unknown>(
  url: string,
  data?: unknown,
  config?: AxiosRequestConfig
) => {
  return apiClient.request<T>({
    method: 'GET',
    url,
    data,
    headers: {
      'Content-Type': 'application/json',
    },
    ...config,
  })
}

/**
 * Generic POST request
 */
export const post = <T = unknown>(
  url: string,
  data?: unknown,
  config?: AxiosRequestConfig
) => {
  return apiClient.post<T>(url, data, config)
}

/**
 * Generic PUT request
 */
export const put = <T = unknown>(
  url: string,
  data?: unknown,
  config?: AxiosRequestConfig
) => {
  return apiClient.put<T>(url, data, config)
}

/**
 * Generic PATCH request
 */
export const patch = <T = unknown>(
  url: string,
  data?: unknown,
  config?: AxiosRequestConfig
) => {
  return apiClient.patch<T>(url, data, config)
}

/**
 * Generic DELETE request
 */
export const del = <T = unknown>(url: string, config?: AxiosRequestConfig) => {
  return apiClient.delete<T>(url, config)
}

export default apiClient
