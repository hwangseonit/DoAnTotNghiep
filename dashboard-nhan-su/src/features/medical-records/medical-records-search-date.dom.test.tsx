/**
 * DASHBOARD-MEDICAL-SEARCH-DATE-FIX: danh sách phiếu của lễ tân (MedicalRecordsManagement) và của bác sĩ
 * (DoctorMedicalRecordsManagement) chạy thật; mock ở ranh giới: router (search URL điều khiển bằng `h.search`), hàm gọi API
 * danh sách, khung layout. Kiểm tham số thực sự gửi cho fetch*: có từ khóa → KHÔNG có `date`; xóa từ khóa → có lại đúng ngày.
 */
import { cloneElement } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { format } from 'date-fns'
import { describe, expect, it, vi, beforeEach } from 'vitest'
import { dateForQuery, resolveKeyword, resolveSelectedDate } from './utils/search-date'

const h = vi.hoisted(() => ({
  search: {} as Record<string, unknown>,
  navigate: vi.fn(),
  fetchList: vi.fn(),
  fetchDoctor: vi.fn(),
}))

vi.mock('@tanstack/react-router', () => ({
  getRouteApi: () => ({ useSearch: () => h.search, useNavigate: () => h.navigate }),
  useNavigate: () => h.navigate,
}))
vi.mock('./api/medical-records', () => ({
  fetchMedicalRecords: h.fetchList,
  fetchDoctorMedicalRecords: h.fetchDoctor,
  startExam: vi.fn(),
}))
vi.mock('@/components/layout/header', () => ({ Header: () => null }))
vi.mock('@/components/layout/main', () => ({ Main: ({ children }: { children: React.ReactNode }) => <main>{children}</main> }))
vi.mock('@/components/layout/header-actions', () => ({ HeaderActions: () => null }))
vi.mock('@/components/search', () => ({ Search: () => null }))

import { MedicalRecordsManagement } from './index'
import { DoctorMedicalRecordsManagement } from './doctor-index'

const TODAY = format(new Date(), 'yyyy-MM-dd')
const emptyPage = { medicalRecords: [], pagination: { page: 1, pageSize: 10, total: 0, totalPages: 0 } }

function mount(node: React.ReactElement) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  const ui = (n: React.ReactElement) => <QueryClientProvider client={client}>{n}</QueryClientProvider>
  const view = render(ui(node))
  return { rerender: () => view.rerender(ui(cloneElement(node))) }
}

/** Đổi search URL như điều hướng thật rồi vẽ lại. */
function setSearch(next: Record<string, unknown>, view: { rerender: () => void }) {
  h.search = next
  act(() => view.rerender())
}

const lastParams = (fn: ReturnType<typeof vi.fn>) => fn.mock.calls[fn.mock.calls.length - 1]?.[0] as Record<string, unknown>
const waitCalls = (fn: ReturnType<typeof vi.fn>, n: number) => waitFor(() => expect(fn.mock.calls.length).toBeGreaterThanOrEqual(n), { timeout: 3000 })

beforeEach(() => {
  h.search = {}
  h.navigate.mockReset()
  h.fetchList.mockReset().mockResolvedValue(emptyPage)
  h.fetchDoctor.mockReset().mockResolvedValue(emptyPage)
})

