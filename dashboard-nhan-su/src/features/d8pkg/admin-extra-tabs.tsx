// Ba màn quản trị còn lại của D8-PKG: phân bổ bác sĩ, tạo phiên bản gói, điều chỉnh nguồn lực.
// Gọi qua D8PkgApi (route do B chốt); lỗi nghiệp vụ hiện nguyên mã, không có đường rơi về mock.
import { useState } from 'react'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { addDays, type PackageDto, type PackageStep, type ResourceDto, type StepType } from './lib'
import { DraftBadge, ErrorNotice } from './components/common'
import { mockToday, useD8Action, useD8Query } from './store'

const selectClass = 'rounded border bg-background px-2 py-1 text-sm'
const versionSelect = 'h-9 w-full rounded-md border bg-background px-2 text-sm'   // thẻ Phiên bản gói
const fieldClass = 'flex min-w-0 flex-col gap-1'
const fieldLabel = 'text-xs font-medium text-muted-foreground'
// Khung giờ nguồn lực: bắt đầu mỗi 30 phút trong giờ hoạt động (nháp, cùng OPEN_UNTIL của hợp đồng).
const BUCKETS = Array.from({ length: 18 }, (_, i) => {
  const m = 8 * 60 + i * 30
  return `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`
})
const STEP_TYPES: { value: StepType; label: string }[] = [
  { value: 'TIEP_NHAN', label: 'Tiếp nhận' },
  { value: 'SINH_HIEU', label: 'Sinh hiệu' },
  { value: 'XET_NGHIEM', label: 'Xét nghiệm' },
  { value: 'KHAM', label: 'Khám' },
  { value: 'KET_LUAN', label: 'Kết luận' },
]

const resourceLabel = (r: ResourceDto) => `${r.name} (${r.type === 'PHONG' ? 'phòng' : 'nhóm nhân lực'}${r.active ? '' : ', đã tắt'})`

// ------------------------------------------------------------------ phân bổ bác sĩ
interface AllocationLog {
  key: number
  text: string
}

export function AllocationTab() {
  const { run, error, busy } = useD8Action()
  const resources = useD8Query((api) => api.admin.resources())
  const groups = (resources.data ?? []).filter((r) => r.type === 'NHAN_LUC')
  const [doctorId, setDoctorId] = useState('')
  const [date, setDate] = useState(addDays(mockToday(), 1))
  const [time, setTime] = useState('08:00')
  const [resourceId, setResourceId] = useState('')
  const [log, setLog] = useState<AllocationLog[]>([])
  const doctor = Number(doctorId)
  const bucketStart = `${date} ${time}`
  const valid = Number.isInteger(doctor) && doctor > 0 && !!date
  const push = (text: string) => setLog((l) => [{ key: l.length + 1, text }, ...l].slice(0, 20))

  return (
    <div className='space-y-3' data-testid='d8-allocation'>
      <p className='text-sm text-muted-foreground'>
        Gán bác sĩ vào một nhóm nhân lực theo từng khung 30 phút. Bác sĩ đang thuộc nhóm khác ở khung đó phải gỡ trước (ADM_409_ALLOCATION_CONFLICT). Gỡ làm nhóm thiếu so với số lịch đã giữ sẽ bị từ chối (ADM_409_CAPACITY_BELOW_HELD).
      </p>
      <div className='flex flex-wrap items-end gap-2'>
        <label className='text-sm'>
          Mã bác sĩ
          <Input aria-label='Mã bác sĩ' className='ms-1 h-8 w-24' inputMode='numeric' value={doctorId} onChange={(e) => setDoctorId(e.target.value)} />
        </label>
        <label className='text-sm'>
          Ngày
          <Input aria-label='Ngày phân bổ' type='date' className='ms-1 h-8 w-40' value={date} onChange={(e) => setDate(e.target.value)} />
        </label>
        <label className='text-sm'>
          Khung giờ <DraftBadge />
          <select aria-label='Khung giờ phân bổ' className={`ms-1 ${selectClass}`} value={time} onChange={(e) => setTime(e.target.value)}>
            {BUCKETS.map((b) => (
              <option key={b} value={b}>
                {b}
              </option>
            ))}
          </select>
        </label>
        <label className='text-sm'>
          Nhóm nhân lực
          <select aria-label='Nhóm nhân lực' className={`ms-1 ${selectClass}`} value={resourceId} onChange={(e) => setResourceId(e.target.value)}>
            <option value=''>— chọn nhóm —</option>
            {groups.map((g) => (
              <option key={g.id} value={g.id}>
                {resourceLabel(g)}
              </option>
            ))}
          </select>
        </label>
        <Button
          size='sm'
          disabled={busy || !valid || !resourceId}
          onClick={async () => {
            const out = await run((api) => api.admin.setAllocation({ doctorId: doctor, bucketStart, resourceId: Number(resourceId) }), 'Đã phân bổ bác sĩ.')
            if (out !== undefined) push(`Phân bổ BS ${doctor} → ${groups.find((g) => g.id === Number(resourceId))?.name ?? resourceId} lúc ${bucketStart}`)
          }}
        >
          Phân bổ
        </Button>
        <Button
          size='sm'
          variant='outline'
          disabled={busy || !valid}
          onClick={async () => {
            await run((api) => api.admin.removeAllocation(doctor, bucketStart), 'Đã gỡ phân bổ (nếu có).')
            push(`Gỡ phân bổ BS ${doctor} lúc ${bucketStart}`)
          }}
        >
          Gỡ phân bổ
        </Button>
      </div>
      <ErrorNotice error={error ?? resources.error} />
      <div className='text-sm'>
        <strong>Thao tác trong phiên này</strong> (backend chưa có API liệt kê phân bổ, nên không xem được phân bổ cũ):
        {log.length === 0 ? <p className='text-muted-foreground'>Chưa có.</p> : null}
        <ul className='list-disc ps-5' data-testid='d8-allocation-log'>
          {log.map((l) => (
            <li key={l.key}>{l.text}</li>
          ))}
        </ul>
      </div>
    </div>
  )
}

