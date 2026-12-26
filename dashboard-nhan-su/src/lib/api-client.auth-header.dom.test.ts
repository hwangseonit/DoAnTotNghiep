// Đăng nhập dashboard khi trình duyệt còn token cũ đã hết hạn: request đăng nhập KHÔNG được gắn Authorization (bộ lọc JWT của backend
// từ chối token hết hạn trước khi kiểm mật khẩu, kể cả với route cho phép mọi người). Các request khác vẫn gắn token như cũ.
import type { InternalAxiosRequestConfig } from 'axios'
import { afterAll, afterEach, beforeEach, describe, expect, it } from 'vitest'
import apiClient, { isAuthRequest } from './api-client'
import { removeAuthToken, setAuthToken } from './auth-storage'

const originalAdapter = apiClient.defaults.adapter
let seen: InternalAxiosRequestConfig | undefined
// CHATBOT-HISTORY-FIX3: chụp header Ở THỜI ĐIỂM GỬI — interceptor phản hồi che Authorization trong config sau khi gửi xong
let seenHeaders: Record<string, unknown> | undefined

beforeEach(() => {
  seen = undefined
  seenHeaders = undefined
  setAuthToken('token-het-han')
  apiClient.defaults.adapter = async (config) => {
    seen = config
    seenHeaders = { Authorization: config.headers.Authorization }
    return { data: {}, status: 200, statusText: 'OK', headers: {}, config }
  }
})
afterEach(() => removeAuthToken())
afterAll(() => {
  apiClient.defaults.adapter = originalAdapter
})

describe('Authorization trên request của dashboard', () => {
  it('nhận đúng đường xác thực', () => {
    expect(isAuthRequest('/auth/dashboard/login')).toBe(true)
    expect(isAuthRequest('/auth/login')).toBe(true)
    expect(isAuthRequest('/appointments/auth/1')).toBe(false)
    expect(isAuthRequest('/services')).toBe(false)
    expect(isAuthRequest(undefined)).toBe(false)
  })

  it('đăng nhập: không gắn token cũ', async () => {
    await apiClient.post('/auth/dashboard/login', { username: 'a', password: 'b' })
    expect(seenHeaders?.Authorization).toBeUndefined()
  })

  it('request thường: vẫn gắn token', async () => {
    await apiClient.get('/services')
    expect(seenHeaders?.Authorization).toBe('Bearer token-het-han')
  })

  it('FIX3: sau khi gửi, response.config không còn Authorization (log nguyên response không lộ JWT)', async () => {
    const res = await apiClient.get('/services')
    expect(seenHeaders?.Authorization).toBe('Bearer token-het-han')
    expect(res.config.headers.Authorization).toBeUndefined()
    expect(JSON.stringify(res.config)).not.toContain('token-het-han')
    expect(seen).toBe(res.config)
  })

  it('FIX3: lỗi HTTP — error.config không còn Authorization (log nguyên AxiosError không lộ JWT)', async () => {
    apiClient.defaults.adapter = async (config) => {
      seenHeaders = { Authorization: config.headers.Authorization }
      const err = Object.assign(new Error('Request failed with status code 418'), {
        isAxiosError: true, config, response: { data: {}, status: 418, statusText: 'teapot', headers: {}, config },
      })
      throw err
    }
    const err = await apiClient.get('/services').catch((e) => e)
    expect(seenHeaders?.Authorization).toBe('Bearer token-het-han')
    expect(err.config.headers.Authorization).toBeUndefined()
    expect(JSON.stringify(err.config)).not.toContain('token-het-han')
  })
})
