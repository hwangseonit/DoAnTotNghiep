/**
 * Kiểm hành vi lõi tiếp nhận D8-R2-FE (+fix1) bằng node:test (Node >= 22.6 có type stripping), không React/DOM/mạng:
 *   node --test src/features/appointments/reception/reception-flow.test.ts
 * API được giả lập bằng promise điều khiển tay để tái hiện mất phản hồi, thứ tự trả về đảo, đổi lịch/đóng form.
 * Đây là test lõi logic (controller + registry), KHÔNG phải test component/hook/điều hướng thật.
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'

import {
  createReceptionController,
  DEFINITE_REJECTIONS,
  definiteRejection,
  initialPaymentRequirement,
  recordRouteFor,
  type ReceptionApiError,
  type ReceptionRequestBody,
  type ReceptionView,
} from './reception-flow.ts'
import { createReceptionRegistry, receptionRegistryFor, type ReceptionRegistry } from './registry.ts'

interface Deferred<T> {
  promise: Promise<T>
  resolve: (value: T) => void
  reject: (error: unknown) => void
}

function deferred<T>(): Deferred<T> {
  let resolve!: (value: T) => void
  let reject!: (error: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

const flush = () => new Promise<void>((resolve) => setImmediate(resolve))

class FakeApi {
  gets: { id: number; d: Deferred<ReceptionView> }[] = []
  posts: { id: number; body: ReceptionRequestBody; d: Deferred<ReceptionView> }[] = []
  get = (id: number) => {
    const d = deferred<ReceptionView>()
    this.gets.push({ id, d })
    return d.promise
  }
  post = (id: number, body: ReceptionRequestBody) => {
    const d = deferred<ReceptionView>()
    this.posts.push({ id, body, d })
    return d.promise
  }
  lastGet() {
    return this.gets[this.gets.length - 1]
  }
}

function view(over: Partial<ReceptionView> = {}): ReceptionView {
  return {
    state: 'NOT_RECEIVED',
    appointmentId: 11,
    appointmentStatus: 'DA_XAC_NHAN',
    appointmentDate: '2026-10-24',
    patientId: 5,
    patientName: 'Bệnh nhân Giả',
    doctorId: 7,
    doctorName: 'Bác sĩ Giả',
    serviceId: null,
    amount: 200000,
    paymentRequirement: 'REQUIRED',
    paymentLabel: 'Cần thu trước khi tiếp nhận',
    medicalRecordId: null,
    ...over,
  }
}

const freeView = (over: Partial<ReceptionView> = {}) =>
  view({ amount: 0, paymentRequirement: 'NONE', paymentLabel: 'Không cần thu', ...over })

function received(over: Partial<ReceptionView> = {}): ReceptionView {
  return view({
    state: 'RECEIVED',
    appointmentStatus: 'HOAN_THANH',
    medicalRecordId: 900,
    medicalRecordCode: 'PKL900',
    invoiceId: 800,
    invoiceCode: 'HDL800',
    paymentLabel: 'Đã thu',
    ...over,
  })
}

const httpError = (status: number, code?: string): ReceptionApiError => ({ kind: 'http', status, code, message: 'server' })

function setup(registry: ReceptionRegistry = createReceptionRegistry()) {
  const api = new FakeApi()
  const ctl = createReceptionController(api, registry)
  const disconnect = ctl.connect()
  return { api, ctl, registry, disconnect, snap: () => ctl.getSnapshot() }
}

async function openReady(amount = 200000) {
  const t = setup()
  t.ctl.open(11)
  assert.equal(t.snap().phase, 'loading')
  t.api.gets[0].d.resolve(amount === 0 ? freeView() : view({ amount }))
  await flush()
  return t
}

/** Mở lịch 11 S>0, tick thu, gửi POST; trả về bộ test với POST đang chờ. */
async function submitPending() {
  const t = await openReady()
  t.ctl.setPaymentConfirmed(true)
  t.ctl.submit()
  assert.equal(t.api.posts.length, 1)
  assert.equal(t.registry.get(11), 'pending')
  return t
}

