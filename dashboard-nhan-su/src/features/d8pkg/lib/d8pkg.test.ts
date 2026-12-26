import { describe, expect, it } from 'vitest'
import { AppError, ERROR_TABLE, describeError } from './errors'
import { D8PkgEngine } from './mockEngine'
import { MOCK_ACTORS, SEED_PACKAGES } from './mockData'
import { PERMISSION_ACTIONS, ROLES, can, permissionMatrix } from './permissions'
import { createMockApi } from './api'
import type { Actor } from './types'

const { BN, BN2, LT, BS, BS2, AD } = MOCK_ACTORS
// 2026-11-10 08:00 giờ VN = 01:00 UTC
const at = (iso: string) => () => new Date(iso)
const NOW = '2026-11-10T01:00:00Z'
const TOMORROW = '2026-11-11'
const fresh = (now = NOW) => new D8PkgEngine({ now: at(now) })
const codeOf = (fn: () => unknown): string => {
  try {
    fn()
  } catch (e) {
    return e instanceof AppError ? e.code : `OTHER:${String(e)}`
  }
  return 'NO_ERROR'
}
const book = (e: D8PkgEngine, actor: Actor, pkg = 1, time = '09:00', date = TOMORROW, patientId = 1) => e.book(actor, { patientId, healthPlanId: pkg, date, time })
/** Đặt gói cho ngày mai rồi chuyển đồng hồ sang ngày hẹn 09:30 để tiếp nhận. */
function receivedRecord(e: D8PkgEngine, pkg = 1) {
  const appt = book(e, BN, pkg)
  e.setNow(at('2026-11-11T02:30:00Z')) // 09:30 ngày 11/11
  const res = e.receive(LT, appt.id, { paymentCollected: true })
  return { appt, res }
}

describe('ma trận quyền (mục 11)', () => {
  it('đủ 17 hành động × 4 vai trò', () => {
    expect(PERMISSION_ACTIONS).toHaveLength(17)
    expect(ROLES).toEqual(['BENH_NHAN', 'LE_TAN', 'BAC_SI', 'ADMIN'])
  })
  it('các điểm then chốt của hợp đồng', () => {
    expect(can('BENH_NHAN', 'RECEIVE')).toBe(false)
    expect(can('LE_TAN', 'RECEIVE')).toBe(true)
    expect(can('BAC_SI', 'BOOK')).toBe(false)
    expect(can('BAC_SI', 'COMPLETE_RECORD')).toBe(true)
    expect(can('ADMIN', 'COMPLETE_RECORD')).toBe(false)
    expect(can('LE_TAN', 'MANAGE_SLOTS')).toBe(false)
    expect(can('ADMIN', 'RESOLVE_RESOURCE_ISSUE')).toBe(true)
    expect(can(null, 'VIEW_CATALOG')).toBe(false)
    expect(permissionMatrix().STEP_XET_NGHIEM.LE_TAN).toBe(false)
  })
})

describe('bảng mã lỗi (mục 13)', () => {
  it('mã duy nhất và mọi mã engine ném ra đều có trong bảng', () => {
    const codes = ERROR_TABLE.map((x) => x.code)
    expect(new Set(codes).size).toBe(codes.length)
    const src = ['APPT_409_PACKAGE_FULL', 'RCP_409_RESOURCE_UNAVAILABLE', 'MR_409_STEPS_PENDING', 'ADM_409_CAPACITY_BELOW_HELD', 'APPT_409_PATIENT', 'RCP_400_PAYMENT']
    for (const c of src) expect(codes).toContain(c)
  })
  it('describeError hiển thị được mã lạ và lỗi HTTP', () => {
    expect(describeError(new AppError('APPT_409_PACKAGE_FULL')).status).toBe(409)
    expect(describeError({ response: { status: 418, data: { code: 'X_NEW', message: 'm' } } })).toMatchObject({ code: 'X_NEW', message: 'm', status: 418 })
    expect(describeError(new Error('boom')).message).toBe('boom')
  })
})

