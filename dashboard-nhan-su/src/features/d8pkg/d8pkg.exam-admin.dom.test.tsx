// D8-PKG dashboard, chế độ HTTP: (1) dẫn bác sĩ sang màn Khám bệnh rồi tải lại trạng thái, (2) ba màn quản trị:
// phân bổ bác sĩ, tạo phiên bản gói, điều chỉnh nguồn lực. Backend giả bằng axios giả; không mạng, không mock lẫn vào.
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

interface Req { method: string; url: string; params?: Record<string, unknown>; data?: unknown; baseURL?: string }
let calls: Req[] = []
let role = 'BAC_SI'
let recordStatus = 'CHO_KHAM'
let apptVersion = 51
let allocationFail: string | null = null
let extraState: 'none' | 'unpaid' | 'paid' | 'twin' | 'nolineid' = 'none'
let paidService: number | null = null
let versionFail: string | null = null

const BACKEND = 'http://127.0.0.1:8081'
const ok = (data: unknown) => ({ status: 200, data: { data, message: 'success' } })
const fail = (code: string, status: number) => ({ status, data: { data: code, message: 'x' } })

const stepRow = (over: Record<string, unknown>) => ({ startedAt: null, finishedAt: null, performedBy: null, performedById: null, labOrderId: null, skipReason: null, canStart: false, blockedBy: [], version: 0, required: true, ...over })
const record = () => {
  const lines: Record<string, unknown>[] = [{ kind: 'PACKAGE', serviceId: 5, description: 'Gói', fee: 80000, paid: 80000, status: 'DA_THANH_TOAN' }]
  const extras: Record<string, unknown>[] = []
  const addExtra = (lineId: number | null, serviceId: number, name: string, paid: number) => {
    lines.push({ kind: 'EXTRA', lineId, serviceId, description: name, fee: 80000, paid, status: paid ? 'DA_THANH_TOAN' : 'CHUA_THANH_TOAN' })
    extras.push({ kind: 'LAB', lineId, serviceId, name, fee: 80000, paid })
  }
  if (extraState === 'unpaid' || extraState === 'paid') addExtra(701, 34, 'Công thức máu CBC', extraState === 'paid' ? 80000 : 0)
  if (extraState === 'nolineid') addExtra(null, 34, 'Công thức máu CBC', 0)
  if (extraState === 'twin') {
    // hai dịch vụ cùng giá 80.000; thứ tự dòng hóa đơn ĐẢO so với danh sách khoản
    const first: [number, number, string] = [701, 34, 'Công thức máu CBC']
    const second: [number, number, string] = [702, 35, 'Creatinin']
    const lineOrder = [second, first]
    const extraOrder = [first, second]
    for (const [lineId, serviceId, name] of lineOrder) lines.push({ kind: 'EXTRA', lineId, serviceId, description: name, fee: 80000, paid: paidService === serviceId ? 80000 : 0, status: 'CHUA_THANH_TOAN' })
    for (const [lineId, serviceId, name] of extraOrder) extras.push({ kind: 'LAB', lineId, serviceId, name, fee: 80000, paid: paidService === serviceId ? 80000 : 0 })
  }
  return {
    outcome: null, state: 'RECEIVED', appointmentId: 12, recordId: 30, recordCode: 'PKL30', recordStatus,
    invoice: { id: 40, code: 'HDL30', total: 80000 + extras.length * 80000, paid: 80000 + (extraState === 'paid' ? 80000 : 0), due: extraState === 'paid' || extraState === 'none' ? 0 : 80000, status: 'DA_THANH_TOAN', lines },
    steps: [stepRow({ stepId: 501, order: 1, type: 'TIEP_NHAN', name: 'Tiếp nhận', state: 'HOAN_THANH' })],
    extras,
  }
}
const pkgStep = (id: number, order: number, type: string, name: string, extra: Record<string, unknown> = {}) => ({
  id, order, type, name, required: true, roomNumber: null, roomName: null, offsetMinutes: 0, durationMinutes: 15, prerequisiteStepIds: [], roomResourceId: null, staffResourceId: null, ...extra,
})
const pkg = () => ({
  id: 5, code: 'G', name: 'Gói glucose', price: 80000, description: '', type: 'DICH_VU', salesOpen: true, version: 3, versionId: 51,
  steps: [pkgStep(901, 1, 'TIEP_NHAN', 'Tiếp nhận'), pkgStep(902, 2, 'XET_NGHIEM', 'Glucose', { prerequisiteStepIds: [901], roomResourceId: 3, staffResourceId: 4 })],
})
const resources = [
  { id: 3, type: 'PHONG', refId: 3, name: 'Phòng XN01', active: true, capacityByBucket: { '08:00': 2 }, version: 4 },
  { id: 4, type: 'NHAN_LUC', refId: 4, name: 'Nhóm BS xét nghiệm', active: true, capacityByBucket: {}, version: 2 },
  { id: 6, type: 'PHONG', refId: 6, name: 'Phòng XN02', active: true, capacityByBucket: { '08:00': 2 }, version: 1 },
]
const appt = () => ({
  id: 21, patientId: 9, patientName: 'Lê Thị Thật', healthPlanId: 5, packageName: 'Gói glucose', date: '2026-11-12', time: '09:00:00',
  status: 'DA_XAC_NHAN', symptoms: null, slotId: 77, packageVersionId: apptVersion, lockedPrice: 80000, recordId: null, cancelReason: null,
})