test('mở lịch: dữ liệu bệnh nhân/bác sĩ/ngày/phí lấy từ GET server', async () => {
  const { snap, api } = await openReady()
  assert.equal(api.gets.length, 1)
  assert.equal(api.gets[0].id, 11)
  const s = snap()
  assert.equal(s.phase, 'ready')
  assert.equal(s.view?.patientName, 'Bệnh nhân Giả')
  assert.equal(s.view?.doctorName, 'Bác sĩ Giả')
  assert.equal(s.view?.appointmentDate, '2026-10-24')
  assert.equal(s.view?.amount, 200000)
})

test('S>0: xác nhận thu mặc định chưa tick, chưa tick thì không gửi được', async () => {
  const { snap, ctl, api } = await openReady()
  assert.equal(snap().paymentConfirmed, false)
  assert.equal(snap().canSubmit, false)
  ctl.submit()
  assert.equal(api.posts.length, 0)
  ctl.setPaymentConfirmed(true)
  assert.equal(snap().canSubmit, true)
  ctl.setSymptoms('  sốt nhẹ  ')
  ctl.submit()
  assert.equal(api.posts.length, 1)
  // chỉ gửi triệu chứng + xác nhận thu; không gửi giá/bệnh nhân/bác sĩ/người thu
  assert.deepEqual(api.posts[0].body, { symptoms: 'sốt nhẹ', paymentCollected: true })
})

test('S=0: không cần xác nhận thu và không gửi paymentCollected', async () => {
  const { snap, ctl, api } = await openReady(0)
  assert.equal(snap().view?.paymentRequirement, 'NONE')
  assert.equal(snap().canSubmit, true)
  ctl.submit()
  assert.deepEqual(api.posts[0].body, {})
})

// ---- fix1 / finding 2: giá và requirement phải hợp lệ ----

test('initialPaymentRequirement: chỉ chấp nhận S=0↔NONE và S>0↔REQUIRED với S hữu hạn, không âm', () => {
  assert.equal(initialPaymentRequirement(freeView()), 'NONE')
  assert.equal(initialPaymentRequirement(view()), 'REQUIRED')
  const invalid: Partial<ReceptionView>[] = [
    { amount: null, paymentRequirement: null },
    { amount: undefined, paymentRequirement: 'NONE' },
    { amount: -1, paymentRequirement: 'REQUIRED' },
    { amount: -1, paymentRequirement: null },
    { amount: Number.NaN, paymentRequirement: 'REQUIRED' },
    { amount: Number.POSITIVE_INFINITY, paymentRequirement: 'REQUIRED' },
    { amount: '200000' as unknown as number, paymentRequirement: 'REQUIRED' },
    { amount: 0, paymentRequirement: 'REQUIRED' },
    { amount: 0, paymentRequirement: null },
    { amount: 200000, paymentRequirement: 'NONE' },
    { amount: 200000, paymentRequirement: null },
  ]
  for (const over of invalid) {
    assert.equal(initialPaymentRequirement(view(over)), null, JSON.stringify(over))
  }
})

for (const [label, over] of [
  ['giá null, requirement null', { amount: null, paymentRequirement: null, paymentLabel: null }],
  ['giá âm', { amount: -5000, paymentRequirement: null, paymentLabel: null }],
  ['giá 0 nhưng REQUIRED', { amount: 0, paymentRequirement: 'REQUIRED' }],
  ['giá > 0 nhưng NONE', { amount: 150000, paymentRequirement: 'NONE' }],
] as const) {
  test(`dữ liệu phí không hợp lệ (${label}): khóa POST, báo cần kiểm tra, không coi là miễn phí`, async () => {
    const t = setup()
    t.ctl.open(11)
    t.api.gets[0].d.resolve(view(over as Partial<ReceptionView>))
    await flush()
    assert.equal(t.snap().phase, 'blocked')
    assert.equal(t.snap().blockReason, 'INVALID_PAYMENT_DATA')
    assert.match(t.snap().message ?? '', /không hợp lệ/)
    assert.doesNotMatch(t.snap().message ?? '', /Không cần thu/)
    assert.equal(t.snap().canSubmit, false)
    t.ctl.setPaymentConfirmed(true)
    t.ctl.submit()
    assert.equal(t.api.posts.length, 0)
  })
}