// ------------------------------------------------------------------ tạo phiên bản gói
interface StepRow {
  order: number
  type: StepType
  name: string
  required: boolean
  roomId: string
  staffId: string
  labServiceId: string
  offset: string
  duration: string
  prereq: string // các số thứ tự, cách nhau bằng dấu phẩy
}

const rowsOf = (pkg: PackageDto): StepRow[] =>
  [...pkg.steps]
    .sort((a, b) => a.order - b.order)
    .map((s) => ({
      order: s.order,
      type: s.type,
      name: s.name,
      required: s.required,
      roomId: s.resourceId != null ? String(s.resourceId) : '',
      staffId: s.staffGroupId != null ? String(s.staffGroupId) : '',
      labServiceId: s.labServiceId != null ? String(s.labServiceId) : '',
      offset: String(s.offsetMinutes),
      duration: String(s.durationMinutes),
      prereq: s.prerequisiteStepIds
        .map((id) => pkg.steps.find((x) => x.id === id)?.order)
        .filter((o): o is number => o !== undefined)
        .join(','),
    }))

/** Kiểm trên giao diện trước khi gửi; backend vẫn kiểm lại (ADM_400_*). Trả về thông báo lỗi hoặc null. */
function validateVersionRows(price: string, rows: StepRow[]): string | null {
  if (!(Number(price) > 0)) return 'Giá phải lớn hơn 0.'
  if (rows.length === 0) return 'Cần ít nhất một bước.'
  const orders = new Set<number>()
  for (const r of rows) {
    if (!r.name.trim()) return `Bước ${r.order}: thiếu tên.`
    if (orders.has(r.order)) return `Số thứ tự ${r.order} bị trùng.`
    orders.add(r.order)
    if (r.type === 'XET_NGHIEM' && !(Number(r.labServiceId) > 0)) return `Bước ${r.order} (xét nghiệm): cần mã dịch vụ xét nghiệm.`
    if (!(Number(r.duration) > 0) || Number(r.offset) < 0 || Number.isNaN(Number(r.offset))) return `Bước ${r.order}: thời lượng phải > 0 và độ lệch ≥ 0.`
  }
  for (const r of rows) {
    for (const p of parsePrereq(r.prereq)) {
      if (p === r.order || !orders.has(p)) return `Bước ${r.order}: tiên quyết "${p}" không tồn tại hoặc trỏ về chính nó.`
    }
  }
  return null
}
const parsePrereq = (s: string): number[] =>
  s
    .split(',')
    .map((x) => x.trim())
    .filter(Boolean)
    .map(Number)