const route = (req: Req) => {
  calls.push(req)
  const p = req.url
  if (p === '/package-records') return ok([record()])
  if (p === '/medical-record/30/steps' && req.method === 'GET') return ok(record())
  if (p === '/lab-orders' && req.method === 'POST') {
    extraState = 'unpaid'
    return ok(null)
  }
  if (p === '/invoices/pay-cash' && req.method === 'POST') {
    const ids = (req.data as { healthPlanIds: number[] }).healthPlanIds
    if (extraState === 'twin') paidService = ids[0]
    else extraState = 'paid'
    return ok(null)
  }
  if (p === '/packages') return ok([pkg()])
  if (p === '/admin/resources' && req.method === 'GET') return ok(resources)
  if (p === '/admin/doctor-allocations') return allocationFail ? fail(allocationFail, 409) : ok({ doctorId: 13, bucketStart: '2026-11-12T08:00:00', resourceId: (req.data as { resourceId: number | null }).resourceId })
  if (p === '/admin/packages/5/versions' && versionFail) return fail(versionFail, 400)
  if (p === '/admin/packages/5/versions') return ok({ ...pkg(), versionId: 52, version: 4 })
  if (p === '/appointments/packages' && req.method === 'GET') return ok([appt()])
  if (p === '/admin/appointments/21/resource-adjustment') return ok({ ...appt() })
  return { status: 404, data: undefined }
}

async function setup(page: 'progress' | 'admin') {
  vi.resetModules()
  vi.stubEnv('VITE_D8PKG_MODE', 'http')
  vi.stubEnv('VITE_D8PKG_PROFILE', 'acceptance')
  vi.stubEnv('VITE_D8PKG_ACCEPTANCE_ORIGIN', BACKEND)
  vi.stubEnv('VITE_D8PKG_API_BASE_URL', BACKEND)
  vi.stubEnv('VITE_API_BASE_URL', BACKEND)
  vi.stubEnv('VITE_D8PKG_SLOT_ADMIN', 'true') // các tab luồng suất (ẩn mặc định khi chạy thật)
  vi.doMock('@tanstack/react-router', () => ({
    Link: ({ children, to, params, search }: { children: React.ReactNode; to: string; params?: Record<string, string>; search?: Record<string, string> }) => (
      <a href={to.replace('$id', params?.id ?? '')} data-search={JSON.stringify(search ?? {})}>
        {children}
      </a>
    ),
  }))
  vi.doMock('@/features/medical-records/api/lab-orders', () => ({
    fetchServices: async () => [
      { id: 34, code: 'XN_CBC', name: 'Công thức máu CBC', price: 80000, description: null, roomNumber: '1', roomName: 'XN', type: 'XET_NGHIEM' },
      { id: 1, code: 'KB001', name: 'Khám bệnh', price: 50000, description: null, roomNumber: '2', roomName: 'KB', type: 'KHAM_BENH' },
    ],
  }))
  vi.doMock('@/lib/api-client', () => ({ default: { request: vi.fn(async (req: Req) => route(req)) } }))
  vi.doMock('@/stores/auth-store', () => ({ useAuthStore: { getState: () => ({ user: { id: 201, name: 'Người dùng Thật', role } }) } }))
  if (page === 'progress') {
    const { ProgressPage } = await import('./progress-page')
    return render(<ProgressPage />)
  }
  const { AdminPage } = await import('./admin-page')
  return render(<AdminPage />)
}