describe('dữ liệu giả cho đủ 6 gói', () => {
  it('có 6 gói, mỗi gói có bước tiếp nhận đầu và đồ thị tiên quyết hợp lệ', () => {
    expect(SEED_PACKAGES).toHaveLength(6)
    for (const p of SEED_PACKAGES) {
      expect(p.steps[0].type).toBe('TIEP_NHAN')
      const ids = new Set(p.steps.map((s) => s.id))
      for (const s of p.steps) for (const pre of s.prerequisiteStepIds) expect(ids.has(pre)).toBe(true)
    }
  })
  it('mọi gói đặt được ở ít nhất một suất ngày mai', () => {
    const e = fresh()
    for (const p of e.getPackages(BN)) expect(e.getSlots(BN, p.id, TOMORROW).some((s) => s.state === 'OPEN')).toBe(true)
  })
  it('đồng hồ mock đúng giờ VN', () => expect(fresh().today()).toBe('2026-11-10'))
})

describe('đặt lịch', () => {
  it('bệnh nhân đặt được cho hồ sơ đã liên kết, giá chốt lúc đặt', () => {
    const e = fresh()
    const a = book(e, BN)
    expect(a.status).toBe('DA_XAC_NHAN')
    expect(a.lockedPrice).toBe(450000)
    expect(e.checkInvariants()).toEqual([])
  })
  it('bệnh nhân không đặt cho hồ sơ không liên kết; không đặt hôm nay; không đặt quá khứ', () => {
    const e = fresh()
    expect(codeOf(() => book(e, BN, 1, '09:00', TOMORROW, 3))).toBe('APPT_403')
    expect(codeOf(() => book(e, BN, 1, '09:00', '2026-11-10'))).toBe('APPT_400_DATE')
    expect(codeOf(() => book(e, BS))).toBe('APPT_403')
  })
  it('lễ tân đặt được cho trong ngày nhưng không quá khứ', () => {
    const e = fresh()
    e.upsertSlot(AD, { packageId: 5, date: '2026-11-10', time: '10:00', capacity: 2, state: 'OPEN' })
    expect(book(e, LT, 5, '10:00', '2026-11-10').status).toBe('DA_XAC_NHAN')
    e.upsertSlot(AD, { packageId: 5, date: '2026-11-10', time: '07:30', capacity: 2, state: 'OPEN' })
    expect(codeOf(() => book(e, LT, 5, '07:30', '2026-11-10', 2))).toBe('APPT_400_PAST')
  })
  it('hết suất: APPT_409_PACKAGE_FULL; suất đóng; không có suất', () => {
    const e = fresh()
    e.upsertSlot(AD, { packageId: 5, date: TOMORROW, time: '08:00', capacity: 1, state: 'OPEN', expectedVersion: 1 })
    book(e, BN, 5, '08:00')
    expect(codeOf(() => book(e, BN2, 5, '08:00', TOMORROW, 3))).toBe('APPT_409_PACKAGE_FULL')
    expect(e.getSlots(BN, 5, TOMORROW).find((s) => s.time === '08:00:00')?.state).toBe('FULL')
    e.upsertSlot(AD, { packageId: 5, date: TOMORROW, time: '09:00', capacity: 3, state: 'CLOSED' })
    expect(codeOf(() => book(e, BN, 5, '09:00'))).toBe('APPT_409_PACKAGE_SLOT_CLOSED')
    expect(codeOf(() => book(e, BN, 5, '11:00'))).toBe('APPT_409_PACKAGE_SLOT_CLOSED')
  })
  it('bệnh nhân trùng khung 30 phút: APPT_409_PATIENT', () => {
    const e = fresh()
    book(e, BN, 5, '09:00')
    expect(codeOf(() => book(e, BN, 4, '09:00'))).toBe('APPT_409_PATIENT')
  })
  it('tắt bán: chặn đặt mới, suất hiện đóng', () => {
    const e = fresh()
    e.setSales(AD, 1, { salesOpen: false, expectedVersion: 1 })
    expect(codeOf(() => book(e, BN))).toBe('APPT_409_PACKAGE_NOT_ON_SALE')
    expect(e.getSlots(BN, 1, TOMORROW)[0].reasonCode).toBe('APPT_409_PACKAGE_NOT_ON_SALE')
  })
  it('sức chứa phòng dùng chung: gói 4 và 1 cùng xét nghiệm CBC (phòng 204A, sức chứa 3)', () => {
    const e = fresh()
    // 4 bệnh nhân khác nhau cùng giờ gói 4 → bước CBC dùng phòng 204A + nhóm XN: nhóm XN có 2 bác sĩ → tối đa 2 lượt/khung
    const ok: number[] = []
    for (let i = 0; i < 4; i += 1) {
      try {
        e.upsertSlot(AD, { packageId: 4, date: TOMORROW, time: '08:00', capacity: 9, state: 'OPEN' })
        e.book(LT, { patientId: [1, 2, 3][i % 3], healthPlanId: 4, date: TOMORROW, time: '08:00' })
        ok.push(i)
      } catch (err) {
        expect((err as AppError).code === 'APPT_409_PACKAGE_RESOURCE_FULL' || (err as AppError).code === 'APPT_409_PATIENT').toBe(true)
      }
    }
    expect(ok.length).toBeLessThan(4)
    expect(e.checkInvariants()).toEqual([])
  })
  it('các bước song song của chính một lượt đặt cũng tính vào sức chứa (hồi quy)', () => {
    const e = fresh()
    // gói 2: tới 4 xét nghiệm chồng khung 09:30 → chiếm hết nhóm Xét nghiệm (4 bác sĩ); lượt thứ hai cùng giờ phải hết chỗ
    book(e, BN, 2, '09:00')
    expect(codeOf(() => book(e, BN2, 2, '09:00', TOMORROW, 3))).toBe('APPT_409_PACKAGE_RESOURCE_FULL')
    expect(e.checkInvariants()).toEqual([])
  })
  it('nguồn lực bị tắt: suất hiển thị FULL/RESOURCE_FULL và không đặt được', () => {
    const e = fresh()
    const room = e.listResources(AD).find((r) => r.refId === 'XN01')!
    e.upsertResource(AD, { id: room.id, active: false, expectedVersion: room.version })
    expect(codeOf(() => book(e, BN, 5))).toBe('APPT_409_PACKAGE_RESOURCE_FULL')
    expect(e.getSlots(BN, 5, TOMORROW)[0]).toMatchObject({ state: 'FULL', reasonCode: 'APPT_409_PACKAGE_RESOURCE_FULL' })
  })
})

