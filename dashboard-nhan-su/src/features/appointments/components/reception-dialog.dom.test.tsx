/**
 * D8-R2-FE-fix2: DOM test cho ReceptionDialog thật (hook useReception + controller + registry thật, Radix Dialog thật)
 * trong jsdom. Chỉ mock ranh giới: API reception (promise điều khiển tay) và useNavigate của router.
 * Không chứng minh hành vi trên trình duyệt thật hay với backend thật.
 */
import { StrictMode, type ReactNode } from 'react'
import { act, fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole, type User } from '@/types/auth'
import type { ReceptionRequestBody, ReceptionView } from '../reception/reception-flow'
import { ReceptionDialog } from './reception-dialog'

interface Deferred<T> {
  promise: Promise<T>
  resolve: (value: T) => void
  reject: (error: unknown) => void
  settled: boolean
}

const h = vi.hoisted(() => {
  const make = <T,>() => {
    let resolve!: (value: T) => void
    let reject!: (error: unknown) => void
    const d = { settled: false } as Deferred<T>
    d.promise = new Promise<T>((res, rej) => {
      resolve = res
      reject = rej
    })
    d.resolve = (v) => {
      d.settled = true
      resolve(v)
    }
    d.reject = (e) => {
      d.settled = true
      reject(e)
    }
    return d
  }
  return {
    make,
    gets: [] as { id: number; d: Deferred<ReceptionView> }[],
    posts: [] as { id: number; body: ReceptionRequestBody; d: Deferred<ReceptionView> }[],
    navigate: vi.fn(),
  }
})

vi.mock('../api/reception', () => ({
  receptionApi: {
    get: (id: number) => {
      const d = h.make<ReceptionView>()
      h.gets.push({ id, d })
      return d.promise
    },
    post: (id: number, body: ReceptionRequestBody) => {
      const d = h.make<ReceptionView>()
      h.posts.push({ id, body, d })
      return d.promise
    },
  },
}))

vi.mock('@tanstack/react-router', () => ({
  useNavigate: () => h.navigate,
}))

