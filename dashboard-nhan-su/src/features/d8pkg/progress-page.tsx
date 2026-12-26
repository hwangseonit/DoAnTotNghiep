import { useEffect, useState } from 'react'
import { Link } from '@tanstack/react-router'
import { format } from 'date-fns'
import { CalendarDays, RotateCcw } from 'lucide-react'
import { fetchServices, type Service } from '@/features/medical-records/api/lab-orders'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { can } from './lib'
import { DraftBanner, ErrorNotice, MockToolbar, RoleGate } from './components/common'
import { StepList } from './components/step-list'
import { PackageConclusion } from './components/package-conclusion'
import { isHttpMode, refreshD8, useActor, useD8Action, useD8Query } from './store'
import { useLivePackageProgress } from './use-live-package-progress'

const today = () => format(new Date(), 'yyyy-MM-dd')

/** Bác sĩ (và lễ tân/quản trị) xem và thao tác các bước của phiếu gói; bác sĩ hoàn tất phiếu khi đủ bước bắt buộc. */
export function ProgressPage({ appointmentId }: { appointmentId?: number } = {}) {
  const actor = useActor()
  const { run, error, busy } = useD8Action()
  const [extra, setExtra] = useState({ name: '', fee: '' })
  const [date, setDate] = useState(today)
  const [conclusionRecord, setConclusionRecord] = useState<number | null>(null)
  const receivedAppointmentId = can(actor.role, 'VIEW_ALL_APPOINTMENTS') ? appointmentId : undefined
  // Quay lại tab/màn này (từ màn Khám bệnh) thì tải lại trạng thái phiếu.
  useEffect(() => {
    const onVisible = () => document.visibilityState === 'visible' && refreshD8()
    window.addEventListener('focus', refreshD8)
    document.addEventListener('visibilitychange', onVisible)
    return () => {
      window.removeEventListener('focus', refreshD8)
      document.removeEventListener('visibilitychange', onVisible)
    }
  }, [])
  const records = useD8Query(async (api) => {
    if (receivedAppointmentId == null) return api.listRecords({ date })
    const record = await api.getReception(receivedAppointmentId)
    return record?.appointmentId === receivedAppointmentId && record.steps.length > 0 ? [record] : []
  }, [actor.userId, date, receivedAppointmentId])
  useLivePackageProgress(records.data ?? [], can(actor.role, 'VIEW_ALL_APPOINTMENTS') ? actor.userId : null)

  return (
    <div className='space-y-5' data-testid='d8-progress'>
      <DraftBanner />
      <MockToolbar />
      <RoleGate action='VIEW_PROGRESS' role={actor.role}>
        <h2 className='text-2xl font-bold tracking-tight'>Tiến trình gói khám</h2>
        <div className='flex flex-wrap items-center gap-2 sm:justify-end sm:gap-3'>
          {receivedAppointmentId != null ? (
            <Button asChild size='sm' variant='outline'>
              <Link to='/d8pkg/progress'>Xem danh sách phiếu gói</Link>
            </Button>
          ) : (
            <label className='flex items-center gap-2 text-sm font-medium text-muted-foreground'>
              <CalendarDays aria-hidden className='size-4 shrink-0 text-primary' />
              Ngày khám
              <Input aria-label='Ngày khám của phiếu' type='date' className='h-9 w-40 text-foreground sm:w-[220px]' value={date} onChange={(e) => setDate(e.target.value || today())} />
            </label>
          )}
          {receivedAppointmentId == null && (
            <Button size='sm' variant='outline' onClick={() => setDate(today())}>
              <RotateCcw aria-hidden className='size-4' />
              Đặt lại
            </Button>
          )}
          <Button size='sm' variant='outline' onClick={refreshD8}>
            Tải lại
          </Button>
        </div>
        <ErrorNotice error={records.error} />
        {!records.loading && !records.error && (records.data ?? []).length === 0 ? (
          <p className='rounded-lg border bg-card/40 px-4 py-10 text-center text-sm text-muted-foreground'>
            {receivedAppointmentId == null ? 'Chưa có phiếu nào cho ngày này.' : 'Chưa có phiếu gói cho lịch hẹn này.'}
          </p>
        ) : null}
        {(records.data ?? []).map((record) => {
          // Dữ liệu tiến trình cũ không có trường room. Với DTO mới, server chọn bước khám/kết luận cuối theo thứ tự.
          const enhanced = isHttpMode() && record.steps.some((step) => step.room !== undefined)
          const clinicalSteps = enhanced ? record.steps.filter((step) => step.type === 'KHAM' || step.type === 'KET_LUAN') : []
          // Backend xác định DUY NHẤT bước kết luận theo phiên bản (conclusionStepId); chỉ khi thiếu mới chọn bước cuối theo thứ tự.
          const finalStep = (record.conclusionStepId != null ? record.steps.find((step) => step.stepId === record.conclusionStepId) : undefined)
            ?? clinicalSteps[clinicalSteps.length - 1]
          const showConclusion = !!finalStep && actor.role === 'BAC_SI' && conclusionRecord === record.recordId
          const canAddExtra = can(actor.role, 'COMPLETE_RECORD') && record.recordStatus !== 'HOAN_THANH' &&
            (!enhanced || clinicalSteps.some((step) => step.performedById === actor.userId))
          return (
          <Card key={record.recordId} data-record-id={record.recordId}>
            <CardHeader>
              <div className='flex flex-wrap items-center gap-2'>
                <CardTitle>{record.appointmentId == null ? `Phiếu ${record.recordCode}` : `Lịch #${record.appointmentId}`}</CardTitle>
                <Badge variant='outline'>{record.appointmentId == null ? 'Đến trực tiếp' : 'Có hẹn'}</Badge>
              </div>
            </CardHeader>
            <CardContent className='min-w-0 space-y-4'>
              {record.steps.length === 0 ? (
                <p className='rounded-md border bg-muted/30 px-3 py-2 text-sm text-muted-foreground'>
                  Phiếu này chưa có dữ liệu tiến trình từng bước. Tiếp tục xử lý tại mục Phiếu khám hoặc Khám bệnh.
                </p>
              ) : null}
              <StepList
                record={record}
                role={actor.role}
                busy={busy}
                error={error}
                onStep={(step, action, note) => run((api) => api.stepCommand(record.recordId, step.stepId, action, { expectedVersion: step.version, note }))}
                onComplete={() => run((api) => api.completeRecord(record.recordId), 'Đã hoàn tất phiếu.')}
                completeSlot={enhanced ? (finalStep ? (
                  <Button size='sm' variant='outline' onClick={() => setConclusionRecord(showConclusion ? null : record.recordId)}>
                    {showConclusion ? 'Đóng kết quả và kết luận' : 'Xem kết quả và kết luận'}
                  </Button>
                ) : null) : isHttpMode() ? <ExamLink recordId={record.recordId} /> : undefined}
                conclusionStepId={finalStep?.stepId}
                renderLabAction={enhanced ? (step) => actor.role === 'BAC_SI' && step.performedById === actor.userId && step.labOrderId != null ? (
                  <Button asChild size='sm' variant='outline'>
                    <Link to='/lab-orders/$id' params={{ id: String(step.labOrderId) }}>Mở chỉ định</Link>
                  </Button>
                ) : null : undefined}
                onPayExtra={(i) => run((api) => api.payExtra(record.recordId, i), 'Đã thu khoản phát sinh.')}
              />
              {enhanced && actor.role === 'BAC_SI' && record.steps.some((step) => step.type === 'XET_NGHIEM') ? (
                <Link to='/lab-orders' className='text-sm text-primary underline'>Mở hàng đợi chỉ định xét nghiệm</Link>
              ) : null}
              {showConclusion ? <PackageConclusion key={`${actor.userId}:${record.recordId}`} record={record} userId={actor.userId} /> : null}
              {canAddExtra ? (
                isHttpMode() ? (
                  <ExtraLabForm
                    busy={busy}
                    onAdd={(svc) => run((api) => api.addExtra(record.recordId, { name: svc.name, fee: svc.price, healthPlanId: svc.id }), 'Đã thêm chỉ định phát sinh (thu riêng ở lễ tân).')}
                  />
                ) : (
                  <div className='flex flex-wrap items-center gap-2'>
                    <Input aria-label='Tên dịch vụ phát sinh' className='h-8 w-48' placeholder='Dịch vụ phát sinh' value={extra.name} onChange={(e) => setExtra({ ...extra, name: e.target.value })} />
                    <Input aria-label='Giá dịch vụ phát sinh' className='h-8 w-28' placeholder='Giá' inputMode='numeric' value={extra.fee} onChange={(e) => setExtra({ ...extra, fee: e.target.value })} />
                    <Button
                      size='sm'
                      variant='outline'
                      disabled={busy || !extra.name || !Number(extra.fee)}
                      onClick={async () => {
                        await run((api) => api.addExtra(record.recordId, { name: extra.name, fee: Number(extra.fee) }), 'Đã thêm dịch vụ phát sinh (thu riêng).')
                        setExtra({ name: '', fee: '' })
                      }}
                    >
                      Thêm dịch vụ phát sinh
                    </Button>
                  </div>
                )
              ) : null}
            </CardContent>
          </Card>
          )
        })}
      </RoleGate>
    </div>
  )
}

