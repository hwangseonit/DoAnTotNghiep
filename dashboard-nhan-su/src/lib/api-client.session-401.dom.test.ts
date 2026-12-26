// CHATBOT-HISTORY-FIX5: 401 chỉ kết thúc phiên/chuyển hướng khi yêu cầu mang token của PHIÊN HIỆN TẠI.
// Yêu cầu gửi lúc đã đăng xuất (truy vấn còn gắn trên trang) hoặc phản hồi đến muộn của phiên cũ → chỉ trả lỗi, không đụng phiên mới.
import { AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { afterAll, afterEach, beforeEach, expect, it, vi } from 'vitest'

const m = vi.hoisted(() => ({ end: vi.fn() }))
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))
vi.mock('./session-end', () => ({ endClientSession: m.end }))

import apiClient from './api-client'
import { setAuthToken, removeAuthToken } from './auth-storage'
import { tangPhien } from './session-generation'

const originalAdapter = apiClient.defaults.adapter
let href: string
let release: (() => void) | null = null
beforeEach(() => {
  href = ''
  vi.useFakeTimers()
  vi.stubGlobal('location', { get href() { return href }, set href(v: string) { href = v } })
})
afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals(); removeAuthToken(); m.end.mockReset(); release = null })
afterAll(() => { apiClient.defaults.adapter = originalAdapter })

const tra401 = (cho = false) => {
  apiClient.defaults.adapter = (config: InternalAxiosRequestConfig) => new Promise((_, reject) => {
    const loi = () => reject(new AxiosError('401', undefined, config, undefined, { config, status: 401, statusText: 'X', headers: {}, data: {} }))
    if (cho) release = loi; else loi()
  })
}

it('401 của yêu cầu mang token phiên hiện tại → kết thúc phiên dùng chung + chuyển về /sign-in', async () => {
  setAuthToken('token-A')
  tra401()
  await expect(apiClient.get('/conversations')).rejects.toBeTruthy()
  expect(m.end).toHaveBeenCalledTimes(1)
  expect(href).toBe('/sign-in')
})

it('401 của yêu cầu gửi lúc đã đăng xuất (không token) → không kết thúc phiên, không chuyển trang', async () => {
  tra401()
  await expect(apiClient.get('/conversations')).rejects.toBeTruthy()
  expect(m.end).not.toHaveBeenCalled()
  expect(href).toBe('')
})

it('401 về muộn của phiên A sau khi đã đổi sang phiên B → bỏ qua', async () => {
  setAuthToken('token-A')
  tra401(true)
  const p = apiClient.get('/conversations/1/messages')
  await vi.waitFor(() => expect(release).not.toBeNull())
  tangPhien()                 // A đăng xuất / B đăng nhập
  setAuthToken('token-B')
  release!()
  await expect(p).rejects.toBeTruthy()
  expect(m.end).not.toHaveBeenCalled()
  expect(href).toBe('')
})