const openTab = async (name: string) => {
  const tab = await screen.findByRole('tab', { name })
  fireEvent.mouseDown(tab, { button: 0 })
  fireEvent.click(tab)
}
const recordCalls = () => calls.filter((c) => c.url === '/package-records').length
const posts = (url: string) => calls.filter((c) => c.url === url && c.method !== 'GET')

beforeEach(() => {
  calls = []
  role = 'BAC_SI'
  recordStatus = 'CHO_KHAM'
  apptVersion = 51
  allocationFail = null
  extraState = 'none'
  paidService = null
  versionFail = null
})
afterEach(() => {
  vi.unstubAllEnvs()
  vi.doUnmock('@/lib/api-client')
  vi.doUnmock('@/features/medical-records/api/lab-orders')
  vi.doUnmock('@/stores/auth-store')
  vi.doUnmock('@tanstack/react-router')
})

describe('tiến trình → màn Khám bệnh → quay lại', () => {
  it('bác sĩ: đường dẫn sang màn Khám bệnh đúng phiếu, mang returnTo; không có nút hoàn tất trực tiếp, không gọi POST complete', async () => {
    await setup('progress')
    const link = await screen.findByRole('link', { name: /Mở màn Khám bệnh để nhập nội dung và hoàn tất/ })
    expect(link.getAttribute('href')).toBe('/doctor-medical-records/examine/30')
    expect(JSON.parse(link.getAttribute('data-search') as string)).toEqual({ returnTo: 'd8pkg-progress' })
    expect(screen.queryByRole('button', { name: 'Hoàn tất phiếu' })).toBeNull()
    expect(posts('/medical-record/30/complete')).toHaveLength(0)
  })

  it('tải lại trạng thái: nút "Tải lại", sự kiện focus và dựng lại trang (quay về) đều gọi lại GET /package-records; phiếu đã hoàn tất thì hết đường dẫn', async () => {
    const view = await setup('progress')
    await screen.findByRole('link', { name: /Mở màn Khám bệnh/ })
    expect(recordCalls()).toBe(1)

    recordStatus = 'HOAN_THANH' // bác sĩ đã hoàn tất ở màn Khám bệnh
    act(() => {
      window.dispatchEvent(new Event('focus'))
    })
    await waitFor(() => expect(recordCalls()).toBe(2))
    await waitFor(() => expect(screen.queryByRole('link', { name: /Mở màn Khám bệnh/ })).toBeNull())

    fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
    await waitFor(() => expect(recordCalls()).toBe(3))

    view.unmount() // rời trang rồi quay lại: dựng lại → tải mới
    const { ProgressPage } = await import('./progress-page')
    render(<ProgressPage />)
    await waitFor(() => expect(recordCalls()).toBe(4))
  })

  it('lễ tân không có đường dẫn hoàn tất (chỉ bác sĩ hoàn tất phiếu)', async () => {
    role = 'LE_TAN'
    await setup('progress')
    await screen.findByTestId('d8-step-list')
    expect(screen.queryByRole('link', { name: /Mở màn Khám bệnh/ })).toBeNull()
  })
})