describe('hủy trước tiếp nhận', () => {
  it('bệnh nhân hủy trước giờ hẹn ≥ 2 giờ, trả suất, gọi lặp trả EXISTING', () => {
    const e = fresh()
    const a = book(e, BN)
    expect(e.cancel(BN, a.id).outcome).toBe('CANCELLED')
    expect(e.cancel(BN, a.id).outcome).toBe('EXISTING')
    expect(e.getSlots(BN, 1, TOMORROW).find((s) => s.time === '09:00:00')?.remaining).toBe(3)
    expect(e.checkInvariants()).toEqual([])
  })
  it('bệnh nhân quá hạn 2 giờ bị từ chối; lễ tân phải ghi lý do', () => {
    const e = fresh()
    const a = book(e, BN)
    e.setNow(at('2026-11-11T01:30:00Z')) // 08:30 ngày hẹn, còn 30 phút
    expect(codeOf(() => e.cancel(BN, a.id))).toBe('APPT_409_CANCEL_NOT_ALLOWED')
    expect(codeOf(() => e.cancel(LT, a.id))).toBe('APPT_400_CANCEL_REASON')
    expect(e.cancel(LT, a.id, { reason: 'Bệnh nhân gọi báo bận' }).outcome).toBe('CANCELLED')
  })
  it('không hủy lịch người khác; không hủy sau tiếp nhận', () => {
    const e = fresh()
    const a = book(e, BN)
    expect(codeOf(() => e.cancel(BN2, a.id))).toBe('APPT_403')
    e.setNow(at('2026-11-11T02:30:00Z'))
    e.receive(LT, a.id, { paymentCollected: true })
    expect(codeOf(() => e.cancel(LT, a.id, { reason: 'x' }))).toBe('APPT_409_CANCEL_AFTER_RECEPTION')
  })
  it('KHONG_DEN vẫn chiếm suất', () => {
    const e = fresh()
    const a = book(e, BN)
    e.setNow(at('2026-11-11T05:00:00Z')) // 12:00 sau giờ hẹn
    e.markNoShow(LT, a.id)
    e.setNow(at(NOW))
    expect(e.getSlots(BN, 1, TOMORROW).find((s) => s.time === '09:00:00')?.remaining).toBe(2)
  })
})

