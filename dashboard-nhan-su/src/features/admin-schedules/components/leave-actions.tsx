import { useRef, useState } from 'react'
import { format, parseISO } from 'date-fns'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { extractScheduleErrorMessage } from '../hooks/use-schedules'
import { ScheduleImpactList, type ScheduleImpact } from './schedule-impact-list'
import { impactFromError } from '../api/schedule-workflow'

export interface LeaveActionView {
    id: number
    doctorName: string
    date: string
    startTime: string
    endTime: string
    pending: boolean
    bookingHeld?: boolean
}

export interface LeaveActionsProps {
    leave: LeaveActionView
    permissions: { canApprove?: boolean; canReject?: boolean; canHold?: boolean; canWithdraw?: boolean }
    onInspect?: () => Promise<ScheduleImpact>
    onApprove?: () => Promise<unknown>
    onReject?: (reason: string) => Promise<unknown>
    onHold?: () => Promise<unknown>
    onWithdraw?: () => Promise<unknown>
}

type Action = 'inspect' | 'approve' | 'reject' | 'hold' | 'withdraw'
const titles: Record<Action, string> = {
    inspect: 'Lịch hẹn và phân bổ bị ảnh hưởng',
    approve: 'Duyệt đơn xin nghỉ',
    reject: 'Từ chối đơn xin nghỉ',
    hold: 'Tạm ngừng nhận lịch',
    withdraw: 'Rút đơn nghỉ phép',
}