describe('khoản phát sinh qua route cũ (chế độ HTTP)', () => {
  it('bác sĩ: chọn xét nghiệm (không có dịch vụ khám) → POST /lab-orders {recordId, healthPlanId} → khoản hiện ở danh sách; không còn ô nhập tên/giá tự do', async () => {
    await setup('progress')
    const form = await screen.findByTestId('d8-extra-lab')
    const select = within(form).getByLabelText('Dịch vụ xét nghiệm phát sinh') as HTMLSelectElement
    await waitFor(() => expect(select.options.length).toBeGreaterThan(1))
    expect([...select.options].map((o) => o.textContent ?? '').some((t) => t.includes('Khám bệnh'))).toBe(false)
    expect(screen.queryByLabelText('Tên dịch vụ phát sinh')).toBeNull()
    const add = within(form).getByRole('button', { name: 'Thêm chỉ định phát sinh' }) as HTMLButtonElement
    expect(add.disabled).toBe(true)
    fireEvent.change(select, { target: { value: '34' } })
    fireEvent.click(add)
    await waitFor(() => expect(posts('/lab-orders')).toHaveLength(1))
    expect(posts('/lab-orders')[0].data).toEqual({ recordId: 30, healthPlanId: 34 })
    await waitFor(() => expect(screen.getByTestId("d8-step-list").textContent).toContain("(chưa thu)"))
    expect(screen.getByTestId("d8-step-list").textContent).toContain("Công thức máu CBC")
  })

  it('lễ tân: "Thu tiền" khoản phát sinh → POST /invoices/pay-cash đúng thân (serviceId của dòng EXTRA, số tiền còn phải thu) → hiện đã thu', async () => {
    role = 'LE_TAN'
    extraState = 'unpaid'
    await setup('progress')
    fireEvent.click(await screen.findByRole('button', { name: 'Thu tiền' }))
    await waitFor(() => expect(posts('/invoices/pay-cash')).toHaveLength(1))
    expect(posts('/invoices/pay-cash')[0].data).toEqual({ medicalRecordId: 30, healthPlanIds: [34], totalAmount: 80000 })
    await waitFor(() => expect(screen.getByTestId("d8-step-list").textContent).toContain("(đã thu)"))
    expect(screen.queryByRole('button', { name: 'Thu tiền' })).toBeNull()
  })

  it('hai dịch vụ cùng giá, thứ tự dòng hóa đơn đảo: bấm Thu tiền ở Creatinin thì gửi serviceId của Creatinin (theo lineId), không phải dòng đầu', async () => {
    role = 'LE_TAN'
    extraState = 'twin'
    await setup('progress')
    const list = await screen.findByText('Dịch vụ phát sinh (thu riêng)')
    const items = [...(list.closest('div') as HTMLElement).querySelectorAll('li')]
    expect(items.map((li) => li.textContent)).toEqual([expect.stringContaining('Công thức máu CBC'), expect.stringContaining('Creatinin')])
    fireEvent.click(within(items[1]).getByRole('button', { name: 'Thu tiền' }))
    await waitFor(() => expect(posts('/invoices/pay-cash')).toHaveLength(1))
    expect(posts('/invoices/pay-cash')[0].data).toEqual({ medicalRecordId: 30, healthPlanIds: [35], totalAmount: 80000 })
    await waitFor(() => expect(within([...(list.closest('div') as HTMLElement).querySelectorAll('li')][1]).queryByRole('button', { name: 'Thu tiền' })).toBeNull())
    expect(within([...(list.closest('div') as HTMLElement).querySelectorAll('li')][0]).getByRole('button', { name: 'Thu tiền' })).toBeTruthy() // CBC vẫn chưa thu
  })

  it('khoản không ghép được duy nhất (backend không trả lineId): nút Thu tiền bị khóa, hiện lý do, không gọi pay-cash', async () => {
    role = 'LE_TAN'
    extraState = 'nolineid'
    await setup('progress')
    const button = (await screen.findByRole('button', { name: 'Thu tiền' })) as HTMLButtonElement
    expect(button.disabled).toBe(true)
    expect((await screen.findByTestId('d8-pay-blocked')).textContent).toMatch(/lineId/)
    fireEvent.click(button)
    expect(posts('/invoices/pay-cash')).toHaveLength(0)
  })

  it('bác sĩ không có nút thu tiền (chỉ lễ tân/admin theo ma trận quyền)', async () => {
    extraState = 'unpaid'
    await setup('progress')
    await screen.findByTestId('d8-step-list')
    expect(screen.queryByRole('button', { name: 'Thu tiền' })).toBeNull()
    expect(posts('/invoices/pay-cash')).toHaveLength(0)
  })
})