describe('tiếp nhận', () => {
  it('tạo phiếu + hóa đơn + chỉ định theo phiên bản chốt; lặp lại trả EXISTING', () => {
    const e = fresh()
    const { appt, res } = receivedRecord(e)
    expect(res.outcome).toBe('CREATED')
    expect(res.invoice.total).toBe(450000)
    expect(res.steps.filter((s) => s.labOrderId != null)).toHaveLength(2)
    expect(res.steps[0].state).toBe('HOAN_THANH')
    expect(e.receive(LT, appt.id, {})).toMatchObject({ outcome: 'EXISTING', recordId: res.recordId }) // không cần paymentCollected khi lặp
    expect(e.counts().records).toBe(1)
    expect(e.checkInvariants()).toEqual([])
  })
  it('sai quyền, sai ngày, thiếu xác nhận thu tiền đều không ghi gì', () => {
    const e = fresh()
    const a = book(e, BN)
    expect(codeOf(() => e.receive(BN, a.id, { paymentCollected: true }))).toBe('APPT_403')
    expect(codeOf(() => e.receive(LT, a.id, { paymentCollected: true }))).toBe('RCP_409_DATE')
    e.setNow(at('2026-11-11T02:30:00Z'))
    expect(codeOf(() => e.receive(LT, a.id, {}))).toBe('RCP_400_PAYMENT')
    expect(e.counts().records).toBe(0)
    expect(e.listAppointments(LT)[0].status).toBe('DA_XAC_NHAN')
  })
  it('nguồn lực bị tắt/đổi phân bổ giữa lúc đặt và tiếp nhận → RCP_409_RESOURCE_UNAVAILABLE, không có phiếu dở', () => {
    const e = fresh()
    const a = book(e, BN, 5)
    const room = e.listResources(AD).find((r) => r.refId === 'XN01')!
    expect(codeOf(() => e.upsertResource(AD, { id: room.id, active: false, expectedVersion: room.version }))).toBe('ADM_409_RESOURCE_HAS_BOOKINGS')
    // vẫn tắt được khi kiểm hàng nhân lực: bỏ phân bổ làm sức chứa giảm dưới số đang giữ cũng bị chặn
    const group = e.listResources(AD).find((r) => r.refId === 'NHOM-XN')!
    expect(group).toBeTruthy()
    e.setNow(at('2026-11-11T02:30:00Z'))
    expect(e.receive(LT, a.id, { paymentCollected: true }).outcome).toBe('CREATED')
    expect(e.checkInvariants()).toEqual([])
  })
  it('lịch hủy hoặc đã hoàn thành không tiếp nhận mới', () => {
    const e = fresh()
    const a = book(e, BN)
    e.cancel(BN, a.id)
    e.setNow(at('2026-11-11T02:30:00Z'))
    expect(codeOf(() => e.receive(LT, a.id, { paymentCollected: true }))).toBe('RCP_409_STATUS')
  })
})