describe('nhãn danh sách phiếu khám', () => {
  it.each([
    ['lễ tân', MedicalRecordsManagement, h.fetchList],
    ['bác sĩ', DoctorMedicalRecordsManagement, h.fetchDoctor],
  ] as const)('hiện nguồn từ API trên danh sách %s', async (_, Page, fetchList) => {
    const rows = [
      { id: '2', code: 'PK-HEN', appointmentLinked: true },
      { id: '1', code: 'PK-TRUC-TIEP', appointmentLinked: false },
      { id: '3', code: 'PK-THIEU-NGUON' },
      { id: '4', code: 'PK-NGUON-NULL', appointmentLinked: null },
    ].map((record) => ({ ...record, patientName: 'BN thử', date: TODAY, status: 'CHO_KHAM' }))
    fetchList.mockResolvedValue({
      medicalRecords: rows,
      pagination: { page: 1, pageSize: 10, total: rows.length, totalPages: 1 },
    })

    mount(<Page />)

    const withAppointment = await screen.findByRole('row', { name: /PK-HEN/ })
    const walkIn = screen.getByRole('row', { name: /PK-TRUC-TIEP/ })
    const missingSource = screen.getByRole('row', { name: /PK-THIEU-NGUON/ })
    const nullSource = screen.getByRole('row', { name: /PK-NGUON-NULL/ })
    expect(within(withAppointment).getByText('Có hẹn')).toBeTruthy()
    expect(within(walkIn).getByText('Đến trực tiếp')).toBeTruthy()
    expect(within(missingSource).queryByText(/Có hẹn|Đến trực tiếp/)).toBeNull()
    expect(within(nullSource).queryByText(/Có hẹn|Đến trực tiếp/)).toBeNull()
    expect(screen.getAllByRole('row').slice(1)).toEqual([withAppointment, walkIn, missingSource, nullSource])
  })

  const resultRows = [
    { id: '1', code: 'PK-DA-CO-KET-QUA', labResultReady: true },
    { id: '2', code: 'PK-CON-CHO', labResultReady: false },
    { id: '3', code: 'PK-CHI-CO-HUY', labResultReady: false },
    { id: '4', code: 'PK-THIEU-TRUONG' },
  ].map((record) => ({ ...record, patientName: 'BN thử', date: TODAY, status: 'CHO_XET_NGHIEM' }))
  const resultPage = {
    medicalRecords: resultRows,
    pagination: { page: 1, pageSize: 10, total: resultRows.length, totalPages: 1 },
  }

  it('bác sĩ phụ trách thấy tín hiệu đúng dòng và giữ nguyên trạng thái phiếu', async () => {
    h.fetchDoctor.mockResolvedValue(resultPage)
    mount(<DoctorMedicalRecordsManagement />)

    const ready = await screen.findByRole('row', { name: /PK-DA-CO-KET-QUA/ })
    expect(within(ready).getByText('Chờ xét nghiệm')).toBeTruthy()
    expect(within(ready).getByText('Đã có kết quả')).toBeTruthy()
    for (const code of ['PK-CON-CHO', 'PK-CHI-CO-HUY', 'PK-THIEU-TRUONG']) {
      const row = screen.getByRole('row', { name: new RegExp(code) })
      expect(within(row).queryByText('Đã có kết quả')).toBeNull()
    }
    expect(h.fetchDoctor).toHaveBeenCalledWith(expect.objectContaining({ isAllDepartment: false }))
  })

  it('lễ tân không hiện tín hiệu nếu API trả trường này ngoài dự kiến', async () => {
    h.fetchList.mockResolvedValue(resultPage)
    mount(<MedicalRecordsManagement />)

    await screen.findByRole('row', { name: /PK-DA-CO-KET-QUA/ })
    expect(screen.queryByText('Đã có kết quả')).toBeNull()
  })

  it('tab phiếu chung không hiện tín hiệu khi chuyển từ Phiếu khám của tôi', async () => {
    h.fetchDoctor.mockImplementation(async ({ isAllDepartment }: { isAllDepartment: boolean }) => {
      if (!isAllDepartment) return resultPage
      return {
        medicalRecords: [{ ...resultRows[0], code: 'PK-CHUNG', status: 'CHO_KHAM' }],
        pagination: { ...resultPage.pagination, total: 1 },
      }
    })
    mount(<DoctorMedicalRecordsManagement />)
    expect(await screen.findByText('Đã có kết quả')).toBeTruthy()

    const sharedTab = screen.getByRole('tab', { name: 'Phiếu khám chung' })
    fireEvent.mouseDown(sharedTab)
    fireEvent.click(sharedTab)

    await screen.findByRole('row', { name: /PK-CHUNG/ })
    expect(screen.queryByText('Đã có kết quả')).toBeNull()
  })
})

describe('quy tắc thuần (utils/search-date)', () => {
  it('từ khóa chỉ có khoảng trắng coi như trống; có chữ thì bỏ date', () => {
    expect(resolveKeyword('   ')).toBeUndefined()
    expect(resolveKeyword('  PK1793390913 ')).toBe('PK1793390913')
    expect(dateForQuery(undefined, '2026-11-05')).toBe('2026-11-05')
    expect(dateForQuery('   ', '2026-11-05')).toBe('2026-11-05')
    expect(dateForQuery('PK1793390913', '2026-11-05')).toBeUndefined()
    expect(resolveSelectedDate('', '2026-11-05')).toBe('2026-11-05')
    expect(resolveSelectedDate(' 2026-10-31 ', '2026-11-05')).toBe('2026-10-31')
  })
})