function view(id: number, over: Partial<ReceptionView> = {}): ReceptionView {
  return {
    state: 'NOT_RECEIVED',
    appointmentId: id,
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

const received = (id: number, recordId: number, over: Partial<ReceptionView> = {}) =>
  view(id, { state: 'RECEIVED', appointmentStatus: 'HOAN_THANH', medicalRecordId: recordId,
    medicalRecordCode: `PKL${id}`, paymentLabel: 'Đã thu', ...over })

/** Hoàn tất mọi GET đang chờ của một lịch (StrictMode có thể gọi 2 lần). */
async function resolveGets(id: number, value: ReceptionView) {
  await act(async () => {
    for (const g of h.gets) if (g.id === id && !g.d.settled) g.d.resolve(value)
  })
}

async function settle(fn: () => void) {
  await act(async () => {
    fn()
  })
}

function login(id: number, role: UserRole = UserRole.LE_TAN) {
  const user: User = { id, email: `u${id}@local.test`, role } as User
  act(() => {
    useAuthStore.setState({ user, isAuthenticated: true })
  })
}

function Harness({ appointmentId, onClose = () => {}, strict = false }:
  { appointmentId: number | null; onClose?: () => void; strict?: boolean }) {
  const dialog: ReactNode = <ReceptionDialog appointmentId={appointmentId} canReceive onClose={onClose} />
  return strict ? <StrictMode>{dialog}</StrictMode> : dialog
}

const submitButton = () => screen.queryByRole('button', { name: 'Tiếp nhận' })
const paymentCheckbox = () => screen.queryByRole('checkbox')

/** Mở lịch, nhận GET NOT_RECEIVED S>0, tick thu và bấm Tiếp nhận → POST đang chờ. */
async function openAndSubmit(id: number, ui: ReturnType<typeof render>) {
  ui.rerender(<Harness appointmentId={id} />)
  await resolveGets(id, view(id))
  fireEvent.click(paymentCheckbox()!)
  fireEvent.click(submitButton()!)
  expect(h.posts.filter((p) => p.id === id)).toHaveLength(1)
}

beforeEach(() => {
  h.gets.length = 0
  h.posts.length = 0
  h.navigate.mockReset()
})

describe('ReceptionDialog (DOM)', () => {
  it('StrictMode: một POST, CREATED điều hướng đúng phiếu đúng một lần', async () => {
    login(1001)
    render(<Harness appointmentId={101} strict />)
    await resolveGets(101, view(101))
    expect(submitButton()).toBeTruthy()
    expect((submitButton() as HTMLButtonElement).disabled).toBe(true) // S>0 chưa tick
    fireEvent.click(paymentCheckbox()!)
    fireEvent.click(submitButton()!)
    fireEvent.click(submitButton() ?? document.body) // bấm lặp
    expect(h.posts.filter((p) => p.id === 101)).toHaveLength(1)
    expect(h.posts[0].body).toEqual({ paymentCollected: true })
    await settle(() => h.posts[0].d.resolve(received(101, 9101, { outcome: 'CREATED' })))
    expect(h.navigate).toHaveBeenCalledTimes(1)
    expect(h.navigate).toHaveBeenCalledWith({ to: '/medical-records/$id', params: { id: '9101' } })
  })

  it('EXISTING: điều hướng phiếu đã lưu đúng một lần', async () => {
    login(1002)
    render(<Harness appointmentId={102} />)
    await resolveGets(102, view(102))
    fireEvent.click(paymentCheckbox()!)
    fireEvent.click(submitButton()!)
    await settle(() => h.posts[0].d.resolve(received(102, 9102, { outcome: 'EXISTING' })))
    expect(h.navigate).toHaveBeenCalledTimes(1)
    expect(h.navigate).toHaveBeenCalledWith({ to: '/medical-records/$id', params: { id: '9102' } })
  })

  it('giá 0: hiện "Không cần thu", không có ô xác nhận thu, gửi không kèm paymentCollected', async () => {
    login(1003)
    render(<Harness appointmentId={103} />)
    await resolveGets(103, view(103, { amount: 0, paymentRequirement: 'NONE', paymentLabel: 'Không cần thu' }))
    expect(screen.getByText('Không cần thu khoản ban đầu.')).toBeTruthy()
    expect(paymentCheckbox()).toBeNull()
    expect((submitButton() as HTMLButtonElement).disabled).toBe(false)
    fireEvent.click(submitButton()!)
    expect(h.posts[0].body).toEqual({})
  })

  it('giá sai (null/requirement null): không có form, báo cần kiểm tra dữ liệu, không hiện "Không cần thu"', async () => {
    login(1004)
    render(<Harness appointmentId={104} />)
    await resolveGets(104, view(104, { amount: null, paymentRequirement: null, paymentLabel: null }))
    expect(screen.getByText('Cần kiểm tra dữ liệu phí')).toBeTruthy()
    expect(screen.queryByText('Không cần thu khoản ban đầu.')).toBeNull()
    expect(paymentCheckbox()).toBeNull()
    expect(submitButton()).toBeNull()
  })

  it('POST pending → đóng → mở lại: khóa "đang xử lý", không form; unmount/mount lại vẫn khóa', async () => {
    login(1005)
    const ui = render(<Harness appointmentId={null} />)
    await openAndSubmit(105, ui)
    ui.rerender(<Harness appointmentId={null} />) // đóng
    ui.rerender(<Harness appointmentId={105} />) // mở lại
    await resolveGets(105, view(105))
    expect(screen.getByText('Yêu cầu trước đang xử lý')).toBeTruthy()
    expect(submitButton()).toBeNull()
    expect(paymentCheckbox()).toBeNull()

    ui.unmount()
    const ui2 = render(<Harness appointmentId={105} />)
    await resolveGets(105, view(105))
    expect(screen.getByText('Yêu cầu trước đang xử lý')).toBeTruthy()
    expect(submitButton()).toBeNull()
    expect(h.posts.filter((p) => p.id === 105)).toHaveLength(1)

    // POST của phiên cũ thành công → phiên hiện tại GET lại → RECEIVED → điều hướng đúng phiếu một lần
    await settle(() => h.posts[0].d.resolve(received(105, 9105)))
    await resolveGets(105, received(105, 9105))
    expect(h.navigate).toHaveBeenCalledTimes(1)
    expect(h.navigate).toHaveBeenCalledWith({ to: '/medical-records/$id', params: { id: '9105' } })
    ui2.unmount()
  })

  it('GET cũ trả NOT_RECEIVED muộn không hạ kết quả đã xác định', async () => {
    login(1006)
    const ui = render(<Harness appointmentId={null} />)
    await openAndSubmit(106, ui)
    ui.rerender(<Harness appointmentId={null} />)
    ui.rerender(<Harness appointmentId={106} />) // GET khôi phục (A) đang chờ
    const staleGets = h.gets.filter((g) => g.id === 106 && !g.d.settled)
    expect(staleGets.length).toBeGreaterThan(0)
    // POST thành công trước khi GET (A) trả → GET mới (B)
    await settle(() => h.posts[0].d.resolve(received(106, 9106)))
    const fresh = h.gets.filter((g) => g.id === 106 && !g.d.settled && !staleGets.includes(g))
    expect(fresh.length).toBeGreaterThan(0)
    await settle(() => fresh.forEach((g) => g.d.resolve(received(106, 9106))))
    expect(h.navigate).toHaveBeenCalledTimes(1)
    // GET (A) cũ về muộn với NOT_RECEIVED
    await settle(() => staleGets.forEach((g) => g.d.resolve(view(106))))
    expect(h.navigate).toHaveBeenCalledTimes(1)
    expect(submitButton()).toBeNull()
    expect(paymentCheckbox()).toBeNull()
  })

  it('HTTP không nhận diện (429 không mã): không mở khóa POST, cả sau khi đóng/mở lại', async () => {
    login(1007)
    const ui = render(<Harness appointmentId={null} />)
    await openAndSubmit(107, ui)
    await settle(() => h.posts[0].d.reject({ kind: 'http', status: 429, code: null, message: null }))
    await resolveGets(107, view(107))
    expect(screen.getByText('Chưa xác định được kết quả')).toBeTruthy()
    expect(submitButton()).toBeNull()
    ui.rerender(<Harness appointmentId={null} />)
    ui.rerender(<Harness appointmentId={107} />)
    await resolveGets(107, view(107))
    expect(screen.getByText('Chưa xác định được kết quả')).toBeTruthy()
    expect(submitButton()).toBeNull()
    expect(paymentCheckbox()).toBeNull()
    expect(h.posts.filter((p) => p.id === 107)).toHaveLength(1)
    // Kiểm tra lại: chỉ GET
    fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra lại' }))
    await resolveGets(107, received(107, 9107))
    expect(h.navigate).toHaveBeenCalledTimes(1)
    expect(h.navigate).toHaveBeenCalledWith({ to: '/medical-records/$id', params: { id: '9107' } })
    expect(h.posts.filter((p) => p.id === 107)).toHaveLength(1)
  })

  it('GET khôi phục sau mất mạng: RECEIVED → điều hướng đúng một lần', async () => {
    login(1008)
    const ui = render(<Harness appointmentId={null} />)
    await openAndSubmit(108, ui)
    await settle(() => h.posts[0].d.reject({ kind: 'no-response' }))
    await resolveGets(108, received(108, 9108))
    expect(h.navigate).toHaveBeenCalledTimes(1)
    expect(h.navigate).toHaveBeenCalledWith({ to: '/medical-records/$id', params: { id: '9108' } })
  })

  it('đổi tài khoản khi POST đang chờ: response cũ không cập nhật UI/không điều hướng tài khoản mới', async () => {
    login(1009)
    const ui = render(<Harness appointmentId={null} />)
    await openAndSubmit(109, ui)
    login(1010) // tài khoản khác trên cùng trang
    await resolveGets(109, view(109))
    // tài khoản mới không thừa hưởng trạng thái của tài khoản trước
    expect(screen.queryByText('Yêu cầu trước đang xử lý')).toBeNull()
    expect(paymentCheckbox()).toBeTruthy()
    expect((paymentCheckbox() as HTMLButtonElement).getAttribute('aria-checked')).toBe('false')
    const getsBefore = h.gets.length
    await settle(() => h.posts[0].d.resolve(received(109, 9109)))
    expect(h.navigate).not.toHaveBeenCalled()
    expect(h.gets.length).toBe(getsBefore)
    expect(submitButton()).toBeTruthy()
  })
})