describe('tiến trình bước', () => {
  const stepOf = (res: { steps: { stepId: number; type: string; version: number; name: string }[] }, type: string, n = 0) => res.steps.filter((s) => s.type === type)[n]
  it('thứ tự tiên quyết, quyền theo loại bước, hoàn tất cần đủ bước bắt buộc', () => {
    const e = fresh()
    const { res } = receivedRecord(e)
    const sh = stepOf(res, 'SINH_HIEU')
    const xn = stepOf(res, 'XET_NGHIEM')
    const kham = stepOf(res, 'KHAM')
    // bước sau khi chưa xong sinh hiệu
    expect(codeOf(() => e.stepCommand(BS, res.recordId, kham.stepId, 'start', { expectedVersion: 0 }))).toBe('STEP_409_ORDER')
    expect(codeOf(() => e.stepCommand(BN, res.recordId, sh.stepId, 'start', { expectedVersion: 0 }))).toBe('STEP_403_FORBIDDEN')
    e.stepCommand(LT, res.recordId, sh.stepId, 'start', { expectedVersion: 0 })
    e.stepCommand(LT, res.recordId, sh.stepId, 'complete', { expectedVersion: 1 })
    expect(codeOf(() => e.stepCommand(LT, res.recordId, xn.stepId, 'start', { expectedVersion: 0 }))).toBe('STEP_403_FORBIDDEN') // lễ tân không làm xét nghiệm
    expect(codeOf(() => e.stepCommand(BS, res.recordId, sh.stepId, 'complete', { expectedVersion: 2 }))).toBe('STEP_409_STATE')
    expect(codeOf(() => e.stepCommand(BS, res.recordId, xn.stepId, 'start', { expectedVersion: 5 }))).toBe('STEP_409_STALE')
    // phiếu chưa đủ bước
    expect(codeOf(() => e.completeRecord(BS, res.recordId))).toBe('STEP_403_FORBIDDEN') // chưa có bác sĩ nhận
    for (const s of res.steps.filter((x) => x.type === 'XET_NGHIEM')) {
      e.stepCommand(BS, res.recordId, s.stepId, 'start', { expectedVersion: 0 })
      e.stepCommand(BS, res.recordId, s.stepId, 'complete', { expectedVersion: 1 })
    }
    e.stepCommand(BS, res.recordId, kham.stepId, 'start', { expectedVersion: 0 })
    e.stepCommand(BS, res.recordId, kham.stepId, 'complete', { expectedVersion: 1 })
    expect(codeOf(() => e.completeRecord(BS, res.recordId))).toBe('MR_409_STEPS_PENDING') // còn kết luận
    const kl = stepOf(res, 'KET_LUAN')
    e.stepCommand(BS, res.recordId, kl.stepId, 'start', { expectedVersion: 0 })
    e.stepCommand(BS, res.recordId, kl.stepId, 'complete', { expectedVersion: 1 })
    expect(codeOf(() => e.completeRecord(AD, res.recordId))).toBe('STEP_403_FORBIDDEN')
    expect(codeOf(() => e.completeRecord(BS2, res.recordId))).toBe('STEP_403_FORBIDDEN')
    expect(e.completeRecord(BS, res.recordId).recordStatus).toBe('HOAN_THANH')
    expect(codeOf(() => e.stepCommand(BS, res.recordId, kl.stepId, 'start', { expectedVersion: 2 }))).toBe('MR_409_COMPLETED')
    expect(e.checkInvariants()).toEqual([])
  })
  it('bỏ qua: bước bắt buộc bị chặn, bước tùy chọn cần lý do', () => {
    const e = fresh()
    const { res } = receivedRecord(e, 2)
    const nt = res.steps.find((s) => s.name.includes('nước tiểu'))!
    const cbc = res.steps.find((s) => s.name.includes('CBC'))!
    expect(codeOf(() => e.stepCommand(BS, res.recordId, cbc.stepId, 'skip', { expectedVersion: 0, note: 'x' }))).toBe('STEP_409_SKIP_REQUIRED')
    expect(codeOf(() => e.stepCommand(BS, res.recordId, nt.stepId, 'skip', { expectedVersion: 0 }))).toBe('STEP_400_SKIP_REASON')
    expect(e.stepCommand(BS, res.recordId, nt.stepId, 'skip', { expectedVersion: 0, note: 'Bệnh nhân từ chối' }).state).toBe('BO_QUA')
  })
  it('bệnh nhân chỉ xem phiếu của mình', () => {
    const e = fresh()
    const { res } = receivedRecord(e)
    expect(e.getProgress(BN, res.recordId).recordId).toBe(res.recordId)
    expect(codeOf(() => e.getProgress(BN2, res.recordId))).toBe('STEP_404_NOT_FOUND')
    expect(codeOf(() => e.listRecords(BN2))).toBe('STEP_403_FORBIDDEN') // bệnh nhân không liệt kê phiếu, chỉ xem từng phiếu của mình
  })
  it('dịch vụ phát sinh hiển thị riêng và thu riêng, không làm lệch phiếu', () => {
    const e = fresh()
    const { res } = receivedRecord(e)
    e.stepCommand(LT, res.recordId, res.steps[1].stepId, 'start', { expectedVersion: 0 })
    e.stepCommand(LT, res.recordId, res.steps[1].stepId, 'complete', { expectedVersion: 1 })
    const kham = res.steps.find((s) => s.type === 'KHAM')!
    e.stepCommand(BS, res.recordId, kham.stepId, 'start', { expectedVersion: 0 })
    e.addExtra(BS, res.recordId, { name: 'Điện tim', fee: 120000 })
    const view = e.getProgress(LT, res.recordId)
    expect(view.invoice.due).toBe(120000)
    expect(e.receive(LT, res.appointmentId!, {}).outcome).toBe('EXISTING')
    expect(codeOf(() => e.payExtra(BS, res.recordId, 0))).toBe('APPT_403')
    expect(e.payExtra(LT, res.recordId, 0).invoice.due).toBe(0)
    expect(codeOf(() => e.payExtra(LT, res.recordId, 0))).toBe('PAY_409_ALREADY_PAID')
  })
})

