// CHATBOT-HISTORY-FIX5: luồng kết thúc phiên dùng chung của dashboard (đăng xuất, đổi tài khoản).
import { beforeEach, expect, it, vi } from 'vitest'

const m = vi.hoisted(() => ({ endSession: vi.fn() }))
vi.mock('@/lib/websocket-client', () => ({ wsClient: { endSession: m.endSession } }))

import { useAuthStore } from './auth-store'
import { useUnreadStore } from './unread-store'
import { useActiveConversationStore } from './active-conversation-store'
import { queryClient } from '@/lib/query-client'
import { getAuthToken, getUserData } from '@/lib/auth-storage'
import { UserRole, type User } from '@/types/auth'

const userA = { id: 2, role: UserRole.LE_TAN, email: 'a@test' } as unknown as User
const userB = { id: 9, role: UserRole.LE_TAN, email: 'b@test' } as unknown as User

beforeEach(() => {
  m.endSession.mockReset()
  localStorage.clear()
  useAuthStore.setState({ user: null, accessToken: '', isAuthenticated: false })
})

it('đăng xuất: đóng socket/đăng ký, xóa cache hội thoại-tin nhắn, số chưa đọc (kể cả bản lưu) và phòng đang mở, xóa token', () => {
  useAuthStore.getState().login(userA, 'token-A')
  expect(m.endSession).not.toHaveBeenCalled()   // đăng nhập lần đầu: không có phiên cũ
  queryClient.setQueryData(['conversations'], [{ id: 1, patientName: 'Bệnh nhân A' }])
  queryClient.setQueryData(['messages', 1], { messages: [{ id: 1, message: 'của A' }] })
  useUnreadStore.getState().addUnreadMessage(1, 't')
  useActiveConversationStore.getState().setActiveConversation(1)
  expect(localStorage.getItem('chat-unread-storage')).toContain('1')

  useAuthStore.getState().logout()
  expect(m.endSession).toHaveBeenCalledTimes(1)
  expect(queryClient.getQueryData(['conversations'])).toBeUndefined()
  expect(queryClient.getQueryData(['messages', 1])).toBeUndefined()
  expect(useUnreadStore.getState().getTotalUnread()).toBe(0)
  expect(JSON.parse(localStorage.getItem('chat-unread-storage') || '{}').state?.unreadMap ?? []).toEqual([])
  expect(useActiveConversationStore.getState().activeConversationId).toBeNull()
  expect(getAuthToken()).toBeNull()
  expect(getUserData()).toBeNull()
  expect(useAuthStore.getState().isAuthenticated).toBe(false)
})

it('đổi tài khoản khi phiên cũ còn (đăng nhập B đè A): kết thúc phiên A trước khi ghi phiên B', () => {
  useAuthStore.getState().login(userA, 'token-A')
  useUnreadStore.getState().addUnreadMessage(1, 't')
  queryClient.setQueryData(['conversations'], [{ id: 1 }])
  useAuthStore.getState().login(userB, 'token-B')
  expect(m.endSession).toHaveBeenCalledTimes(1)
  expect(queryClient.getQueryData(['conversations'])).toBeUndefined()
  expect(useUnreadStore.getState().getTotalUnread()).toBe(0)
  expect(getAuthToken()).toBe('token-B')
  expect(useAuthStore.getState().user?.id).toBe(9)
})