test('chặn gửi lặp trong lúc đang xử lý', async () => {
  const { snap, ctl, api } = await submitPending()
  ctl.submit()
  ctl.submit()
  assert.equal(api.posts.length, 1)
  assert.equal(snap().phase, 'submitting')
  assert.equal(snap().canSubmit, false)
  ctl.setPaymentConfirmed(false) // không đổi được khi đang gửi
  assert.equal(snap().paymentConfirmed, true)
})

test('CREATED: mở đúng phiếu vừa tạo, xóa mục registry', async () => {
  const { snap, ctl, api, registry } = await submitPending()
  api.posts[0].d.resolve(received({ outcome: 'CREATED', medicalRecordId: 901 }))
  await flush()
  assert.equal(snap().phase, 'done')
  assert.equal(snap().openRecordId, 901)
  assert.equal(snap().message, 'Tiếp nhận thành công.')
  assert.equal(registry.get(11), undefined)
  assert.deepEqual(recordRouteFor(snap().openRecordId), { to: '/medical-records/$id', params: { id: '901' } })
  ctl.consumeOpenRecord()
  assert.equal(snap().openRecordId, null)
  assert.equal(recordRouteFor(snap().openRecordId), null)
})

test('EXISTING: mở phiếu đã lưu, không báo thu lần hai', async () => {
  const { snap, api } = await submitPending()
  api.posts[0].d.resolve(received({ outcome: 'EXISTING', medicalRecordId: 902 }))
  await flush()
  assert.equal(snap().phase, 'done')
  assert.equal(snap().openRecordId, 902)
  assert.match(snap().message ?? '', /không thu thêm/)
  assert.doesNotMatch(snap().message ?? '', /thành công/)
})

test('mở lịch đã tiếp nhận (xem lại): không tự điều hướng, không cho gửi', async () => {
  const t = setup()
  t.ctl.open(11)
  t.api.gets[0].d.resolve(received())
  await flush()
  assert.equal(t.snap().phase, 'done')
  assert.equal(t.snap().openRecordId, null)
  assert.equal(t.snap().canSubmit, false)
})

for (const [label, error] of [
  ['mất mạng/timeout (không có phản hồi)', { kind: 'no-response' }],
  ['lỗi 5xx', httpError(500)],
  ['APPT_409_LOCK', httpError(409, 'APPT_409_LOCK')],
  ['RCP_409_CONFLICT', httpError(409, 'RCP_409_CONFLICT')],
] as const) {
  test(`kết quả chưa rõ (${label}): GET khôi phục, không POST lại; RECEIVED → mở phiếu`, async () => {
    const { snap, api, registry } = await submitPending()
    api.posts[0].d.reject(error)
    await flush()
    assert.equal(snap().phase, 'checking')
    assert.equal(registry.get(11), 'uncertain')
    assert.equal(api.gets.length, 2, 'đã gọi GET khôi phục')
    assert.equal(api.posts.length, 1, 'không tự POST lại')
    api.gets[1].d.resolve(received({ medicalRecordId: 903 }))
    await flush()
    assert.equal(snap().phase, 'done')
    assert.equal(snap().openRecordId, 903)
    assert.equal(api.posts.length, 1)
    assert.equal(registry.get(11), undefined)
  })
}

test('chưa rõ rồi GET thấy NOT_RECEIVED: giữ khóa, chỉ cho kiểm tra lại, không gửi lại', async () => {
  const t = await submitPending()
  t.api.posts[0].d.reject({ kind: 'no-response' })
  await flush()
  t.api.gets[1].d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'uncertain')
  assert.equal(t.snap().canSubmit, false)
  t.ctl.setPaymentConfirmed(true)
  t.ctl.submit()
  assert.equal(t.api.posts.length, 1, 'không mở khóa để gửi lại')

  // "Kiểm tra lại": chỉ GET; lần này request đầu đã xong → RECEIVED
  t.ctl.recheck()
  assert.equal(t.snap().phase, 'checking')
  assert.equal(t.api.gets.length, 3)
  t.api.gets[2].d.resolve(received({ medicalRecordId: 904 }))
  await flush()
  assert.equal(t.snap().phase, 'done')
  assert.equal(t.snap().openRecordId, 904)
  assert.equal(t.api.posts.length, 1)
  assert.equal(t.registry.get(11), undefined)
})

