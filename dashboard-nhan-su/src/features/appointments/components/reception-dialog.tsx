import { useEffect, useId } from 'react'
import { useNavigate } from '@tanstack/react-router'
import { AlertTriangle, Loader2 } from 'lucide-react'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'
import { Textarea } from '@/components/ui/textarea'
import { formatAmount, initialPaymentRequirement, recordRouteFor } from '../reception/reception-flow'
import { useReception } from '../reception/use-reception'

type ReceptionDialogProps = {
  /** Lịch đang mở; null = đóng. */
  appointmentId: number | null
  /** Vai trò được tiếp nhận (ADMIN/LE_TAN). Server vẫn là hàng rào quyết định. */
  canReceive: boolean
  onClose: () => void
  /** Gọi khi trạng thái lịch có thể đã đổi (để tải lại danh sách). */
  onSettled?: () => void
}

const formatDate = (value: string | null | undefined) => {
  if (!value) return '—'
  const [y, m, d] = value.split('-')
  return y && m && d ? `${d}/${m}/${y}` : value
}

/**
 * D8-R2-FE: tiếp nhận lịch hẹn theo bác sĩ bằng POST /api/appointments/{id}/reception (thay hai lần confirm cũ).
 * Mọi dữ liệu hiển thị lấy từ GET …/reception; dialog chỉ cho nhập triệu chứng và xác nhận đã thu khoản ban đầu.
 */