describe('quản trị: phân bổ bác sĩ', () => {
  it('phân bổ: PUT /admin/doctor-allocations đúng mã bác sĩ, khung giờ, nhóm; gỡ: resourceId null; nhóm chỉ liệt kê nhân lực', async () => {
    role = 'ADMIN'
    await setup('admin')
    await openTab('Phân bổ bác sĩ')
    const panel = await screen.findByTestId('d8-allocation')
    const group = within(panel).getByLabelText('Nhóm nhân lực') as HTMLSelectElement
    await waitFor(() => expect(group.options.length).toBeGreaterThan(1))
    const labels = [...group.options].map((o) => o.textContent ?? '')
    expect(labels.some((t) => t.includes('Nhóm BS xét nghiệm'))).toBe(true)
    expect(labels.some((t) => t.includes('Phòng'))).toBe(false)
    fireEvent.change(within(panel).getByLabelText('Mã bác sĩ'), { target: { value: '13' } })
    fireEvent.change(within(panel).getByLabelText('Ngày phân bổ'), { target: { value: '2026-11-12' } })
    fireEvent.change(within(panel).getByLabelText('Khung giờ phân bổ'), { target: { value: '08:30' } })
    fireEvent.change(group, { target: { value: '4' } })
    fireEvent.click(within(panel).getByRole('button', { name: 'Phân bổ' }))
    await waitFor(() => expect(posts('/admin/doctor-allocations')).toHaveLength(1))
    const put = posts('/admin/doctor-allocations')[0]
    expect(put.method).toBe('PUT')
    expect(put.data).toEqual({ doctorId: 13, bucketStart: '2026-11-12 08:30', resourceId: 4 })
    await waitFor(() => expect(within(panel).getByTestId('d8-allocation-log').textContent).toContain('Phân bổ BS 13'))

    fireEvent.click(within(panel).getByRole('button', { name: 'Gỡ phân bổ' }))
    await waitFor(() => expect(posts('/admin/doctor-allocations')).toHaveLength(2))
    expect(posts('/admin/doctor-allocations')[1].data).toEqual({ doctorId: 13, bucketStart: '2026-11-12 08:30', resourceId: null })
  })

  it('xung đột phân bổ hiện đúng mã của B; thiếu mã bác sĩ thì không gửi', async () => {
    role = 'ADMIN'
    allocationFail = 'ADM_409_ALLOCATION_CONFLICT'
    await setup('admin')
    await openTab('Phân bổ bác sĩ')
    const panel = await screen.findByTestId('d8-allocation')
    const group = within(panel).getByLabelText('Nhóm nhân lực') as HTMLSelectElement
    await waitFor(() => expect(group.options.length).toBeGreaterThan(1))
    fireEvent.change(group, { target: { value: '4' } })
    expect((within(panel).getByRole('button', { name: 'Phân bổ' }) as HTMLButtonElement).disabled).toBe(true)
    fireEvent.change(within(panel).getByLabelText('Mã bác sĩ'), { target: { value: '13' } })
    fireEvent.click(within(panel).getByRole('button', { name: 'Phân bổ' }))
    expect((await within(panel).findByTestId('d8-error')).textContent).toContain('ADM_409_ALLOCATION_CONFLICT')
    expect(within(panel).getByTestId('d8-allocation-log').textContent).toBe('')
  })
})