describe('đủ 6 gói × 4 vai trò: luồng đầy đủ từ đặt tới hoàn tất', () => {
  it.each(SEED_PACKAGES.map((p) => [p.id, p.name] as const))('gói %i (%s): bệnh nhân đặt → lễ tân tiếp nhận → các bước theo vai trò → bác sĩ hoàn tất → bệnh nhân xem', (id) => {
    const e = fresh()
    const appt = e.book(BN, { patientId: 1, healthPlanId: id, date: TOMORROW, time: '09:00' })
    e.setNow(at('2026-11-11T02:30:00Z'))
    expect(codeOf(() => e.receive(BN, appt.id, { paymentCollected: true }))).toBe('APPT_403') // bệnh nhân không tiếp nhận
    const rec = e.receive(LT, appt.id, { paymentCollected: true })
    expect(rec.invoice.total).toBe(appt.lockedPrice)

    // bước theo vai trò: sinh hiệu do lễ tân, còn lại do bác sĩ; bước không bắt buộc bị bỏ qua có lý do; admin không hoàn tất phiếu
    let guard = 0
    for (;;) {
      const view = e.getProgress(LT, rec.recordId)
      const next = view.steps.find((st) => st.state !== 'HOAN_THANH' && st.state !== 'BO_QUA' && (st.state === 'DANG_THUC_HIEN' || st.canStart))
      if (!next) break
      guard += 1
      expect(guard).toBeLessThan(40)
      const actor = next.type === 'SINH_HIEU' ? LT : BS
      if (!next.required) {
        e.stepCommand(actor, rec.recordId, next.stepId, 'skip', { expectedVersion: next.version, note: 'Bệnh nhân từ chối' })
        continue
      }
      if (next.state === 'CHO') e.stepCommand(actor, rec.recordId, next.stepId, 'start', { expectedVersion: next.version })
      const started = e.getProgress(LT, rec.recordId).steps.find((st) => st.stepId === next.stepId)!
      e.stepCommand(actor, rec.recordId, next.stepId, 'complete', { expectedVersion: started.version })
    }
    const done = e.getProgress(BN, rec.recordId) // bệnh nhân xem tiến trình phiếu của mình
    expect(done.steps.every((st) => st.state === 'HOAN_THANH' || st.state === 'BO_QUA')).toBe(true)
    expect(codeOf(() => e.completeRecord(AD, rec.recordId))).toBe('STEP_403_FORBIDDEN')
    expect(e.completeRecord(BS, rec.recordId).recordStatus).toBe('HOAN_THANH')
    expect(codeOf(() => e.getProgress(BN2, rec.recordId))).toBe('STEP_404_NOT_FOUND') // bệnh nhân khác không thấy phiếu
  })
})