export function ReceptionDialog({ appointmentId, canReceive, onClose, onSettled }: ReceptionDialogProps) {
  const navigate = useNavigate()
  const { snapshot, controller } = useReception()
  const paymentId = useId()
  const symptomsId = useId()

  // Mở/đổi lịch → phiên mới (xóa xác nhận thu + kết quả lịch trước); đóng → bỏ mọi response muộn
  useEffect(() => {
    if (appointmentId == null) controller.close()
    else controller.open(appointmentId)
  }, [appointmentId, controller])

  // CREATED/EXISTING hoặc khôi phục thành RECEIVED (của lịch đang xem): mở đúng phiếu đã lưu.
  // Trang phiếu có thao tác in phiếu/hóa đơn theo dữ liệu server (D8-R2-FE-fix1).
  const { openRecordId, phase } = snapshot
  useEffect(() => {
    const route = recordRouteFor(openRecordId)
    if (route == null) return
    controller.consumeOpenRecord()
    onSettled?.()
    onClose()
    navigate(route)
  }, [openRecordId, controller, navigate, onClose, onSettled])

  // Lỗi đã biết sau POST (lịch đổi trạng thái, đối soát…) → danh sách có thể đã cũ
  useEffect(() => {
    if (phase === 'blocked' || phase === 'uncertain') onSettled?.()
  }, [phase, onSettled])

  const { view } = snapshot
  const busy = phase === 'submitting' || phase === 'checking' || phase === 'loading'
  // Chỉ dùng yêu cầu thu đã kiểm hợp lệ (S hữu hạn, không âm, khớp NONE/REQUIRED); null = dữ liệu sai, form không mở
  const requirement = initialPaymentRequirement(view)
  const editable = phase === 'ready' && canReceive
  const showForm =
    view != null && view.state === 'NOT_RECEIVED' && requirement != null && (phase === 'ready' || phase === 'submitting')
  const locked = phase === 'pending' || phase === 'checking' || phase === 'uncertain'

  return (
    <Dialog
      open={appointmentId != null}
      onOpenChange={(open) => {
        if (!open) onClose()
      }}
    >
      <DialogContent className='max-h-[90vh] max-w-lg overflow-y-auto'>
        <DialogHeader>
          <DialogTitle>Tiếp nhận lịch hẹn #{appointmentId ?? ''}</DialogTitle>
          <DialogDescription>
            Thông tin lấy từ máy chủ. Tiếp nhận sẽ tạo phiếu khám, hóa đơn khoản ban đầu và chuyển lịch sang “Đã tiếp
            nhận” trong một giao dịch.
          </DialogDescription>
        </DialogHeader>

        {phase === 'loading' && !view ? (
          <div className='space-y-3'>
            <Skeleton className='h-6 w-full' />
            <Skeleton className='h-6 w-3/4' />
            <Skeleton className='h-6 w-1/2' />
          </div>
        ) : null}

        {view ? (
          <dl className='grid grid-cols-[auto_1fr] gap-x-4 gap-y-2 text-sm'>
            <dt className='text-muted-foreground'>Bệnh nhân</dt>
            <dd className='font-medium'>{view.patientName ?? '—'}</dd>
            <dt className='text-muted-foreground'>Bác sĩ</dt>
            <dd>{view.doctorName ?? (view.serviceId != null ? 'Lịch theo dịch vụ' : '—')}</dd>
            <dt className='text-muted-foreground'>Ngày hẹn</dt>
            <dd>{formatDate(view.appointmentDate)}</dd>
            <dt className='text-muted-foreground'>Khoản ban đầu</dt>
            <dd>
              {formatAmount(view.amount)}
              {view.paymentLabel ? <span className='text-muted-foreground'> · {view.paymentLabel}</span> : null}
            </dd>
            {view.medicalRecordCode ? (
              <>
                <dt className='text-muted-foreground'>Phiếu khám</dt>
                <dd>{view.medicalRecordCode}</dd>
              </>
            ) : null}
          </dl>
        ) : null}

        {showForm ? (
          <div className='space-y-4'>
            <div className='space-y-2'>
              <Label htmlFor={symptomsId}>Triệu chứng (không bắt buộc)</Label>
              <Textarea
                id={symptomsId}
                value={snapshot.symptoms}
                disabled={!editable}
                onChange={(e) => controller.setSymptoms(e.target.value)}
                placeholder='Để trống sẽ dùng triệu chứng trên lịch hẹn'
              />
            </div>
            {requirement === 'REQUIRED' ? (
              <div className='flex items-start gap-2 rounded-md border p-3'>
                <Checkbox
                  id={paymentId}
                  checked={snapshot.paymentConfirmed}
                  disabled={!editable}
                  onCheckedChange={(checked) => controller.setPaymentConfirmed(checked === true)}
                />
                <Label htmlFor={paymentId} className='leading-snug font-normal'>
                  Đã thu đủ khoản ban đầu {formatAmount(view?.amount)} bằng tiền mặt
                </Label>
              </div>
            ) : (
              <p className='text-sm text-muted-foreground'>Không cần thu khoản ban đầu.</p>
            )}
          </div>
        ) : null}

        {locked ? (
          <Alert>
            <AlertTriangle />
            <AlertTitle>
              {phase === 'checking'
                ? 'Đang kiểm tra kết quả…'
                : phase === 'pending'
                  ? 'Yêu cầu trước đang xử lý'
                  : 'Chưa xác định được kết quả'}
            </AlertTitle>
            <AlertDescription>{snapshot.message}</AlertDescription>
          </Alert>
        ) : null}

        {phase === 'blocked' || phase === 'error' ? (
          <Alert variant='destructive'>
            <AlertTriangle />
            <AlertTitle>
              {snapshot.blockReason === 'RECONCILE'
                ? 'Cần đối soát'
                : snapshot.blockReason === 'INVALID_PAYMENT_DATA'
                  ? 'Cần kiểm tra dữ liệu phí'
                  : 'Không thể tiếp nhận'}
            </AlertTitle>
            <AlertDescription>{snapshot.message}</AlertDescription>
          </Alert>
        ) : null}

        {phase === 'ready' && snapshot.errorCode ? (
          <Alert variant='destructive'>
            <AlertTriangle />
            <AlertDescription>{snapshot.message}</AlertDescription>
          </Alert>
        ) : null}

        {phase === 'done' && view?.state === 'RECEIVED' ? (
          <Alert>
            <AlertTitle>Lịch đã được tiếp nhận</AlertTitle>
            <AlertDescription>
              {view.medicalRecordCode ? `Phiếu khám ${view.medicalRecordCode}.` : null} Không thu thêm khoản ban đầu.
            </AlertDescription>
          </Alert>
        ) : null}

        <DialogFooter>
          <Button variant='outline' onClick={onClose}>
            Đóng
          </Button>
          {phase === 'done' && view?.medicalRecordId != null ? (
            <Button
              variant='secondary'
              onClick={() => {
                const route = recordRouteFor(view.medicalRecordId ?? null)
                onClose()
                if (route) navigate(route)
              }}
            >
              Mở phiếu khám
            </Button>
          ) : null}
          {phase === 'pending' ||
          phase === 'uncertain' ||
          phase === 'error' ||
          (phase === 'blocked' && (snapshot.blockReason === 'REJECTED' || snapshot.blockReason === 'INVALID_PAYMENT_DATA')) ? (
            <Button variant='secondary' onClick={() => controller.recheck()}>
              Kiểm tra lại
            </Button>
          ) : null}
          {canReceive && showForm ? (
            <Button disabled={!snapshot.canSubmit || busy} onClick={() => controller.submit()}>
              {phase === 'submitting' ? <Loader2 className='mr-2 h-4 w-4 animate-spin' /> : null}
              Tiếp nhận
            </Button>
          ) : null}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
