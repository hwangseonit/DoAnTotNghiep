import { useState } from 'react'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { can, type AppointmentDto, type ReceptionResult } from './lib'
import { DraftBanner, ErrorNotice, MockToolbar, RoleGate, StatusBadge, money } from './components/common'
import { StepList } from './components/step-list'
import { mockToday, useActor, useD8Action, useD8Query } from './store'

/** Lễ tân/quản trị: tiếp nhận lịch gói đúng ngày hẹn (thu tiền mặt tại quầy), hủy trước tiếp nhận, xem tiến trình. */
export function ReceptionPage() {
  const actor = useActor()
  const { run, error, busy, clearError } = useD8Action()
  const [paid, setPaid] = useState<Record<number, boolean>>({})
  const [reason, setReason] = useState<Record<number, string>>({})
  const [openRecord, setOpenRecord] = useState<number | null>(null)
  const list = useD8Query((api) => api.listAppointments(), [actor.userId])
  const record = useD8Query<ReceptionResult | null>((api) => (openRecord ? api.getReception(openRecord) : Promise.resolve(null)), [openRecord, actor.userId])
  // Hiện đủ mọi trạng thái (kể cả đã hủy): backend không trả cancelReason trong phản hồi lịch nên không dùng nó để lọc.
  const rows: AppointmentDto[] = list.data ?? []
  const today = mockToday()

  return (
    <div className='space-y-4' data-testid='d8-reception'>
      <DraftBanner />
      <MockToolbar />
      <RoleGate action='VIEW_ALL_APPOINTMENTS' role={actor.role}>
        <Card>
          <CardHeader>
            <CardTitle>Tiếp nhận lịch khám gói</CardTitle>
          </CardHeader>
          <CardContent className='space-y-3'>
            <ErrorNotice error={error ?? list.error} />
            {rows.length === 0 ? <p className='text-sm text-muted-foreground'>Chưa có lịch nào. Đặt lịch ở web bệnh nhân hoặc dùng vai trò Lễ tân/Quản trị.</p> : null}
            {rows.map((a) => {
              const isToday = a.date === today
              return (
                <div key={a.id} className='rounded-md border p-3' data-appointment-id={a.id}>
                  <div className='flex flex-wrap items-center gap-2'>
                    <strong>#{a.id}</strong>
                    <span>{a.patientName}</span>
                    <span>· {a.packageName}</span>
                    <span>
                      · {a.date} {a.time.slice(0, 5)}
                    </span>
                    <span>· {money(a.lockedPrice)}</span>
                    <StatusBadge status={a.status} />
                  </div>
                  {a.status === 'DA_XAC_NHAN' ? (
                    <div className='mt-2 flex flex-wrap items-center gap-3'>
                      {can(actor.role, 'RECEIVE') ? (
                        <>
                          <Label className='flex items-center gap-2'>
                            <Checkbox checked={paid[a.id] ?? false} onCheckedChange={(v) => setPaid({ ...paid, [a.id]: v === true })} aria-label={`Đã thu tiền lịch ${a.id}`} />
                            Đã thu đủ {money(a.lockedPrice)} tại quầy
                          </Label>
                          <Button
                            size='sm'
                            disabled={busy}
                            onClick={async () => {
                              const res = await run((api) => api.receive(a.id, { paymentCollected: paid[a.id] === true }), 'Đã tiếp nhận.')
                              if (res?.appointmentId != null) setOpenRecord(res.appointmentId)
                            }}
                          >
                            Tiếp nhận
                          </Button>
                          {!isToday ? <span className='text-xs text-muted-foreground'>Chỉ tiếp nhận đúng ngày hẹn ({a.date}).</span> : null}
                        </>
                      ) : null}
                      {can(actor.role, 'CANCEL') ? (
                        <>
                          <Input
                            aria-label={`Lý do hủy lịch ${a.id}`}
                            className='h-8 w-52'
                            placeholder='Lý do hủy (bắt buộc với lễ tân)'
                            value={reason[a.id] ?? ''}
                            onChange={(e) => setReason({ ...reason, [a.id]: e.target.value })}
                          />
                          <Button size='sm' variant='outline' disabled={busy} onClick={() => run((api) => api.cancel(a.id, { reason: reason[a.id] }), 'Đã hủy lịch.')}>
                            Hủy lịch
                          </Button>
                        </>
                      ) : null}
                    </div>
                  ) : null}
                  {a.status === 'HOAN_THANH' ? (
                    <Button
                      size='sm'
                      variant='link'
                      onClick={() => {
                        clearError()
                        setOpenRecord(a.id) // mã LỊCH: backend không trả recordId trong phản hồi lịch
                      }}
                    >
                      Xem tiến trình phiếu
                    </Button>
                  ) : null}
                  {a.cancelReason ? <p className='text-xs text-muted-foreground'>Lý do hủy: {a.cancelReason}</p> : null}
                </div>
              )
            })}
          </CardContent>
        </Card>
        {record.data ? (
          <Card>
            <CardHeader>
              <CardTitle>Tiến trình phiếu</CardTitle>
            </CardHeader>
            <CardContent>
              <StepList
                record={record.data}
                role={actor.role}
                busy={busy}
                error={error}
                onStep={(step, action, note) => run((api) => api.stepCommand(record.data!.recordId, step.stepId, action, { expectedVersion: step.version, note }))}
                onPayExtra={(i) => run((api) => api.payExtra(record.data!.recordId, i), 'Đã thu khoản phát sinh.')}
              />
            </CardContent>
          </Card>
        ) : null}
      </RoleGate>
    </div>
  )
}
