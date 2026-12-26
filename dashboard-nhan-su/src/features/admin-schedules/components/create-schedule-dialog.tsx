import { useEffect, useState } from 'react'
import { Loader2 } from 'lucide-react'
import { Button } from '@/components/ui/button'
import {
    Dialog,
    DialogContent,
    DialogDescription,
    DialogFooter,
    DialogHeader,
    DialogTitle,
} from '@/components/ui/dialog'
import { Label } from '@/components/ui/label'
import {
    Select,
    SelectContent,
    SelectItem,
    SelectTrigger,
    SelectValue,
} from '@/components/ui/select'
import { extractScheduleErrorMessage, useCreateSchedule } from '../hooks/use-schedules'
import type { DayOfWeek, DoctorBasic } from '../types'

const DAYS_OF_WEEK: { value: DayOfWeek; label: string }[] = [
    { value: 'MONDAY', label: 'Thứ 2' },
    { value: 'TUESDAY', label: 'Thứ 3' },
    { value: 'WEDNESDAY', label: 'Thứ 4' },
    { value: 'THURSDAY', label: 'Thứ 5' },
    { value: 'FRIDAY', label: 'Thứ 6' },
    { value: 'SATURDAY', label: 'Thứ 7' },
    { value: 'SUNDAY', label: 'Chủ nhật' },
]

const pad2 = (n: number) => String(n).padStart(2, '0')

const shiftLabelOf = (startHour: number) => {
    if (startHour < 12) return 'Ca sáng'
    if (startHour < 18) return 'Ca chiều'
    return 'Ca tối'
}

export const SCHEDULE_HOUR_SLOTS = Array.from({ length: 15 }, (_, idx) => {
    const startHour = 7 + idx
    const startTime = `${pad2(startHour)}:00`
    const endTime = `${pad2(startHour + 1)}:00`
    return {
        value: `${startTime}-${endTime}`,
        startTime,
        endTime,
        label: `${startTime} - ${endTime} (${shiftLabelOf(startHour)})`,
    }
})

const DEFAULT_DAY: DayOfWeek = 'MONDAY'
const DEFAULT_SLOT = '08:00-09:00'

interface CreateScheduleDialogProps {
    open: boolean
    onOpenChange: (open: boolean) => void
    doctor: DoctorBasic | null
}

export function CreateScheduleDialog({ open, onOpenChange, doctor }: CreateScheduleDialogProps) {
    const [day, setDay] = useState<DayOfWeek>(DEFAULT_DAY)
    const [slotValue, setSlotValue] = useState<string>(DEFAULT_SLOT)
    const [errorMessage, setErrorMessage] = useState<string | null>(null)
    const { mutate, isPending } = useCreateSchedule()

    useEffect(() => {
        if (open) {
            setErrorMessage(null)
        }
    }, [open])

    const selectedSlot =
        SCHEDULE_HOUR_SLOTS.find((item) => item.value === slotValue) ?? SCHEDULE_HOUR_SLOTS[1]

    const handleClose = (nextOpen: boolean) => {
        if (isPending) return
        if (!nextOpen) {
            setErrorMessage(null)
        }
        onOpenChange(nextOpen)
    }

    const handleSubmit = (e: React.FormEvent) => {
        e.preventDefault()
        if (!doctor || isPending) return

        setErrorMessage(null)
        mutate(
            {
                doctorId: doctor.id,
                day,
                startTime: selectedSlot.startTime,
                endTime: selectedSlot.endTime,
            },
            {
                onSuccess: () => {
                    setDay(DEFAULT_DAY)
                    setSlotValue(DEFAULT_SLOT)
                    setErrorMessage(null)
                    onOpenChange(false)
                },
                onError: (error) => {
                    setErrorMessage(extractScheduleErrorMessage(error))
                },
            }
        )
    }

    return (
        <Dialog open={open} onOpenChange={handleClose}>
            <DialogContent className='sm:max-w-[460px]'>
                <DialogHeader>
                    <DialogTitle>Thêm ca làm việc</DialogTitle>
                    <DialogDescription>
                        Tạo khung giờ làm việc 60 phút cho bác sĩ đang chọn.
                    </DialogDescription>
                </DialogHeader>

                <form onSubmit={handleSubmit} className='space-y-4'>
                    <div className='space-y-1.5'>
                        <Label>Bác sĩ</Label>
                        <div className='rounded-md border bg-muted/40 px-3 py-2 text-sm'>
                            {doctor ? (
                                <>
                                    <div className='font-medium'>{doctor.fullName}</div>
                                    {(doctor.position || doctor.departmentName) && (
                                        <div className='text-xs text-muted-foreground'>
                                            {[doctor.position, doctor.departmentName].filter(Boolean).join(' • ')}
                                        </div>
                                    )}
                                </>
                            ) : (
                                <span className='text-muted-foreground'>Chưa chọn bác sĩ</span>
                            )}
                        </div>
                    </div>

                    <div className='space-y-1.5'>
                        <Label htmlFor='schedule-day'>Thứ trong tuần</Label>
                        <Select
                            value={day}
                            onValueChange={(value) => setDay(value as DayOfWeek)}
                            disabled={isPending}
                        >
                            <SelectTrigger id='schedule-day' aria-label='Thứ trong tuần'>
                                <SelectValue placeholder='Chọn thứ' />
                            </SelectTrigger>
                            <SelectContent>
                                {DAYS_OF_WEEK.map((item) => (
                                    <SelectItem key={item.value} value={item.value}>
                                        {item.label}
                                    </SelectItem>
                                ))}
                            </SelectContent>
                        </Select>
                    </div>

                    <div className='space-y-1.5'>
                        <Label htmlFor='schedule-slot'>Khung giờ (60 phút)</Label>
                        <Select
                            value={slotValue}
                            onValueChange={setSlotValue}
                            disabled={isPending}
                        >
                            <SelectTrigger id='schedule-slot' aria-label='Khung giờ'>
                                <SelectValue placeholder='Chọn khung giờ' />
                            </SelectTrigger>
                            <SelectContent>
                                {SCHEDULE_HOUR_SLOTS.map((slot) => (
                                    <SelectItem key={slot.value} value={slot.value}>
                                        {slot.label}
                                    </SelectItem>
                                ))}
                            </SelectContent>
                        </Select>
                        <p className='text-xs text-muted-foreground'>
                            Giờ gửi lên hệ thống: {selectedSlot.startTime} – {selectedSlot.endTime} (HH:mm)
                        </p>
                    </div>

                    {errorMessage && (
                        <div
                            role='alert'
                            className='rounded-md border border-destructive/50 bg-destructive/10 px-3 py-2 text-sm text-destructive'
                        >
                            {errorMessage}
                        </div>
                    )}

                    <DialogFooter>
                        <Button
                            type='button'
                            variant='outline'
                            onClick={() => handleClose(false)}
                            disabled={isPending}
                        >
                            Hủy
                        </Button>
                        <Button type='submit' disabled={isPending || !doctor}>
                            {isPending && <Loader2 className='mr-2 h-4 w-4 animate-spin' />}
                            {isPending ? 'Đang lưu...' : 'Lưu ca'}
                        </Button>
                    </DialogFooter>
                </form>
            </DialogContent>
        </Dialog>
    )
}