test('chưa rõ và GET khôi phục cũng lỗi: vẫn khóa ở uncertain', async () => {
  const { snap, api } = await submitPending()
  api.posts[0].d.reject({ kind: 'no-response' })
  await flush()
  api.gets[1].d.reject({ kind: 'no-response' })
  await flush()
  assert.equal(snap().phase, 'uncertain')
  assert.equal(snap().canSubmit, false)
})

// ---- fix1 / finding 1a: POST lỗi → GET NOT_RECEIVED → đóng/mở lại ----

test('[1a] POST lỗi mạng → GET NOT_RECEIVED → đóng/mở lại: vẫn khóa, chỉ kiểm tra lại, không đòi thu lại', async () => {
  const t = await submitPending()
  t.api.posts[0].d.reject({ kind: 'no-response' })
  await flush()
  t.api.gets[1].d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'uncertain')

  t.ctl.close()
  assert.equal(t.registry.get(11), 'uncertain', 'đóng dialog không xóa trạng thái chưa rõ')
  t.ctl.open(11)
  assert.equal(t.snap().phase, 'checking')
  assert.equal(t.snap().paymentConfirmed, false)
  t.api.lastGet().d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'uncertain', 'không đưa về ready')
  assert.equal(t.snap().canSubmit, false)
  t.ctl.setPaymentConfirmed(true) // không cho tick lại
  assert.equal(t.snap().paymentConfirmed, false)
  t.ctl.submit()
  assert.equal(t.api.posts.length, 1, 'không POST lại')

  // Kiểm tra lại sau khi máy chủ đã ghi → mở đúng phiếu
  t.ctl.recheck()
  t.api.lastGet().d.resolve(received({ medicalRecordId: 910 }))
  await flush()
  assert.equal(t.snap().phase, 'done')
  assert.equal(t.snap().openRecordId, 910)
  assert.equal(t.registry.get(11), undefined)
})

test('[1a] unmount (ngắt controller) rồi controller mới cùng registry: vẫn khóa', async () => {
  const registry = createReceptionRegistry()
  const t = setup(registry)
  t.ctl.open(11)
  t.api.gets[0].d.resolve(view())
  await flush()
  t.ctl.setPaymentConfirmed(true)
  t.ctl.submit()
  t.api.posts[0].d.reject({ kind: 'no-response' })
  await flush()
  t.disconnect()
  t.ctl.close()

  const t2 = setup(registry) // dialog/trang được mount lại trong cùng trang
  t2.ctl.open(11)
  t2.api.gets[0].d.resolve(view())
  await flush()
  assert.equal(t2.snap().phase, 'uncertain')
  assert.equal(t2.snap().canSubmit, false)
  t2.ctl.submit()
  assert.equal(t2.api.posts.length, 0)
})

// ---- fix1 / finding 1b: đóng khi POST pending → mở lại trước/sau response ----

test('[1b] đóng khi POST pending → mở lại TRƯỚC response: khóa pending; POST thành công sau đó → GET → mở đúng phiếu', async () => {
  const t = await submitPending()
  t.ctl.close()
  assert.equal(t.registry.get(11), 'pending', 'đóng không xóa trạng thái đang gửi')
  t.ctl.open(11)
  assert.equal(t.snap().phase, 'checking')
  t.api.lastGet().d.resolve(view()) // máy chủ chưa commit
  await flush()
  assert.equal(t.snap().phase, 'pending')
  assert.equal(t.snap().canSubmit, false)
  t.ctl.setPaymentConfirmed(true)
  t.ctl.submit()
  assert.equal(t.api.posts.length, 1, 'không POST lần hai khi request đầu còn chạy')

  const getsBefore = t.api.gets.length
  t.api.posts[0].d.resolve(received({ outcome: 'CREATED', medicalRecordId: 920 })) // response của phiên cũ
  await flush()
  assert.equal(t.registry.get(11), undefined, 'phiên cũ vẫn ghi kết quả nghiệp vụ')
  assert.equal(t.snap().openRecordId, null, 'response phiên cũ không tự điều hướng')
  assert.equal(t.api.gets.length, getsBefore + 1, 'phiên hiện tại kiểm tra lại bằng GET')
  t.api.lastGet().d.resolve(received({ medicalRecordId: 920 }))
  await flush()
  assert.equal(t.snap().phase, 'done')
  assert.equal(t.snap().openRecordId, 920)
  assert.equal(t.api.posts.length, 1)
})