export function LeaveActions({ leave, permissions, onInspect, onApprove, onReject, onHold, onWithdraw }: LeaveActionsProps) {
    const [action, setAction] = useState<Action | null>(null)
    const [note, setNote] = useState('')
    const [error, setError] = useState<string | null>(null)
    const [impact, setImpact] = useState<ScheduleImpact | null>(null)
    const [busy, setBusy] = useState(false)
    const [inspected, setInspected] = useState(false)
    const locked = useRef(false)
    const permitted = action === 'approve' ? permissions.canApprove && !!onApprove
        : action === 'reject' ? permissions.canReject && !!onReject
        : action === 'hold' ? permissions.canHold && !!onHold && !leave.bookingHeld
        : action === 'withdraw' ? permissions.canWithdraw && !!onWithdraw
        : true

    const inspect = async () => {
        if (!onInspect || locked.current) return
        locked.current = true
        setBusy(true)
        setError(null)
        setInspected(false)
        setImpact(null)
        try {
            setImpact(await onInspect())
            setInspected(true)
        } catch (cause) {
            setError(extractScheduleErrorMessage(cause, 'Không thể kiểm tra ảnh hưởng.'))
        } finally {
            locked.current = false
            setBusy(false)
        }
    }

    const open = (next: Action) => {
        setAction(next)
        setNote('')
        setError(null)
        setImpact(null)
        setInspected(false)
        if ((next === 'inspect' || next === 'approve') && onInspect) void inspect()
    }

    const submit = async () => {
        if (!action || locked.current || !leave.pending || !permitted) return
        if (action === 'reject' && !note.trim()) return
        if (action === 'approve' && onInspect && (!inspected || impact?.blocked)) return
        locked.current = true
        setBusy(true)
        setError(null)
        try {
            if (action === 'approve') await onApprove?.()
            if (action === 'reject') await onReject?.(note.trim())
            if (action === 'hold') await onHold?.()
            if (action === 'withdraw') await onWithdraw?.()
            setAction(null)
        } catch (cause) {
            setError(extractScheduleErrorMessage(cause, 'Không thể xử lý đơn nghỉ. Vui lòng kiểm tra lại.'))
            const latestImpact = impactFromError(cause)
            if (latestImpact) setImpact(latestImpact)
            // Kết quả kiểm cũ hết hiệu lực sau một lệnh lỗi, cần đọc lại trước khi duyệt.
            if (action === 'approve' && onInspect) setInspected(false)
        } finally {
            locked.current = false
            setBusy(false)
        }
    }

    return (
        <>
            <div className='flex flex-wrap gap-2'>
                {onInspect && <Button size='sm' variant='outline' onClick={() => open('inspect')}>Xem ảnh hưởng</Button>}
                {leave.pending && permissions.canHold && onHold && !leave.bookingHeld && (
                    <Button size='sm' variant='outline' onClick={() => open('hold')}>Tạm ngừng nhận lịch</Button>
                )}
                {leave.pending && permissions.canApprove && onApprove && <Button size='sm' variant='outline' onClick={() => open('approve')}>Duyệt</Button>}
                {leave.pending && permissions.canReject && onReject && <Button size='sm' variant='outline' onClick={() => open('reject')}>Từ chối</Button>}
                {leave.pending && permissions.canWithdraw && onWithdraw && <Button size='sm' variant='outline' onClick={() => open('withdraw')}>Rút đơn</Button>}
            </div>
            <Dialog open={action !== null} onOpenChange={value => { if (!value && !locked.current) setAction(null) }}>
                <DialogContent className='max-h-[90vh] overflow-y-auto sm:max-w-2xl' onEscapeKeyDown={event => { if (locked.current) event.preventDefault() }} onPointerDownOutside={event => { if (locked.current) event.preventDefault() }}>
                    <DialogHeader>
                        <DialogTitle>{action && titles[action]}</DialogTitle>
                        <DialogDescription>
                            {leave.doctorName} · {format(parseISO(leave.date), 'dd/MM/yyyy')} · {leave.startTime.slice(0, 5)}–{leave.endTime.slice(0, 5)}
                        </DialogDescription>
                    </DialogHeader>
                    {leave.bookingHeld && <Badge variant='outline' className='w-fit'>Tạm ngừng nhận lịch</Badge>}
                    {(action === 'inspect' || action === 'approve') && onInspect && (
                        <div className='space-y-3'>
                            <Button variant='outline' size='sm' disabled={busy} onClick={() => void inspect()}>
                                {busy ? 'Đang kiểm tra…' : 'Kiểm tra lại ảnh hưởng'}
                            </Button>
                            {impact && <ScheduleImpactList impact={impact} />}
                        </div>
                    )}
                    {action === 'reject' && (
                        <div className='space-y-2'>
                            <Label htmlFor={`leave-note-${leave.id}`}>Lý do từ chối</Label>
                            <Textarea id={`leave-note-${leave.id}`} value={note} onChange={event => setNote(event.target.value)} disabled={busy} required={action === 'reject'} />
                        </div>
                    )}
                    {action === 'approve' && impact && <p className='text-sm text-muted-foreground'>Backend sẽ kiểm tra lại ảnh hưởng khi xác nhận duyệt.</p>}
                    {action === 'hold' && <p className='text-sm'>Tạm ngừng đặt mới trong khoảng nghỉ của đơn. Các lịch đã đặt tiếp tục được hiển thị để xử lý.</p>}
                    {(action === 'reject' || action === 'withdraw') && leave.bookingHeld && <p className='text-sm text-muted-foreground'>Khóa đặt lịch thuộc đơn này sẽ được gỡ sau khi xử lý thành công. Giờ trống được tính lại theo lịch hiện có.</p>}
                    {!leave.pending && action !== 'inspect' && <p role='alert' className='text-sm text-destructive'>Đơn đã được xử lý. Vui lòng đóng và tải lại danh sách.</p>}
                    {error && <p role='alert' className='text-sm text-destructive'>{error}</p>}
                    <DialogFooter>
                        <Button variant='outline' disabled={busy} onClick={() => setAction(null)}>Đóng</Button>
                        {action !== 'inspect' && <Button disabled={busy || !leave.pending || !permitted || (action === 'reject' && !note.trim()) || (action === 'approve' && !!onInspect && (!inspected || !!impact?.blocked))} onClick={() => void submit()}>
                            {busy ? 'Đang xử lý…' : 'Xác nhận'}
                        </Button>}
                    </DialogFooter>
                </DialogContent>
            </Dialog>
        </>
    )
}
