// E2E qua HTTP THẬT: bệnh nhân đặt (adapter của web bệnh nhân) → lễ tân thấy đúng lịch đó và tiếp nhận (adapter của dashboard).
// MẶC ĐỊNH BỊ BỎ QUA. Chỉ chạy khi người vận hành tự đặt đủ biến môi trường (không có giá trị nào được lưu trong mã):
//   D8_E2E_BASE_URL        vd. http://127.0.0.1:8081/api  (backend CÔ LẬP trên pk_booking_it; đích trùng pk_local 127.0.0.1:8080 bị chặn)
//   D8_E2E_BN_TOKEN        JWT tài khoản bệnh nhân (có hồ sơ liên kết đã xác thực)
//   D8_E2E_LT_TOKEN        JWT tài khoản lễ tân
//   D8_E2E_PATIENT_ID      id hồ sơ bệnh nhân thuộc tài khoản trên
//   D8_E2E_PACKAGE_ID      id gói đã mở bán, đã mở suất
//   D8_E2E_CONFIRM_WRITES  =1 (xác nhận chấp nhận ghi: đặt lịch và tiếp nhận tạo phiếu/hóa đơn thật trong DB đích)
// Tiếp nhận chỉ đúng ngày hẹn (RCP_409_DATE), nên bài kiểm chọn suất của HÔM NAY khi còn giờ; nếu không có thì dừng với
// hướng dẫn nhờ admin mở suất hôm nay (không tự đổi đồng hồ hay dữ liệu).
import { describe, expect, it } from 'vitest'
import { createHttpApi, type HttpTransport } from './http'
import type { AppError } from './errors'
import { addDays, vnParts } from './time'
import { assertNotPkLocal } from './target'

const env = process.env
const enabled = Boolean(env.D8_E2E_BASE_URL && env.D8_E2E_BN_TOKEN && env.D8_E2E_LT_TOKEN && env.D8_E2E_PATIENT_ID && env.D8_E2E_PACKAGE_ID && env.D8_E2E_CONFIRM_WRITES === '1')

const transportFor = (token: string): HttpTransport => async ({ method, path, query, body }) => {
  // chặn pk_local ở mọi lời gọi (kiểm lại mỗi lần, kể cả khi biến môi trường bị đổi giữa chừng)
  const origin = assertNotPkLocal(env.D8_E2E_BASE_URL as string, 'D8_E2E_BASE_URL')
  const url = new URL(`${origin}${new URL(env.D8_E2E_BASE_URL as string).pathname.replace(/\/+$/, '')}${path}`)
  for (const [k, v] of Object.entries(query ?? {})) if (v !== undefined && v !== null && v !== '') url.searchParams.set(k, String(v))
  const res = await fetch(url, {
    method,
    headers: { Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}), Authorization: `Bearer ${token}` },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  let parsed: unknown
  try {
    parsed = text ? JSON.parse(text) : undefined
  } catch {
    parsed = text
  }
  return { status: res.status, body: parsed }
}