/** Hoàn tất phiếu gói ở màn Khám bệnh hiện có (nhập nội dung khám, kiểm chỉ định); quay lại thì trang này tải lại trạng thái. */
function ExamLink({ recordId }: { recordId: number }) {
  return (
    <div className='flex flex-wrap items-center gap-2 text-sm' data-testid='d8-exam-link'>
      <Button asChild size='sm'>
        <Link to='/doctor-medical-records/examine/$id' params={{ id: String(recordId) }} search={{ returnTo: 'd8pkg-progress' }}>
          Mở màn Khám bệnh để nhập nội dung và hoàn tất
        </Link>
      </Button>
      <span className='text-muted-foreground'>Hoàn tất phiếu thực hiện ở màn Khám bệnh; quay lại đây để xem trạng thái mới.</span>
    </div>
  )
}

// Dịch vụ xét nghiệm có thể thêm làm chỉ định phát sinh: cùng bộ lọc với tab Chỉ định ở màn Khám bệnh.
const isLabService = (s: Service) => s.type !== 'CHUYEN_KHOA' && s.type !== 'DICH_VU' && s.type !== 'KHAM_BENH' && s.code !== 'KB001'

/** Chế độ HTTP: chỉ định phát sinh qua luồng chỉ định hiện có (POST /lab-orders); chỉ xét nghiệm (dịch vụ khác chưa được B kiểm). */
function ExtraLabForm({ busy, onAdd }: { busy: boolean; onAdd: (svc: Service) => Promise<unknown> | void }) {
  const [services, setServices] = useState<Service[] | null>(null)
  const [picked, setPicked] = useState('')
  useEffect(() => {
    let alive = true
    fetchServices().then((list) => alive && setServices(list.filter(isLabService)))
    return () => {
      alive = false
    }
  }, [])
  const svc = (services ?? []).find((s) => String(s.id) === picked)
  return (
    <div className='flex flex-wrap items-center gap-2' data-testid='d8-extra-lab'>
      <select aria-label='Dịch vụ xét nghiệm phát sinh' className='rounded border bg-background px-2 py-1 text-sm' value={picked} onChange={(e) => setPicked(e.target.value)}>
        <option value=''>{services === null ? 'Đang tải dịch vụ…' : '— chọn xét nghiệm phát sinh —'}</option>
        {(services ?? []).map((s) => (
          <option key={s.id} value={s.id}>
            {s.name} — {s.price.toLocaleString('vi-VN')} đ
          </option>
        ))}
      </select>
      <Button
        size='sm'
        variant='outline'
        disabled={busy || !svc}
        onClick={async () => {
          if (!svc) return
          await onAdd(svc)
          setPicked('')
        }}
      >
        Thêm chỉ định phát sinh
      </Button>
      {services !== null && services.length === 0 ? <span className='text-xs text-muted-foreground'>Không có dịch vụ xét nghiệm nào (hoặc không tải được danh sách).</span> : null}
    </div>
  )
}