test('[1b] đóng khi POST pending → mở lại trước response; POST mất phản hồi → GET NOT_RECEIVED → khóa uncertain', async () => {
  const t = await submitPending()
  t.ctl.close()
  t.ctl.open(11)
  t.api.lastGet().d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'pending')
  t.api.posts[0].d.reject({ kind: 'no-response' })
  await flush()
  assert.equal(t.registry.get(11), 'uncertain')
  assert.equal(t.snap().phase, 'checking')
  t.api.lastGet().d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'uncertain')
  assert.equal(t.snap().canSubmit, false)
  assert.equal(t.api.posts.length, 1)
})

test('[1b] đóng khi POST pending → mở lại SAU response lỗi mạng: khóa uncertain, chỉ GET', async () => {
  const t = await submitPending()
  t.ctl.close()
  t.api.posts[0].d.reject({ kind: 'no-response' }) // catch của phiên đã đóng
  await flush()
  assert.equal(t.registry.get(11), 'uncertain', 'catch phiên cũ vẫn ghi trạng thái chưa rõ')
  assert.equal(t.snap().phase, 'idle', 'không cập nhật UI phiên cũ')
  assert.equal(t.api.gets.length, 1, 'phiên đã đóng không tự GET')
  t.ctl.open(11)
  assert.equal(t.snap().phase, 'checking')
  t.api.lastGet().d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'uncertain')
  assert.equal(t.snap().canSubmit, false)
  t.ctl.submit()
  assert.equal(t.api.posts.length, 1)
})

test('[1b] đóng khi POST pending → mở lại SAU response thành công: thấy đã tiếp nhận, không POST/thu lại', async () => {
  const t = await submitPending()
  t.ctl.close()
  t.api.posts[0].d.resolve(received({ medicalRecordId: 930 }))
  await flush()
  assert.equal(t.registry.get(11), undefined)
  assert.equal(t.snap().openRecordId, null, 'không điều hướng khi dialog đã đóng')
  t.ctl.open(11)
  t.api.lastGet().d.resolve(received({ medicalRecordId: 930 }))
  await flush()
  assert.equal(t.snap().phase, 'done')
  assert.equal(t.snap().view?.medicalRecordId, 930)
  assert.equal(t.snap().canSubmit, false)
  assert.equal(t.api.posts.length, 1)
})

test('[1b] đóng khi POST pending → mở lại SAU response từ chối chắc chắn: không có gì được ghi → form mới, chưa tick', async () => {
  const t = await submitPending()
  t.ctl.close()
  t.api.posts[0].d.reject(httpError(409, 'RCP_409_DATE'))
  await flush()
  assert.equal(t.registry.get(11), undefined)
  t.ctl.open(11)
  t.api.lastGet().d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'ready')
  assert.equal(t.snap().paymentConfirmed, false)
  assert.equal(t.snap().canSubmit, false)
})

test('[1b] POST lịch A pending, chuyển sang lịch B: B không bị khóa, response A không lan sang B', async () => {
  const t = await submitPending() // lịch 11 (A)
  t.ctl.open(12) // B
  t.api.lastGet().d.resolve(view({ appointmentId: 12 }))
  await flush()
  assert.equal(t.snap().phase, 'ready')
  assert.equal(t.registry.get(12), undefined)
  const getsBefore = t.api.gets.length
  t.api.posts[0].d.resolve(received({ medicalRecordId: 940 })) // kết quả của A
  await flush()
  assert.equal(t.registry.get(11), undefined)
  assert.equal(t.snap().appointmentId, 12)
  assert.equal(t.snap().phase, 'ready')
  assert.equal(t.snap().openRecordId, null, 'không điều hướng khỏi lịch B đang xem')
  assert.equal(t.api.gets.length, getsBefore, 'không GET thừa cho B')
})

test('registry tách theo tài khoản: trạng thái của người dùng này không lan sang người dùng khác', () => {
  const a = receptionRegistryFor(101)
  const b = receptionRegistryFor(202)
  assert.notEqual(a, b)
  assert.equal(receptionRegistryFor(101), a)
  a.set(11, 'uncertain')
  assert.equal(b.get(11), undefined)
  a.clear(11)
})

// ---- giữ các ca R2-FE ----