/** Dòng nhập → yêu cầu; id cục bộ của mỗi bước = số thứ tự, adapter đổi thành prerequisiteOrders (B chốt). */
function toVersionRequest(price: string, rows: StepRow[]) {
  return {
    price: Number(price),
    steps: rows.map(
      (r): PackageStep => ({
        id: r.order,
        order: r.order,
        type: r.type,
        name: r.name.trim(),
        required: r.required,
        roomNumber: null,
        roomName: null,
        offsetMinutes: Number(r.offset),
        durationMinutes: Number(r.duration),
        prerequisiteStepIds: parsePrereq(r.prereq),
        resourceId: r.roomId ? Number(r.roomId) : null,
        staffGroupId: r.staffId ? Number(r.staffId) : null,
        labServiceId: r.type === 'XET_NGHIEM' ? Number(r.labServiceId) : null,
      }),
    ),
  }
}

export function VersionTab() {
  const { run, error, busy } = useD8Action()
  const packages = useD8Query((api) => api.getPackages())
  const resources = useD8Query((api) => api.admin.resources())
  const [packageId, setPackageId] = useState<number | null>(null)
  const [draft, setDraft] = useState<{ forId: number; forVersion: number; price: string; rows: StepRow[] } | null>(null)
  const list = packages.data ?? []
  const pkg = list.find((p) => p.id === (packageId ?? list[0]?.id))
  const rooms = (resources.data ?? []).filter((r) => r.type === 'PHONG')
  const groups = (resources.data ?? []).filter((r) => r.type === 'NHAN_LUC')
  // Bản nháp gắn với gói và phiên bản đã nạp; gói đổi phiên bản (do tạo mới hoặc người khác) thì nạp lại từ bản hiện hành.
  const current = pkg && draft && draft.forId === pkg.id && draft.forVersion === pkg.versionId ? draft : null
  const price = current?.price ?? (pkg ? String(pkg.price) : '')
  const rows = current?.rows ?? (pkg ? rowsOf(pkg) : [])
  const update = (nextPrice: string, nextRows: StepRow[]) => pkg && setDraft({ forId: pkg.id, forVersion: pkg.versionId, price: nextPrice, rows: nextRows })
  const patch = (i: number, p: Partial<StepRow>) => update(price, rows.map((r, j) => (j === i ? { ...r, ...p } : r)))
  const problem = pkg ? validateVersionRows(price, rows) : 'Chọn gói.'

  return (
    <div className='space-y-4' data-testid='d8-version'>
      <ErrorNotice error={error ?? packages.error ?? resources.error} />
      <div className='flex flex-wrap items-end gap-x-6 gap-y-3 rounded-lg border bg-card p-4 shadow-xs'>
        <label className={fieldClass}>
          <span className={fieldLabel}>Gói</span>
          <select aria-label='Gói tạo phiên bản' className={`min-w-64 ${versionSelect}`} value={pkg?.id ?? ''} onChange={(e) => setPackageId(Number(e.target.value))}>
            {list.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        </label>
        {pkg ? (
          <>
            <label className={fieldClass}>
              <span className={fieldLabel}>
                Giá (đ)
              </span>
              <Input aria-label='Giá phiên bản mới' className='h-9 w-36' inputMode='numeric' value={price} onChange={(e) => update(e.target.value, rows)} />
            </label>
            <Badge variant='outline' className='mb-1'>
              Phiên bản hiện hành #{pkg.versionId}
            </Badge>
          </>
        ) : null}
      </div>
      {pkg ? (
        <>
          <div className='space-y-3'>
            {rows.map((r, i) => (
              <div key={r.order} className='space-y-3 rounded-lg border bg-card p-4 text-sm shadow-xs' data-testid='d8-version-step'>
                <div className='flex flex-wrap items-center gap-3'>
                  <span className='flex size-7 shrink-0 items-center justify-center rounded-full bg-primary text-xs font-semibold text-primary-foreground'>{r.order}</span>
                  <Input aria-label={`Tên bước ${r.order}`} className='h-9 min-w-48 flex-1' placeholder='Tên bước' value={r.name} onChange={(e) => patch(i, { name: e.target.value })} />
                  <label className='flex items-center gap-2'>
                    <input type='checkbox' aria-label={`Bắt buộc bước ${r.order}`} checked={r.required} onChange={(e) => patch(i, { required: e.target.checked })} />
                    Bắt buộc
                  </label>
                </div>
                <div className='grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6'>
                  <label className={fieldClass}>
                    <span className={fieldLabel}>Loại</span>
                    <select aria-label={`Loại bước ${r.order}`} className={versionSelect} value={r.type} onChange={(e) => patch(i, { type: e.target.value as StepType })}>
                      {STEP_TYPES.map((t) => (
                        <option key={t.value} value={t.value}>
                          {t.label}
                        </option>
                      ))}
                    </select>
                  </label>
                  <label className={fieldClass}>
                    <span className={fieldLabel}>Phòng</span>
                    <select aria-label={`Phòng bước ${r.order}`} className={versionSelect} value={r.roomId} onChange={(e) => patch(i, { roomId: e.target.value })}>
                      <option value=''>—</option>
                      {rooms.map((x) => (
                        <option key={x.id} value={x.id}>
                          {x.name}
                        </option>
                      ))}
                    </select>
                  </label>
                  <label className={fieldClass}>
                    <span className={fieldLabel}>Nhóm nhân lực</span>
                    <select aria-label={`Nhóm nhân lực bước ${r.order}`} className={versionSelect} value={r.staffId} onChange={(e) => patch(i, { staffId: e.target.value })}>
                      <option value=''>—</option>
                      {groups.map((x) => (
                        <option key={x.id} value={x.id}>
                          {x.name}
                        </option>
                      ))}
                    </select>
                  </label>
                  {r.type === 'XET_NGHIEM' ? (
                    <label className={fieldClass}>
                      <span className={fieldLabel}>Mã DV xét nghiệm</span>
                      <Input aria-label={`Mã dịch vụ xét nghiệm bước ${r.order}`} className='h-9' inputMode='numeric' value={r.labServiceId} onChange={(e) => patch(i, { labServiceId: e.target.value })} />
                    </label>
                  ) : null}
                  <label className={fieldClass}>
                    <span className={fieldLabel}>Lệch (phút)</span>
                    <Input aria-label={`Độ lệch bước ${r.order}`} className='h-9' inputMode='numeric' value={r.offset} onChange={(e) => patch(i, { offset: e.target.value })} />
                  </label>
                  <label className={fieldClass}>
                    <span className={fieldLabel}>Kéo dài (phút)</span>
                    <Input aria-label={`Thời lượng bước ${r.order}`} className='h-9' inputMode='numeric' value={r.duration} onChange={(e) => patch(i, { duration: e.target.value })} />
                  </label>
                  <label className={fieldClass}>
                    <span className={fieldLabel}>Tiên quyết</span>
                    <Input aria-label={`Tiên quyết bước ${r.order}`} className='h-9' placeholder='vd 1,2' value={r.prereq} onChange={(e) => patch(i, { prereq: e.target.value })} />
                  </label>
                </div>
              </div>
            ))}
          </div>
          {problem ? (
            <p className='text-sm text-destructive' data-testid='d8-version-problem'>
              {problem}
            </p>
          ) : null}
          <Button className='w-fit' disabled={busy || !!problem} onClick={() => run((api) => api.admin.createVersion(pkg.id, toVersionRequest(price, rows)), 'Đã tạo phiên bản mới của gói.')}>
            Tạo phiên bản mới
          </Button>
        </>
      ) : null}
    </div>
  )
}

// ------------------------------------------------------------------ điều chỉnh nguồn lực cho lịch đã đặt
export function AdjustTab() {
  const { run, error, busy } = useD8Action()
  const appointments = useD8Query((api) => api.listAppointments({ status: 'DA_XAC_NHAN' }))
  const packages = useD8Query((api) => api.getPackages())
  const resources = useD8Query((api) => api.admin.resources())
  const [appointmentId, setAppointmentId] = useState('')
  const [stepId, setStepId] = useState('')
  const [newResourceId, setNewResourceId] = useState('')
  const [reason, setReason] = useState('')
  const appt = (appointments.data ?? []).find((a) => a.id === Number(appointmentId))
  const pkg = appt ? (packages.data ?? []).find((p) => p.id === appt.healthPlanId) : undefined
  // Chưa có API lấy bước của phiên bản cũ: chỉ cho chọn bước khi lịch đặt đúng phiên bản hiện hành của gói.
  const versionMismatch = !!appt && !!pkg && appt.packageVersionId !== pkg.versionId
  const steps = pkg && !versionMismatch ? pkg.steps.filter((s) => s.resourceId != null || s.staffGroupId != null) : []
  const targets = (resources.data ?? []).filter((r) => r.active)
  const ready = !!appt && !versionMismatch && !!stepId && !!newResourceId && reason.trim().length > 0

  return (
    <div className='space-y-3' data-testid='d8-adjust'>
      <p className='text-sm text-muted-foreground'>
        Xử lý lịch đã xác nhận bị thiếu nguồn lực: chọn nguồn lực thay thế tương đương và ghi lý do (chỉ quản trị viên). Lịch đã tiếp nhận hoặc đã hủy sẽ bị từ chối (ADM_409_ADJUST_STATE).
      </p>
      <ErrorNotice error={error ?? appointments.error ?? packages.error ?? resources.error} />
      <div className='flex flex-wrap items-end gap-2'>
        <label className='text-sm'>
          Lịch đã xác nhận
          <select
            aria-label='Lịch cần điều chỉnh'
            className={`ms-1 ${versionSelect}`}
            value={appointmentId}
            onChange={(e) => {
              setAppointmentId(e.target.value)
              setStepId('')
            }}
          >
            <option value=''>— chọn lịch —</option>
            {(appointments.data ?? []).map((a) => (
              <option key={a.id} value={a.id}>
                #{a.id} · {a.date} {a.time.slice(0, 5)} · {a.patientName} · {a.packageName}
              </option>
            ))}
          </select>
        </label>
        <label className='text-sm'>
          Bước
          <select aria-label='Bước cần đổi nguồn lực' className={`ms-1 ${versionSelect}`} value={stepId} onChange={(e) => setStepId(e.target.value)} disabled={steps.length === 0}>
            <option value=''>— chọn bước —</option>
            {steps.map((s) => (
              <option key={s.id} value={s.id}>
                {s.order}. {s.name}
              </option>
            ))}
          </select>
        </label>
        <label className='text-sm'>
          Nguồn lực thay thế
          <select aria-label='Nguồn lực thay thế' className={`ms-1 ${versionSelect}`} value={newResourceId} onChange={(e) => setNewResourceId(e.target.value)}>
            <option value=''>— chọn nguồn lực —</option>
            {targets.map((r) => (
              <option key={r.id} value={r.id}>
                {resourceLabel(r)}
              </option>
            ))}
          </select>
        </label>
        <Input aria-label='Lý do điều chỉnh' className='h-8 w-64' placeholder='Lý do (bắt buộc)' value={reason} onChange={(e) => setReason(e.target.value)} />
        <Button
          size='sm'
          disabled={busy || !ready}
          onClick={async () => {
            const out = await run((api) => api.admin.adjustResource(Number(appointmentId), { stepId: Number(stepId), newResourceId: Number(newResourceId), reason: reason.trim() }), 'Đã điều chỉnh nguồn lực.')
            if (out) {
              setReason('')
              setStepId('')
            }
          }}
        >
          Điều chỉnh
        </Button>
      </div>
      {versionMismatch ? (
        <p className='text-sm text-destructive' data-testid='d8-adjust-version'>
          Lịch này đặt theo phiên bản gói #{appt?.packageVersionId}, khác phiên bản hiện hành #{pkg?.versionId}. Chưa có API trả bước của phiên bản cũ nên không chọn được bước ở đây.
        </p>
      ) : null}
      {appt && !pkg && !packages.error ? <p className='text-sm text-muted-foreground'>Không tìm thấy gói của lịch này.</p> : null}
    </div>
  )
}
