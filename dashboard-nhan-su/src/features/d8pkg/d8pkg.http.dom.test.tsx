// D8-PKG-FE ở chế độ HTTP (VITE_D8PKG_MODE=http): giao diện dashboard chạy trên backend giả bằng axios giả, theo các route B đã xác nhận.
// Không có mạng, không có dữ liệu mock lẫn vào; đích backend thử phải khai tường minh và không được là pk_local.
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

interface Req { method: string; url: string; params?: Record<string, unknown>; data?: unknown; baseURL?: string }
let calls: Req[] = []
let received = false
let role = 'LE_TAN'
let stepsFail: string | null = null
let progressResponse: unknown
let labSummaryResponse: unknown
let labSummaryForbidden = false
let recordDetail: unknown
let receiveProgress: (message: { body: string }) => void
let reconnectProgress: () => void
const unsubscribeProgress = vi.fn()
const unsubscribeReconnect = vi.fn()

const TEST_BACKEND = 'http://127.0.0.1:8081'

const flat = (id: number, status: string, over: Record<string, unknown> = {}) => ({
  id, patientId: 9, patientName: 'Lê Thị Thật', healthPlanId: 5, packageName: 'Gói kiểm tra đường huyết (Glucose)', date: '2026-11-11',
  time: '09:00:00', status, symptoms: null, slotId: 77, packageVersionId: 51, lockedPrice: 80000,
  recordId: status === 'HOAN_THANH' ? 30 : null, cancelReason: status === 'HUY' ? 'bận' : null, ...over,
})
const stepRow = (over: Record<string, unknown>) => ({ startedAt: null, finishedAt: null, performedBy: null, performedById: null, labOrderId: null, skipReason: null, canStart: false, blockedBy: [], version: 0, required: true, ...over })
const reception = {
  outcome: 'CREATED',
  state: 'RECEIVED',
  appointmentId: 12,
  recordId: 30,
  recordCode: 'PKL30',
  recordStatus: 'CHO_KHAM',
  invoice: { id: 40, code: 'HDL30', total: 80000, paid: 80000, due: 0, status: 'DA_THANH_TOAN', lines: [{ kind: 'PACKAGE', serviceId: 5, description: 'Gói', fee: 80000, paid: 80000, status: 'DA_THANH_TOAN' }] },
  steps: [
    stepRow({ stepId: 501, order: 1, type: 'TIEP_NHAN', name: 'Tiếp nhận', state: 'HOAN_THANH', performedBy: 'Lễ tân Thật', performedById: 201 }),
    stepRow({ stepId: 502, order: 2, type: 'SINH_HIEU', name: 'Đo sinh hiệu', state: 'CHO', canStart: true }),
    stepRow({ stepId: 503, order: 3, type: 'XET_NGHIEM', name: 'Glucose', state: 'CHO', blockedBy: [502] }),
  ],
  extras: [],
}
const ok = (data: unknown, status = 200) => ({ status, data: { data, message: 'success' } })
const fail = (code: string, status: number) => ({ status, data: { data: code, message: 'x' } })

