import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { AxiosError } from 'axios'
import { toast } from 'sonner'
import { afterAll, afterEach, beforeEach, expect, it, vi } from 'vitest'
import apiClient from '@/lib/api-client'
import { queryClient } from '@/lib/query-client'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole } from '@/types/auth'
import { UsersManagement } from './users-management'

vi.mock('@tanstack/react-router', () => ({
  getRouteApi: () => ({ useSearch: () => ({}), useNavigate: () => vi.fn() }),
}))
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

const admin = { id: 17, name: 'Admin fixture', email: 'admin@example.test', role: UserRole.ADMIN, status: true, createdAt: '' }
const other = { ...admin, id: 18, name: 'Other fixture', email: 'other@example.test' }
const previousUser = useAuthStore.getState().user
const originalAdapter = apiClient.defaults.adapter
let client: QueryClient
const submitted = vi.fn()
const password = 'fixture-password-123'

beforeEach(() => {
  useAuthStore.setState({ user: admin })
  const defaults = queryClient.getDefaultOptions()
  client = new QueryClient({ defaultOptions: { ...defaults, queries: { retry: false } } })
})

afterEach(async () => {
  cleanup()
  await client.cancelQueries()
  client.clear()
  useAuthStore.setState({ user: previousUser })
  vi.clearAllMocks()
})

afterAll(() => {
  apiClient.defaults.adapter = originalAdapter
})

function renderUsers(forbiddenMessage?: string) {
  apiClient.defaults.adapter = async (config) => {
    if (config.method === 'get' && config.url === '/users') {
      return { config, status: 200, statusText: 'OK', headers: {}, data: { data: { content: [admin, other] } } }
    }
    if (config.method !== 'post' || config.url !== '/users/change-password') {
      throw new Error('Unexpected test request')
    }
    submitted(JSON.parse(config.data))
    if (forbiddenMessage) {
      throw new AxiosError('Request failed with status code 403', undefined, config, undefined, {
        config, status: 403, statusText: 'Forbidden', headers: {},
        data: { data: 'ACCOUNT_403', message: forbiddenMessage },
      })
    }
    return { config, status: 200, statusText: 'OK', headers: {}, data: {} }
  }

  render(<QueryClientProvider client={client}><UsersManagement /></QueryClientProvider>)
}

async function chooseReset(email: string) {
  const row = await screen.findByRole('row', { name: new RegExp(email) })
  fireEvent.keyDown(within(row).getByRole('button', { name: 'Mở menu' }), { key: 'Enter' })
  fireEvent.click(await screen.findByRole('menuitem', { name: 'Thiết lập mật khẩu' }))
}

async function submitOtherPassword() {
  await chooseReset(other.email)
  const dialog = await screen.findByRole('dialog', { name: 'Thiết lập mật khẩu' })
  expect(within(dialog).getByText(/Other fixture/)).toBeTruthy()
  fireEvent.change(within(dialog).getByPlaceholderText('Nhập mật khẩu mới (tối thiểu 15 ký tự)'), { target: { value: password } })
  fireEvent.change(within(dialog).getByPlaceholderText('Nhập lại mật khẩu'), { target: { value: password } })
  fireEvent.click(within(dialog).getByRole('button', { name: 'Cập nhật mật khẩu' }))
}

it('blocks the session account before opening the reset form', async () => {
  renderUsers()
  await chooseReset(admin.email)
  expect(screen.queryByRole('dialog')).toBeNull()
  expect(submitted).not.toHaveBeenCalled()
  expect(vi.mocked(toast.error).mock.calls).toEqual([[
    'Bạn không thể đặt lại mật khẩu của chính mình từ danh sách tài khoản. Chức năng này chỉ dùng để đặt lại mật khẩu cho tài khoản khác.',
  ]])
})

it('still submits a reset for another admin account', async () => {
  renderUsers()
  await submitOtherPassword()
  await waitFor(() => expect(toast.success).toHaveBeenCalledWith('Đặt lại mật khẩu thành công'))
  expect(submitted.mock.calls).toEqual([[{ id: other.id, newPassword: password }]])
  expect(toast.error).not.toHaveBeenCalled()
})

it('shows the actual 403 reason once and leaves the form open', async () => {
  const reason = 'Tài khoản không có quyền hoặc không ở trạng thái hoạt động để thực hiện thao tác này'
  renderUsers(reason)
  await submitOtherPassword()
  await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.status).toBe('error'))
  expect(submitted.mock.calls).toEqual([[{ id: other.id, newPassword: password }]])
  expect(vi.mocked(toast.error).mock.calls).toEqual([[reason]])
  expect(toast.success).not.toHaveBeenCalled()
  expect(screen.getByRole('dialog')).toBeTruthy()
})