describe('quản trị: tạo phiên bản gói', () => {
  it('nạp bước hiện hành; bước xét nghiệm thiếu mã dịch vụ thì khóa nút; đủ thì POST với prerequisiteOrders và labServiceId', async () => {
    role = 'ADMIN'
    await setup('admin')
    await openTab('Phiên bản gói')
    const panel = await screen.findByTestId('d8-version')
    await within(panel).findByLabelText('Tên bước 2')
    const create = within(panel).getByRole('button', { name: 'Tạo phiên bản mới' }) as HTMLButtonElement
    expect(create.disabled).toBe(true)
    expect(within(panel).getByTestId('d8-version-problem').textContent).toMatch(/xét nghiệm.*mã dịch vụ/)
    expect((within(panel).getByLabelText('Tiên quyết bước 2') as HTMLInputElement).value).toBe('1') // id 901 → số thứ tự 1

    fireEvent.change(within(panel).getByLabelText('Mã dịch vụ xét nghiệm bước 2'), { target: { value: '34' } })
    fireEvent.change(within(panel).getByLabelText('Giá phiên bản mới'), { target: { value: '95000' } })
    await waitFor(() => expect(create.disabled).toBe(false))
    fireEvent.click(create)
    await waitFor(() => expect(posts('/admin/packages/5/versions')).toHaveLength(1))
    const req = posts('/admin/packages/5/versions')[0]
    expect(req.method).toBe('POST')
    const body = req.data as { price: number; steps: Record<string, unknown>[] }
    expect(body.price).toBe(95000)
    expect(body.steps).toHaveLength(2)
    expect(body.steps[1]).toMatchObject({ order: 2, type: 'XET_NGHIEM', labServiceId: 34, roomResourceId: 3, staffResourceId: 4, prerequisiteOrders: [1] })
    expect(body.steps[0]).toMatchObject({ order: 1, type: 'TIEP_NHAN', labServiceId: null, prerequisiteOrders: [] })
  })

  it('backend từ chối phiên bản thiếu bước Khám hợp lệ: hiện mã ADM_400_EXAM_STEP_REQUIRED với thông báo và gợi ý tiếng Việt', async () => {
    role = 'ADMIN'
    versionFail = 'ADM_400_EXAM_STEP_REQUIRED'
    await setup('admin')
    await openTab('Phiên bản gói')
    const panel = await screen.findByTestId('d8-version')
    fireEvent.change(await within(panel).findByLabelText('Mã dịch vụ xét nghiệm bước 2'), { target: { value: '34' } })
    fireEvent.click(within(panel).getByRole('button', { name: 'Tạo phiên bản mới' }))
    const notice = await within(panel).findByTestId('d8-error')
    expect(notice.textContent).toContain('ADM_400_EXAM_STEP_REQUIRED')
    expect(notice.textContent).toMatch(/bước Khám bắt buộc/)
    expect(notice.textContent).toMatch(/cùng khoa/)
  })

  it('tiên quyết trỏ bước không có hoặc về chính nó bị chặn trước khi gửi', async () => {
    role = 'ADMIN'
    await setup('admin')
    await openTab('Phiên bản gói')
    const panel = await screen.findByTestId('d8-version')
    fireEvent.change(await within(panel).findByLabelText('Mã dịch vụ xét nghiệm bước 2'), { target: { value: '34' } })
    fireEvent.change(within(panel).getByLabelText('Tiên quyết bước 2'), { target: { value: '2' } })
    expect(within(panel).getByTestId('d8-version-problem').textContent).toMatch(/tiên quyết/)
    expect((within(panel).getByRole('button', { name: 'Tạo phiên bản mới' }) as HTMLButtonElement).disabled).toBe(true)
    expect(posts('/admin/packages/5/versions')).toHaveLength(0)
  })
})

describe('quản trị: điều chỉnh nguồn lực', () => {
  const fill = async () => {
    await openTab('Điều chỉnh nguồn lực')
    const panel = await screen.findByTestId('d8-adjust')
    const apptSelect = within(panel).getByLabelText('Lịch cần điều chỉnh') as HTMLSelectElement
    await waitFor(() => expect(apptSelect.options.length).toBeGreaterThan(1))
    fireEvent.change(apptSelect, { target: { value: '21' } })
    return panel
  }

  it('chọn lịch → bước → nguồn lực thay thế + lý do → POST resource-adjustment đúng thân; thiếu lý do thì khóa nút', async () => {
    role = 'ADMIN'
    await setup('admin')
    const panel = await fill()
    await waitFor(() => expect((within(panel).getByLabelText('Bước cần đổi nguồn lực') as HTMLSelectElement).options.length).toBeGreaterThan(1))
    fireEvent.change(within(panel).getByLabelText('Bước cần đổi nguồn lực'), { target: { value: '902' } })
    fireEvent.change(within(panel).getByLabelText('Nguồn lực thay thế'), { target: { value: '6' } })
    const go = within(panel).getByRole('button', { name: 'Điều chỉnh' }) as HTMLButtonElement
    expect(go.disabled).toBe(true)
    fireEvent.change(within(panel).getByLabelText('Lý do điều chỉnh'), { target: { value: '  Phòng XN01 hỏng máy  ' } })
    await waitFor(() => expect(go.disabled).toBe(false))
    fireEvent.click(go)
    await waitFor(() => expect(posts('/admin/appointments/21/resource-adjustment')).toHaveLength(1))
    expect(posts('/admin/appointments/21/resource-adjustment')[0].data).toEqual({ stepId: 902, newResourceId: 6, reason: 'Phòng XN01 hỏng máy' })
    expect(calls.find((c) => c.url === '/appointments/packages')?.params).toMatchObject({ status: 'DA_XAC_NHAN' })
  })

  it('lịch đặt theo phiên bản cũ của gói: báo rõ chưa có API lấy bước, không cho chọn bước', async () => {
    role = 'ADMIN'
    apptVersion = 40
    await setup('admin')
    const panel = await fill()
    expect((await within(panel).findByTestId('d8-adjust-version')).textContent).toMatch(/#40.*#51/)
    expect((within(panel).getByLabelText('Bước cần đổi nguồn lực') as HTMLSelectElement).disabled).toBe(true)
  })
})
