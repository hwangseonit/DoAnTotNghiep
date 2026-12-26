// HTTP adapter D8-PKG: fixture dựng theo ĐÚNG hình dạng DTO trong source backend (AppointmentResponse lồng patientResponse /
// healthPlanResponse; ReceptionResponse; SlotView; ApiResponse{data,message}; GlobalExceptionHandler). Không gọi mạng.
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { createMockApi } from './api'
import { AppError, ERROR_TABLE, describeError, errorSpec } from './errors'
import { HTTP_SUPPORTED, HTTP_UNSUPPORTED, createHttpApi, type HttpRequest, type HttpResponse } from './http'
import { createHybridApi, resolveMode } from './hybrid'
import { D8PkgEngine } from './mockEngine'
import { MOCK_ACTORS } from './mockData'
import type { Role } from './types'

const ok = (data: unknown, status = 200): HttpResponse => ({ status, body: { data, message: 'success' } })
const fail = (code: string, status: number, extra: Record<string, unknown> = {}): HttpResponse => ({ status, body: { data: code, message: 'msg', ...extra } })

/** Transport giả: ghi lại mọi request, trả theo hàm `route`. */
function fake(route: (req: HttpRequest) => HttpResponse | Promise<HttpResponse>) {
  const calls: HttpRequest[] = []
  const transport = async (req: HttpRequest) => {
    calls.push(req)
    return route(req)
  }
  return { calls, transport }
}
const apiFor = (route: Parameters<typeof fake>[0], role: Role | null = 'BENH_NHAN', opts: { appointmentsSource?: 'packages' | 'legacy-paged' } = {}) => {
  const f = fake(route)
  return { ...f, api: createHttpApi(f.transport, { getRole: () => role, ...opts }) }
}
/** Nguồn cũ (Spring Page): chỉ dùng khi chủ động chọn appointmentsSource = legacy-paged. */
const legacyApi = (route: Parameters<typeof fake>[0], role: Role | null = 'BENH_NHAN') => apiFor(route, role, { appointmentsSource: 'legacy-paged' })
const codeOf = async (p: Promise<unknown>) => {
  try {
    await p
  } catch (e) {
    return e instanceof AppError ? `${e.code}/${e.status}` : `OTHER:${String(e)}`
  }
  return 'NO_ERROR'
}

const apptRaw = (over: Record<string, unknown> = {}) => ({
  id: 12,
  patientResponse: { id: 1, fullName: 'Nguyễn Văn An', phone: '0900000001' },
  healthPlanResponse: { id: 5, name: 'Gói kiểm tra đường huyết (Glucose)' },
  doctorResponse: null,
  date: '2026-11-11',
  time: '09:00:00',
  status: 'DA_XAC_NHAN',
  symptoms: 'mệt',
  qr: null,
  invoiceCode: null,
  totalAmount: 80000,
  slotId: 77,
  packageVersionId: 51,
  lockedPrice: 80000,
  ...over,
})

const receptionRaw = (over: Record<string, unknown> = {}) => ({
  outcome: 'CREATED',
  state: 'RECEIVED',
  appointmentId: 12,
  medicalRecordId: 30,
  recordId: 30,
  recordCode: 'PKL30',
  recordStatus: 'CHO_KHAM',
  invoice: {
    id: 40,
    code: 'HDL30',
    total: 80000,
    paid: 80000,
    due: 0,
    status: 'DA_THANH_TOAN',
    lines: [{ kind: 'PACKAGE', description: 'Gói', fee: 80000, paid: 80000, status: 'DA_THANH_TOAN' }],
  },
  steps: [
    { stepId: 501, order: 1, type: 'TIEP_NHAN', name: 'Tiếp nhận', required: true, state: 'HOAN_THANH', startedAt: '2026-11-11T09:00:00', finishedAt: [2026, 11, 11, 9, 1], performedBy: 201, labOrderId: null, skipReason: null, canStart: false, blockedBy: [], version: 0 },
    { stepId: 502, order: 2, type: 'XET_NGHIEM', name: 'Glucose', required: true, state: 'CHO', startedAt: null, finishedAt: null, performedBy: null, labOrderId: 88, skipReason: null, canStart: true, blockedBy: [], version: 0 },
  ],
  extras: [],
  ...over,
})