const route = (req: Req) => {
  calls.push(req)
  const p = req.url
  if (p === '/appointments/packages' && req.method === 'GET') {
    const st = req.params?.status
    const all = received ? [flat(12, 'HOAN_THANH'), flat(13, 'HUY')] : [flat(12, 'DA_XAC_NHAN'), flat(13, 'HUY')]
    return ok(st ? all.filter((a) => a.status === st) : all)
  }
  if (p === '/appointments/12/reception' && req.method === 'POST') {
    if ((req.data as { paymentCollected?: boolean }).paymentCollected !== true) return fail('RCP_400_PAYMENT', 400)
    received = true
    return ok(reception)
  }
  if (p === '/appointments/12/reception' && req.method === 'GET') return ok({ ...reception, outcome: null })
  if (p === '/package-records') return ok([progressResponse ?? { ...reception, outcome: null }])
  if (p === '/medical-record/30/lab-summary') return labSummaryForbidden ? fail('STEP_403_FORBIDDEN', 403) : ok(labSummaryResponse)
  if (p === '/medical-record/30/steps/504/conclude') return ok({ id: 30, status: 'HOAN_THANH', outcome: 'DONE' })
  if (p === '/medical-record/30/steps') return stepsFail ? fail(stepsFail, 403) : ok({ ...reception, outcome: null })
  if (p.startsWith('/medical-record/30/steps/') && req.method === 'POST') {
    const action = p.split('/').pop()
    if (action === 'skip' && !(req.data as { note?: string }).note) return fail('STEP_400_SKIP_REASON', 400)
    return ok(stepRow({ stepId: 502, order: 2, type: 'SINH_HIEU', name: 'Đo sinh hiệu', state: 'DANG_THUC_HIEN', version: 1, performedBy: 'Lễ tân Thật', performedById: 201 }))
  }
  if (p === '/packages') return ok([{ id: 5, code: 'G', name: 'Glucose', price: 80000, description: '', type: 'DICH_VU', salesOpen: true, version: 3, versionId: 51, steps: [] }])
  if (p === '/admin/package-slots' && req.method === 'GET') return ok([{ slotId: 77, packageId: 5, date: '2026-11-11', time: '09:00:00', capacity: 3, state: 'OPEN', version: 2, booked: 2 }])
  if (p === '/admin/package-slots' && req.method === 'PUT') return fail('ADM_409_CAPACITY_BELOW_HELD', 409)
  if (p === '/admin/resources' && req.method === 'GET') return ok([{ id: 3, type: 'PHONG', refId: 3, name: 'Phòng xét nghiệm XN01', active: true, capacityByBucket: { '08:00': 2 }, version: 4 }])
  if (p === '/admin/resources' && req.method === 'PUT') return fail('ADM_409_RESOURCE_HAS_BOOKINGS', 409)
  return { status: 404, data: undefined }
}

async function setup(page: 'reception' | 'progress' | 'admin' = 'reception', opts: { mockMethods?: string; appointmentId?: number } = {}) {
  vi.resetModules()
  vi.stubEnv('VITE_D8PKG_MODE', 'http')
  vi.stubEnv('VITE_D8PKG_PROFILE', 'acceptance')
  vi.stubEnv('VITE_D8PKG_ACCEPTANCE_ORIGIN', TEST_BACKEND)
  vi.stubEnv('VITE_D8PKG_API_BASE_URL', TEST_BACKEND)
  vi.stubEnv('VITE_API_BASE_URL', TEST_BACKEND)
  if (opts.mockMethods) vi.stubEnv('VITE_D8PKG_MOCK_METHODS', opts.mockMethods)
  vi.doMock('@tanstack/react-router', () => ({
    Link: ({ children, to, params }: { children: React.ReactNode; to: string; params?: Record<string, string> }) => (
      <a href={to.replace('$id', params?.id ?? '')}>{children}</a>
    ),
  }))
  vi.doMock('@/features/medical-records/api/lab-orders', () => ({ fetchServices: async () => [] }))
  vi.doMock('@/features/medical-records/api/medical-records', () => ({ fetchMedicalRecordDetail: async () => recordDetail }))
  vi.doMock('@/lib/websocket-client', () => ({ wsClient: {
    matchesOrigin: (origin: string) => origin === TEST_BACKEND,
    listen: (topic: string, _purpose: string, handler: typeof receiveProgress) => {
      if (topic !== '/topic/package-records/30') throw new Error('Sai topic tiến trình')
      receiveProgress = handler
      return unsubscribeProgress
    },
    onConnected: (handler: () => void) => { reconnectProgress = handler; return unsubscribeReconnect },
    connect: async () => undefined,
  } }))
  vi.doMock('@/lib/api-client', () => ({ default: { request: vi.fn(async (req: Req) => route(req)) } }))
  vi.doMock('@/stores/auth-store', () => ({ useAuthStore: { getState: () => ({ user: { id: 201, name: 'Người dùng Thật', role } }) } }))
  if (page === 'reception') {
    const { ReceptionPage } = await import('./reception-page')
    return render(<ReceptionPage />)
  }
  if (page === 'progress') {
    const { ProgressPage } = await import('./progress-page')
    return render(<ProgressPage appointmentId={opts.appointmentId} />)
  }
  const { AdminPage } = await import('./admin-page')
  return render(<AdminPage />)
}

