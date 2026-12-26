import { AlertTriangle, FlaskConical, Info } from 'lucide-react'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  DRAFT_META,
  MOCK_ACTORS,
  ROLE_LABEL,
  can,
  type AppointmentStatus,
  type PermissionAction,
  type RecordStatus,
  type Role,
  type StepProgressDto,
  type StepState,
} from '../lib'
import { advanceClock, isHttpMode, jumpClockTo, mockClockOffset, mockToday, resetMock, setActorKey, useActor, type ActorKey } from '../store'

export const money = (n: number) => `${n.toLocaleString('vi-VN')} đ`

export function DraftBanner() {
  // Chế độ HTTP (backend thật): không hiện biểu ngữ kỹ thuật; chỉ bản giả lập (mock, dùng khi phát triển) mới nhắc là dữ liệu giả.
  if (isHttpMode()) return null
  return (
    <Alert data-testid='d8-draft-banner'>
      <Info className='size-4' />
      <AlertTitle>Dữ liệu giả — bản nháp chờ duyệt</AlertTitle>
      <AlertDescription>{DRAFT_META.note}</AlertDescription>
    </Alert>
  )
}

export function DraftBadge() {
  return (
    <Badge variant='outline' className='border-dashed text-amber-700'>
      Nháp
    </Badge>
  )
}

export function ErrorNotice({ error }: { error: { code: string; message: string; hint?: string; status?: number } | null }) {
  if (!error) return null
  return (
    <Alert variant='destructive' data-testid='d8-error' role='alert'>
      <AlertTriangle className='size-4' />
      <AlertTitle>{error.message}</AlertTitle>
      <AlertDescription>
        {error.hint ? <span className='block'>{error.hint}</span> : null}
        <code className='text-xs opacity-80'>{error.code}</code>
      </AlertDescription>
    </Alert>
  )
}

/** Bộ chọn vai trò của MOCK. Khi tích hợp, vai trò đến từ phiên đăng nhập thật; bộ chọn bị gỡ. */
export function MockToolbar() {
  const actor = useActor()
  if (isHttpMode()) return null // vai trò và thời gian do phiên đăng nhập thật và máy chủ quyết định
  const current = (Object.keys(MOCK_ACTORS) as ActorKey[]).find((k) => MOCK_ACTORS[k].userId === actor.userId) ?? 'AD'
  return (
    <div className='flex flex-wrap items-center gap-2 rounded-md border border-dashed p-2 text-sm' data-testid='d8-mock-toolbar'>
      <FlaskConical className='size-4 text-muted-foreground' />
      <label className='flex items-center gap-1'>
        Vai trò giả lập
        <select
          aria-label='Vai trò giả lập'
          className='rounded border bg-background px-2 py-1'
          value={current}
          onChange={(e) => setActorKey(e.target.value as ActorKey)}
        >
          {(Object.keys(MOCK_ACTORS) as ActorKey[]).map((k) => (
            <option key={k} value={k}>
              {ROLE_LABEL[MOCK_ACTORS[k].role]} — {MOCK_ACTORS[k].name}
            </option>
          ))}
        </select>
      </label>
      <span className='text-muted-foreground'>Hôm nay (giả): {mockToday()}</span>
      <Button size='sm' variant='outline' onClick={() => jumpClockTo(1, '09:30')}>
        Tua đến ngày mai 09:30
      </Button>
      <Button size='sm' variant='outline' onClick={() => advanceClock(60)}>
        +1 giờ
      </Button>
      {mockClockOffset() !== 0 ? <Badge variant='secondary'>đồng hồ lệch {mockClockOffset()} phút</Badge> : null}
      <Button size='sm' variant='ghost' onClick={resetMock}>
        Đặt lại dữ liệu mẫu
      </Button>
    </div>
  )
}

/** Hiện nội dung chỉ khi vai trò có quyền; nếu không thì hiện lý do (không để nút im lặng). */
export function RoleGate({ action, role, children }: { action: PermissionAction; role: Role; children: React.ReactNode }) {
  if (can(role, action)) return <>{children}</>
  return (
    <Alert data-testid='d8-no-permission'>
      <AlertTriangle className='size-4' />
      <AlertTitle>Vai trò {ROLE_LABEL[role]} không có quyền xem mục này</AlertTitle>
      <AlertDescription>Chọn vai trò phù hợp (theo ma trận quyền mục 11 của D8-PKG).</AlertDescription>
    </Alert>
  )
}

export const APPT_LABEL: Record<AppointmentStatus, string> = {
  DA_XAC_NHAN: 'Đã xác nhận',
  HOAN_THANH: 'Đã tiếp nhận',
  HUY: 'Đã hủy',
  KHONG_DEN: 'Không đến',
}
export const RECORD_LABEL: Record<RecordStatus, string> = {
  CHO_KHAM: 'Chờ khám',
  DANG_KHAM: 'Đang khám',
  CHO_XET_NGHIEM: 'Chờ xét nghiệm',
  HOAN_THANH: 'Hoàn thành',
}
export const STEP_LABEL: Record<StepState, string> = {
  CHO: 'Chờ',
  DANG_THUC_HIEN: 'Đang thực hiện',
  HOAN_THANH: 'Hoàn thành',
  BO_QUA: 'Bỏ qua',
}

export function StatusBadge({ status }: { status: AppointmentStatus }) {
  const variant = status === 'HUY' ? 'destructive' : status === 'HOAN_THANH' ? 'default' : 'secondary'
  return <Badge variant={variant}>{APPT_LABEL[status]}</Badge>
}

export function StepStateBadge({ step }: { step: StepProgressDto }) {
  const variant = step.state === 'HOAN_THANH' ? 'default' : step.state === 'BO_QUA' ? 'outline' : step.state === 'DANG_THUC_HIEN' ? 'secondary' : 'outline'
  return <Badge variant={variant}>{STEP_LABEL[step.state]}</Badge>
}