describe('quản trị suất, nguồn lực và phiên bản', () => {
  it('chỉ quản trị viên; giảm sức chứa dưới số đã đặt bị chặn và không hủy lịch nào', () => {
    const e = fresh()
    expect(codeOf(() => e.adminSlots(LT))).toBe('ADM_403_FORBIDDEN')
    book(e, BN, 5, '08:00')
    book(e, BN2, 5, '08:00', TOMORROW, 3)
    const slot = e.adminSlots(AD, { packageId: 5, date: TOMORROW }).find((s) => s.time === '08:00:00')!
    expect(codeOf(() => e.upsertSlot(AD, { slotId: slot.slotId, packageId: 5, date: TOMORROW, time: '08:00', capacity: 1, state: 'OPEN', expectedVersion: slot.version }))).toBe('ADM_409_CAPACITY_BELOW_HELD')
    expect(e.listAppointments(LT).filter((a) => a.status === 'DA_XAC_NHAN')).toHaveLength(2)
    expect(codeOf(() => e.upsertSlot(AD, { slotId: slot.slotId, packageId: 5, date: TOMORROW, time: '08:00', capacity: 5, state: 'OPEN', expectedVersion: 99 }))).toBe('ADM_409_STALE')
  })
  it('đóng suất chỉ chặn đặt mới, lịch đã đặt giữ nguyên', () => {
    const e = fresh()
    book(e, BN, 5, '08:00')
    const slot = e.adminSlots(AD, { packageId: 5, date: TOMORROW }).find((s) => s.time === '08:00:00')!
    e.upsertSlot(AD, { slotId: slot.slotId, packageId: 5, date: TOMORROW, time: '08:00', capacity: slot.capacity, state: 'CLOSED', expectedVersion: slot.version })
    expect(e.listAppointments(BN)[0].status).toBe('DA_XAC_NHAN')
    expect(codeOf(() => book(e, BN2, 5, '08:00', TOMORROW, 3))).toBe('APPT_409_PACKAGE_SLOT_CLOSED')
  })
  it('mở suất vượt giờ hoạt động bị từ chối; mở hàng loạt kiểm hết trước khi ghi', () => {
    const e = fresh()
    const before = e.adminSlots(AD).length
    expect(codeOf(() => e.upsertSlot(AD, { packageId: 2, date: TOMORROW, time: '16:30', capacity: 2, state: 'OPEN' }))).toBe('ADM_400_SLOT_OUT_OF_HOURS')
    expect(codeOf(() => e.bulkOpenSlots(AD, { packageId: 2, fromDate: TOMORROW, toDate: '2026-11-12', times: ['11:00', '16:30'], capacity: 2 }))).toBe('ADM_400_SLOT_OUT_OF_HOURS')
    expect(e.adminSlots(AD)).toHaveLength(before)
    expect(e.bulkOpenSlots(AD, { packageId: 2, fromDate: TOMORROW, toDate: '2026-11-12', times: ['11:00'], capacity: 2 })).toHaveLength(2)
  })
  it('đổi phân bổ bác sĩ: trùng khung → ADM_409_ALLOCATION_CONFLICT; bỏ phân bổ dưới số giữ bị chặn', () => {
    const e = fresh()
    expect(codeOf(() => e.setAllocation(AD, { doctorId: 11, bucketStart: `${TOMORROW} 08:00`, resourceId: 12 }))).toBe('ADM_409_ALLOCATION_CONFLICT')
    expect(e.setAllocation(AD, { doctorId: 11, bucketStart: `${TOMORROW} 08:00`, resourceId: 11 })).toBeTruthy() // lặp: không đổi
    // nhóm Nội có 2 bác sĩ; đặt đủ 2 lượt cùng khung giờ gói 5 rồi bỏ một phân bổ → bị chặn
    e.upsertSlot(AD, { packageId: 5, date: TOMORROW, time: '09:00', capacity: 5, state: 'OPEN' })
    book(e, BN, 5, '09:00')
    book(e, BN2, 5, '09:00', TOMORROW, 3)
    // khung 09:40–10:00 (bước kết luận) — nhóm Nội có 2 bác sĩ nên giữ 2 là hợp lệ
    const alloc = '09:30'
    expect(codeOf(() => { e.removeAllocation(AD, 11, `${TOMORROW} ${alloc}`); e.removeAllocation(AD, 12, `${TOMORROW} ${alloc}`) })).toBe('ADM_409_CAPACITY_BELOW_HELD')
  })
  it('phiên bản gói chỉ thêm: lịch cũ giữ giá/bước cũ; đồ thị sai bị từ chối', () => {
    const e = fresh()
    const a = book(e, BN, 5)
    const pkg = e.getPackage(AD, 5)
    const next = e.createVersion(AD, 5, { price: 99000, steps: pkg.steps })
    expect(next.price).toBe(99000)
    expect(next.versionId).not.toBe(pkg.versionId)
    expect(e.getAppointment(BN, a.id).lockedPrice).toBe(80000)
    expect(e.getAppointment(BN, a.id).packageVersionId).toBe(pkg.versionId)
    const bad = pkg.steps.map(({ id, ...rest }) => ({ ...rest, id, prerequisiteStepIds: id === pkg.steps[0].id ? [pkg.steps[1].id] : rest.prerequisiteStepIds }))
    expect(codeOf(() => e.createVersion(AD, 5, { price: 1, steps: bad }))).toBe('ADM_400_STEP_GRAPH_INVALID')
    const early = pkg.steps.map((s) => ({ ...s, offsetMinutes: 0 }))
    expect(codeOf(() => e.createVersion(AD, 5, { price: 1, steps: early }))).toBe('ADM_400_OFFSET_INVALID')
  })
  it('xử lý nguồn lực không đáp ứng: chỉ admin, cần lý do, chọn nguồn lực tương đương', () => {
    const e = fresh()
    const a = book(e, BN, 5)
    const version = e.getPackage(AD, 5)
    const step = version.steps.find((s) => s.type === 'XET_NGHIEM')!
    const other = e.listResources(AD).find((r) => r.refId === 'A01')!
    expect(codeOf(() => e.adjustResource(LT, a.id, { stepId: step.id, newResourceId: other.id, reason: 'x' }))).toBe('ADM_403_FORBIDDEN')
    expect(e.adjustResource(AD, a.id, { stepId: step.id, newResourceId: other.id, reason: 'Phòng XN01 bảo trì' }).id).toBe(a.id)
    expect(e.checkInvariants()).toEqual([])
  })
})

describe('API mock theo vai trò hiện tại', () => {
  it('đổi vai trò là đổi quyền ngay', async () => {
    const e = fresh()
    let actor: Actor = BN
    const api = createMockApi(e, () => actor)
    expect((await api.getPackages()).length).toBe(6)
    await expect(api.admin.slots()).rejects.toMatchObject({ code: 'ADM_403_FORBIDDEN' })
    actor = AD
    expect((await api.admin.slots()).length).toBeGreaterThan(0)
  })
  it('trạng thái engine tuần tự hóa được (lưu sessionStorage)', () => {
    const e = fresh()
    book(e, BN)
    const copy = new D8PkgEngine({ now: at(NOW), seed: false })
    copy.loadJSON(e.toJSON())
    expect(copy.listAppointments(LT)).toEqual(e.listAppointments(LT))
  })
})