describe('khuôn {data, message} và lỗi nghiệp vụ', () => {
  it('thành công: bóc .data; thiếu khuôn → CLIENT_DECODE (không đoán)', async () => {
    const good = apiFor(() => ok([{ slotId: 1, time: '08:00:00', shift: 'SANG', remaining: 3, state: 'OPEN', reasonCode: null }]))
    expect((await good.api.getSlots(5, '2026-11-11'))[0]).toMatchObject({ slotId: 1, remaining: 3, state: 'OPEN' })
    const bad = apiFor(() => ({ status: 200, body: [] }))
    expect(await codeOf(bad.api.getSlots(5, '2026-11-11'))).toBe('CLIENT_DECODE/0')
  })

  it('mã nghiệp vụ nằm ở body.data và đi cùng HTTP status thật; ADM_400_REQUEST và REQ_400_MALFORMED có trong bảng', async () => {
    for (const [code, status] of [['APPT_409_PACKAGE_FULL', 409], ['APPT_403', 403], ['ADM_400_REQUEST', 400], ['REQ_400_MALFORMED', 400], ['TOKEN_401', 400], ['AUTH_401_REQUIRED', 401]] as const) {
      const t = apiFor(() => fail(code, status))
      expect(await codeOf(t.api.cancel(1))).toBe(`${code}/${status}`)
    }
  })

  it('mã lạ vẫn hiện được với status thật; không có khuôn thì CLIENT_HTTP_ERROR giữ status', async () => {
    expect(await codeOf(apiFor(() => fail('X_NEW_999', 418)).api.cancel(1))).toBe('X_NEW_999/418')
    expect(await codeOf(apiFor(() => ({ status: 500, body: { data: '', message: 'Appointment not found' } })).api.cancel(1))).toBe('CLIENT_HTTP_ERROR/500')
    expect(await codeOf(apiFor(() => ({ status: 400, body: ['Tên không được trống', 'Giờ sai'] })).api.cancel(1))).toBe('CLIENT_HTTP_ERROR/400')
    expect(await codeOf(apiFor(() => ({ status: 403, body: undefined })).api.cancel(1))).toBe('CLIENT_HTTP_ERROR/403')
  })

  it('RCP_409_RESOURCE_UNAVAILABLE mang theo affected', async () => {
    const affected = [{ stepId: 502, stepName: 'Glucose', resourceId: 3, resourceName: 'XN01', reason: 'INACTIVE' }]
    const t = apiFor(() => fail('RCP_409_RESOURCE_UNAVAILABLE', 409, { affected }), 'LE_TAN')
    const err = await t.api.receive(12, { paymentCollected: true }).catch((e: AppError) => e)
    expect(err).toBeInstanceOf(AppError)
    expect((err as AppError).code).toBe('RCP_409_RESOURCE_UNAVAILABLE')
    expect((err as AppError).details).toEqual(affected)
  })

  it('mất mạng → CLIENT_NETWORK, không rơi về mock', async () => {
    const api = createHttpApi(async () => { throw new TypeError('Failed to fetch') }, { getRole: () => 'BENH_NHAN' })
    expect(await codeOf(api.getSlots(5, '2026-11-11'))).toBe('CLIENT_NETWORK/0')
  })

  it('describeError: mã ở response.data.data thắng raw.code của axios (ERR_BAD_REQUEST)', () => {
    const axiosLike = { code: 'ERR_BAD_REQUEST', message: 'Request failed with status code 409', response: { status: 409, data: { data: 'APPT_409_PACKAGE_FULL', message: 'x' } } }
    expect(describeError(axiosLike)).toMatchObject({ code: 'APPT_409_PACKAGE_FULL', status: 409 })
  })

  it('mọi mã AppError mà engine mock ném ra đều có trong bảng mã (không còn status 500 vì thiếu mã)', () => {
    const here = path.dirname(fileURLToPath(import.meta.url))
    const src = fs.readFileSync(path.join(here, 'mockEngine.ts'), 'utf8')
    const used = new Set([...src.matchAll(/new AppError\('([A-Z0-9_]+)'/g)].map((m) => m[1]))
    const known = new Set(ERROR_TABLE.map((x) => x.code))
    expect([...used].filter((c) => !known.has(c))).toEqual([])
  })
})

describe('đặt lịch và lịch lồng nhau', () => {
  it('POST /appointments đúng body; làm phẳng patientResponse/healthPlanResponse; giá chốt', async () => {
    const t = apiFor(() => ok(apptRaw()))
    const a = await t.api.book({ patientId: 1, healthPlanId: 5, date: '2026-11-11', time: '09:00', symptoms: 'mệt' })
    expect(t.calls).toEqual([{ method: 'POST', path: '/appointments', body: { patientId: 1, healthPlanId: 5, date: '2026-11-11', time: '09:00', symptoms: 'mệt' } }])
    expect(a).toEqual({
      id: 12, patientId: 1, patientName: 'Nguyễn Văn An', healthPlanId: 5, packageName: 'Gói kiểm tra đường huyết (Glucose)',
      date: '2026-11-11', time: '09:00:00', status: 'DA_XAC_NHAN', symptoms: 'mệt', slotId: 77, packageVersionId: 51, lockedPrice: 80000,
      recordId: null, cancelReason: null,
    })
  })

  it('phản hồi đặt không phải lịch gói (không có packageVersionId) hoặc thiếu phần lồng → CLIENT_DECODE', async () => {
    expect(await codeOf(apiFor(() => ok(apptRaw({ packageVersionId: null }))).api.book({ patientId: 1, healthPlanId: 5, date: '2026-11-11', time: '09:00' }))).toBe('CLIENT_DECODE/0')
    expect(await codeOf(apiFor(() => ok(apptRaw({ patientResponse: null }))).api.book({ patientId: 1, healthPlanId: 5, date: '2026-11-11', time: '09:00' }))).toBe('CLIENT_DECODE/0')
    expect(await codeOf(apiFor(() => ok(apptRaw({ status: 'LA_LUNG' }))).api.book({ patientId: 1, healthPlanId: 5, date: '2026-11-11', time: '09:00' }))).toBe('CLIENT_DECODE/0')
  })

  it('giờ dạng mảng [h,m] và ngày dạng mảng cũng được chuẩn hóa', async () => {
    const a = await apiFor(() => ok(apptRaw({ time: [9, 30], date: [2026, 11, 11] }))).api.book({ patientId: 1, healthPlanId: 5, date: '2026-11-11', time: '09:30' })
    expect(a.time).toBe('09:30:00')
    expect(a.date).toBe('2026-11-11')
  })

  it('suất: GET package-slots đúng query', async () => {
    const t = apiFor(() => ok([]))
    await t.api.getSlots(5, '2026-11-11')
    expect(t.calls[0]).toEqual({ method: 'GET', path: '/appointments/package-slots', query: { packageId: 5, date: '2026-11-11' } })
  })
})

describe('hủy', () => {
  it('POST /appointments/{id}/cancel với {reason}; map kết quả', async () => {
    const t = apiFor(() => ok({ appointmentId: 12, status: 'HUY', outcome: 'CANCELLED' }), 'LE_TAN')
    expect(await t.api.cancel(12, { reason: 'bận' })).toEqual({ appointmentId: 12, status: 'HUY', outcome: 'CANCELLED' })
    expect(t.calls[0]).toEqual({ method: 'POST', path: '/appointments/12/cancel', body: { reason: 'bận' } })
  })
  it('outcome lạ → CLIENT_DECODE', async () => {
    expect(await codeOf(apiFor(() => ok({ appointmentId: 1, status: 'HUY', outcome: 'WAT' })).api.cancel(1))).toBe('CLIENT_DECODE/0')
  })
})

describe('tiếp nhận', () => {
  it('POST /reception gửi {paymentCollected, symptoms}; map phiếu, hóa đơn, bước (performedBy số → chuỗi, mảng ngày giờ → ISO)', async () => {
    const t = apiFor(() => ok(receptionRaw()), 'LE_TAN')
    const r = await t.api.receive(12, { paymentCollected: true })
    expect(t.calls[0]).toEqual({ method: 'POST', path: '/appointments/12/reception', body: { paymentCollected: true, symptoms: undefined } })
    expect(r).toMatchObject({ outcome: 'CREATED', recordId: 30, recordCode: 'PKL30', recordStatus: 'CHO_KHAM' })
    expect(r.invoice).toMatchObject({ code: 'HDL30', total: 80000, due: 0 })
    expect(r.steps[0]).toMatchObject({ stepId: 501, performedBy: '201', finishedAt: '2026-11-11T09:01:00' })
    expect(r.steps[1]).toMatchObject({ labOrderId: 88, canStart: true })
  })

  it('gọi lặp: outcome EXISTING được giữ nguyên', async () => {
    const r = await apiFor(() => ok(receptionRaw({ outcome: 'EXISTING' })), 'LE_TAN').api.receive(12, {})
    expect(r.outcome).toBe('EXISTING')
  })

  it('GET /reception: NOT_RECEIVED/NOT_APPLICABLE → null; RECEIVED → EXISTING; UNRECONCILED/INCONSISTENT → mã đối soát', async () => {
    const get = (over: Record<string, unknown>) => apiFor(() => ok(over), 'LE_TAN').api.getReception(12)
    expect(await get({ state: 'NOT_RECEIVED', outcome: null, appointmentId: 12 })).toBeNull()
    expect(await get({ state: 'NOT_APPLICABLE', outcome: null, appointmentId: 12 })).toBeNull()
    expect((await get(receptionRaw({ outcome: null })))?.outcome).toBe('EXISTING')
    expect(await codeOf(get({ state: 'UNRECONCILED', appointmentId: 12 }))).toBe('RCP_409_UNRECONCILED/409')
    expect(await codeOf(get({ state: 'INCONSISTENT', appointmentId: 12 }))).toBe('RCP_409_INCONSISTENT/409')
  })

  it('lỗi nghiệp vụ khi tiếp nhận được chuyển nguyên mã', async () => {
    for (const code of ['RCP_409_DATE', 'RCP_400_PAYMENT', 'RCP_409_STATUS', 'APPT_403']) {
      const status = code === 'RCP_400_PAYMENT' ? 400 : code === 'APPT_403' ? 403 : 409
      expect(await codeOf(apiFor(() => fail(code, status), 'LE_TAN').api.receive(12, {}))).toBe(`${code}/${status}`)
    }
  })
})

describe('liệt kê', () => {
  const page = (rows: unknown[], totalPages = 1) => ok({ content: rows, totalElements: rows.length, totalPages })

  it('[legacy-paged] bệnh nhân: GET /appointments/me; bỏ lịch theo bác sĩ (không có packageVersionId)', async () => {
    const t = legacyApi(() => page([apptRaw(), apptRaw({ id: 13, packageVersionId: null, slotId: null, healthPlanResponse: null })]))
    const rows = await t.api.listAppointments()
    expect(t.calls).toHaveLength(1)
    expect(t.calls[0]).toMatchObject({ method: 'GET', path: '/appointments/me', query: { page: 1, limit: 100 } })
    expect(rows.map((r) => r.id)).toEqual([12])
  })

  it('[legacy-paged] lễ tân/admin: GET /appointments gọi TỪNG trạng thái (mặc định BE chỉ trả DA_XAC_NHAN), gộp và sắp xếp', async () => {
    const t = legacyApi((req) => {
      const status = req.query?.status
      if (status === 'HUY') return page([apptRaw({ id: 20, status: 'HUY', time: '08:00:00' })])
      if (status === 'DA_XAC_NHAN') return page([apptRaw({ id: 21, time: '10:00:00' })])
      return page([])
    }, 'LE_TAN')
    const rows = await t.api.listAppointments()
    expect(t.calls.map((c) => c.query?.status).sort()).toEqual(['DA_XAC_NHAN', 'HOAN_THANH', 'HUY', 'KHONG_DEN'])
    expect(t.calls.every((c) => c.path === '/appointments')).toBe(true)
    expect(rows.map((r) => r.id)).toEqual([20, 21])
    const one = legacyApi(() => page([]), 'ADMIN')
    await one.api.listAppointments({ status: 'HUY', date: '2026-11-11' })
    expect(one.calls).toHaveLength(1)
    expect(one.calls[0].query).toMatchObject({ status: 'HUY', date: '2026-11-11' })
  })

  it('bác sĩ và vai trò chưa đăng nhập: APPT_403, không gọi mạng', async () => {
    for (const role of ['BAC_SI', null] as const) {
      const t = apiFor(() => page([]), role)
      expect(await codeOf(t.api.listAppointments())).toBe('APPT_403/403')
      expect(t.calls).toHaveLength(0)
    }
  })

})

// Backend giả mô phỏng Spring Page: page bắt đầu từ 1, limit do client gửi, trả content/totalPages/totalElements/last.
function pagedServer(datasets: Record<string, unknown[]>, opts: { omitTotalPages?: boolean; failOnPage?: number } = {}) {
  const pagesRequested: Array<{ path: string; status: unknown; page: unknown; limit: unknown }> = []
  const route = (req: HttpRequest): HttpResponse => {
    const key = req.path === '/appointments/me' ? 'me' : String(req.query?.status)
    const rows = datasets[key] ?? []
    const page = Number(req.query?.page)
    const limit = Number(req.query?.limit)
    pagesRequested.push({ path: req.path, status: req.query?.status, page, limit })
    if (opts.failOnPage === page) return { status: 500, body: { data: '', message: 'lỗi giữa chừng' } }
    const totalPages = Math.max(1, Math.ceil(rows.length / limit))
    const content = rows.slice((page - 1) * limit, page * limit)
    const body: Record<string, unknown> = { content, totalElements: rows.length, last: page >= totalPages }
    if (!opts.omitTotalPages) body.totalPages = totalPages
    return { status: 200, body: { data: body, message: 'success' } }
  }
  return { route, pagesRequested }
}
const rowsOf = (n: number, from = 1, extra: Record<string, unknown> = {}) => Array.from({ length: n }, (_, i) => apptRaw({ id: from + i, time: '09:00:00', ...extra }))

describe('[legacy-paged] liệt kê lịch: phân trang trên 100 bản ghi', () => {
  it('bệnh nhân có 250 lịch: tải đủ 3 trang (limit 100, page 1..3 theo thứ tự), không mất bản ghi', async () => {
    const srv = pagedServer({ me: rowsOf(250) })
    const rows = await legacyApi(srv.route).api.listAppointments()
    expect(rows).toHaveLength(250)
    expect(new Set(rows.map((r) => r.id)).size).toBe(250)
    expect(srv.pagesRequested.map((p) => [p.path, p.page, p.limit])).toEqual([
      ['/appointments/me', 1, 100],
      ['/appointments/me', 2, 100],
      ['/appointments/me', 3, 100],
    ])
  })

  it('đúng 100 bản ghi chỉ gọi 1 trang; 101 bản ghi gọi 2 trang; rỗng gọi 1 trang', async () => {
    for (const [n, calls] of [[100, 1], [101, 2], [0, 1]] as const) {
      const srv = pagedServer({ me: rowsOf(n) })
      expect(await legacyApi(srv.route).api.listAppointments()).toHaveLength(n)
      expect(srv.pagesRequested).toHaveLength(calls)
    }
  })

  it('lễ tân: mỗi trạng thái phân trang riêng; tổng hợp đủ và sắp xếp toàn cục theo giờ rồi id', async () => {
    const srv = pagedServer({
      DA_XAC_NHAN: rowsOf(230, 1000, { status: 'DA_XAC_NHAN', time: '10:00:00' }),
      HOAN_THANH: rowsOf(105, 5000, { status: 'HOAN_THANH', time: '08:00:00' }),
      HUY: rowsOf(3, 9000, { status: 'HUY', time: '09:00:00' }),
    })
    const rows = await legacyApi(srv.route, 'LE_TAN').api.listAppointments()
    expect(rows).toHaveLength(230 + 105 + 3)
    const perStatus = (s: string) => srv.pagesRequested.filter((p) => p.status === s).map((p) => p.page)
    expect(perStatus('DA_XAC_NHAN')).toEqual([1, 2, 3])
    expect(perStatus('HOAN_THANH')).toEqual([1, 2])
    expect(perStatus('HUY')).toEqual([1])
    expect(perStatus('KHONG_DEN')).toEqual([1])
    expect(rows[0].time).toBe('08:00:00')
    expect(rows[rows.length - 1].time).toBe('10:00:00')
  })

  it('lọc theo ngày/trạng thái được giữ ở MỌI trang', async () => {
    const srv = pagedServer({ HUY: rowsOf(150, 1, { status: 'HUY' }) })
    const seen: HttpRequest[] = []
    const t = legacyApi((req) => {
      seen.push(req)
      return srv.route(req)
    }, 'ADMIN')
    await t.api.listAppointments({ status: 'HUY', date: '2026-11-11' })
    expect(seen).toHaveLength(2)
    expect(seen.every((c) => c.query?.status === 'HUY' && c.query?.date === '2026-11-11')).toBe(true)
  })

  it('thiếu totalPages: dựa vào cờ last / trang chưa đầy, vẫn tải đủ', async () => {
    const srv = pagedServer({ me: rowsOf(230) }, { omitTotalPages: true })
    expect(await legacyApi(srv.route).api.listAppointments()).toHaveLength(230)
    expect(srv.pagesRequested.map((p) => p.page)).toEqual([1, 2, 3])
  })

  it('một trang giữa chừng lỗi: CẢ truy vấn lỗi với mã thật, không trả danh sách thiếu và dừng ngay', async () => {
    const srv = pagedServer({ me: rowsOf(250) }, { failOnPage: 2 })
    expect(await codeOf(legacyApi(srv.route).api.listAppointments())).toBe('CLIENT_HTTP_ERROR/500')
    expect(srv.pagesRequested.map((p) => p.page)).toEqual([1, 2])
  })

  it('lịch trùng giữa hai trang (dữ liệu đổi khi đang tải) được gộp theo id', async () => {
    const dup = [...rowsOf(100, 1), ...rowsOf(100, 100), ...rowsOf(10, 200)] // id 100 ở cả trang 1 và trang 2
    const rows = await legacyApi(pagedServer({ me: dup }).route).api.listAppointments()
    expect(rows).toHaveLength(209)
    expect(new Set(rows.map((r) => r.id)).size).toBe(209)
  })

  it('vượt giới hạn an toàn: báo rõ, không lặp vô hạn', async () => {
    const huge = legacyApi(() => ok({ content: [apptRaw()], totalPages: 5000, last: false }))
    expect(await codeOf(huge.api.listAppointments())).toBe('CLIENT_DECODE/0')
    expect(huge.calls).toHaveLength(1) // phát hiện ngay từ trang đầu nhờ totalPages
    const noTotal = legacyApi(() => ok({ content: rowsOf(100), last: false })) // không bao giờ kết thúc
    expect(await codeOf(noTotal.api.listAppointments())).toBe('CLIENT_DECODE/0')
    expect(noTotal.calls).toHaveLength(100)
  })

  it('phản hồi một trang thiếu content: CLIENT_DECODE nêu số trang', async () => {
    const t = legacyApi((req) => (req.query?.page === 1 ? ok({ content: rowsOf(100), totalPages: 2 }) : ok({ totalPages: 2 })))
    const err = await t.api.listAppointments().catch((e: AppError) => e)
    expect((err as AppError).code).toBe('CLIENT_DECODE')
    expect(JSON.stringify((err as AppError).details)).toContain('trang 2')
  })

  it('đặt vẫn một lời gọi đúng route (phân trang không ảnh hưởng đặt, hủy, tiếp nhận)', async () => {
    const t = legacyApi(() => ok(apptRaw()))
    await t.api.book({ patientId: 1, healthPlanId: 5, date: '2026-11-11', time: '09:00' })
    expect(t.calls.map((c) => [c.method, c.path])).toEqual([['POST', '/appointments']])
  })
})

describe('phần chưa có API: không đoán, không rơi về mock', () => {
  it('HTTP_UNSUPPORTED hiện rỗng: payExtra/addExtra đã nối qua route cũ; markNoShow không có trong giao diện D8PkgApi', () => {
    expect([...HTTP_UNSUPPORTED]).toEqual([])
    const mock = createMockApi(new D8PkgEngine(), () => MOCK_ACTORS.AD)
    expect(Object.keys(mock)).not.toContain('markNoShow')
  })
  it('tập HTTP_SUPPORTED và HTTP_UNSUPPORTED không giao nhau và phủ đủ giao diện', () => {
    const mock = createMockApi(new D8PkgEngine(), () => MOCK_ACTORS.AD)
    const names = [...Object.keys(mock).filter((k) => k !== 'admin'), ...Object.keys(mock.admin).map((k) => `admin.${k}`)].sort()
    expect([...HTTP_SUPPORTED, ...HTTP_UNSUPPORTED].sort()).toEqual(names)
  })
})

// ======================================================================================================================
// Lượt 3: route B đã xác nhận (API-CHO-A.md / D8_PKG_API_CHOT_CHO_A.md). Fixture dựng theo DTO của backend cô lập.
// ======================================================================================================================
const flatAppt = (over: Record<string, unknown> = {}) => ({
  id: 12, patientId: 1, patientName: 'Nguyễn Văn An', healthPlanId: 5, packageName: 'Gói kiểm tra đường huyết (Glucose)',
  date: '2026-11-11', time: '09:00:00', status: 'DA_XAC_NHAN', symptoms: null, slotId: 77, packageVersionId: 51, lockedPrice: 80000,
  recordId: null, cancelReason: null, ...over,
})
const pkgRaw = (over: Record<string, unknown> = {}) => ({
  id: 5, code: 'GOI_XN_GLUCOSE', name: 'Glucose', price: 80000, description: 'd', type: 'DICH_VU', salesOpen: true, version: 3, versionId: 51,
  steps: [
    { id: 501, order: 1, type: 'TIEP_NHAN', name: 'Tiếp nhận', required: true, roomNumber: 'TN02', roomName: 'Quầy', offsetMinutes: 0, durationMinutes: 10, prerequisiteStepIds: [], roomResourceId: 6, staffResourceId: null },
    { id: 502, order: 2, type: 'XET_NGHIEM', name: 'Glucose', required: true, roomNumber: 'XN01', roomName: 'XN', offsetMinutes: 10, durationMinutes: 30, prerequisiteStepIds: [501], roomResourceId: 3, staffResourceId: 12 },
  ],
  ...over,
})

describe('liệt kê lịch gói qua GET /appointments/packages (mảng phẳng, không phân trang)', () => {
  it('bệnh nhân, lễ tân, admin: một lời gọi, có recordId và cancelReason, mọi trạng thái, sắp xếp giờ rồi id', async () => {
    for (const role of ['BENH_NHAN', 'LE_TAN', 'ADMIN'] as const) {
      const t = apiFor(() => ok([flatAppt({ id: 2, time: '10:00:00' }), flatAppt({ id: 1, time: '08:00:00', status: 'HUY', cancelReason: 'bận' }), flatAppt({ id: 3, status: 'HOAN_THANH', recordId: 30 })]), role)
      const rows = await t.api.listAppointments()
      expect(t.calls).toEqual([{ method: 'GET', path: '/appointments/packages', query: { status: undefined, date: undefined } }])
      expect(rows.map((r) => r.id)).toEqual([1, 3, 2])
      expect(rows[0]).toMatchObject({ status: 'HUY', cancelReason: 'bận', recordId: null })
      expect(rows[1]).toMatchObject({ status: 'HOAN_THANH', recordId: 30 })
    }
  })

  it('truyền status/date thành query; trùng id được gộp; bác sĩ và chưa đăng nhập: APPT_403 không gọi mạng', async () => {
    const t = apiFor(() => ok([flatAppt(), flatAppt()]), 'LE_TAN')
    expect(await t.api.listAppointments({ status: 'DA_XAC_NHAN', date: '2026-11-11' })).toHaveLength(1)
    expect(t.calls[0].query).toEqual({ status: 'DA_XAC_NHAN', date: '2026-11-11' })
    for (const role of ['BAC_SI', null] as const) {
      const none = apiFor(() => ok([]), role)
      expect(await codeOf(none.api.listAppointments())).toBe('APPT_403/403')
      expect(none.calls).toHaveLength(0)
    }
  })

  it('phản hồi sai: không phải mảng, thiếu trường, trạng thái lạ → CLIENT_DECODE; 403 của backend giữ mã', async () => {
    expect(await codeOf(apiFor(() => ok({ content: [] })).api.listAppointments())).toBe('CLIENT_DECODE/0')
    expect(await codeOf(apiFor(() => ok([flatAppt({ slotId: undefined })])).api.listAppointments())).toBe('CLIENT_DECODE/0')
    expect(await codeOf(apiFor(() => ok([flatAppt({ status: 'LA_LUNG' })])).api.listAppointments())).toBe('CLIENT_DECODE/0')
    expect(await codeOf(apiFor(() => fail('APPT_403', 403)).api.listAppointments())).toBe('APPT_403/403')
  })
})

describe('gói: GET /packages', () => {
  it('một lời gọi trả đủ gói; ánh xạ roomResourceId/staffResourceId sang tên của A; có version và versionId', async () => {
    const t = apiFor(() => ok([pkgRaw(), pkgRaw({ id: 6, code: 'X', versionId: 61, version: 1 })]))
    const pkgs = await t.api.getPackages()
    expect(t.calls).toEqual([{ method: 'GET', path: '/packages' }])
    expect(pkgs.map((p) => p.id)).toEqual([5, 6])
    expect(pkgs[0]).toMatchObject({ salesOpen: true, version: 3, versionId: 51 })
    expect(pkgs[0].steps[1]).toMatchObject({ resourceId: 3, staffGroupId: 12, prerequisiteStepIds: [501], roomNumber: 'XN01' })
    expect(pkgs[0].steps[0].staffGroupId).toBeNull()
  })

  it('thiếu version hoặc versionId của gói đã có phiên bản → CLIENT_DECODE', async () => {
    expect(await codeOf(apiFor(() => ok([pkgRaw({ version: undefined })])).api.getPackages())).toBe('CLIENT_DECODE/0')
  })
})

describe('phiếu và tiến trình', () => {
  const recordRaw = (over: Record<string, unknown> = {}) => ({ ...receptionRaw({ outcome: null }), ...over })

  it('bệnh nhân: lấy recordId từ danh sách lịch rồi GET /medical-record/{recordId}/steps (không dùng /reception)', async () => {
    const t = apiFor((req) => (req.path === '/appointments/packages' ? ok([flatAppt({ status: 'HOAN_THANH', recordId: 30 })]) : ok(recordRaw())), 'BENH_NHAN')
    const [appt] = await t.api.listAppointments()
    expect(appt.recordId).toBe(30)
    const progress = await t.api.getProgress(appt.recordId as number)
    expect(t.calls.map((c) => c.path)).toEqual(['/appointments/packages', '/medical-record/30/steps'])
    expect(progress).toMatchObject({ outcome: 'EXISTING', recordId: 30, recordCode: 'PKL30' })
    expect(progress.steps[0]).toMatchObject({ performedBy: '201', canStart: false })
  })

  it('GET /reception vẫn riêng cho lễ tân/admin: backend trả 403 cho bệnh nhân và adapter giữ nguyên mã', async () => {
    const t = apiFor(() => fail('APPT_403', 403), 'BENH_NHAN')
    expect(await codeOf(t.api.getReception(12))).toBe('APPT_403/403')
    expect(t.calls[0]).toEqual({ method: 'GET', path: '/appointments/12/reception' })
  })

  it('STEP_403_FORBIDDEN và STEP_404_NOT_FOUND của tiến trình được giữ', async () => {
    expect(await codeOf(apiFor(() => fail('STEP_403_FORBIDDEN', 403)).api.getProgress(30))).toBe('STEP_403_FORBIDDEN/403')
    expect(await codeOf(apiFor(() => fail('STEP_404_NOT_FOUND', 404)).api.getProgress(30))).toBe('STEP_404_NOT_FOUND/404')
  })

  it('tên người thực hiện: performedBy là tên, performedById là số', async () => {
    const steps = [{ ...receptionRaw().steps[0], performedBy: 'Lễ tân Minh Anh', performedById: 201 }]
    const progress = await apiFor(() => ok(recordRaw({ steps }))).api.getProgress(30)
    expect(progress.steps[0]).toMatchObject({ performedBy: 'Lễ tân Minh Anh', performedById: 201 })
  })

  it('dòng hóa đơn có serviceId', async () => {
    const lines = [{ kind: 'EXTRA', serviceId: 9, description: 'Điện tim', fee: 120000, paid: 0, status: 'CHUA_THANH_TOAN' }]
    const base = receptionRaw()
    const progress = await apiFor(() => ok(recordRaw({ invoice: { ...base.invoice, lines } }))).api.getProgress(30)
    expect(progress.invoice.lines[0]).toMatchObject({ kind: 'EXTRA', serviceId: 9 })
  })

  it('listRecords: GET /package-records?date=, bỏ phiếu chưa tiếp nhận; mặc định không gửi date (backend lấy hôm nay)', async () => {
    const t = apiFor(() => ok([recordRaw(), { state: 'NOT_RECEIVED', appointmentId: 99 }]), 'LE_TAN')
    expect(await t.api.listRecords()).toHaveLength(1)
    expect(t.calls[0]).toEqual({ method: 'GET', path: '/package-records', query: { date: undefined } })
    await t.api.listRecords({ date: '2026-11-11' })
    expect(t.calls[1].query).toEqual({ date: '2026-11-11' })
    expect(await codeOf(apiFor(() => fail('STEP_403_FORBIDDEN', 403), 'BENH_NHAN').api.listRecords())).toBe('STEP_403_FORBIDDEN/403')
  })
})

describe('lệnh bước và hoàn tất phiếu', () => {
  const stepRaw = (over: Record<string, unknown> = {}) => ({ ...receptionRaw().steps[1], state: 'DANG_THUC_HIEN', performedBy: 'BS Sơn', performedById: 301, version: 1, ...over })

  it('start/complete/skip: POST đúng route với {note, expectedVersion}; trả bước sau khi đổi', async () => {
    for (const action of ['start', 'complete', 'skip'] as const) {
      const t = apiFor(() => ok(stepRaw()), 'BAC_SI')
      const step = await t.api.stepCommand(30, 502, action, { expectedVersion: 0, note: action === 'skip' ? 'từ chối' : undefined })
      expect(t.calls).toEqual([{ method: 'POST', path: '/medical-record/30/steps/502/' + action, body: { note: action === 'skip' ? 'từ chối' : undefined, expectedVersion: 0 } }])
      expect(step).toMatchObject({ stepId: 502, state: 'DANG_THUC_HIEN', performedBy: 'BS Sơn', performedById: 301, version: 1 })
    }
  })

  it('mã lỗi bước giữ nguyên với HTTP status: ORDER/STATE/SKIP_REQUIRED/STALE 409, SKIP_REASON 400, FORBIDDEN 403, NOT_FOUND 404', async () => {
    for (const [code, status] of [['STEP_409_ORDER', 409], ['STEP_409_STATE', 409], ['STEP_409_SKIP_REQUIRED', 409], ['STEP_409_STALE', 409], ['STEP_400_SKIP_REASON', 400], ['STEP_403_FORBIDDEN', 403], ['STEP_404_NOT_FOUND', 404]] as const) {
      expect(await codeOf(apiFor(() => fail(code, status), 'BAC_SI').api.stepCommand(30, 502, 'start', { expectedVersion: 0 }))).toBe(code + '/' + status)
    }
  })

  it('hoàn tất phiếu: thiếu nội dung khám → báo ngay, KHÔNG gửi thân rỗng; có nội dung → POST complete rồi đọc lại tiến trình', async () => {
    const none = apiFor(() => ok(null), 'BAC_SI')
    expect(await codeOf(none.api.completeRecord(30))).toBe('CLIENT_COMPLETE_NEEDS_CONTENT/0')
    expect(none.calls).toHaveLength(0)
    const content = { symptoms: 'mệt', clinicalExamination: 'ổn', diagnosis: 'khỏe', treatmentPlan: 'theo dõi', note: null, expectedVersion: 'v1' }
    const t = apiFor((req) => (req.method === 'POST' ? ok({ status: 'HOAN_THANH' }) : ok({ ...receptionRaw({ outcome: null }), recordStatus: 'HOAN_THANH' })), 'BAC_SI')
    const res = await t.api.completeRecord(30, content)
    expect(t.calls.map((c) => [c.method, c.path])).toEqual([['POST', '/medical-record/30/complete'], ['GET', '/medical-record/30/steps']])
    expect(t.calls[0].body).toEqual(content)
    expect(res.recordStatus).toBe('HOAN_THANH')
  })

  it('hoàn tất khi còn bước bắt buộc: MR_409_STEPS_PENDING; thiếu trường: MR_400_REQ; không đọc lại tiến trình khi lỗi', async () => {
    const content = { symptoms: null, clinicalExamination: 'a', diagnosis: 'b', treatmentPlan: 'c', note: null, expectedVersion: null }
    const pending = apiFor(() => fail('MR_409_STEPS_PENDING', 409), 'BAC_SI')
    expect(await codeOf(pending.api.completeRecord(30, content))).toBe('MR_409_STEPS_PENDING/409')
    expect(pending.calls).toHaveLength(1)
    expect(await codeOf(apiFor(() => fail('MR_400_REQ', 400), 'BAC_SI').api.completeRecord(30, content))).toBe('MR_400_REQ/400')
  })
})

describe('quản trị', () => {
  const slotRaw = (over: Record<string, unknown> = {}) => ({ slotId: 77, packageId: 5, date: '2026-11-11', time: '09:00:00', capacity: 3, state: 'OPEN', version: 2, booked: 1, ...over })
  const resRaw = (over: Record<string, unknown> = {}) => ({ id: 3, type: 'PHONG', refId: 3, name: 'XN01', active: true, capacityByBucket: { '08:00': 2, '08:30': 3 }, version: 4, ...over })

  it('suất: GET cần packageId + date; map đủ trường; POST tạo mới, PUT sửa kèm expectedVersion', async () => {
    const list = apiFor(() => ok([slotRaw()]), 'ADMIN')
    expect(await list.api.admin.slots({ packageId: 5, date: '2026-11-11' })).toEqual([{ slotId: 77, packageId: 5, date: '2026-11-11', time: '09:00:00', capacity: 3, state: 'OPEN', booked: 1, version: 2 }])
    expect(list.calls[0]).toEqual({ method: 'GET', path: '/admin/package-slots', query: { packageId: 5, date: '2026-11-11' } })
    const create = apiFor(() => ok(slotRaw()), 'ADMIN')
    await create.api.admin.upsertSlot({ packageId: 5, date: '2026-11-11', time: '09:00:00', capacity: 3, state: 'OPEN' })
    expect(create.calls[0]).toEqual({ method: 'POST', path: '/admin/package-slots', body: { packageId: 5, date: '2026-11-11', time: '09:00', capacity: 3, state: 'OPEN' } })
    const update = apiFor(() => ok(slotRaw({ capacity: 5, version: 3 })), 'ADMIN')
    expect((await update.api.admin.upsertSlot({ slotId: 77, packageId: 5, date: '2026-11-11', time: '09:00', capacity: 5, state: 'OPEN', expectedVersion: 2 })).version).toBe(3)
    expect(update.calls[0]).toEqual({ method: 'PUT', path: '/admin/package-slots', body: { slotId: 77, capacity: 5, state: 'OPEN', expectedVersion: 2 } })
  })

  it('mã lỗi quản trị: ADM_400_REQUEST (thiếu bộ lọc), ADM_409_STALE, ADM_409_CAPACITY_BELOW_HELD, ADM_403_FORBIDDEN', async () => {
    for (const [code, status] of [['ADM_400_REQUEST', 400], ['ADM_409_STALE', 409], ['ADM_409_CAPACITY_BELOW_HELD', 409], ['ADM_403_FORBIDDEN', 403]] as const) {
      expect(await codeOf(apiFor(() => fail(code, status), 'ADMIN').api.admin.slots({ packageId: 5 }))).toBe(code + '/' + status)
    }
  })

  it('mở hàng loạt: POST bulk với giờ HH:mm; trả mảng suất', async () => {
    const t = apiFor(() => ok([slotRaw(), slotRaw({ slotId: 78 })]), 'ADMIN')
    const rows = await t.api.admin.bulkOpen({ packageId: 5, fromDate: '2026-11-11', toDate: '2026-11-12', times: ['08:00:00', '09:00'], capacity: 3 })
    expect(rows).toHaveLength(2)
    expect(t.calls[0]).toEqual({ method: 'POST', path: '/admin/package-slots/bulk', body: { packageId: 5, fromDate: '2026-11-11', toDate: '2026-11-12', times: ['08:00', '09:00'], capacity: 3 } })
  })

  it('nguồn lực: refId số → chuỗi, defaultCapacity suy từ khung lớn nhất, capacityByBucket giữ khóa HH:mm; tắt/bật gửi expectedVersion', async () => {
    const t = apiFor((req) => (req.method === 'GET' ? ok([resRaw()]) : ok(resRaw({ active: false, version: 5 }))), 'ADMIN')
    expect((await t.api.admin.resources())[0]).toEqual({ id: 3, type: 'PHONG', refId: '3', name: 'XN01', active: true, defaultCapacity: 3, capacityByBucket: { '08:00': 2, '08:30': 3 }, version: 4 })
    const off = await t.api.admin.upsertResource({ id: 3, active: false, expectedVersion: 4 })
    expect(off).toMatchObject({ active: false, version: 5 })
    expect(t.calls[1]).toEqual({ method: 'PUT', path: '/admin/resources', body: { id: 3, active: false, capacityByBucket: undefined, expectedVersion: 4 } })
  })

  it('nguồn lực: defaultCapacity được trải ra mọi khung 30 phút của giờ hoạt động; khóa YYYY-MM-DD HH:mm đổi thành HH:mm', async () => {
    const spread = apiFor(() => ok(resRaw()), 'ADMIN')
    await spread.api.admin.upsertResource({ id: 3, defaultCapacity: 2, expectedVersion: 4 })
    const buckets = (spread.calls[0].body as { capacityByBucket: Record<string, number> }).capacityByBucket
    expect(Object.keys(buckets)[0]).toBe('07:00')
    const keys = Object.keys(buckets)
    expect(keys[keys.length - 1]).toBe('16:30')
    expect(Object.keys(buckets)).toHaveLength(20)
    expect(Object.values(buckets).every((v) => v === 2)).toBe(true)
    const keyed = apiFor(() => ok(resRaw()), 'ADMIN')
    await keyed.api.admin.upsertResource({ id: 3, capacityByBucket: { '2026-11-11 08:00': 4 }, expectedVersion: 4 })
    expect((keyed.calls[0].body as { capacityByBucket: unknown }).capacityByBucket).toEqual({ '08:00': 4 })
  })

  it('ảnh hưởng nguồn lực: GET /admin/resources/{id}/impact; ADM_409_RESOURCE_HAS_BOOKINGS giữ mã', async () => {
    const t = apiFor(() => ok({ affectedAppointments: [{ id: 12, date: '2026-11-11', time: '09:00:00' }], openProgress: [{ recordId: 30, stepId: 502 }] }), 'ADMIN')
    expect(await t.api.admin.resourceImpact(3)).toEqual({ affectedAppointments: [{ id: 12, date: '2026-11-11', time: '09:00:00' }], openProgress: [{ recordId: 30, stepId: 502 }] })
    expect(t.calls[0]).toEqual({ method: 'GET', path: '/admin/resources/3/impact' })
    expect(await codeOf(apiFor(() => fail('ADM_409_RESOURCE_HAS_BOOKINGS', 409), 'ADMIN').api.admin.upsertResource({ id: 3, active: false, expectedVersion: 4 }))).toBe('ADM_409_RESOURCE_HAS_BOOKINGS/409')
  })

  it('phân bổ bác sĩ: PUT doctor-allocations; GỠ = cùng route với resourceId: null', async () => {
    const t = apiFor(() => ok({ doctorId: 11, bucketStart: '2026-11-11T08:00:00', resourceId: 11 }), 'ADMIN')
    expect(await t.api.admin.setAllocation({ doctorId: 11, bucketStart: '2026-11-11 08:00', resourceId: 11 })).toEqual({ doctorId: 11, bucketStart: '2026-11-11T08:00:00', resourceId: 11 })
    expect(t.calls[0]).toEqual({ method: 'PUT', path: '/admin/doctor-allocations', body: { doctorId: 11, bucketStart: '2026-11-11 08:00', resourceId: 11 } })
    await t.api.admin.removeAllocation(11, '2026-11-11 08:00')
    expect(t.calls[1]).toEqual({ method: 'PUT', path: '/admin/doctor-allocations', body: { doctorId: 11, bucketStart: '2026-11-11 08:00', resourceId: null } })
    expect(await codeOf(apiFor(() => fail('ADM_409_ALLOCATION_CONFLICT', 409), 'ADMIN').api.admin.setAllocation({ doctorId: 11, bucketStart: '2026-11-11 08:00', resourceId: 12 }))).toBe('ADM_409_ALLOCATION_CONFLICT/409')
    expect(await codeOf(apiFor(() => fail('ADM_409_CAPACITY_BELOW_HELD', 409), 'ADMIN').api.admin.removeAllocation(11, '2026-11-11 08:00'))).toBe('ADM_409_CAPACITY_BELOW_HELD/409')
  })

  it('tắt/bật bán: PUT sales với expectedVersion; trả PackageDto mới', async () => {
    const t = apiFor(() => ok(pkgRaw({ salesOpen: false, version: 4 })), 'ADMIN')
    expect(await t.api.admin.setSales(5, { salesOpen: false, expectedVersion: 3 })).toMatchObject({ id: 5, salesOpen: false, version: 4 })
    expect(t.calls[0]).toEqual({ method: 'PUT', path: '/admin/packages/5/sales', body: { salesOpen: false, expectedVersion: 3 } })
    expect(await codeOf(apiFor(() => fail('ADM_409_STALE', 409), 'ADMIN').api.admin.setSales(5, { salesOpen: false, expectedVersion: 1 }))).toBe('ADM_409_STALE/409')
  })

  it('tạo phiên bản: tiên quyết khai theo order; roomResourceId/staffResourceId/labServiceId; trả PackageDto', async () => {
    const t = apiFor(() => ok(pkgRaw({ versionId: 52, price: 99000 })), 'ADMIN')
    const steps = [
      { id: 10, order: 1, type: 'TIEP_NHAN' as const, name: 'Tiếp nhận', required: true, roomNumber: null, roomName: null, offsetMinutes: 0, durationMinutes: 10, prerequisiteStepIds: [], resourceId: 6, staffGroupId: null },
      { id: 11, order: 2, type: 'XET_NGHIEM' as const, name: 'Glucose', required: true, roomNumber: null, roomName: null, offsetMinutes: 10, durationMinutes: 30, prerequisiteStepIds: [10], resourceId: 3, staffGroupId: 12, labServiceId: 9 },
    ]
    const pkg = await t.api.admin.createVersion(5, { price: 99000, steps })
    expect(pkg).toMatchObject({ versionId: 52, price: 99000 })
    expect(t.calls[0]).toEqual({
      method: 'POST',
      path: '/admin/packages/5/versions',
      body: {
        price: 99000,
        steps: [
          { order: 1, type: 'TIEP_NHAN', name: 'Tiếp nhận', required: true, roomResourceId: 6, staffResourceId: null, labServiceId: null, offsetMinutes: 0, durationMinutes: 10, prerequisiteOrders: [] },
          { order: 2, type: 'XET_NGHIEM', name: 'Glucose', required: true, roomResourceId: 3, staffResourceId: 12, labServiceId: 9, offsetMinutes: 10, durationMinutes: 30, prerequisiteOrders: [1] },
        ],
      },
    })
  })

  it('tạo phiên bản: tiên quyết tham chiếu bước không có trong yêu cầu → ADM_400_STEP_GRAPH_INVALID, không gọi mạng', async () => {
    const t = apiFor(() => ok(pkgRaw()), 'ADMIN')
    const bad = [{ id: 11, order: 1, type: 'KHAM' as const, name: 'Khám', required: true, roomNumber: null, roomName: null, offsetMinutes: 0, durationMinutes: 10, prerequisiteStepIds: [999] }]
    expect(await codeOf(t.api.admin.createVersion(5, { price: 1, steps: bad }))).toBe('ADM_400_STEP_GRAPH_INVALID/400')
    expect(t.calls).toHaveLength(0)
    expect(await codeOf(apiFor(() => fail('ADM_400_OFFSET_INVALID', 400), 'ADMIN').api.admin.createVersion(5, { price: 1, steps: [{ ...bad[0], prerequisiteStepIds: [] }] }))).toBe('ADM_400_OFFSET_INVALID/400')
  })

  it('điều chỉnh nguồn lực: POST resource-adjustment; trả lịch phẳng; ADM_409_ADJUST_STATE, ADM_400_REQUEST, APPT_409_PACKAGE_RESOURCE_FULL', async () => {
    const t = apiFor(() => ok(flatAppt()), 'ADMIN')
    expect(await t.api.admin.adjustResource(12, { stepId: 502, newResourceId: 4, reason: 'bảo trì' })).toMatchObject({ id: 12, status: 'DA_XAC_NHAN' })
    expect(t.calls[0]).toEqual({ method: 'POST', path: '/admin/appointments/12/resource-adjustment', body: { stepId: 502, newResourceId: 4, reason: 'bảo trì' } })
    for (const [code, status] of [['ADM_409_ADJUST_STATE', 409], ['ADM_400_REQUEST', 400], ['APPT_409_PACKAGE_RESOURCE_FULL', 409]] as const) {
      expect(await codeOf(apiFor(() => fail(code, status), 'ADMIN').api.admin.adjustResource(12, { stepId: 502, newResourceId: 4, reason: 'x' }))).toBe(code + '/' + status)
    }
  })
})

describe('khoản phát sinh qua route cũ: ghép bằng lineId (định danh B xác nhận), không theo thứ tự', () => {
  type Spec = { lineId: number | null; serviceId: number; name: string; fee: number; paid: number }
  const lineOf = (x: Spec) => ({ kind: 'EXTRA', lineId: x.lineId, serviceId: x.serviceId, description: x.name, fee: x.fee, paid: x.paid, status: x.paid >= x.fee ? 'DA_THANH_TOAN' : 'CHUA_THANH_TOAN' })
  const extraOf = (x: Spec) => ({ kind: 'LAB', lineId: x.lineId, serviceId: x.serviceId, name: x.name, fee: x.fee, paid: x.paid })
  const CBC: Spec = { lineId: 501, serviceId: 34, name: 'Công thức máu CBC', fee: 80000, paid: 0 }
  const CRE: Spec = { lineId: 502, serviceId: 35, name: 'Creatinin', fee: 80000, paid: 0 } // cùng giá với CBC
  /** lines/extras là hai thứ tự độc lập: dùng để dựng ca thứ tự đảo. */
  const record = (lines: Spec[], extras: Spec[], over: { lineEdit?: (l: Record<string, unknown>[]) => void; extraEdit?: (x: Record<string, unknown>[]) => void } = {}) => {
    const base = receptionRaw({ outcome: null })
    const ls = [{ kind: 'PACKAGE', lineId: 500, serviceId: 5, description: 'Gói', fee: 80000, paid: 80000, status: 'DA_THANH_TOAN' }, ...lines.map(lineOf)] as Record<string, unknown>[]
    const xs = extras.map(extraOf) as Record<string, unknown>[]
    over.lineEdit?.(ls)
    over.extraEdit?.(xs)
    return { ...base, invoice: { ...base.invoice, lines: ls }, extras: xs }
  }
  const view = (r: unknown) => apiFor(() => ok(r)).api.getProgress(30)
  const pay = (r: unknown) => {
    const t = apiFor((req) => (req.method === 'POST' ? ok(null) : ok(r)), 'LE_TAN')
    return { t, run: (i: number) => t.api.payExtra(30, i) }
  }

  it('hai dịch vụ CÙNG GIÁ, thứ tự dòng hóa đơn ĐẢO so với extras: mỗi khoản vẫn ghép đúng serviceId theo lineId', async () => {
    const r = record([CRE, CBC], [CBC, CRE]) // dòng: Creatinin trước; extras: CBC trước
    const out = await view(r)
    expect(out.extras.map((x) => [x.name, x.lineId, x.serviceId, x.payBlockedReason])).toEqual([
      ['Công thức máu CBC', 501, 34, null],
      ['Creatinin', 502, 35, null],
    ])
    const a = pay(r)
    await a.run(0)
    expect(a.t.calls.find((c) => c.method === 'POST')?.body).toEqual({ medicalRecordId: 30, healthPlanIds: [34], totalAmount: 80000 }) // CBC, không phải Creatinin dù dòng đầu là Creatinin
    const b = pay(r)
    await b.run(1)
    expect(b.t.calls.find((c) => c.method === 'POST')?.body).toEqual({ medicalRecordId: 30, healthPlanIds: [35], totalAmount: 80000 })
  })

  it('đảo ngược chiều: dòng [CBC, Creatinin], extras [Creatinin, CBC] → vẫn ra serviceId [35, 34]', async () => {
    const out = await view(record([CBC, CRE], [CRE, CBC]))
    expect(out.extras.map((x) => x.serviceId)).toEqual([35, 34])
  })

  it('thiếu lineId ở khoản, lineId không có dòng, lineId trùng, serviceId không khớp: khóa thu và nêu lý do; payExtra không gửi tiền', async () => {
    const cases: [string, ReturnType<typeof record>, RegExp][] = [
      ['khoản không có lineId', record([CBC], [{ ...CBC, lineId: null }]), /không trả định danh dòng/],
      ['không có dòng cùng lineId', record([CRE], [CBC]), /Không có dòng hóa đơn/],
      ['hai khoản trùng lineId', record([CBC, CRE], [CBC, { ...CRE, lineId: 501 }]), /cùng lineId 501/],
      ['hai dòng trùng lineId', record([CBC, { ...CRE, lineId: 501 }], [CBC]), /trùng lineId 501/],
      ['serviceId của khoản khác dòng', record([CBC], [{ ...CBC, serviceId: 99 }]), /không khớp/],
      ['dòng thiếu serviceId', record([CBC], [CBC], { lineEdit: (l) => { l[1].serviceId = null } }), /không có mã dịch vụ/],
    ]
    for (const [label, r, reason] of cases) {
      const out = await view(r)
      expect(out.extras[0].payBlockedReason, label).toMatch(reason)
      expect(out.extras[0].serviceId, label).toBeNull()
      const p = pay(r)
      const err = await p.run(0).then(() => null, (e: AppError) => e)
      expect(err?.code, label).toBe('CLIENT_EXTRA_UNMAPPED')
      expect(err?.message, label).toMatch(reason) // lý do hiển thị cho người dùng
      expect(p.t.calls.every((c) => c.method === 'GET'), label).toBe(true)
    }
  })

  it('hai khoản chưa thu CÙNG MỘT dịch vụ: pay-cash theo dịch vụ không phân biệt được nên khóa cả hai; khoản đã thu thì không khóa khoản còn lại', async () => {
    const dupA = { ...CBC, lineId: 601 }
    const dupB = { ...CBC, lineId: 602 }
    const out = await view(record([dupA, dupB], [dupA, dupB]))
    expect(out.extras.every((x) => /cùng một dịch vụ/.test(x.payBlockedReason ?? ''))).toBe(true)
    const oneDone = await view(record([{ ...dupA, paid: 80000 }, dupB], [{ ...dupA, paid: 80000 }, dupB]))
    expect(oneDone.extras[1].payBlockedReason).toBeNull()
  })

  it('đọc phiếu: khoản và dòng mang lineId; mock cũ (không lineId, không payBlockedReason) vẫn được phép thu ở giao diện vì trường không đặt', async () => {
    const out = await view(record([CBC], [CBC]))
    expect(out.invoice.lines[1]).toMatchObject({ kind: 'EXTRA', lineId: 501, serviceId: 34 })
    expect(out.extras[0]).toMatchObject({ lineId: 501, serviceId: 34, payBlockedReason: null })
  })

  it('addExtra: POST /lab-orders {recordId, healthPlanId} rồi đọc lại phiếu; thiếu mã dịch vụ báo lỗi, không gọi mạng', async () => {
    const t = apiFor((req) => (req.method === 'POST' ? ok(null) : ok(record([CBC], [CBC]))), 'BAC_SI')
    const out = await t.api.addExtra(30, { name: 'CBC', fee: 80000, healthPlanId: 34 })
    expect(t.calls.map((c) => [c.method, c.path])).toEqual([['POST', '/lab-orders'], ['GET', '/medical-record/30/steps']])
    expect(t.calls[0].body).toEqual({ recordId: 30, healthPlanId: 34 })
    expect(out.extras).toHaveLength(1)
    const none = apiFor(() => ok(null), 'BAC_SI')
    expect(await codeOf(none.api.addExtra(30, { name: 'CBC', fee: 1 }))).toBe('CLIENT_EXTRA_NEEDS_SERVICE/0')
    expect(none.calls).toHaveLength(0)
    const denied = apiFor(() => fail('LAB_403', 403), 'BAC_SI')
    expect(await codeOf(denied.api.addExtra(30, { name: 'x', fee: 1, healthPlanId: 34 }))).toBe('LAB_403/403')
    expect(denied.calls).toHaveLength(1)
  })

  it('payExtra: thu một phần còn lại; đã thu đủ không gửi tiền; chỉ số sai báo rõ; thu lặp ở backend giữ 409', async () => {
    const part = pay(record([{ ...CBC, paid: 30000 }], [{ ...CBC, paid: 30000 }]))
    await part.run(0)
    expect(part.t.calls[1].body).toMatchObject({ totalAmount: 50000, healthPlanIds: [34] })
    expect(part.t.calls.map((c) => [c.method, c.path])).toEqual([['GET', '/medical-record/30/steps'], ['POST', '/invoices/pay-cash'], ['GET', '/medical-record/30/steps']])

    const full = pay(record([{ ...CBC, paid: 80000 }], [{ ...CBC, paid: 80000 }]))
    expect(await codeOf(full.run(0))).toBe('PAY_409_ALREADY_PAID/409')
    expect(full.t.calls.every((c) => c.method === 'GET')).toBe(true)

    expect(await codeOf(pay(record([CBC], [CBC])).run(3))).toBe('CLIENT_EXTRA_UNMAPPED/0')

    const dup = apiFor((req) => (req.method === 'POST' ? fail('PAY_409_ALREADY_PAID', 409) : ok(record([CBC], [CBC]))), 'LE_TAN')
    expect(await codeOf(dup.api.payExtra(30, 0))).toBe('PAY_409_ALREADY_PAID/409')
  })
})

describe('mã lỗi ADM_400_EXAM_STEP_REQUIRED (tạo phiên bản và bật bán thiếu bước Khám hợp lệ)', () => {
  it('có trong bảng mã: 400, thông báo tiếng Việt, gợi ý; tạo phiên bản và bật bán giữ nguyên mã + status của backend', async () => {
    const spec = errorSpec('ADM_400_EXAM_STEP_REQUIRED')
    expect(spec?.status).toBe(400)
    expect(spec?.message).toMatch(/bước Khám bắt buộc/)
    expect(spec?.hint).toBeTruthy()
    const t = apiFor(() => fail('ADM_400_EXAM_STEP_REQUIRED', 400), 'ADMIN')
    const steps = [{ id: 1, order: 1, type: 'KET_LUAN' as const, name: 'Kết luận', required: true, roomNumber: null, roomName: null, offsetMinutes: 0, durationMinutes: 10, prerequisiteStepIds: [] }]
    expect(await codeOf(t.api.admin.createVersion(5, { price: 1000, steps }))).toBe('ADM_400_EXAM_STEP_REQUIRED/400')
    expect(await codeOf(t.api.admin.setSales(5, { salesOpen: true, expectedVersion: 1 }))).toBe('ADM_400_EXAM_STEP_REQUIRED/400')
  })
})

describe('chọn chế độ và bộ lai (lượt 3)', () => {
  it('resolveMode: mặc định mock; giá trị sai, tên lạ, hoặc ép phương thức đã có API thật sang mock đều ném lỗi', () => {
    expect(resolveMode(undefined, undefined)).toEqual({ mode: 'mock', mockMethods: [] })
    expect(resolveMode('http', undefined)).toEqual({ mode: 'http', mockMethods: [] })
    expect(resolveMode('http', 'unsupported').mockMethods).toEqual([...HTTP_UNSUPPORTED])
    expect(() => resolveMode('http', 'payExtra, addExtra')).toThrow(/API thật/) // đã nối API: không được ép sang mock
    expect(() => resolveMode('htpp', undefined)).toThrow(/VITE_D8PKG_MODE/)
    expect(() => resolveMode('mock', 'payExtra')).toThrow(/chỉ dùng cùng/)
    expect(() => resolveMode('http', 'nopeMethod')).toThrow(/tên lạ/)
    expect(() => resolveMode('http', 'book')).toThrow(/API thật/)
    expect(() => resolveMode('http', 'stepCommand')).toThrow(/API thật/)
  })

  it('hybrid: phương thức khai mock đi mock; còn lại đi HTTP và lỗi HTTP KHÔNG rơi về mock', async () => {
    const mock = createMockApi(new D8PkgEngine(), () => MOCK_ACTORS.LT)
    const http = apiFor(() => fail('STEP_409_STALE', 409), 'LE_TAN')
    const hybrid = createHybridApi(http.api, mock, ['payExtra'])
    expect(await codeOf(hybrid.payExtra(1, 0))).toBe('STEP_404_NOT_FOUND/404') // mock phục vụ (engine mới, chưa có phiếu nào) và không đụng mạng
    expect(http.calls).toHaveLength(0)
    expect(await codeOf(hybrid.stepCommand(1, 1, 'start', { expectedVersion: 0 }))).toBe('STEP_409_STALE/409') // HTTP, không giả thành công
    expect(await codeOf(hybrid.addExtra(1, { name: 'x', fee: 1 }))).toBe('CLIENT_EXTRA_NEEDS_SERVICE/0') // addExtra đi HTTP, thiếu mã dịch vụ thì báo rõ
    expect(() => createHybridApi(http.api, mock, ['khongCo'])).toThrow(/lạ/)
  })
})
