import { useState, type ReactNode } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { can, stepAction, type ReceptionResult, type Role, type StepAction, type StepProgressDto } from '../lib'
import { ErrorNotice, StepStateBadge, money, RECORD_LABEL } from './common'

interface Props {
  record: ReceptionResult
  role: Role
  busy?: boolean
  error: { code: string; message: string; hint?: string } | null
  onStep: (step: StepProgressDto, action: StepAction, note?: string) => void
  onComplete?: () => void
  onPayExtra?: (index: number) => void
  /** Thay nút "Hoàn tất phiếu" (chế độ HTTP: hoàn tất ở màn Khám bệnh, nơi nhập nội dung khám). */
  completeSlot?: ReactNode
  conclusionStepId?: number
  renderLabAction?: (step: StepProgressDto) => ReactNode
}

const BLOCK_TEXT: Record<string, string> = {
  STEP_403_FORBIDDEN: 'Bạn không có quyền thao tác bước này (khác khoa/phòng hoặc bước đã giao cho người khác).',
}

/**
 * Tiến trình các bước của một phiếu. Chế độ backend: nút theo `step.permissions` do server trả (cùng quy tắc với API bước và API
 * xét nghiệm); chưa có (mock/backend cũ) thì theo ma trận vai trò. Lý do chặn hiện rõ thay vì nút im lặng.
 */
