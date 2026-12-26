// Màn admin "Quản lý bệnh nhân" (/admin/patients): API trả 2 bệnh nhân, một hồ sơ thiếu giới tính (null).
// Trước khi sửa: isPatient loại bản ghi gender=null nên bảng chỉ có 1 dòng trong khi tổng = 2 (totalElements của backend).
// Kiểm cả chuỗi thật: get('/patients') → fetchPatients → PatientsManagement → bảng/phân trang/tìm kiếm/menu thao tác.
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { AxiosHeaders, type AxiosResponse } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { get } from '@/lib/api-client'
import { fetchPatients, type Patient } from '../api/patients'
import { EditPatientDialog } from './edit-patient-dialog'
import { PatientsManagement } from '../index'

vi.mock('@/lib/api-client', () => ({ get: vi.fn(), post: vi.fn(), put: vi.fn() }))

// getRouteApi: search lấy từ một store nhỏ; navigate cập nhật store như router thật (không cần dựng router).
const router = vi.hoisted(() => ({
  search: {} as Record<string, unknown>,
  listeners: new Set<() => void>(),
}))
vi.mock('@tanstack/react-router', async () => {
  const React = await import('react')
  return {
    getRouteApi: () => ({
      useSearch: () =>
        React.useSyncExternalStore(
          (listener: () => void) => {
            router.listeners.add(listener)
            return () => router.listeners.delete(listener)
          },
          () => router.search
        ),
      useNavigate: () => (opts: { search?: unknown }) => {
        const next = opts.search
        router.search =
          typeof next === 'function'
            ? (next as (prev: Record<string, unknown>) => Record<string, unknown>)(router.search)
            : ((next as Record<string, unknown>) ?? router.search)
        router.listeners.forEach((listener) => listener())
      },
    }),
  }
})

const base: Patient = {
  id: 1,
  code: 'BN-0001',
  fullName: 'Bệnh nhân Mẫu A',
  gender: 'NAM',
  registrationDate: '2026-11-08T18:29:00',
  birth: '2004-01-06',
  phone: '0900000001',
  address: 'Địa chỉ mẫu A',
  cccd: '000000000001',
  bloodType: 'B',
  weight: null,
  height: null,
  profileImage: null,
  relationship: null,
  email: null,
  verified: false,
}
// hồ sơ hợp lệ nhưng thiếu giới tính và các trường tùy chọn
const noGender: Patient = {
  ...base,
  id: 2,
  code: 'BN-0002',
  fullName: 'Bệnh nhân Mẫu B',
  gender: null,
  birth: null,
  phone: null,
  address: null,
  cccd: null,
  bloodType: null,
}

function ok(data: unknown): AxiosResponse<unknown> {
  return { data: { data }, status: 200, statusText: 'OK', headers: {}, config: { headers: new AxiosHeaders() } }
}
const page = (content: Patient[]) => ({ content, totalElements: content.length, totalPages: 1, number: 0, size: 10 })

function mockApi() {
  vi.mocked(get).mockImplementation(async (url: string) => {
    if (url.startsWith('/patients/')) {
      const id = Number(url.split('/')[2])
      return ok([base, noGender].find((p) => p.id === id)) as never
    }
    if (url.includes('keyword=B%E1%BB%87nh+nh%C3%A2n+M%E1%BA%ABu+B') || url.includes('keyword=M%E1%BA%ABu+B')) {
      return ok(page([noGender])) as never
    }
    return ok(page([base, noGender])) as never
  })
}

function renderScreen() {
  return render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <PatientsManagement />
    </QueryClientProvider>
  )
}

const openMenu = async (code: string) => {
  const row = screen.getByRole('row', { name: new RegExp(code) })
  fireEvent.keyDown(within(row).getByRole('button', { name: 'Mở menu' }), { key: 'Enter' })
}

beforeEach(() => {
  vi.clearAllMocks()
  router.search = {}
  router.listeners.clear()
  vi.spyOn(console, 'log').mockImplementation(() => {})
  mockApi()
})