describe('danh sách phiếu của lễ tân', () => {
  it('chuỗi 1-4: ngày mặc định → mã phiếu → tên → xóa từ khóa trả lại đúng ngày đã chọn', async () => {
    h.search = { date: '2026-10-31' }
    const view = mount(<MedicalRecordsManagement />)
    await waitCalls(h.fetchList, 1)
    expect(lastParams(h.fetchList)).toMatchObject({ date: '2026-10-31' }) // 1. có ngày được chọn

    setSearch({ date: '2026-10-31', keyword: 'PK1793390913' }, view) // 2. mã phiếu
    await waitFor(() => expect(lastParams(h.fetchList).keyword).toBe('PK1793390913'), { timeout: 3000 })
    expect(lastParams(h.fetchList).date).toBeUndefined()
    expect(screen.getByTestId('search-ignores-date')).toBeTruthy()
    expect(screen.getByRole('button', { name: /31|Chọn ngày khám/ }).hasAttribute('disabled')).toBe(true)

    setSearch({ date: '2026-10-31', keyword: '  Nguyễn Văn A ' }, view) // 3. tên bệnh nhân (có khoảng trắng thừa)
    await waitFor(() => expect(lastParams(h.fetchList).keyword).toBe('Nguyễn Văn A'), { timeout: 3000 })
    expect(lastParams(h.fetchList).date).toBeUndefined()

    setSearch({ date: '2026-10-31' }, view) // 4. xóa từ khóa
    await waitFor(() => expect(lastParams(h.fetchList).keyword).toBeUndefined(), { timeout: 3000 })
    expect(lastParams(h.fetchList).date).toBe('2026-10-31')
    expect(screen.queryByTestId('search-ignores-date')).toBeNull()
  })

  it('không chọn ngày: ngày mặc định là hôm nay, và xóa từ khóa quay về hôm nay', async () => {
    h.search = {}
    const view = mount(<MedicalRecordsManagement />)
    await waitCalls(h.fetchList, 1)
    expect(lastParams(h.fetchList).date).toBe(TODAY)

    setSearch({ keyword: 'PK1793390913' }, view)
    await waitFor(() => expect(lastParams(h.fetchList).date).toBeUndefined(), { timeout: 3000 })

    setSearch({ keyword: '   ' }, view) // chỉ khoảng trắng = trống
    await waitFor(() => expect(lastParams(h.fetchList).date).toBe(TODAY), { timeout: 3000 })
  })

  it('giữ trạng thái, trang và kích thước trang khi tìm kiếm', async () => {
    h.search = { date: '2026-10-31', keyword: 'PK1', status: ['DANG_KHAM'], page: 3, pageSize: 20 }
    mount(<MedicalRecordsManagement />)
    await waitFor(() => expect(h.fetchList).toHaveBeenCalled(), { timeout: 3000 })
    const settled = await waitFor(() => {
      expect(lastParams(h.fetchList).keyword).toBe('PK1')
      return lastParams(h.fetchList)
    }, { timeout: 3000 })
    expect(settled).toMatchObject({ status: 'DANG_KHAM', page: 3, limit: 20 })
    expect(settled.date).toBeUndefined()
  })
})