for (const state of ['UNRECONCILED', 'INCONSISTENT'] as const) {
  test(`GET trả ${state}: dừng, cần đối soát, không cho gửi`, async () => {
    const t = setup()
    t.ctl.open(11)
    t.api.gets[0].d.resolve(view({ state, paymentLabel: null }))
    await flush()
    assert.equal(t.snap().phase, 'blocked')
    assert.equal(t.snap().blockReason, 'RECONCILE')
    assert.match(t.snap().message ?? '', /đối soát/)
    assert.equal(t.snap().canSubmit, false)
  })
}

for (const code of ['RCP_409_UNRECONCILED', 'RCP_409_INCONSISTENT'] as const) {
  test(`POST trả ${code}: dừng, cần đối soát, không GET/POST tự động`, async () => {
    const { snap, api } = await submitPending()
    api.posts[0].d.reject(httpError(409, code))
    await flush()
    assert.equal(snap().phase, 'blocked')
    assert.equal(snap().blockReason, 'RECONCILE')
    assert.equal(api.gets.length, 1)
    assert.equal(api.posts.length, 1)
  })
}

test('lịch dịch vụ: báo chưa hỗ trợ, không cho gửi', async () => {
  const t = setup()
  t.ctl.open(11)
  t.api.gets[0].d.resolve(view({ doctorId: null, doctorName: null, serviceId: 3 }))
  await flush()
  assert.equal(t.snap().phase, 'blocked')
  assert.equal(t.snap().blockReason, 'SERVICE_UNSUPPORTED')
  assert.equal(t.snap().canSubmit, false)
})

// Review 13/11/2026 #1: lịch gói khám / khám theo dịch vụ chuyên khoa (backend báo serviceReceptionSupported) phải mở hộp thoại, xác nhận thu rồi gửi POST
for (const [label, serviceId] of [['gói khám', 6], ['khám theo dịch vụ chuyên khoa', 8]] as const) {
  test(`lịch ${label} (serviceReceptionSupported=true): sẵn sàng, xác nhận thu rồi gửi POST`, async () => {
    const t = setup()
    t.ctl.open(11)
    t.api.gets[0].d.resolve(view({ doctorId: null, doctorName: null, serviceId, serviceReceptionSupported: true }))
    await flush()
    assert.equal(t.snap().phase, 'ready')
    assert.equal(t.snap().blockReason, null)
    assert.equal(t.snap().canSubmit, false) // S>0: chưa xác nhận thu
    t.ctl.setPaymentConfirmed(true)
    assert.equal(t.snap().canSubmit, true)
    t.ctl.submit()
    assert.equal(t.api.posts.length, 1)
    assert.deepEqual(t.api.posts[0].body, { paymentCollected: true })
  })
}

test('lịch dịch vụ không được backend báo tiếp nhận được (thiếu, null hoặc false): vẫn chặn', async () => {
  for (const flag of [undefined, null, false]) {
    const t = setup()
    t.ctl.open(11)
    t.api.gets[0].d.resolve(view({ doctorId: null, doctorName: null, serviceId: 3, serviceReceptionSupported: flag }))
    await flush()
    assert.equal(t.snap().phase, 'blocked', String(flag))
    assert.equal(t.snap().blockReason, 'SERVICE_UNSUPPORTED')
    assert.equal(t.snap().canSubmit, false)
  }
})

test('NOT_APPLICABLE (không phải lịch đã xác nhận): dừng, không cho gửi', async () => {
  const t = setup()
  t.ctl.open(11)
  t.api.gets[0].d.resolve(view({ state: 'NOT_APPLICABLE', appointmentStatus: 'KHONG_DEN', paymentLabel: null }))
  await flush()
  assert.equal(t.snap().phase, 'blocked')
  assert.equal(t.snap().canSubmit, false)
})

test('RCP_400_PAYMENT: lỗi sửa được tại chỗ, giữ form', async () => {
  const { snap, api, registry } = await submitPending()
  api.posts[0].d.reject(httpError(400, 'RCP_400_PAYMENT'))
  await flush()
  assert.equal(snap().phase, 'ready')
  assert.equal(snap().errorCode, 'RCP_400_PAYMENT')
  assert.equal(api.gets.length, 1)
  assert.equal(registry.get(11), undefined)
})