describe('admin: danh sách bệnh nhân khi một hồ sơ thiếu giới tính', () => {
  it('fetchPatients giữ cả 2 bản ghi và tổng của backend', async () => {
    const { patients, pagination } = await fetchPatients({ page: 1, limit: 10 })
    expect(patients).toEqual([base, noGender])
    expect(pagination).toMatchObject({ total: 2, totalPages: 1, page: 1, pageSize: 10 })
  })

  it('vẫn loại bản ghi sai cấu trúc thật sự (không phải chỉ thiếu giới tính)', async () => {
    vi.mocked(get).mockResolvedValueOnce(
      ok([
        { ...base, id: '1' },
        { ...base, code: null },
        { ...base, fullName: null },
        { ...base, gender: 1 },
        { ...base, gender: undefined },
      ]) as never
    )
    expect((await fetchPatients()).patients).toEqual([])
  })

  it('màn hiện đủ 2 dòng; tổng, dòng hiển thị và phân trang khớp nhau', async () => {
    renderScreen()
    await screen.findByRole('row', { name: /BN-0002/ })
    expect(screen.getAllByRole('row')).toHaveLength(3) // tiêu đề + 2 dòng
    expect(screen.getByText('Tổng cộng 2 bệnh nhân')).toBeTruthy()
    expect(screen.getByText('Hiển thị 1 – 2 trên tổng 2 bệnh nhân.')).toBeTruthy()
    expect(screen.getAllByText('Page 1 of 1').length).toBeGreaterThan(0)
  })

  it('giới tính null hiện "Chưa cập nhật" (không gán "Khác"); trường tùy chọn trống hiện "-"', async () => {
    renderScreen()
    const row = await screen.findByRole('row', { name: /BN-0002/ })
    expect(within(row).getByText('Chưa cập nhật')).toBeTruthy()
    expect(within(row).queryByText('Khác')).toBeNull()
    expect(within(row).getAllByText('-').length).toBeGreaterThanOrEqual(3) // ngày sinh, CCCD, địa chỉ, nhóm máu
    expect(within(screen.getByRole('row', { name: /BN-0001/ })).getByText('Nam')).toBeTruthy()
  })

  it('tìm kiếm vẫn gửi từ khóa và chỉ còn dòng khớp; "Đặt lại" trả về đủ 2 dòng', async () => {
    renderScreen()
    await screen.findByRole('row', { name: /BN-0002/ })
    fireEvent.change(screen.getAllByPlaceholderText(/Tìm theo tên/)[0], { target: { value: 'Mẫu B' } })
    await waitFor(() => expect(screen.getAllByRole('row')).toHaveLength(2), { timeout: 3000 })
    expect(vi.mocked(get).mock.calls.some(([url]) => String(url).includes('keyword='))).toBe(true)
    expect(screen.getByRole('row', { name: /BN-0002/ })).toBeTruthy()
    expect(screen.getByText('Tổng cộng 1 bệnh nhân')).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: /Đặt lại/ }))
    await waitFor(() => expect(screen.getAllByRole('row')).toHaveLength(3), { timeout: 3000 })
    expect(screen.getByText('Tổng cộng 2 bệnh nhân')).toBeTruthy()
  })

  it('menu thao tác của dòng thiếu giới tính: Xem chi tiết hiện "Chưa cập nhật"; Chỉnh sửa không chọn sẵn giới tính', async () => {
    renderScreen()
    await screen.findByRole('row', { name: /BN-0002/ })

    await openMenu('BN-0002')
    const items = (await screen.findAllByRole('menuitem')).map((i) => i.textContent)
    expect(items).toEqual(['Xem chi tiết', 'Chỉnh sửa', 'Xóa']) // quyền thao tác giữ nguyên như trước
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Xem chi tiết' }))
    const detail = await screen.findByRole('dialog')
    await waitFor(() => expect(within(detail).getByText('Chưa cập nhật')).toBeTruthy())
    fireEvent.keyDown(detail, { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())

    await openMenu('BN-0002')
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Chỉnh sửa' }))
    const edit = await screen.findByRole('dialog')
    expect(within(edit).getByText('Chọn giới tính')).toBeTruthy()
  })

  it('form sửa của hồ sơ thiếu giới tính không chọn sẵn giới tính nào', () => {
    render(
      <QueryClientProvider client={new QueryClient()}>
        <EditPatientDialog open onOpenChange={vi.fn()} patient={noGender} />
      </QueryClientProvider>
    )
    expect(screen.getByText('Chọn giới tính')).toBeTruthy()
  })
})