describe('danh sách phiếu của bác sĩ', () => {
  it('tab của tôi: mã phiếu/tên không gửi date, xóa từ khóa gửi lại đúng ngày; giữ isAllDepartment, trạng thái, phân trang', async () => {
    h.search = { date: '2026-10-31', status: ['CHO_KHAM'], page: 2, pageSize: 20 }
    const view = mount(<DoctorMedicalRecordsManagement />)
    await waitCalls(h.fetchDoctor, 1)
    expect(lastParams(h.fetchDoctor)).toMatchObject({ date: '2026-10-31', isAllDepartment: false, status: 'CHO_KHAM', page: 2, limit: 20 })

    setSearch({ date: '2026-10-31', keyword: 'PK1793390913', status: ['CHO_KHAM'], page: 2, pageSize: 20 }, view)
    await waitFor(() => expect(lastParams(h.fetchDoctor).keyword).toBe('PK1793390913'), { timeout: 3000 })
    expect(lastParams(h.fetchDoctor).date).toBeUndefined()
    expect(lastParams(h.fetchDoctor)).toMatchObject({ isAllDepartment: false, status: 'CHO_KHAM', page: 2, limit: 20 })

    setSearch({ date: '2026-10-31', keyword: 'Nguyễn', status: ['CHO_KHAM'], page: 2, pageSize: 20 }, view)
    await waitFor(() => expect(lastParams(h.fetchDoctor).keyword).toBe('Nguyễn'), { timeout: 3000 })
    expect(lastParams(h.fetchDoctor).date).toBeUndefined()

    setSearch({ date: '2026-10-31', status: ['CHO_KHAM'], page: 2, pageSize: 20 }, view)
    await waitFor(() => expect(lastParams(h.fetchDoctor).keyword).toBeUndefined(), { timeout: 3000 })
    expect(lastParams(h.fetchDoctor)).toMatchObject({ date: '2026-10-31', isAllDepartment: false, status: 'CHO_KHAM' })
  })

  it('chuyển sang tab phiếu chung khi đang tìm: isAllDepartment=true, vẫn không date, giữ từ khóa/trạng thái/trang', async () => {
    h.search = { keyword: 'PK1793390913', status: ['HOAN_THANH'], page: 2, pageSize: 20, date: '2026-10-31' }
    mount(<DoctorMedicalRecordsManagement />)
    await waitFor(() => expect(h.fetchDoctor).toHaveBeenCalled(), { timeout: 3000 })

    fireEvent.mouseDown(screen.getByRole('tab', { name: 'Phiếu khám chung' }))
    fireEvent.click(screen.getByRole('tab', { name: 'Phiếu khám chung' }))
    await waitFor(() => expect(h.fetchDoctor.mock.calls.some(([p]) => p.isAllDepartment === true && p.keyword === 'PK1793390913')).toBe(true), { timeout: 3000 })
    const matched = h.fetchDoctor.mock.calls.map(([p]) => p).filter((p) => p.isAllDepartment === true && p.keyword === 'PK1793390913')
    const all = matched[matched.length - 1]
    expect(all).toMatchObject({ status: 'HOAN_THANH', page: 2, limit: 20 })
    expect(all.date).toBeUndefined()

  })
})

describe('ô ngày khi tìm ra đúng một phiếu', () => {
  const rec = (id: string, date: string) => ({ id, code: 'PK' + id, patientName: 'BN ' + id, date, status: 'CHO_KHAM' })
  const page = (rows: ReturnType<typeof rec>[]) => ({ medicalRecords: rows, pagination: { page: 1, pageSize: 10, total: rows.length, totalPages: 1 } })
  const dateButton = async (text: string) => { try { return await screen.findByRole('button', { name: new RegExp(text) }) } catch (e) { console.log('BTN', text, screen.getAllByRole('button').map((b) => b.textContent).join(' | ')); throw e } }

  it('đúng một kết quả → ô ngày hiện ngày của phiếu; xóa từ khóa → trở lại ngày đã chọn', async () => {
    h.fetchList.mockImplementation(async (p: Record<string, unknown>) => (p.keyword ? page([rec('1793390913', '2026-10-31T08:00:00')]) : emptyPage))
    h.search = { date: '2026-10-20' }
    const view = mount(<MedicalRecordsManagement />)
    expect((await dateButton('20/10/2026')).hasAttribute('disabled')).toBe(false)

    setSearch({ date: '2026-10-20', keyword: 'PK1793390913' }, view)
    const shown = await dateButton('31/10/2026')
    expect(shown.hasAttribute('disabled')).toBe(true)
    expect(h.navigate).not.toHaveBeenCalled() // chỉ hiển thị, không ghi URL

    setSearch({ date: '2026-10-20' }, view)
    expect(await dateButton('20/10/2026')).toBeTruthy()
  })

  it('nhiều kết quả hoặc không có kết quả → ô ngày giữ ngày đang chọn', async () => {
    h.fetchList.mockResolvedValue(page([rec('1', '2026-10-31T08:00:00'), rec('2', '2026-10-30T08:00:00')]))
    h.search = { date: '2026-10-20', keyword: 'Nguyễn' }
    const view = mount(<MedicalRecordsManagement />)
    await waitFor(() => expect(h.fetchList).toHaveBeenCalled(), { timeout: 3000 })
    expect(await dateButton('20/10/2026')).toBeTruthy()

    h.fetchList.mockResolvedValue(emptyPage)
    setSearch({ date: '2026-10-20', keyword: 'Khác' }, view)
    await waitFor(() => expect(lastParams(h.fetchList).keyword).toBe('Khác'), { timeout: 3000 })
    expect(await dateButton('20/10/2026')).toBeTruthy()
  })
})