test('lỗi nghiệp vụ dứt khoát (RCP_409_DATE): dừng, không GET khôi phục, không đánh dấu chưa rõ', async () => {
  const t = await submitPending()
  t.api.posts[0].d.reject(httpError(409, 'RCP_409_DATE'))
  await flush()
  assert.equal(t.snap().phase, 'blocked')
  assert.equal(t.snap().blockReason, 'REJECTED')
  assert.equal(t.api.gets.length, 1)
  assert.equal(t.registry.get(11), undefined)
})

// Review 13/11/2026 (P2): từ chối trước lần ghi đầu tiên của nhánh gói khám là từ chối XÁC ĐỊNH: hiện nguyên nhân, không giữ "chưa rõ",
// và sau khi quản trị viên xử lý thì mở lại hộp thoại tiếp nhận được ngay.
for (const code of ['RCP_409_RESOURCE_UNAVAILABLE', 'RCP_409_PACKAGE_VERSION_MISSING']) {
  test(`${code}: dừng với nguyên nhân rõ, không đánh dấu chưa rõ, mở lại sau khi xử lý thì tiếp nhận được`, async () => {
    const t = await submitPending()
    t.api.posts[0].d.reject(httpError(409, code))
    await flush()
    assert.equal(t.snap().phase, 'blocked')
    assert.equal(t.snap().blockReason, 'REJECTED')
    assert.equal(t.snap().errorCode, code)
    assert.match(t.snap().message ?? '', /quản trị viên/)
    assert.equal(t.registry.get(11), undefined)
    assert.equal(t.api.gets.length, 1) // không GET khôi phục
    // quản trị viên đã thay nguồn lực / sửa cấu hình: mở lại → GET NOT_RECEIVED → sẵn sàng, gửi được
    t.ctl.open(11)
    t.api.gets[1].d.resolve(view())
    await flush()
    assert.equal(t.snap().phase, 'ready')
    t.ctl.setPaymentConfirmed(true)
    t.ctl.submit()
    assert.equal(t.api.posts.length, 2)
  })
}

// ---- fix2 / lỗi 1: chỉ allowlist mã + status mới xóa registry ----

test('definiteRejection: chỉ nhận đúng cặp mã R1 + status; còn lại là chưa rõ', () => {
  for (const [code, status] of Object.entries(DEFINITE_REJECTIONS)) {
    assert.ok(definiteRejection(httpError(status, code)), `${code}/${status} phải là từ chối chắc chắn`)
  }
  const uncertain: ReceptionApiError[] = [
    { kind: 'no-response' },
    httpError(408),
    httpError(429),
    httpError(401),
    httpError(403),
    httpError(404),
    httpError(400),
    httpError(409),
    httpError(502),
    httpError(500, 'EXAM_FEE_500'),
    httpError(409, 'APPT_409_LOCK'),
    httpError(409, 'RCP_409_CONFLICT'),
    httpError(409, 'MA_LA_CHUA_BIET'),
    httpError(400, 'RCP_409_DATE'), // mã đúng nhưng sai status
    httpError(409, 'AUTH_401_REQUIRED'),
    httpError(401, 'AUTH_401'), // mã auth khác, không thuộc đường tiếp nhận
    httpError(404, 'toString'),
    { kind: 'http', status: 409, code: 42 as unknown as string },
  ]
  for (const error of uncertain) {
    assert.equal(definiteRejection(error), null, JSON.stringify(error))
  }
  assert.equal(definiteRejection(null), null)
})

for (const [label, error] of [
  ['408 không mã', httpError(408)],
  ['429 không mã', httpError(429)],
  ['401 không mã (không rõ nguồn)', httpError(401)],
  ['403 không mã (không rõ nguồn)', httpError(403)],
  ['400 mã lạ', httpError(400, 'XYZ_400')],
  ['409 mã đúng nhưng status 400', httpError(400, 'RCP_409_STATUS')],
] as const) {
  test(`[fix2] POST lỗi HTTP không nhận diện (${label}): giữ chưa rõ, GET khôi phục, đóng/mở lại vẫn khóa`, async () => {
    const t = await submitPending()
    t.api.posts[0].d.reject(error)
    await flush()
    assert.equal(t.registry.get(11), 'uncertain', 'không xóa registry')
    assert.equal(t.snap().phase, 'checking')
    assert.equal(t.api.gets.length, 2, 'GET khôi phục')
    t.api.gets[1].d.resolve(view())
    await flush()
    assert.equal(t.snap().phase, 'uncertain')
    t.ctl.close()
    t.ctl.open(11)
    t.api.lastGet().d.resolve(view())
    await flush()
    assert.equal(t.snap().phase, 'uncertain')
    assert.equal(t.snap().canSubmit, false)
    t.ctl.submit()
    assert.equal(t.api.posts.length, 1, 'không POST lại')
  })
}