describe.skipIf(!enabled)('E2E HTTP: bệnh nhân đặt → lễ tân thấy và tiếp nhận đúng lịch đó', () => {
  const patientApi = () => createHttpApi(transportFor(env.D8_E2E_BN_TOKEN as string), { getRole: () => 'BENH_NHAN' })
  const staffApi = () => createHttpApi(transportFor(env.D8_E2E_LT_TOKEN as string), { getRole: () => 'LE_TAN' })

  it('luồng đầy đủ', async () => {
    const patientId = Number(env.D8_E2E_PATIENT_ID)
    const packageId = Number(env.D8_E2E_PACKAGE_ID)
    const { date: today, time: now } = vnParts(new Date())

    // 1. Bệnh nhân xem suất. Bệnh nhân chỉ được đặt từ ngày mai (APPT_400_DATE) nên tiếp nhận cùng ngày cần lễ tân đặt thay; xem bên dưới.
    const slots = await patientApi().getSlots(packageId, today)
    const slot = slots.find((s) => s.state === 'OPEN' && s.time.slice(0, 5) > now)
    if (!slot) throw new Error(`Không có suất OPEN còn giờ hôm nay (${today}) cho gói ${packageId}: nhờ admin mở suất hôm nay rồi chạy lại.`)

    // 2. Đặt. Hợp đồng: bệnh nhân đặt từ ngày mai, lễ tân đặt được trong ngày. Hôm nay → đặt bằng adapter lễ tân (BE kiểm quyền).
    //    Luồng "bệnh nhân đặt trên web" ở ngày mai được kiểm riêng ở bước 6 (đặt, không tiếp nhận được vì chưa đến ngày).
    const booked = await staffApi().book({ patientId, healthPlanId: packageId, date: today, time: slot.time, symptoms: 'E2E D8-PKG' })
    expect(booked.status).toBe('DA_XAC_NHAN')
    expect(booked.packageVersionId).toBeGreaterThan(0)
    expect(booked.lockedPrice).toBeGreaterThanOrEqual(0)

    // 3. Lễ tân thấy đúng lịch đó (cùng id, bệnh nhân, giờ, suất, giá chốt)
    const seen = (await staffApi().listAppointments({ date: today, status: 'DA_XAC_NHAN' })).find((a) => a.id === booked.id)
    expect(seen).toBeTruthy()
    expect(seen).toMatchObject({ patientId, healthPlanId: packageId, time: booked.time, slotId: booked.slotId, lockedPrice: booked.lockedPrice })

    // 4. Chưa tiếp nhận → GET trả null; thiếu xác nhận thu tiền (nếu có phí) → RCP_400_PAYMENT, không ghi gì
    expect(await staffApi().getReception(booked.id)).toBeNull()
    if (booked.lockedPrice > 0) {
      await expect(staffApi().receive(booked.id, {})).rejects.toMatchObject({ code: 'RCP_400_PAYMENT' })
      expect(await staffApi().getReception(booked.id)).toBeNull()
    }

    // 5. Tiếp nhận đúng lịch; lặp lại trả EXISTING cùng phiếu/hóa đơn; lịch chuyển HOAN_THANH; hủy sau tiếp nhận bị chặn
    const first = await staffApi().receive(booked.id, { paymentCollected: true })
    expect(first.outcome).toBe('CREATED')
    expect(first.appointmentId).toBe(booked.id)
    const again = await staffApi().receive(booked.id, { paymentCollected: true })
    expect(again).toMatchObject({ outcome: 'EXISTING', recordId: first.recordId, recordCode: first.recordCode })
    expect(again.invoice.code).toBe(first.invoice.code)
    const after = (await staffApi().listAppointments({ date: today, status: 'HOAN_THANH' })).find((a) => a.id === booked.id)
    expect(after?.status).toBe('HOAN_THANH')
    const err = await staffApi().cancel(booked.id, { reason: 'E2E' }).catch((e: AppError) => e)
    expect((err as AppError).code).toBe('APPT_409_CANCEL_AFTER_RECEPTION')

    // 6. Bệnh nhân (web) đặt cho NGÀY MAI: lịch xuất hiện trong "lịch của tôi" và lễ tân thấy; không tiếp nhận được vì chưa tới ngày
    const tomorrow = addDays(today, 1)
    const tomorrowSlot = (await patientApi().getSlots(packageId, tomorrow)).find((s) => s.state === 'OPEN')
    if (tomorrowSlot) {
      const mine = await patientApi().book({ patientId, healthPlanId: packageId, date: tomorrow, time: tomorrowSlot.time })
      expect((await patientApi().listAppointments()).some((a) => a.id === mine.id)).toBe(true)
      expect((await staffApi().listAppointments({ date: tomorrow, status: 'DA_XAC_NHAN' })).some((a) => a.id === mine.id)).toBe(true)
      await expect(staffApi().receive(mine.id, { paymentCollected: true })).rejects.toMatchObject({ code: 'RCP_409_DATE' })
      expect((await patientApi().cancel(mine.id, { reason: 'E2E dọn dẹp' })).outcome).toBe('CANCELLED')
    }
  }, 120000)
})
