import { useRef, useState } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import type { LeaveRequest, ShiftType } from '../types'
import type { LeaveEditValues } from '@/features/admin-schedules/api/schedule-workflow'
import { extractScheduleErrorMessage } from '@/features/admin-schedules/hooks/use-schedules'

export function EditLeaveDialog({ leave, onClose, onSave }: {
    leave: LeaveRequest
    onClose: () => void
    onSave: (values: LeaveEditValues) => Promise<unknown>
}) {
    const [day, setDay] = useState(leave.date)
    const [reason, setReason] = useState(leave.reason)
    const [shift, setShift] = useState<ShiftType>(leave.startTime.startsWith('07:') ? 'SANG' : leave.startTime.startsWith('12:') ? 'CHIEU' : 'TOI')
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState<string | null>(null)
    const locked = useRef(false)
    const allowed = leave.leaveStatus === 'CHO_DUYET' && leave.suspended === false

    const submit = async (event: React.FormEvent) => {
        event.preventDefault()
        if (locked.current || !allowed || !day || !reason.trim()) return
        locked.current = true
        setBusy(true)
        setError(null)
        try {
            await onSave({ day, reason: reason.trim(), shifts: [shift] })
            onClose()
        } catch (cause) {
            setError(extractScheduleErrorMessage(cause, 'Không thể sửa đơn nghỉ.'))
        } finally {
            locked.current = false
            setBusy(false)
        }
    }

    return (
        <Dialog open onOpenChange={open => { if (!open && !locked.current) onClose() }}>
            <DialogContent>
                <DialogHeader>
                    <DialogTitle>Sửa đơn nghỉ phép</DialogTitle>
                    <DialogDescription>{leave.doctorName} · Đơn #{leave.id}</DialogDescription>
                </DialogHeader>
                <form className='space-y-4' onSubmit={event => void submit(event)}>
                    <div className='space-y-2'>
                        <Label htmlFor='edit-leave-date'>Ngày nghỉ</Label>
                        <Input id='edit-leave-date' type='date' value={day} onChange={event => setDay(event.target.value)} required disabled={busy} />
                    </div>
                    <div className='space-y-2'>
                        <Label htmlFor='edit-leave-shift'>Buổi nghỉ</Label>
                        <select id='edit-leave-shift' className='h-9 w-full rounded-md border bg-background px-3 text-sm' value={shift} onChange={event => setShift(event.target.value as ShiftType)} disabled={busy}>
                            <option value='SANG'>Sáng (07:00–12:00)</option>
                            <option value='CHIEU'>Chiều (12:00–18:00)</option>
                            <option value='TOI'>Tối (18:00–23:00)</option>
                        </select>
                    </div>
                    <div className='space-y-2'>
                        <Label htmlFor='edit-leave-reason'>Lý do nghỉ</Label>
                        <Textarea id='edit-leave-reason' value={reason} maxLength={500} required onChange={event => setReason(event.target.value)} disabled={busy} />
                    </div>
                    {!allowed && <p role='alert'>Đơn đã được xử lý hoặc tạm ngừng nhận lịch. Vui lòng tải lại danh sách.</p>}
                    {error && <p role='alert' className='text-sm text-destructive'>{error}</p>}
                    <DialogFooter>
                        <Button variant='outline' type='button' disabled={busy} onClick={onClose}>Đóng</Button>
                        <Button type='submit' disabled={busy || !allowed || !day || !reason.trim()}>{busy ? 'Đang lưu…' : 'Lưu đơn'}</Button>
                    </DialogFooter>
                </form>
            </DialogContent>
        </Dialog>
    )
}