beforeEach(() => {
  calls = []
  received = false
  role = 'LE_TAN'
  stepsFail = null
  progressResponse = undefined
  labSummaryResponse = undefined
  labSummaryForbidden = false
  recordDetail = undefined
  unsubscribeProgress.mockClear()
  unsubscribeReconnect.mockClear()
})
afterEach(() => {
  vi.unstubAllEnvs()
  vi.doUnmock('@/lib/api-client')
  vi.doUnmock('@/features/medical-records/api/lab-orders')
  vi.doUnmock('@/features/medical-records/api/medical-records')
  vi.doUnmock('@/lib/websocket-client')
  vi.doUnmock('@tanstack/react-router')
  vi.doUnmock('@/stores/auth-store')
})

describe('dashboard ở chế độ HTTP: lễ tân', () => {
  it('không có biểu ngữ kỹ thuật, không có công cụ giả lập; danh sách lấy từ GET /appointments/packages (một lời gọi, có lịch đã hủy kèm lý do), đúng baseURL backend thử', async () => {
    await setup()
    expect(await screen.findAllByText('Lê Thị Thật')).toHaveLength(2)
    expect(screen.queryByTestId('d8-http-banner')).toBeNull()
    expect(screen.queryByTestId('d8-mock-toolbar')).toBeNull()
    expect(await screen.findAllByText('Lê Thị Thật')).toHaveLength(2)
    expect(screen.getByText(/Lý do hủy: bận/)).toBeTruthy()
    const list = calls.filter((c) => c.url === '/appointments/packages')
    expect(list).toHaveLength(1)
    expect(list[0].baseURL).toBe(TEST_BACKEND + '/api')
    expect(calls.every((c) => c.baseURL === TEST_BACKEND + '/api')).toBe(true)
  })

  it('tiếp nhận: thiếu xác nhận thu tiền → RCP_400_PAYMENT từ backend; có xác nhận → POST đúng lịch, thấy phiếu; lịch chuyển sang đã tiếp nhận', async () => {
    await setup()
    fireEvent.click(await screen.findByRole('button', { name: 'Tiếp nhận' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('RCP_400_PAYMENT')
    fireEvent.click(screen.getByRole('checkbox', { name: /Đã thu tiền lịch 12/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Tiếp nhận' }))
    const steps = await screen.findByTestId('d8-step-list')
    expect(within(steps).getByText(/Phiếu PKL30/)).toBeTruthy()
    expect(within(steps).getByText('Lễ tân Thật')).toBeTruthy() // performedBy là tên, không phải id
    const posts = calls.filter((c) => c.method === 'POST' && c.url === '/appointments/12/reception')
    expect(posts).toHaveLength(2)
    expect(posts[1].data).toMatchObject({ paymentCollected: true })
    await waitFor(() => expect(screen.getByText('Đã tiếp nhận')).toBeTruthy())
    expect(screen.queryByRole('button', { name: 'Tiếp nhận' })).toBeNull()
  })

  it('không có nút "Không đến" ở chế độ HTTP (backend chưa có đường ghi: 409 APPT_409_CHANGE_DISABLED, /no-show 404): lễ tân và admin', async () => {
    for (const r of ['LE_TAN', 'ADMIN']) {
      role = r
      const view = await setup()
      await screen.findAllByText('Lê Thị Thật')
      expect(screen.queryByRole('button', { name: /không đến/i })).toBeNull()
      expect(calls.some((c) => c.url.includes('no-show') || (c.method === 'PUT' && c.url === '/appointments/confirm'))).toBe(false)
      view.unmount()
    }
  })

  it('xem tiến trình của lịch đã tiếp nhận: lễ tân dùng GET /appointments/{id}/reception', async () => {
    received = true
    await setup()
    fireEvent.click(await screen.findByRole('button', { name: 'Xem tiến trình phiếu' }))
    expect(await screen.findByTestId('d8-step-list')).toBeTruthy()
    expect(calls.some((c) => c.url === '/appointments/12/reception' && c.method === 'GET')).toBe(true)
  })

  it('lệnh bước thật: bắt đầu bước sinh hiệu → POST /medical-record/30/steps/502/start với expectedVersion; bước bị chặn không có nút', async () => {
    await setup()
    fireEvent.click(await screen.findByRole('checkbox', { name: /Đã thu tiền lịch 12/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Tiếp nhận' }))
    const steps = await screen.findByTestId('d8-step-list')
    const sinhHieu = steps.querySelector('[data-step-type="SINH_HIEU"]') as HTMLElement
    fireEvent.click(within(sinhHieu).getByRole('button', { name: 'Bắt đầu' }))
    await waitFor(() => expect(calls.some((c) => c.url === '/medical-record/30/steps/502/start')).toBe(true))
    expect(calls.find((c) => c.url === '/medical-record/30/steps/502/start')?.data).toMatchObject({ expectedVersion: 0 })
    const xn = steps.querySelector('[data-step-type="XET_NGHIEM"]') as HTMLElement
    expect(within(xn).queryByRole('button', { name: 'Bắt đầu' })).toBeNull() // lễ tân không làm xét nghiệm
  })
})

describe('dashboard ở chế độ HTTP: bác sĩ', () => {
  it('liệt kê phiếu: GET /package-records (có chọn ngày); hoàn tất phiếu = đường dẫn sang màn Khám bệnh của đúng phiếu, không có nút gọi complete trực tiếp', async () => {
    role = 'BAC_SI'
    await setup('progress')
    expect(await screen.findByTestId('d8-step-list')).toBeTruthy()
    const now = new Date()
    const today = [now.getFullYear(), String(now.getMonth() + 1).padStart(2, '0'), String(now.getDate()).padStart(2, '0')].join('-')
    expect((screen.getByLabelText('Ngày khám của phiếu') as HTMLInputElement).value).toBe(today)
    expect(calls.find((c) => c.url === '/package-records')?.params?.date).toBe(today)
    fireEvent.change(screen.getByLabelText('Ngày khám của phiếu'), { target: { value: '2026-11-11' } })
    await waitFor(() => expect(calls.some((c) => c.url === '/package-records' && c.params?.date === '2026-11-11')).toBe(true))
    fireEvent.click(screen.getByRole('button', { name: 'Đặt lại' }))
    await waitFor(() => expect(calls.filter((c) => c.url === '/package-records').pop()?.params?.date).toBe(today))
    expect(screen.queryByRole('button', { name: 'Hoàn tất phiếu' })).toBeNull()
    expect(screen.getByRole('link', { name: /Mở màn Khám bệnh/ }).getAttribute('href')).toBe('/doctor-medical-records/examine/30')
    expect(calls.some((c) => c.url === '/medical-record/30/complete')).toBe(false)
  })
})

describe('tiến trình dịch vụ trong gói', () => {
  const liveSteps = [
    stepRow({ stepId: 502, order: 2, name: 'Glucose', room: 'XN01', type: 'XET_NGHIEM', state: 'HOAN_THANH', labOrderId: 121, performedById: 303 }),
    stepRow({ stepId: 503, order: 3, name: 'CBC', room: '204A', type: 'XET_NGHIEM', state: 'HOAN_THANH' }),
    stepRow({ stepId: 504, order: 4, name: 'Khám Nội', room: '101A', type: 'KHAM', state: 'DANG_THUC_HIEN', version: 2, performedById: 201 }),
  ]
  const finishedGlucose = { stepId: 502, name: 'Glucose', room: 'XN01', state: 'HOAN_THANH', labStatus: 'HOAN_THANH',
    summary: 'Kết quả thử', values: [{ name: 'Glucose', value: '5.2', unit: 'mmol/L' }] }
  const runningExam = { stepId: 504, order: 4, state: 'DANG_THUC_HIEN', version: 2 }

  it('lễ tân thấy đúng phòng và cập nhật qua sự kiện rồi đọc bù khi nối lại', async () => {
    progressResponse = { ...reception, steps: liveSteps }
    const page = await setup('progress')
    expect(await screen.findByText('Phòng XN01')).toBeTruthy()
    expect(screen.getByText('Phòng 204A')).toBeTruthy()
    expect(screen.getByText('Đã hoàn thành 2/3 dịch vụ')).toBeTruthy()
    progressResponse = { ...reception, steps: liveSteps.map((step) => ({ ...step, state: 'HOAN_THANH' })) }
    receiveProgress({ body: JSON.stringify({ event: 'RECORD_CONCLUDED', recordId: 30, state: 'CHO' }) })
    receiveProgress({ body: JSON.stringify({ event: 'STEP_CHANGED', recordId: 30, state: 'CHO' }) })
    expect(await screen.findByText('Đã hoàn thành 3/3 dịch vụ')).toBeTruthy()
    expect(calls.filter((call) => call.url === '/package-records')).toHaveLength(2)
    progressResponse = { ...reception, steps: liveSteps }
    reconnectProgress()
    expect(await screen.findByText('Đã hoàn thành 2/3 dịch vụ')).toBeTruthy()
    page.unmount()
    expect(unsubscribeProgress).toHaveBeenCalledTimes(1)
    expect(unsubscribeReconnect).toHaveBeenCalledTimes(1)
  })

  it('bác sĩ phụ trách đọc kết quả và lưu kết luận bằng đúng hai phiên bản', async () => {
    role = 'BAC_SI'
    progressResponse = { ...reception, recordStatus: 'DANG_KHAM', steps: liveSteps }
    labSummaryResponse = { recordId: 30, packageName: 'Gói thử', labsDone: true, canStartExam: false, exam: runningExam, labs: [finishedGlucose] }
    recordDetail = { id: '30', contentVersion: 'content-current' }
    await setup('progress')
    fireEvent.click(await screen.findByRole('button', { name: 'Xem kết quả và kết luận' }))
    expect(await screen.findByText(/Glucose: 5.2 mmol\/L/)).toBeTruthy()
    expect(screen.queryByRole('link', { name: 'Mở chỉ định' })).toBeNull()
    const submit = await screen.findByRole('button', { name: 'Lưu kết luận và hoàn thành' }) as HTMLButtonElement
    expect(submit.disabled).toBe(true)
    fireEvent.change(screen.getByLabelText('Khám lâm sàng'), { target: { value: 'Khám thử' } })
    fireEvent.change(screen.getByLabelText('Chẩn đoán'), { target: { value: 'Chẩn đoán thử' } })
    fireEvent.change(screen.getByLabelText('Kế hoạch điều trị'), { target: { value: 'Theo dõi' } })
    fireEvent.click(submit)
    await waitFor(() => expect(calls).toContainEqual(expect.objectContaining({
      method: 'POST', url: '/medical-record/30/steps/504/conclude',
      data: { symptoms: null, clinicalExamination: 'Khám thử', diagnosis: 'Chẩn đoán thử', treatmentPlan: 'Theo dõi', note: null,
        expectedVersion: 'content-current', expectedStepVersion: 2 },
    })))
    expect(calls.some((call) => call.url === '/medical-record/30/complete')).toBe(false)
  })

  it('từ chối tổng hợp thì không hiện kết quả hay gửi lệnh ghi', async () => {
    role = 'BAC_SI'
    progressResponse = { ...reception, steps: liveSteps }
    labSummaryForbidden = true
    await setup('progress')
    fireEvent.click(await screen.findByRole('button', { name: 'Xem kết quả và kết luận' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('STEP_403_FORBIDDEN')
    expect(screen.queryByRole('button', { name: 'Lưu kết luận và hoàn thành' })).toBeNull()
    expect(calls.every((call) => call.method === 'GET')).toBe(true)
  })

  it('gói có cấu hình khác chỉ nhận bước khám do API chỉ định khi hết bước chờ', async () => {
    role = 'BAC_SI'
    const exam = { stepId: 509, order: 2, state: 'CHO', version: 4 }
    progressResponse = { ...reception, steps: [
      stepRow({ stepId: 508, order: 1, name: 'Sinh hóa', room: '301', type: 'XET_NGHIEM', state: 'DANG_THUC_HIEN' }),
      stepRow({ ...exam, name: 'Khám tổng hợp', room: '302', type: 'KHAM', blockedBy: [508] }),
    ] }
    labSummaryResponse = { recordId: 30, packageName: 'Gói khác', labsDone: false, canStartExam: false, exam, labs: [] }
    await setup('progress')
    fireEvent.click(await screen.findByRole('button', { name: 'Xem kết quả và kết luận' }))
    expect(await screen.findByText('Chờ các bước bắt buộc trước khi nhận khám.')).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Nhận bước khám' })).toBeNull()
    expect(calls.every((call) => call.method === 'GET')).toBe(true)

    labSummaryResponse = { recordId: 30, packageName: 'Gói khác', labsDone: true, canStartExam: true, exam, labs: [] }
    fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Nhận bước khám' }))
    await waitFor(() => expect(calls).toContainEqual(expect.objectContaining({
      method: 'POST', url: '/medical-record/30/steps/509/start', data: { expectedVersion: 4 },
    })))
  })

  it('lễ tân mở đúng tiến trình từ link lịch đã tiếp nhận, kể cả lịch khác ngày', async () => {
    await setup('progress', { appointmentId: 12 })
    const tracker = await screen.findByTestId('d8-step-list')
    expect(within(tracker).getByText('Phiếu PKL30')).toBeTruthy()
    expect(screen.queryByLabelText('Ngày khám của phiếu')).toBeNull()
    expect(screen.getByRole('link', { name: 'Xem danh sách phiếu gói' })).toBeTruthy()
    expect(calls).toEqual([expect.objectContaining({ method: 'GET', url: '/appointments/12/reception' })])
  })

  it('đếm dịch vụ hoàn thành, loại bước tiếp nhận và sinh hiệu khỏi mẫu số', async () => {
    progressResponse = {
      ...reception,
      steps: [
        ...reception.steps.slice(0, 2),
        stepRow({ stepId: 503, order: 3, name: 'Glucose', type: 'XET_NGHIEM', state: 'HOAN_THANH' }),
        stepRow({ stepId: 504, order: 4, name: 'CBC', type: 'XET_NGHIEM', state: 'DANG_THUC_HIEN' }),
        stepRow({ stepId: 505, order: 5, name: 'Khám Nội tổng quát', type: 'KHAM', state: 'CHO', blockedBy: [504] }),
      ],
    }
    await setup('progress')
    const tracker = await screen.findByTestId('d8-step-list')
    expect(within(tracker).getByRole('status').textContent).toBe('Đã hoàn thành 1/3 dịch vụ')
    expect(within(tracker).getByText('4. CBC')).toBeTruthy()
    expect(within(tracker).getByText('Đang thực hiện')).toBeTruthy()
    expect(within(tracker).getByText('Chờ bước tiên quyết: CBC')).toBeTruthy()
  })
})

describe('dashboard ở chế độ HTTP: quản trị', () => {
  it('admin mặc định (luồng gói đặt như dịch vụ): ẩn 4 tab của luồng suất, mở sẵn tab Gói và bán hàng, không gọi API suất', async () => {
    role = 'ADMIN'
    await setup('admin')
    expect(await screen.findByRole('tab', { name: 'Gói và bán hàng' })).toBeTruthy()
    for (const name of ['Suất khám', 'Nguồn lực', 'Phân bổ bác sĩ', 'Điều chỉnh nguồn lực']) {
      expect(screen.queryByRole('tab', { name })).toBeNull()
    }
    expect(screen.getByRole('tab', { name: 'Phiên bản gói' })).toBeTruthy()
    expect(calls.some((c) => c.url === '/admin/package-slots')).toBe(false)
  })

  it('admin: suất (GET cần packageId + date), giảm sức chứa dưới số đã đặt → ADM_409_CAPACITY_BELOW_HELD; nguồn lực còn lịch → ADM_409_RESOURCE_HAS_BOOKINGS', async () => {
    role = 'ADMIN'
    vi.stubEnv('VITE_D8PKG_SLOT_ADMIN', 'true') // bật lại tab luồng suất
    await setup('admin')
    fireEvent.change(await screen.findByLabelText('Sức chứa 09:00'), { target: { value: '1' } })
    fireEvent.click(screen.getAllByRole('button', { name: 'Lưu' })[0])
    expect((await screen.findByTestId('d8-error')).textContent).toContain('ADM_409_CAPACITY_BELOW_HELD')
    const slotsCall = calls.find((c) => c.url === '/admin/package-slots' && c.method === 'GET')
    expect(slotsCall?.params).toMatchObject({ packageId: 5 })
    expect(typeof slotsCall?.params?.date).toBe('string')
    expect(calls.find((c) => c.method === 'PUT' && c.url === '/admin/package-slots')?.data).toMatchObject({ slotId: 77, capacity: 1, expectedVersion: 2 })

    fireEvent.mouseDown(screen.getByRole('tab', { name: 'Nguồn lực' }), { button: 0 })
    fireEvent.click(screen.getByRole('tab', { name: 'Nguồn lực' }))
    const table = await screen.findByTestId('d8-resource-table')
    fireEvent.click(within(within(table).getByText(/Phòng xét nghiệm XN01/).closest('tr') as HTMLElement).getByRole('button', { name: 'Tắt' }))
    await waitFor(() => expect(screen.getAllByTestId('d8-error').some((n) => n.textContent?.includes('ADM_409_RESOURCE_HAS_BOOKINGS'))).toBe(true))
    expect(calls.find((c) => c.method === 'PUT' && c.url === '/admin/resources')?.data).toMatchObject({ id: 3, active: false, expectedVersion: 4 })
  })

  it('lễ tân vào trang quản trị: bị chặn bằng thông báo quyền, không gọi API quản trị', async () => {
    role = 'LE_TAN'
    await setup('admin')
    expect(await screen.findByTestId('d8-no-permission')).toBeTruthy()
    expect(calls.some((c) => c.url.startsWith('/admin'))).toBe(false)
  })
})

describe('dashboard ở chế độ HTTP: cấu hình', () => {
  it('payExtra/addExtra đã nối API: không có phương thức nào dùng dữ liệu giả; không được ép sang mock bằng biến môi trường', async () => {
    await setup('reception', { mockMethods: 'unsupported' })
    expect(await screen.findByTestId('d8-reception')).toBeTruthy()
    expect(screen.queryByTestId('d8-http-banner')).toBeNull()
    expect(screen.queryByTestId('d8-mock-methods')).toBeNull()
    for (const name of ['payExtra,addExtra', 'stepCommand']) {
      vi.resetModules()
      vi.stubEnv('VITE_D8PKG_MOCK_METHODS', name)
      await expect(import('./store')).rejects.toThrow(/API thật/)
    }
  })

  it('hồ sơ cấu hình: nghiệm thu hiện biểu ngữ backend thử; thiếu hồ sơ, acceptance ở bản build, release kèm biến nghiệm thu đều không tải được', async () => {
    await setup('reception')
    expect(screen.queryByTestId('d8-profile')).toBeNull() // không còn biểu ngữ kỹ thuật
    const load = async () => {
      vi.resetModules()
      return import('./store')
    }
    vi.stubEnv('VITE_D8PKG_PROFILE', '')
    await expect(load()).rejects.toThrow(/VITE_D8PKG_PROFILE/)
    vi.stubEnv('VITE_D8PKG_PROFILE', 'release')
    await expect(load()).rejects.toThrow(/không được có VITE_D8PKG_ACCEPTANCE_ORIGIN/)
    vi.stubEnv('VITE_D8PKG_ACCEPTANCE_ORIGIN', '')
    const store = await load()
    expect(store.d8Profile).toBe('release')
    expect(store.backendTarget?.origin).toBe(TEST_BACKEND)
  })

  it('thiếu URL backend thử, trỏ pk_local, hoặc sai chế độ: không tải được', async () => {
    const load = async () => {
      vi.resetModules()
      return import('./store')
    }
    vi.stubEnv('VITE_D8PKG_MODE', 'http')
    vi.stubEnv('VITE_D8PKG_PROFILE', 'acceptance')
    vi.stubEnv('VITE_D8PKG_ACCEPTANCE_ORIGIN', TEST_BACKEND)
    vi.stubEnv('VITE_API_BASE_URL', TEST_BACKEND)
    vi.stubEnv('VITE_D8PKG_API_BASE_URL', '')
    await expect(load()).rejects.toThrow(/VITE_D8PKG_API_BASE_URL/)
    for (const bad of ['http://127.0.0.1:8080', 'http://localhost:8080']) {
      vi.stubEnv('VITE_D8PKG_API_BASE_URL', bad)
      vi.stubEnv('VITE_D8PKG_ACCEPTANCE_ORIGIN', bad)
      vi.stubEnv('VITE_API_BASE_URL', bad)
      await expect(load()).rejects.toThrow(/pk_local/)
    }
    vi.stubEnv('VITE_D8PKG_MODE', 'htpp')
    await expect(load()).rejects.toThrow(/VITE_D8PKG_MODE/)
  })
})

describe('hồ sơ local-release (backend chính cục bộ 127.0.0.1:8080), chỉ khi chọn tường minh', () => {
  const L = 'http://127.0.0.1:8080'
  const env = (over: Record<string, string>) => {
    vi.resetModules()
    vi.stubEnv('VITE_D8PKG_MODE', 'http')
    vi.stubEnv('VITE_D8PKG_PROFILE', 'local-release')
    vi.stubEnv('VITE_D8PKG_ACCEPTANCE_ORIGIN', '')
    vi.stubEnv('VITE_D8PKG_API_BASE_URL', L)
    vi.stubEnv('VITE_API_BASE_URL', L)
    for (const [k, v] of Object.entries(over)) vi.stubEnv(k, v)
  }
  const mockAuth = () => vi.doMock('@/stores/auth-store', () => ({ useAuthStore: { getState: () => ({ user: { id: 1, name: 'LT', role: 'LE_TAN' } }) } }))

  it('cấu hình đúng: tải được, đích là backend chính cục bộ, không còn biểu ngữ kỹ thuật', async () => {
    env({})
    mockAuth()
    const store = await import('./store')
    expect(store.d8Profile).toBe('local-release')
    expect(store.backendTarget?.apiBase).toBe(L + '/api')
    const { DraftBanner } = await import('./components/common')
    render(<DraftBanner />)
    expect(screen.queryByTestId('d8-http-banner')).toBeNull()
    expect(screen.queryByTestId('d8-profile')).toBeNull()
  })

  it('sai đích hoặc thiếu hồ sơ: không tải được; acceptance và release vẫn chặn cổng 8080', async () => {
    env({ VITE_API_BASE_URL: 'http://127.0.0.1:8081' })
    await expect(import('./store')).rejects.toThrow(/VITE_API_BASE_URL.*phải đúng/)
    env({ VITE_D8PKG_API_BASE_URL: 'http://localhost:8080' })
    await expect(import('./store')).rejects.toThrow(/VITE_D8PKG_API_BASE_URL.*phải đúng/)
    env({ VITE_D8PKG_PROFILE: '' })
    await expect(import('./store')).rejects.toThrow(/VITE_D8PKG_PROFILE/)
    env({ VITE_D8PKG_PROFILE: 'acceptance', VITE_D8PKG_ACCEPTANCE_ORIGIN: L })
    await expect(import('./store')).rejects.toThrow(/pk_local/)
    env({ VITE_D8PKG_PROFILE: 'release' })
    await expect(import('./store')).rejects.toThrow(/pk_local/)
  })
})


describe('phiếu gói đăng ký trực tiếp', () => {
  it('hiện phiếu không có lịch hẹn và nhãn Đến trực tiếp, vẫn đọc đúng tiến trình', async () => {
    role = 'LE_TAN'
    progressResponse = { ...reception, appointmentId: null, appointmentLinked: false, recordCode: 'PKD30', outcome: null }
    await setup('progress')
    expect(await screen.findByText('Đến trực tiếp')).toBeTruthy()
    expect(screen.getAllByText('Phiếu PKD30')).toHaveLength(2)
    expect(screen.queryByText(/Lịch #null/)).toBeNull()
    expect(calls.some((c) => c.url === '/package-records')).toBe(true)
    expect(calls.some((c) => /appointments\/null/.test(c.url))).toBe(false)
    expect(screen.getByLabelText('Ngày khám của phiếu')).toBeTruthy()
  })
})

it('phiếu trực tiếp cũ vẫn hiện, thông báo thiếu dữ liệu và không dựng tiến trình giả', async () => {
  role = 'LE_TAN'
  progressResponse = { ...reception, appointmentId: null, appointmentLinked: false, recordCode: 'PKD-CU', steps: [], outcome: null }
  await setup('progress')
  expect(await screen.findByText('Đến trực tiếp')).toBeTruthy()
  expect(screen.getByText(/chưa có dữ liệu tiến trình từng bước/)).toBeTruthy()
  expect(screen.queryByText(/Đã hoàn thành/)).toBeNull()
  expect(calls.filter((c) => c.method !== 'GET')).toHaveLength(0)
})
