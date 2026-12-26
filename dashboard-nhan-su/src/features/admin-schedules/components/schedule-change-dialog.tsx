import { useRef, useState } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import type { CreateSchedulePayload } from '../types'
import { extractScheduleErrorMessage } from '../hooks/use-schedules'
import { ScheduleImpactList, type ScheduleImpact } from './schedule-impact-list'
import { impactFromError } from '../api/schedule-workflow'

export interface WeeklyScheduleView extends CreateSchedulePayload {
    id: number
    doctorName: string
}

interface ScheduleChangeDialogProps {
    schedule: WeeklyScheduleView
    action: 'edit' | 'delete'
    onClose: () => void
    onInspect: (change: CreateSchedulePayload | undefined) => Promise<ScheduleImpact>
    onConfirm: (change: CreateSchedulePayload | undefined) => Promise<unknown>
}

const days: CreateSchedulePayload['day'][] = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']

// Chỉ mở bằng ID ca tuần từ API quản trị, không lấy ID bác sĩ từ API giờ trống.
export function ScheduleChangeDialog({ schedule, action, onClose, onInspect, onConfirm }: ScheduleChangeDialogProps) {
    const [day, setDay] = useState(schedule.day)
    const [start, setStart] = useState(schedule.startTime.slice(0, 5))
    const [end, setEnd] = useState(schedule.endTime.slice(0, 5))
    const [impact, setImpact] = useState<ScheduleImpact | null>(null)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState<string | null>(null)
    const locked = useRef(false)
    const change = action === 'delete' ? undefined : { doctorId: schedule.doctorId, day, startTime: start, endTime: end }
    const minute = (time: string) => Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5))
    const valid = action === 'delete' || (!!start && !!end && minute(end) - minute(start) === 60)

    const run = async (confirm: boolean) => {
        if (locked.current || !valid || (confirm && (!impact || impact.blocked))) return
        locked.current = true
        setBusy(true)
        setError(null)
        try {
            if (confirm) {
                await onConfirm(change)
                onClose()
            } else {
                setImpact(null)
                setImpact(await onInspect(change))
            }
        } catch (cause) {
            setImpact(impactFromError(cause))
            setError(extractScheduleErrorMessage(cause, 'Không thể xử lý ca làm việc.'))
        } finally {
            locked.current = false
            setBusy(false)
        }
    }

    return (
        <Dialog open onOpenChange={open => { if (!open && !locked.current) onClose() }}>
            <DialogContent className='max-h-[90vh] overflow-y-auto sm:max-w-2xl'>
                <DialogHeader>
                    <DialogTitle>{action === 'edit' ? 'Sửa ca làm việc' : 'Xóa ca làm việc'}</DialogTitle>
                    <DialogDescription>
                        {schedule.doctorName} · Ca tuần {schedule.startTime.slice(0, 5)}–{schedule.endTime.slice(0, 5)}.
                        Thay đổi áp dụng cho các lần lặp tiếp theo.
                    </DialogDescription>
                </DialogHeader>
                {action === 'edit' && <div className='grid gap-4 sm:grid-cols-3'>
                    <div className='space-y-2'>
                        <Label htmlFor='change-schedule-day'>Thứ trong tuần</Label>
                        <select id='change-schedule-day' className='h-9 w-full rounded-md border bg-background px-3 text-sm' value={day} disabled={busy} onChange={event => { setDay(event.target.value as typeof day); setImpact(null) }}>
                            {days.map((item, index) => <option key={item} value={item}>{index === 6 ? 'Chủ nhật' : `Thứ ${index + 2}`}</option>)}
                        </select>
                    </div>
                    <div className='space-y-2'>
                        <Label htmlFor='change-schedule-start'>Giờ bắt đầu</Label>
                        <Input id='change-schedule-start' type='time' step={1800} value={start} disabled={busy} onChange={event => { setStart(event.target.value); setImpact(null) }} />
                    </div>
                    <div className='space-y-2'>
                        <Label htmlFor='change-schedule-end'>Giờ kết thúc</Label>
                        <Input id='change-schedule-end' type='time' step={1800} value={end} disabled={busy} onChange={event => { setEnd(event.target.value); setImpact(null) }} />
                    </div>
                    {!valid && <p className='text-sm text-destructive sm:col-span-3'>Chọn khung giờ làm việc 60 phút.</p>}
                </div>}
                <Button variant='outline' disabled={busy || !valid} onClick={() => void run(false)}>
                    {busy ? 'Đang xử lý…' : 'Kiểm tra ảnh hưởng'}
                </Button>
                {impact && <ScheduleImpactList impact={impact} />}
                {error && <p role='alert' className='text-sm text-destructive'>{error}</p>}
                <DialogFooter>
                    <Button variant='outline' disabled={busy} onClick={onClose}>Đóng</Button>
                    <Button variant={action === 'delete' ? 'destructive' : 'default'} disabled={busy || !valid || !impact || impact.blocked} onClick={() => void run(true)}>
                        {action === 'edit' ? 'Lưu thay đổi' : 'Xác nhận xóa'}
                    </Button>
                </DialogFooter>
            </DialogContent>
        </Dialog>
    )
}
