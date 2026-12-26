// D8-PKG-FE: kiểm giao diện dashboard trên dữ liệu giả — đặt/hủy, tiếp nhận (thu tiền, đúng ngày), tiến trình, lỗi và ẩn nút theo quyền.
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, describe, expect, it } from 'vitest'
import { AdminPage } from './admin-page'
import { ProgressPage } from './progress-page'
import { ReceptionPage } from './reception-page'
import { addDays } from './lib'
import { getApi, jumpClockTo, mockToday, resetMock, setActorKey } from './store'

const tomorrow = () => addDays(mockToday(), 1)
async function bookAs(actor: 'BN' | 'LT', pkg = 1, time = '09:00') {
  act(() => setActorKey(actor))
  return getApi().book({ patientId: 1, healthPlanId: pkg, date: tomorrow(), time })
}

beforeEach(() => {
  act(() => resetMock())
  act(() => setActorKey('LT'))
})

describe('trang tiếp nhận (lễ tân)', () => {
  it('không tiếp nhận được khi chưa tới ngày hẹn; tới ngày thì thiếu xác nhận thu tiền bị chặn rồi tiếp nhận thành công', async () => {
    await bookAs('BN')
    act(() => setActorKey('LT'))
    render(<ReceptionPage />)
    expect(await screen.findByTestId('d8-draft-banner')).toBeTruthy()
    expect(await screen.findByText(/Chỉ tiếp nhận đúng ngày hẹn/)).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Tiếp nhận' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('RCP_409_DATE')

    act(() => jumpClockTo(1, '09:30'))
    fireEvent.click(await screen.findByRole('button', { name: 'Tiếp nhận' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('RCP_400_PAYMENT')

    fireEvent.click(screen.getByRole('checkbox', { name: /Đã thu tiền lịch/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Tiếp nhận' }))
    const steps = await screen.findByTestId('d8-step-list')
    expect(within(steps).getByText(/Phiếu PKL/)).toBeTruthy()
    expect(within(steps).getAllByRole('listitem').length).toBeGreaterThanOrEqual(6)
    // lễ tân thấy nút ở bước sinh hiệu nhưng không có nút thao tác bước xét nghiệm/khám
    const xn = steps.querySelector('[data-step-type="XET_NGHIEM"]') as HTMLElement
    expect(within(xn).queryByRole('button', { name: 'Bắt đầu' })).toBeNull()
    expect(within(xn).getByText(/không thao tác bước này/)).toBeTruthy()
  })

  it('hủy lịch cần lý do với lễ tân; lỗi hiện mã và gợi ý', async () => {
    await bookAs('BN')
    act(() => setActorKey('LT'))
    render(<ReceptionPage />)
    fireEvent.click(await screen.findByRole('button', { name: 'Hủy lịch' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('APPT_400_CANCEL_REASON')
    fireEvent.change(screen.getByLabelText(/Lý do hủy lịch/), { target: { value: 'Bệnh nhân báo bận' } })
    fireEvent.click(screen.getByRole('button', { name: 'Hủy lịch' }))
    await waitFor(() => expect(screen.getByText(/Lý do hủy: Bệnh nhân báo bận/)).toBeTruthy())
  })

  it('bác sĩ vào trang tiếp nhận thấy thông báo không có quyền, không có nút', async () => {
    await bookAs('BN')
    act(() => setActorKey('BS'))
    render(<ReceptionPage />)
    expect(await screen.findByTestId('d8-no-permission')).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Tiếp nhận' })).toBeNull()
  })
})

describe('trang tiến trình (bác sĩ)', () => {
  it('bác sĩ nhận khám, làm xét nghiệm; hoàn tất khi còn bước bắt buộc thì báo MR_409_STEPS_PENDING', async () => {
    const appt = await bookAs('BN')
    act(() => jumpClockTo(1, '09:30'))
    act(() => setActorKey('LT'))
    const rec = await getApi().receive(appt.id, { paymentCollected: true })
    const sh = rec.steps.find((s) => s.type === 'SINH_HIEU')!
    await getApi().stepCommand(rec.recordId, sh.stepId, 'start', { expectedVersion: 0 })
    await getApi().stepCommand(rec.recordId, sh.stepId, 'complete', { expectedVersion: 1 })
    act(() => setActorKey('BS'))
    const kham = rec.steps.find((s) => s.type === 'KHAM')!
    await getApi().stepCommand(rec.recordId, kham.stepId, 'start', { expectedVersion: 0 })
    render(<ProgressPage />)
    fireEvent.click(await screen.findByRole('button', { name: 'Hoàn tất phiếu' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('MR_409_STEPS_PENDING')
  })

  it('bệnh nhân không liệt kê được phiếu ở dashboard (STEP_403_FORBIDDEN, giống backend), không có nút thao tác', async () => {
    const appt = await bookAs('BN')
    act(() => jumpClockTo(1, '09:30'))
    act(() => setActorKey('LT'))
    await getApi().receive(appt.id, { paymentCollected: true })
    act(() => setActorKey('BN'))
    render(<ProgressPage />)
    expect((await screen.findByTestId('d8-error')).textContent).toContain('STEP_403_FORBIDDEN')
    expect(screen.queryByRole('button', { name: 'Bắt đầu' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Hoàn tất phiếu' })).toBeNull()
  })
})

describe('trang quản trị', () => {
  it('chỉ quản trị viên thấy; lễ tân bị chặn', async () => {
    act(() => setActorKey('LT'))
    render(<AdminPage />)
    expect(await screen.findByTestId('d8-no-permission')).toBeTruthy()
  })

  it('giảm sức chứa dưới số đã đặt hiện ADM_409_CAPACITY_BELOW_HELD và không hủy lịch', async () => {
    await bookAs('BN', 5, '08:00')
    await getApi().book({ patientId: 2, healthPlanId: 5, date: tomorrow(), time: '08:00' }) // BN có liên kết hồ sơ 2
    act(() => setActorKey('AD'))
    render(<AdminPage />)
    fireEvent.change(await screen.findByLabelText('Gói'), { target: { value: '5' } })
    // chờ bảng của gói 5 tải xong (hàng 08:00 có 2 lượt đã đặt) rồi mới thao tác
    await waitFor(() => {
      const row = within(screen.getByTestId('d8-slot-table')).getAllByRole('row')[1]
      expect(within(row).getAllByRole('cell')[2].textContent).toBe('2')
    })
    const cap = screen.getByLabelText('Sức chứa 08:00')
    fireEvent.change(cap, { target: { value: '1' } })
    fireEvent.click(screen.getAllByRole('button', { name: 'Lưu' })[0])
    expect((await screen.findByTestId('d8-error')).textContent).toContain('ADM_409_CAPACITY_BELOW_HELD')
    expect((await getApi().listAppointments()).filter((a) => a.status === 'DA_XAC_NHAN')).toHaveLength(2)
  })

  it('mở suất vượt giờ hoạt động bị từ chối và không ghi', async () => {
    act(() => setActorKey('AD'))
    render(<AdminPage />)
    fireEvent.change(await screen.findByLabelText('Gói'), { target: { value: '2' } })
    fireEvent.click(await screen.findByLabelText('16:30'))
    fireEvent.click(screen.getByRole('button', { name: 'Mở suất trong ngày' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('ADM_400_SLOT_OUT_OF_HOURS')
  })

  it('tắt nguồn lực còn lịch dùng bị từ chối; tắt bán chặn đặt mới', async () => {
    await bookAs('BN', 5, '08:00')
    act(() => setActorKey('AD'))
    render(<AdminPage />)
    fireEvent.mouseDown(await screen.findByRole('tab', { name: 'Nguồn lực' }), { button: 0 })
    fireEvent.click(screen.getByRole('tab', { name: 'Nguồn lực' }))
    const table = await screen.findByTestId('d8-resource-table')
    const row = within(table).getByText(/Phòng xét nghiệm đường huyết/).closest('tr') as HTMLElement
    fireEvent.click(within(row).getByRole('button', { name: 'Tắt' }))
    expect((await screen.findByTestId('d8-error')).textContent).toContain('ADM_409_RESOURCE_HAS_BOOKINGS')

    fireEvent.mouseDown(screen.getByRole('tab', { name: 'Gói và bán hàng' }), { button: 0 })
    fireEvent.click(screen.getByRole('tab', { name: 'Gói và bán hàng' }))
    const sell = (await screen.findAllByRole('button', { name: 'Tắt bán' }))[0]
    fireEvent.click(sell)
    await waitFor(() => expect(screen.getAllByText('Tạm ngừng bán').length).toBeGreaterThan(0))
    act(() => setActorKey('BN'))
    await expect(getApi().book({ patientId: 1, healthPlanId: 1, date: tomorrow(), time: '10:00' })).rejects.toMatchObject({ code: 'APPT_409_PACKAGE_NOT_ON_SALE' })
  })
})