test('[fix2] đóng khi POST pending rồi nhận 429 không mã: phiên cũ vẫn ghi chưa rõ, mở lại vẫn khóa', async () => {
  const t = await submitPending()
  t.ctl.close()
  t.api.posts[0].d.reject(httpError(429))
  await flush()
  assert.equal(t.registry.get(11), 'uncertain')
  t.ctl.open(11)
  t.api.lastGet().d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'uncertain')
  assert.equal(t.snap().canSubmit, false)
})

test('[fix2] AUTH_401_REQUIRED/401 và APPT_403/403 từ backend: từ chối chắc chắn, xóa registry, dừng', async () => {
  for (const error of [httpError(401, 'AUTH_401_REQUIRED'), httpError(403, 'APPT_403')]) {
    const t = await submitPending()
    t.api.posts[0].d.reject(error)
    await flush()
    assert.equal(t.registry.get(11), undefined)
    assert.equal(t.snap().phase, 'blocked')
    assert.equal(t.api.gets.length, 1, 'không GET khôi phục')
  }
})

test('APPT_409_RETRY: tải lại và bỏ xác nhận thu cũ', async () => {
  const { snap, api } = await submitPending()
  api.posts[0].d.reject(httpError(409, 'APPT_409_RETRY'))
  await flush()
  assert.equal(snap().phase, 'loading')
  assert.equal(snap().paymentConfirmed, false)
  api.gets[1].d.resolve(view())
  await flush()
  assert.equal(snap().phase, 'ready')
  assert.equal(snap().canSubmit, false)
})

test('đổi lịch: xóa xác nhận thu/kết quả lịch trước và bỏ response cũ trả về sau', async () => {
  const { snap, ctl, api } = await openReady()
  ctl.setPaymentConfirmed(true)
  ctl.setSymptoms('ho')
  ctl.submit()
  ctl.open(12) // đổi sang lịch khác khi POST lịch 11 chưa xong
  assert.equal(snap().appointmentId, 12)
  assert.equal(snap().paymentConfirmed, false)
  assert.equal(snap().symptoms, '')
  assert.equal(snap().view, null)
  api.posts[0].d.resolve(received({ medicalRecordId: 905 })) // response cũ về muộn
  await flush()
  assert.equal(snap().appointmentId, 12)
  assert.equal(snap().openRecordId, null)
  assert.equal(snap().phase, 'loading')
  api.gets[1].d.resolve(freeView({ appointmentId: 12 }))
  await flush()
  assert.equal(snap().phase, 'ready')
  assert.equal(snap().view?.appointmentId, 12)
})

test('response GET sai thứ tự: chỉ nhận kết quả của lần mở cuối', async () => {
  const t = setup()
  t.ctl.open(11)
  t.ctl.open(12)
  t.api.gets[1].d.resolve(view({ appointmentId: 12, patientName: 'BN 12' }))
  await flush()
  t.api.gets[0].d.resolve(view({ appointmentId: 11, patientName: 'BN 11' }))
  await flush()
  assert.equal(t.snap().view?.patientName, 'BN 12')
})

test('GET ban đầu lỗi: báo lỗi, chỉ cho kiểm tra lại (chưa từng POST)', async () => {
  const t = setup()
  t.ctl.open(11)
  t.api.gets[0].d.reject(httpError(403, 'APPT_403'))
  await flush()
  assert.equal(t.snap().phase, 'error')
  assert.equal(t.snap().canSubmit, false)
  t.ctl.recheck()
  t.api.gets[1].d.resolve(view())
  await flush()
  assert.equal(t.snap().phase, 'ready')
  assert.equal(t.api.posts.length, 0)
})