export function StepList({ record, role, busy, error, onStep, onComplete, onPayExtra, completeSlot, conclusionStepId, renderLabAction }: Props) {
  const [skipNote, setSkipNote] = useState<Record<number, string>>({})
  const serviceSteps = record.steps.filter((step) => step.type === 'XET_NGHIEM' || step.type === 'KHAM' || step.type === 'KET_LUAN')
  const completedServices = serviceSteps.filter((step) => step.state === 'HOAN_THANH').length
  const skippedServices = serviceSteps.filter((step) => step.state === 'BO_QUA').length
  return (
    <div className='space-y-3' data-testid='d8-step-list'>
      <div className='flex flex-wrap items-center gap-2 text-sm'>
        <strong>Phiếu {record.recordCode}</strong>
        <span>· {RECORD_LABEL[record.recordStatus]}</span>
        <span>· Hóa đơn {record.invoice.code}: {money(record.invoice.total)} (còn phải thu {money(record.invoice.due)})</span>
      </div>
      {serviceSteps.length > 0 ? (
        <p role='status' className='text-sm font-medium'>
          Đã hoàn thành {completedServices}/{serviceSteps.length} dịch vụ
          {skippedServices > 0 ? ` · Bỏ qua ${skippedServices}` : null}
        </p>
      ) : null}
      <ol className='divide-y rounded-lg border bg-card'>
        {record.steps.map((step) => {
          const action = stepAction(step.type)
          const perm = step.permissions
          const allowed = perm ? perm.canStart || perm.canComplete || perm.canSkip : action ? can(role, action) : false
          const canStartBtn = perm ? perm.canStart : true
          const canCompleteBtn = perm ? perm.canComplete : true
          const canSkipBtn = perm ? perm.canSkip : can(role, 'SKIP_OPTIONAL')
          const done = step.state === 'HOAN_THANH' || step.state === 'BO_QUA'
          const hasSeparateAction = step.stepId === conclusionStepId || step.conclusion === true || (step.type === 'XET_NGHIEM' && !!renderLabAction)
          return (
            <li key={step.stepId} className='px-4 py-3' data-step-type={step.type}>
              <div className='grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-1.5 lg:grid-cols-[minmax(0,1fr)_8rem_minmax(0,1.4fr)_minmax(0,1fr)]'>
                <div className='min-w-0 break-words text-sm font-medium'>
                  {step.order}. {step.name}
                  {!step.required ? <span className='ml-1 text-xs font-normal text-muted-foreground'>(không bắt buộc)</span> : null}
                </div>
                <div><StepStateBadge step={step} /></div>
                <div className='col-span-2 min-w-0 break-words text-sm text-muted-foreground lg:col-span-1'>{step.room && `Phòng ${step.room}`}</div>
                <div className='col-span-2 min-w-0 break-words text-sm text-muted-foreground lg:col-span-1'>{step.performedBy}</div>
              </div>
              {step.skipReason ? <p className='text-xs text-muted-foreground'>Lý do bỏ qua: {step.skipReason}</p> : null}
              {!done && step.state === 'CHO' && !step.canStart && step.blockedBy.length ? (
                <p className='text-xs text-muted-foreground'>Chờ bước tiên quyết: {step.blockedBy.map((id) => record.steps.find((s) => s.stepId === id)?.name).join(', ')}</p>
              ) : null}
              {step.type === 'XET_NGHIEM' && renderLabAction ? renderLabAction(step) : null}
              {!done && action && !hasSeparateAction ? (
                <div className='mt-2 flex flex-wrap items-center gap-2'>
                  {!allowed ? (
                    perm?.reason === 'STEP_409_ORDER' ? null : (
                      <span className='text-xs text-muted-foreground' data-testid='d8-step-denied'>
                        {perm ? (perm.reason ? BLOCK_TEXT[perm.reason] ?? 'Chưa thể thao tác bước này.' : null) : 'Vai trò hiện tại không thao tác bước này.'}
                      </span>
                    )
                  ) : (
                    <>
                      {step.state === 'CHO' && canStartBtn ? (
                        <Button size='sm' disabled={busy} onClick={() => onStep(step, 'start')}>
                          Bắt đầu
                        </Button>
                      ) : null}
                      {step.state === 'DANG_THUC_HIEN' && canCompleteBtn ? (
                        <Button size='sm' disabled={busy} onClick={() => onStep(step, 'complete')}>
                          Hoàn thành
                        </Button>
                      ) : null}
                      {!step.required && canSkipBtn ? (
                        <>
                          <Input
                            aria-label={`Lý do bỏ qua ${step.name}`}
                            className='h-8 w-48'
                            placeholder='Lý do bỏ qua'
                            value={skipNote[step.stepId] ?? ''}
                            onChange={(e) => setSkipNote({ ...skipNote, [step.stepId]: e.target.value })}
                          />
                          <Button size='sm' variant='outline' disabled={busy} onClick={() => onStep(step, 'skip', skipNote[step.stepId])}>
                            Bỏ qua
                          </Button>
                        </>
                      ) : null}
                    </>
                  )}
                </div>
              ) : null}
            </li>
          )
        })}
      </ol>
      {record.extras.length ? (
        <div className='rounded-md border p-2 text-sm'>
          <strong>Dịch vụ phát sinh (thu riêng)</strong>
          <ul className='mt-1 space-y-1'>
            {record.extras.map((x, i) => (
              <li key={i} className='flex flex-wrap items-center gap-2'>
                <span>
                  {x.name} — {money(x.fee)} {x.paid >= x.fee ? '(đã thu)' : '(chưa thu)'}
                </span>
                {x.paid < x.fee && can(role, 'PAY_EXTRA') && onPayExtra ? (
                  <>
                    <Button size='sm' variant='outline' disabled={busy || !!x.payBlockedReason} title={x.payBlockedReason ?? undefined} onClick={() => onPayExtra(i)}>
                      Thu tiền
                    </Button>
                    {x.payBlockedReason ? (
                      <span className='text-xs text-destructive' data-testid='d8-pay-blocked' role='note'>
                        Chưa thu được: {x.payBlockedReason}
                      </span>
                    ) : null}
                  </>
                ) : null}
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      {can(role, 'COMPLETE_RECORD') && record.recordStatus !== 'HOAN_THANH' ? (
        completeSlot ?? (
          onComplete ? (
            <Button disabled={busy} onClick={onComplete}>
              Hoàn tất phiếu
            </Button>
          ) : null
        )
      ) : null}
      <ErrorNotice error={error} />
    </div>
  )
}
